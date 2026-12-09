package cn.yitang.tripbook.data.settings

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import cn.yitang.tripbook.data.sync.CloudConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 云盘配置：地址、账号、应用密码、目录，外加「这台手机叫什么」和「上次同步是什么时候」。
 *
 * 【为什么密码就这么明文存在 DataStore 里】
 * 这是应用密码，只对坚果云的一个目录有读写权，随时能在网页端吊销（吊销后这台手机立刻同步不了）。
 * 真要加密，密钥还是得存在同一台手机上，反编译就能拿到——挡住的是偷手机的人，
 * 而偷手机的人本来也能直接看账本。所以不加密，靠「权限最小 + 可吊销」。
 *
 * 【为什么不和 SettingsStore 合并】
 * 那两个开关清掉无所谓，这四项清掉就得重新填一遍账号。
 * 生命周期不同的东西分开存，将来「清除外观设置」不会误伤登录态。
 */
@Singleton
class CloudConfigStore @Inject constructor(
    @ApplicationContext private val context: Context
) {

    val settings: Flow<CloudSettings> = context.cloudDataStore.data.map { prefs ->
        CloudSettings(
            config = CloudConfig(
                baseUrl = prefs[KEY_URL] ?: DEFAULT_URL,
                user = prefs[KEY_USER].orEmpty(),
                password = prefs[KEY_PASSWORD].orEmpty(),
                dir = prefs[KEY_DIR] ?: DEFAULT_DIR
            ),
            deviceName = prefs[KEY_DEVICE_NAME].orEmpty(),
            lastSyncAt = prefs[KEY_LAST_SYNC],
            lastError = prefs[KEY_LAST_ERROR]
        )
    }

    suspend fun current(): CloudSettings = settings.first()

    suspend fun saveConfig(config: CloudConfig) {
        context.cloudDataStore.edit { prefs ->
            prefs[KEY_URL] = config.baseUrl.trim()
            prefs[KEY_USER] = config.user.trim()
            prefs[KEY_PASSWORD] = config.password.trim()
            prefs[KEY_DIR] = config.dir.trim().ifBlank { DEFAULT_DIR }
        }
    }

    suspend fun setDeviceName(name: String) {
        context.cloudDataStore.edit { it[KEY_DEVICE_NAME] = name.trim() }
    }

    /** 同步结束后记一笔，设置页就能直接显示「上次同步：昨天 20:31」或者错误原因 */
    suspend fun recordSync(at: Long, error: String? = null) {
        context.cloudDataStore.edit { prefs ->
            prefs[KEY_LAST_SYNC] = at
            if (error == null) prefs.remove(KEY_LAST_ERROR) else prefs[KEY_LAST_ERROR] = error
        }
    }

    private companion object {
        const val DEFAULT_URL = "https://dav.jianguoyun.com/dav/"
        const val DEFAULT_DIR = "账本"
    }
}

data class CloudSettings(
    val config: CloudConfig = CloudConfig(),
    /** 人话里的这台手机，例如「爸的手机」。只用来在合并时说明某条账是谁记的 */
    val deviceName: String = "",
    val lastSyncAt: Long? = null,
    val lastError: String? = null
)

private val Context.cloudDataStore by preferencesDataStore(name = "cloud_config")

private val KEY_URL = stringPreferencesKey("webdav_url")
private val KEY_USER = stringPreferencesKey("webdav_user")
private val KEY_PASSWORD = stringPreferencesKey("webdav_password")
private val KEY_DIR = stringPreferencesKey("webdav_dir")
private val KEY_DEVICE_NAME = stringPreferencesKey("device_name")
private val KEY_LAST_SYNC = longPreferencesKey("last_sync_at")
private val KEY_LAST_ERROR = stringPreferencesKey("last_error")
