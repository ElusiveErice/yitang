package cn.yitang.tripbook.data.settings

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 这台手机是谁（v10）。
 *
 * 【为什么不用设备型号 / Android ID】
 * 型号会重名（两台一样的手机），Android ID 在恢复出厂设置后会变，
 * 而且它属于「设备指纹」，拿来当账本里的字段没有任何好处。
 * 自己生成一个 UUID 存在本地，只用来回答「这条记录是哪台手机记的」，
 * 换手机之后它就是一台「新设备」，这是对的。
 *
 * 【为什么和 SettingsStore 分开一个文件】
 * SettingsStore 存的是用户按下的开关（夜间、大字），清掉它不影响账目；
 * 这个 id 一旦变了，库里所有老数据都会变成「出处不明」。
 * 两者的备份/清理策略完全不同，混在一起迟早会有人连带清掉。
 */
@Singleton
class DeviceStore @Inject constructor(
    @ApplicationContext private val context: Context
) {

    @Volatile
    private var cached: String? = null

    private val lock = Mutex()

    /** 本机的设备 id。第一次调用时生成并落盘，之后永远返回同一个 */
    suspend fun deviceId(): String {
        cached?.let { return it }
        return lock.withLock {
            cached?.let { return@withLock it }
            val stored = context.deviceDataStore.data.first()[KEY_DEVICE_ID]
            val id = stored?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString().also { fresh ->
                context.deviceDataStore.edit { prefs -> prefs[KEY_DEVICE_ID] = fresh }
            }
            cached = id
            id
        }
    }
}

private val Context.deviceDataStore by preferencesDataStore(name = "device_info")

private val KEY_DEVICE_ID = stringPreferencesKey("device_id")
