package cn.yitang.tripbook.data.sync

import android.util.Log
import androidx.room.InvalidationTracker
import cn.yitang.tripbook.data.local.AppDatabase
import cn.yitang.tripbook.data.settings.ActivationStore
import cn.yitang.tripbook.data.settings.CloudConfigStore
import cn.yitang.tripbook.data.settings.SettingsStore
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * ============ 自动同步 ============
 *
 * 「打开 App 拉一次、改动之后延迟传一次」，手动按钮保留。
 *
 * 【为什么用 Room 的 invalidationTracker，而不是让每个 Repository 调一次「我改了」】
 * 记账的写入点散在七八个地方（新建趟、加段、改运费、删段、撤销、收货款、删一趟…）。
 * 每处都记得喊一声，漏一处就是「这个改动永远传不上去」，而且完全没声音。
 * 直接监听「这几张表有任何写入」，新加写入点不用改这里。
 *
 * 【为什么一定要屏蔽「同步自己写库」的回声】
 * 同步落库 → 表变了 → 又触发一次同步 → 又落库…不屏蔽就是自己跟自己同步到天荒地老，
 * 父亲的流量和坚果云的请求额度都耗在这上面。[AutoSyncPolicy] 里那个时间窗就是干这个的。
 *
 * 【失败为什么不弹框】
 * 自动同步是背景动作，断网、密码过期都会发生。真正需要人处理的错误，
 * [SyncRepository] 已经写进「上次错误」，设置页会红字显示；这里再弹一次，
 * 只会在父亲开车时糊他一脸。
 */
@Singleton
class AutoSyncManager @Inject constructor(
    private val sync: SyncRepository,
    private val cloudStore: CloudConfigStore,
    private val settingsStore: SettingsStore,
    private val database: AppDatabase,
    private val activationStore: ActivationStore
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val started = AtomicBoolean(false)

    /** 上一次自动发起的时刻 / 上一次失败的时刻 / 屏蔽窗口结束时刻，都由 [AutoSyncPolicy] 消费 */
    @Volatile private var lastAttemptAt = 0L
    @Volatile private var lastFailureAt = 0L
    @Volatile private var suppressUntil = 0L

    /**
     * 这几张表任何一行变了都算「账变了」。
     * 不含 `device_info` / DataStore 那些——它们不是账。
     */
    private val tables = arrayOf("trips", "trip_segments", "expenses", "deleted_rows", "ignored_pairs")

    /**
     * 打开 App 或从后台回来时调用。内部只做一件事：判断该不该拉。
     * 幂等——Activity 每次 onStart 都会调，重复调不会重复拉（[AutoSyncPolicy.FOREGROUND_MIN_GAP_MS]）。
     */
    fun onForeground() {
        startWatching()
        scope.launch { runIfShould(AutoSyncTrigger.OPEN) }
    }

    /** 只启动监听，不立刻同步。分开是为了将来别的入口能先装好监听 */
    @OptIn(FlowPreview::class)
    fun startWatching() {
        if (!started.compareAndSet(false, true)) return
        scope.launch {
            observeTableChanges()
                .debounce(AutoSyncPolicy.LOCAL_CHANGE_DEBOUNCE_MS)
                .collect { runIfShould(AutoSyncTrigger.LOCAL_CHANGE) }
        }
    }

    /**
     * 「这几张表有任何写入」变成一条 Flow。
     *
     * 【为什么不用 Room 的 createFlow】
     * 那是 room-ktx 里按版本挪来挪去的东西（2.6 在 ktx、2.7 搬进 runtime），
     * 直接对着 `InvalidationTracker.Observer` 写反而最稳：
     * 这个回调从 Room 1.0 起就没变过，升级不用改这里。
     */
    private fun observeTableChanges(): Flow<Unit> = callbackFlow {
        val observer = object : InvalidationTracker.Observer(tables) {
            override fun onInvalidated(tables: Set<String>) {
                trySend(Unit)
            }
        }
        database.invalidationTracker.addObserver(observer)
        awaitClose { database.invalidationTracker.removeObserver(observer) }
    }.conflate()

    private suspend fun runIfShould(trigger: AutoSyncTrigger) {
        // 没激活就不碰云盘：装了个没码的包，也不该能把账传上去
        if (!activationStore.isActivatedNow()) return

        val settings = settingsStore.settings.first()
        val cloud = cloudStore.current()
        val now = System.currentTimeMillis()

        val go = AutoSyncPolicy.shouldSync(
            trigger = trigger,
            autoSyncEnabled = settings.autoSync,
            configured = cloud.config.isConfigured,
            now = now,
            lastSyncAt = cloud.lastSyncAt,
            lastAttemptAt = lastAttemptAt,
            lastFailureAt = lastFailureAt,
            suppressUntil = suppressUntil
        )
        if (!go) return

        lastAttemptAt = now
        val outcome = runCatching { sync.sync() }.getOrElse { e ->
            SyncOutcome.Failed(e.message ?: "未知错误")
        }
        val finishedAt = System.currentTimeMillis()
        when (outcome) {
            is SyncOutcome.Success -> {
                lastFailureAt = 0L
                // 从「同步结束」起算屏蔽窗口：落库引起的 invalidation 可能比这里晚到几十毫秒
                suppressUntil = finishedAt + AutoSyncPolicy.SUPPRESS_AFTER_SYNC_MS
                lastAttemptAt = finishedAt
                Log.i(TAG, "自动同步（$trigger）：落库 ${outcome.changedRows} 行，上传=${outcome.uploaded}，共 ${outcome.totalTrips} 趟")
            }

            is SyncOutcome.Failed -> {
                lastFailureAt = finishedAt
                lastAttemptAt = finishedAt
                Log.w(TAG, "自动同步失败（$trigger）：${outcome.reason}")
            }

            is SyncOutcome.AuthFailed -> {
                lastFailureAt = finishedAt
                lastAttemptAt = finishedAt
                Log.w(TAG, "自动同步鉴权失败（$trigger）：${outcome.reason}")
            }

            SyncOutcome.NotConfigured -> Unit   // 配置在同步过程中被清掉了，下次再说
        }
    }

    private companion object {
        const val TAG = "AutoSync"
    }
}
