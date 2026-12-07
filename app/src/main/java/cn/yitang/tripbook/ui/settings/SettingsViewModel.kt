package cn.yitang.tripbook.ui.settings

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cn.yitang.tripbook.data.backup.BackupException
import cn.yitang.tripbook.data.backup.BackupRepository
import cn.yitang.tripbook.data.settings.AppSettings
import cn.yitang.tripbook.data.settings.SettingsStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 设置页的 ViewModel：外观设置 + 备份导出 / 导入。
 *
 * 【为什么 Activity 和设置页共用这一个类，却各拿一个实例】
 * Activity 那份负责「读」——主题要在整个界面外面套着，越高越好；
 * 设置页那份负责「写」——开关点一下就落 DataStore，写完之后
 * DataStore 的 Flow 会推给 Activity 那份，主题跟着变。
 * 两份之间不直接通信，都只认 SettingsStore 这一个数据源。
 */
@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val store: SettingsStore,
    private val backup: BackupRepository
) : ViewModel() {

    val state: StateFlow<AppSettings> = store.settings.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        // 首帧还没读到 DataStore 时按「跟随系统 + 正常字号」画，
        // 读到之后立刻纠正——比先闪一下黑底白字好
        initialValue = AppSettings()
    )

    /** 导出 / 导入的结果提示。界面弹出对话框后调 [clearMessage] 清掉 */
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    /** 正在读写文件：这期间再点按钮会重复触发 SAF，用这个把按钮按住 */
    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    fun setDarkMode(enabled: Boolean) {
        viewModelScope.launch { store.setDarkMode(enabled) }
    }

    fun setLargeText(enabled: Boolean) {
        viewModelScope.launch { store.setLargeText(enabled) }
    }

    fun export(uri: Uri) {
        if (_busy.value) return
        viewModelScope.launch {
            _busy.value = true
            _message.value = try {
                val r = backup.exportTo(uri)
                "已导出 ${r.trips} 趟（${r.segments} 段运输、${r.expenses} 笔支出）"
            } catch (e: Exception) {
                "导出失败：${e.friendlyMessage()}"
            }
            _busy.value = false
        }
    }

    fun import(uri: Uri) {
        if (_busy.value) return
        viewModelScope.launch {
            _busy.value = true
            _message.value = try {
                val r = backup.importFrom(uri)
                buildString {
                    if (r.addedTrips > 0) {
                        append("导入了 ${r.addedTrips} 趟（${r.addedSegments} 段运输、${r.addedExpenses} 笔支出）")
                    } else {
                        append("没有新的趟")
                    }
                    // 跳过的那部分要说清楚，否则用户会以为导入没生效
                    if (r.skippedTrips > 0) {
                        append("\n${r.skippedTrips} 趟这台手机上已经有了，已跳过")
                    }
                }
            } catch (e: Exception) {
                "导入失败：${e.friendlyMessage()}"
            }
            _busy.value = false
        }
    }

    fun clearMessage() {
        _message.value = null
    }
}

/**
 * 能说清的用中文说，说不清的别把堆栈甩给父亲看。
 * 比如磁盘满了、文件被别的 App 占着，原始 message 全是英文类名。
 */
private fun Exception.friendlyMessage(): String = when (this) {
    is BackupException -> message ?: "未知错误"
    else -> "读写文件时出了问题"
}