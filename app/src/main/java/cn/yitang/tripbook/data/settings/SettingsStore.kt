package cn.yitang.tripbook.data.settings

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 外观设置（夜间模式、大字模式）。
 *
 * 【和 MemoryStore 分两个 DataStore 文件】
 * 那边存的是「用着用着长出来的习惯」（常用城市、常装货物），
 * 这里存的是「用户明确按下的开关」。两者生命周期和语义都不一样，
 * 混在一个文件里以后要清习惯数据就得小心别把开关一起清了。
 *
 * 【darkMode 为什么是可空的】
 * null = 没选过 = 跟随系统。用户一按开关就变成明确的 true/false，
 * 之后系统切深色也不会再影响 App——这是他自己选的，App 不该背着他改。
 */
@Singleton
class SettingsStore @Inject constructor(
    @ApplicationContext private val context: Context
) {

    val settings: Flow<AppSettings> = context.settingsDataStore.data.map { prefs ->
        AppSettings(
            darkMode = prefs[KEY_DARK],
            largeText = prefs[KEY_LARGE] ?: false,
            autoSync = prefs[KEY_AUTO_SYNC] ?: true
        )
    }

    suspend fun setDarkMode(enabled: Boolean) {
        context.settingsDataStore.edit { it[KEY_DARK] = enabled }
    }

    suspend fun setLargeText(enabled: Boolean) {
        context.settingsDataStore.edit { it[KEY_LARGE] = enabled }
    }

    suspend fun setAutoSync(enabled: Boolean) {
        context.settingsDataStore.edit { it[KEY_AUTO_SYNC] = enabled }
    }
}

/**
 * @property darkMode null = 跟随系统
 * @property largeText 大字模式，整体放大字号
 * @property autoSync 打开 App 自动拉一次、改动后自动上传；默认开
 */
data class AppSettings(
    val darkMode: Boolean? = null,
    val largeText: Boolean = false,
    val autoSync: Boolean = true
)

private val Context.settingsDataStore by preferencesDataStore(name = "app_settings")

private val KEY_DARK = booleanPreferencesKey("dark_mode")
private val KEY_LARGE = booleanPreferencesKey("large_text")

/**
 * 自动同步开关**只存本机**，不进云盘配置、也不跟着快照走：
 * 这是「这台手机愿不愿意现在花流量」的事，不是账本的一部分。
 */
private val KEY_AUTO_SYNC = booleanPreferencesKey("auto_sync")