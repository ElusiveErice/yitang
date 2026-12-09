package cn.yitang.tripbook.data.settings

import android.content.Context
import android.provider.Settings
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import cn.yitang.tripbook.BuildConfig
import cn.yitang.tripbook.data.sync.CloudConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.security.MessageDigest
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 云盘配置：地址、账号、应用密码、目录，外加「这台手机叫什么」和「上次同步是什么时候」。
 *
 * 【v11 起：全新安装自带一套默认配置】
 * 四项的值在构建时从项目根的 `cloud.properties`（已 gitignore）注入 `BuildConfig`，
 * DataStore 里没有值时直接用它。所以父亲换手机、系统重装、误卸载之后再装回来，
 * 打开就能同步，一个格子都不用点——没人会去手抄那串 16 位应用密码。
 *
 * 代价也得写清楚：`BuildConfig.WEBDAV_PASSWORD` 是能反编译出来的，
 * 谁拿到这个 APK 就等于拿到这个坚果云账号的 WebDAV 读写权。
 * 它**不只限于 `账本` 这一个目录**——坚果云的应用密码是整个账号范围的。
 * 兜底三条：账号只用来放账本；应用密码能在网页端随时吊销（吊销后旧包立刻同步不了）；
 * APK 只单独发给家里人，不进群、不公开。
 *
 * 【为什么密码就这么明文存在 DataStore 里】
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

    /**
     * 没有手填过时用的默认设备名，例如 `手机-7F3A`。
     *
     * 取 `ANDROID_ID` 派生：同一台手机（同签名）重装后还是这个名字，
     * 不同手机天然不同——正好满足「给个默认的、不会重名」。
     * 只算一次，存在内存里；用户自己填过就以他填的为准。
     */
    private val derivedDeviceName: String by lazy {
        val androidId = runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull()
        deriveDeviceName(androidId)
    }

    /**
     * 当前这套内置配置的指纹：环境 + 账号 + 目录。
     *
     * 不含密码，故意如此：同一环境里换一条密码（比如重新生成），用户手填的其他项不该被清掉，
     * 密码错了会在同步时报 401，改一格就行。而「环境 / 账号 / 目录」任何一项变了，
     * 说明这是另一个账本，旧的手填值就完全不该再用了。
     */
    private val envStamp: String
        get() = "${BuildConfig.ENV}|${BuildConfig.WEBDAV_USER}|${BuildConfig.WEBDAV_DIR}"

    val settings: Flow<CloudSettings> = context.cloudDataStore.data.map { prefs ->
        /*
         * 【环境戳：换了环境就不再认手填值】
         * 手填过的值一直优先于内置值，这是对的——但「换了个包、内置的目录和账号都变了」
         * 之后还认旧值，就会一直连到上一个环境的账本上：装了生产包却还在读测试账。
         * 所以手填时记一笔「当时的环境」，读的时候对不上就整份忽略，落回当前内置值。
         * 同环境里用户手填的照样优先（戳一致）。
         */
        val sameEnv = prefs[KEY_ENV_STAMP].orEmpty() == envStamp
        val resolved = resolveCloudConfig(
            saved = if (sameEnv) {
                CloudConfig(
                    baseUrl = prefs[KEY_URL].orEmpty(),
                    user = prefs[KEY_USER].orEmpty(),
                    password = prefs[KEY_PASSWORD].orEmpty(),
                    dir = prefs[KEY_DIR].orEmpty()
                )
            } else {
                // 注意：这里必须是「四项全空」的 CloudConfig。CloudConfig 的默认值本身就是空的，
                // 若哪天有人给 data class 的某个字段塞了非空默认值，这里就会把内置值挡掉。
                CloudConfig()
            },
            builtIn = builtInConfig()
        )
        /*
         * 【同步时间也按环境算】
         * `lastSyncAt` 是「上一次同步的时刻」，`AutoSyncPolicy` 用它做「5 分钟内不重复拉」的节流。
         * 换包之后沿用上一个环境的时间会有两个后果：设置页显示的是另一个账本的同步时间；
         * 刚在旧环境同步过，新环境启动时被节流跳过，要等五分钟或手动点一下才拉到数据。
         * 所以同步时间带同一个环境戳，对不上就当「没同步过」。
         */
        val syncSameEnv = prefs[KEY_SYNC_STAMP].orEmpty() == envStamp
        CloudSettings(
            config = resolved,
            deviceName = prefs[KEY_DEVICE_NAME].orEmpty().ifBlank { derivedDeviceName },
            lastSyncAt = if (syncSameEnv) prefs[KEY_LAST_SYNC] else null,
            lastError = if (syncSameEnv) prefs[KEY_LAST_ERROR] else null
        )
    }

    suspend fun current(): CloudSettings = settings.first()

    suspend fun saveConfig(config: CloudConfig) {
        context.cloudDataStore.edit { prefs ->
            prefs[KEY_URL] = config.baseUrl.trim()
            prefs[KEY_USER] = config.user.trim()
            prefs[KEY_PASSWORD] = config.password.trim()
            prefs[KEY_DIR] = config.dir.trim().ifBlank { DEFAULT_DIR }
            prefs[KEY_ENV_STAMP] = envStamp
        }
    }

    suspend fun setDeviceName(name: String) {
        context.cloudDataStore.edit { it[KEY_DEVICE_NAME] = name.trim() }
    }

    /** 同步结束后记一笔，设置页就能直接显示「上次同步：昨天 20:31」或者错误原因 */
    suspend fun recordSync(at: Long, error: String? = null) {
        context.cloudDataStore.edit { prefs ->
            prefs[KEY_LAST_SYNC] = at
            prefs[KEY_SYNC_STAMP] = envStamp
            if (error == null) prefs.remove(KEY_LAST_ERROR) else prefs[KEY_LAST_ERROR] = error
        }
    }
}

