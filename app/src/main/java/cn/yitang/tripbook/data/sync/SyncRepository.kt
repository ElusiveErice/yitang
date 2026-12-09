package cn.yitang.tripbook.data.sync

import cn.yitang.tripbook.data.repository.UserProfileRepository
import cn.yitang.tripbook.data.settings.CloudConfigStore
import cn.yitang.tripbook.data.settings.DeviceStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * ============ 一次同步的完整流程 ============
 *
 *   读云端 → 拍本机快照 → 合并 → 算出要动哪几行 → 落库 → 传回云端
 *
 * 顺序里有两个不能换的地方：
 *
 * 1. **先读再写**。反过来就是「我先把我的传上去，再拉你的」，
 *    中间那一刻云端只有一台手机的账，另一台这时来拉就会丢东西。
 * 2. **落库在传之前**。上传失败时本机已经是最新的合并结果，
 *    下次同步再传一次就行；如果反过来，云端会有本机还没采纳的内容，
 *    两台看到的账就不一样了。
 *
 * 【整圈可以重跑】
 * 上传时带着读到的 ETag，被别人抢先改了会拿到 412，
 * 这时不是报错，而是从头再来一遍（最多三次）。
 * 重跑安全的前提是：合并是幂等的，落库是按 uuid 覆盖写——两者都成立。
 */
@Singleton
class SyncRepository @Inject constructor(
    private val client: WebDavClient,
    private val builder: SyncSnapshotBuilder,
    private val applier: SyncApplier,
    private val cloudStore: CloudConfigStore,
    private val clock: HybridClock,
    private val deviceStore: DeviceStore,
    private val userProfile: UserProfileRepository
) {

    private val json = Json {
        ignoreUnknownKeys = true   // 将来另一端加了字段，老版本读到不认识的字段不该直接崩
        encodeDefaults = true      // 缺省字段也写出来，两份快照才逐字节可比
    }

    /** 同一时刻只允许一圈同步在跑：用户连点两下按钮不该产生两个上传 */
    private val mutex = Mutex()

    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()

    suspend fun sync(): SyncOutcome = mutex.withLock {
        val config = cloudStore.current().config
        if (!config.isConfigured) return SyncOutcome.NotConfigured

        _running.value = true
        try {
            withRetry(config)
        } finally {
            _running.value = false
        }
    }

    /**
     * 最多跑三圈。唯一会重跑的是「云端被别人抢先改了」——
     * 其余错误（密码不对、断网、文件坏了）重试多少次都是同一个结果，
     * 直接报给用户，省得他等三次超时。
     */
    private suspend fun withRetry(config: CloudConfig): SyncOutcome {
        var attempt = 1
        while (true) {
            try {
                val outcome = runOnce(config)
                cloudStore.recordSync(System.currentTimeMillis())
                return outcome
            } catch (e: CloudConflictException) {
                if (attempt >= MAX_ATTEMPTS) {
                    val msg = "云端一直在被另一台手机改动，稍后再试"
                    cloudStore.recordSync(System.currentTimeMillis(), msg)
                    return SyncOutcome.Failed(msg)
                }
                attempt++
            } catch (e: CloudAuthException) {
                val msg = "账号或应用密码不对，去坚果云「第三方应用管理」重新生成一个"
                cloudStore.recordSync(System.currentTimeMillis(), msg)
                return SyncOutcome.AuthFailed(msg)
            } catch (e: IOException) {
                val msg = "连不上云盘，检查一下网络"
                cloudStore.recordSync(System.currentTimeMillis(), msg)
                return SyncOutcome.Failed(msg)
            } catch (e: CloudException) {
                val msg = e.message ?: "云端出错了"
                cloudStore.recordSync(System.currentTimeMillis(), msg)
                return SyncOutcome.Failed(msg)
            } catch (e: Exception) {
                val msg = "同步时出了意外：${e.message ?: e::class.simpleName}"
                cloudStore.recordSync(System.currentTimeMillis(), msg)
                return SyncOutcome.Failed(msg)
            }
        }
    }

    private suspend fun runOnce(config: CloudConfig): SyncOutcome {
        client.ensureDirectory(config)

        // 拍快照之前先保证库里有一行「本机 + 名字」：
        // 新装的、刚升级上来的机器如果还没名字，这一趟同步正好把它带上云端，
        // 另一台手机下次拉下来就认得出「这台是妈」
        userProfile.ensureSelf()

        val remoteFile = client.fetch(config, CloudConfig.SNAPSHOT_FILE)
        val remote = remoteFile?.let { parseSnapshot(it.body) } ?: SyncSnapshot()

        val now = clock.now()
        val local = builder.build(now)
        val merged = MergeEngine.merge(local, remote).merged

        val plan = SyncDiff.plan(local, merged)
        val applied = applier.apply(plan)

        /*
         * 要不要上传，看的是「云端那份是不是已经等于合并结果」，不是「本机要不要改」。
         *
         * 这两件事在真机上分过家：父亲那台新记了一趟，本机当然不需要改（这趟本来就在），
         * 于是按下「本机不用改」就跳过上传，云端永远是空的——两边翻脸了还没人报错。
         * 云端没有文件、少了趟、少了墓碑，都得传。
         */
        val needUpload = remoteFile == null || !sameBook(remote, merged)
        if (needUpload) {
            val stamped = merged.copy(generatedAt = now, deviceId = deviceStore.deviceId())
            client.put(
                config = config,
                fileName = CloudConfig.SNAPSHOT_FILE,
                body = json.encodeToString(SyncSnapshot.serializer(), stamped),
                ifMatch = remoteFile?.etag
            )
        }

        // 自查：落库之后的库再拍一次，应该和合并结果完全一致。
        // 不一致说明写入那层漏了东西（或写坏了字段），这时宁可报错，
        // 也不能让「本机和云端不一样」这件事悄悄存在
        val after = builder.build(clock.now())
        val residual = SyncDiff.plan(after, merged).changeCount
        if (residual > 0) {
            throw CloudException("同步后本机与云端仍有 $residual 处差异，请把这一情况告诉开发者", -1)
        }

        return SyncOutcome.Success(
            changedRows = applied,
            /*
             * 「两边现在都是几趟」要说的是父亲看得见的趟数。
             * 快照里连软删除的趟一起带着（对面要知道哪些被删了），
             * 直接报 size 会把最近删除那几趟也算进去——他一看数目对不上，就以为账错了。
             */
            totalTrips = merged.trips.count { it.deletedAt == null },
            uploaded = needUpload
        )
    }

    private fun parseSnapshot(body: String): SyncSnapshot {        if (body.isBlank()) return SyncSnapshot()
        return try {
            json.decodeFromString(SyncSnapshot.serializer(), body)
        } catch (e: Exception) {
            // 云端那份不是我们写的（用户在网页上动过、或者传了一半）
            throw CloudException("云端那个 yitang.json 读不出来，可能被改动过", -1)
        }
    }

    private companion object {
        const val MAX_ATTEMPTS = 3
    }
}

