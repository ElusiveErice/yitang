package cn.yitang.tripbook.data.settings

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import cn.yitang.tripbook.BuildConfig
import cn.yitang.tripbook.core.activationMatches
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * ============ 启动校验 ============
 *
 * 装好 App 后先输一次验证码，通过才进得去；之后这台设备就免检了。
 *
 * 【校验依据从哪来】
 * 验证码的明文只在项目根的 `cloud.properties` 里（不进 git），
 * 构建期算成 `sha256(salt + code)` 注入 `BuildConfig.ACTIVATION_HASH`。
 * 所以 APK 里只有哈希，反编译拿不到明文，也就没法把 APK 转给别人直接用。
 *
 * 【为什么不把验证码放云盘】
 * 云盘账号和应用密码就在 APK 里，能读的东西挡不住要写的人；
 * 而且那样首次安装必须联网，坚果云一抽风，新手机就装不上、打不开。
 *
 * 【本机标记为什么带环境戳】
 * 测试包和生产包是两套账本。在测试包上激活过，不该顺带把生产包也解锁——
 * 反过来说，换包、换环境后重新问一次，才符合「这是另一个部署」的事实。
 *
 * 【这个机制挡不住什么，写在这里免得以后高估它】
 * 1. 会改包的人可以把校验删掉；
 * 2. 会 WebDAV 的人能从 APK 里取出账号密码，绕开 App 直接读写账本；
 * 3. 它只挡「拿到 APK、但不知道验证码、也不会技术」的人——也就是分享给亲戚的场景。
 */
@Singleton
class ActivationStore @Inject constructor(
    @ApplicationContext private val context: Context
) {

    /**
     * 和 `CloudConfigStore.envStamp` 同一套指纹：环境 + 账号 + 目录。
     * 不引 CloudConfigStore 过来，是因为那会把「启动」依赖在「云盘配置」上，
     * 万一以后云盘那块改动，别顺手把门锁改坏。
     */
    private val envStamp: String =
        "${BuildConfig.ENV}|${BuildConfig.WEBDAV_USER}|${BuildConfig.WEBDAV_DIR}"

    /** 这个包要不要校验：构建时没配 `activation.code` 就是不要 */
    val required: Boolean = BuildConfig.ACTIVATION_HASH.isNotEmpty()

    val activated: Flow<Boolean> = context.activationDataStore.data.map { prefs ->
        !required || prefs[KEY_ACTIVATED_ENV] == envStamp
    }

    /** 给后台任务用（自动同步不该在没激活时跑） */
    suspend fun isActivatedNow(): Boolean = activated.first()

    /**
     * 校验并记住这台设备。
     * @return 通过为 true；不通过不改任何状态，界面继续停在激活页
     */
    suspend fun tryActivate(input: String): Boolean {
        if (!required) return true
        val ok = activationMatches(input, BuildConfig.ACTIVATION_SALT, BuildConfig.ACTIVATION_HASH)
        if (!ok) return false
        context.activationDataStore.edit { it[KEY_ACTIVATED_ENV] = envStamp }
        return true
    }
}

/**
 * 单独一个 DataStore 文件。
 * 不塞进 `cloud_config`：那个文件在设置页里会被反复读写，
 * 校验标记混在里面，将来「清除云盘配置」很容易顺手把门锁一起清了。
 */
private val Context.activationDataStore by preferencesDataStore(name = "activation")

/** 值就是「激活时那一套环境」的指纹，和当前环境对不上就重新问一次 */
private val KEY_ACTIVATED_ENV = stringPreferencesKey("activated_env")