/** 构建时注入的那套默认值；`cloud.properties` 缺项时 BuildConfig 里是空串，再退到代码里的兜底 */
private fun builtInConfig(): CloudConfig = CloudConfig(
    baseUrl = BuildConfig.WEBDAV_URL.ifBlank { DEFAULT_URL },
    user = BuildConfig.WEBDAV_USER,
    password = BuildConfig.WEBDAV_PASSWORD,
    dir = BuildConfig.WEBDAV_DIR.ifBlank { DEFAULT_DIR }
)

/**
 * 手填过的优先，没填过的用内置值，内置也没有再用代码兜底。
 *
 * 字段粒度而不是整体：将来只想换账号、不想动别的，填一格就够了。
 */
internal fun resolveCloudConfig(saved: CloudConfig, builtIn: CloudConfig): CloudConfig =
    CloudConfig(
        baseUrl = saved.baseUrl.trim().ifBlank { builtIn.baseUrl }.ifBlank { DEFAULT_URL },
        user = saved.user.trim().ifBlank { builtIn.user },
        // 密码不 trim：应用密码是随机串，没有首尾空格，万一有也是密码的一部分
        password = saved.password.ifBlank { builtIn.password },
        dir = saved.dir.trim().ifBlank { builtIn.dir }.ifBlank { DEFAULT_DIR }
    )

/**
 * 由 `ANDROID_ID` 派生一个默认设备名，如 `手机-7F3A`。
 *
 * 用 SHA-256 前两个字节而不是 `hashCode()`：`hashCode` 的取值规则虽然稳定，
 * 但分布差、相近的 ID 容易撞；4 位十六进制够家里人分辨，也不至于长到显示不下。
 *
 * 取不到 `ANDROID_ID`（极少数定制系统）时用随机串：名字只在冲突卡片上用来区分是谁，
 * 那台机器重启后会换一个也不影响账目，**绝不能让两台都叫「未命名」**。
 */
internal fun deriveDeviceName(androidId: String?): String {
    val seed = androidId?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
    val digest = MessageDigest.getInstance("SHA-256").digest(seed.toByteArray())
    val hex = (0 until 2).joinToString("") { i ->
        (digest[i].toInt() and 0xFF).toString(16).padStart(2, '0')
    }
    return "手机-" + hex.uppercase()
}

private const val DEFAULT_URL = "https://dav.jianguoyun.com/dav/"
private const val DEFAULT_DIR = "账本"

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

/** 手填这套配置时用的是哪个环境，见 CloudConfigStore.envStamp */
private val KEY_ENV_STAMP = stringPreferencesKey("cloud_env_stamp")

/** 上面这次同步发生在哪个环境；换环境后同步时间和错误都作废 */
private val KEY_SYNC_STAMP = stringPreferencesKey("cloud_sync_stamp")
