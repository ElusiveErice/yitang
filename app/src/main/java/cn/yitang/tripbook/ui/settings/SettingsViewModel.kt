package cn.yitang.tripbook.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cn.yitang.tripbook.data.settings.AppSettings
import cn.yitang.tripbook.data.settings.SettingsStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 外观设置的 ViewModel。
 *
 * 【为什么 Activity 和设置页共用这一个类，却各拿一个实例】
 * Activity 那份负责「读」——主题要在整个界面外面套着，越高越好；
 * 设置页那份负责「写」——开关点一下就落 DataStore，写完之后
 * DataStore 的 Flow 会推给 Activity 那份，主题跟着变。
 * 两份之间不直接通信，都只认 SettingsStore 这一个数据源。
 */
@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val store: SettingsStore
) : ViewModel() {

    val state: StateFlow<AppSettings> = store.settings.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        // 首帧还没读到 DataStore 时按「跟随系统 + 正常字号」画，
        // 读到之后立刻纠正——比先闪一下黑底白字好
        initialValue = AppSettings()
    )

    fun setDarkMode(enabled: Boolean) {
        viewModelScope.launch { store.setDarkMode(enabled) }
    }

    fun setLargeText(enabled: Boolean) {
        viewModelScope.launch { store.setLargeText(enabled) }
    }
}