/**
 * 两份快照是不是同一本账。
 *
 * 【为什么不直接比整个对象】
 * `generatedAt` / `deviceId` 每次都不一样，比整个对象永远「不同」，
 * 那就变成每次同步都上传一遍，白耗每月的上传额度。
 *
 * 【为什么不按住顺序比】
 * 列表顺序是拍快照那台机器定的。正常两边排法一致，
 * 但只要有一边是旧版本写上去的，顺序就可能不同——按 uuid 配成字典再比，
 * 顺序无关，也不会把「同一批行」误判成「不一样」。
 */
internal fun sameBook(a: SyncSnapshot, b: SyncSnapshot): Boolean {
    if (a.trips.associateBy { it.uuid } != b.trips.associateBy { it.uuid }) return false
    val left = a.tombstones.associateBy { it.tableName + "#" + it.uuid }
    val right = b.tombstones.associateBy { it.tableName + "#" + it.uuid }
    if (left != right) return false
    // 「已判过的重复」也要比：漏了它，本机新点的一次「都留着」就永远传不上去
    if (a.ignoredPairs.map { it.uuidA + "#" + it.uuidB }.toSet() !=
        b.ignoredPairs.map { it.uuidA + "#" + it.uuidB }.toSet()
    ) return false
    // 名字也要比：改个名字不改账，只比账就会得出「没变化」，改名永远传不出去
    return a.devices.associateBy { it.deviceId } == b.devices.associateBy { it.deviceId }
}

sealed interface SyncOutcome {
    /** 还没填云盘账号，设置页该先把配置区亮出来 */
    data object NotConfigured : SyncOutcome

    data class AuthFailed(val reason: String) : SyncOutcome

    data class Failed(val reason: String) : SyncOutcome

    data class Success(
        /** 这次在本机落下去的行数（趟 + 段 + 支出 + 墓碑） */
        val changedRows: Int,
        /** 合并后一共有多少趟，用来告诉用户「两边现在都是这 N 趟」 */
        val totalTrips: Int,
        val uploaded: Boolean
    ) : SyncOutcome
}
