package cn.yitang.tripbook.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cn.yitang.tripbook.data.settings.AppSettings
import cn.yitang.tripbook.data.settings.CloudConfigStore
import cn.yitang.tripbook.data.settings.CloudSettings
import cn.yitang.tripbook.data.settings.SettingsStore
import cn.yitang.tripbook.data.repository.ConflictRepository
import cn.yitang.tripbook.data.sync.CloudConfig
import cn.yitang.tripbook.data.sync.SyncOutcome
import cn.yitang.tripbook.data.sync.SyncRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 设置页的 ViewModel：外观 + 云同步。
 *
 * 【为什么 Activity 和设置页共用这一个类，却各拿一个实例】
 * Activity 那份负责「读」——主题要在整个界面外面套着，越高越好；
 * 设置页那份负责「写」——开关点一下就落 DataStore，写完之后
 * DataStore 的 Flow 会推给 Activity 那份，主题跟着变。
 * 两份之间不直接通信，都只认 SettingsStore 这一个数据源。
 *
 * 【同步为什么不在这里管状态机】
 * 「正在同步」和「同步结果」都在 [SyncRepository] 里，
 * 这里只负责把结果翻译成一句人话——界面和 ViewModel 都不该知道
 * 重试了几次、ETag 撞没撞。
 */
@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val store: SettingsStore,
    private val cloudStore: CloudConfigStore,
    private val sync: SyncRepository,
    conflicts: ConflictRepository
) : ViewModel() {

    val state: StateFlow<AppSettings> = store.settings.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        // 首帧还没读到 DataStore 时按「跟随系统 + 正常字号」画，
        // 读到之后立刻纠正——比先闪一下黑底白字好
        initialValue = AppSettings()
    )

    val cloud: StateFlow<CloudSettings> = cloudStore.settings.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = CloudSettings()
    )

    val syncing: StateFlow<Boolean> = sync.running

    /**
     * 有几对疑似重复没处理。
     *
     * 只取数量：设置页只要一句「发现 2 处疑似重复」，点进去才看细节。
     * 这里不缓存、不手动刷新——冲突是从库里的趟算出来的，
     * 同步拉下来两条、用户删掉一条，数量自己会变。
     */
    val conflictCount: StateFlow<Int> = conflicts.observe()
        .map { it.size }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = 0
        )

    private val _message = MutableStateFlow<UiMessage?>(null)
    val message: StateFlow<UiMessage?> = _message.asStateFlow()

    fun setDarkMode(enabled: Boolean) {
        viewModelScope.launch { store.setDarkMode(enabled) }
    }

    fun setLargeText(enabled: Boolean) {
        viewModelScope.launch { store.setLargeText(enabled) }
    }

    fun setAutoSync(enabled: Boolean) {
        viewModelScope.launch { store.setAutoSync(enabled) }
    }

    fun saveCloud(config: CloudConfig) {
        viewModelScope.launch {
            cloudStore.saveConfig(config)
        }
    }

    /**
     * 只改这台手机的名字。
     *
     * 和 [saveCloud] 分开：名字是本机的一句称呼，改它不该顺带把云盘配置重写一遍，
     * 更不该要求用户先去把四个字段填对。
     */
    fun setDeviceName(name: String) {
        viewModelScope.launch {
            cloudStore.setDeviceName(name)
        }
    }

    /**
     * 手动同步。
     *
     * 结果一律弹框：成功了要说清「两边现在都是几趟」，失败了要说清「下一步该做什么」——
     * 「同步失败」四个字对父亲没有用，他需要知道是去重新生成应用密码，还是去连 WiFi。
     */
    fun syncNow() {
        if (syncing.value) return
        viewModelScope.launch {
            val outcome = sync.sync()
            _message.value = when (outcome) {
                is SyncOutcome.Success -> UiMessage(
                    title = "同步完成",
                    text = buildString {
                        append("两边现在都是 ${outcome.totalTrips} 趟。")
                        if (outcome.changedRows > 0) {
                            append("\n这次从另一台手机同步过来 ${outcome.changedRows} 项。")
                        } else if (outcome.uploaded) {
                            append("\n这台手机的改动已经传上去了。")
                        } else {
                            append("\n两边本来就是一样的，什么都没动。")
                        }
                    }
                )

                is SyncOutcome.AuthFailed -> UiMessage("登录失败", outcome.reason)
                is SyncOutcome.Failed -> UiMessage("同步失败", outcome.reason)
                SyncOutcome.NotConfigured -> UiMessage(
                    title = "还没配置云盘",
                    text = "先用下面的「填写云盘信息」把坚果云的账号和应用密码填进来。"
                )
            }
        }
    }

    fun clearMessage() {
        _message.value = null
    }
}

/** 弹框内容。标题单独给，是因为「同步完成」和「同步失败」该长得不一样 */
data class UiMessage(val title: String, val text: String)
