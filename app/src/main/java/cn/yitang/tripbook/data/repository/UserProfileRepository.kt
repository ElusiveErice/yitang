package cn.yitang.tripbook.data.repository

import cn.yitang.tripbook.data.local.AppDatabase
import cn.yitang.tripbook.data.local.entity.DeviceProfile
import cn.yitang.tripbook.data.settings.CloudConfigStore
import cn.yitang.tripbook.data.settings.DeviceStore
import cn.yitang.tripbook.data.sync.HybridClock
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map

/**
 * ============ 用户名：这台手机叫什么 ============
 *
 * 名字存在 `devices` 表里（一行一台），跟着快照同步，所以另一台手机
 * 也能叫出这个名字——冲突界面就不再说「另一台手机」了。
 *
 * 【为什么改名能影响旧账的署名】
 * 账里只存 `originDevice`（一个匿名 id），名字是**读的时候查表**得来的。
 * 所以把表里那一行改掉，所有旧账显示的署名当场就变了，一行账都不用重写。
 * 这正是「张三改名李四，原来那条显示李四」的落地方式。
 *
 * 【名字长度】
 * 上限 12 个字。它在冲突卡片上是「名字 + 时间」一行小字，
 * 太长会把日期挤掉；而且这个名字是给人看的称呼，不是简介。
 */
@Singleton
class UserProfileRepository @Inject constructor(
    private val database: AppDatabase,
    private val deviceStore: DeviceStore,
    private val cloudStore: CloudConfigStore,
    private val clock: HybridClock
) {

    private val dao get() = database.deviceProfileDao()

    /** deviceId → 名字。冲突界面用它把 originDevice 翻成人话 */
    fun observeNames(): Flow<Map<String, String>> = dao.observeAll()
        .map { rows -> rows.associate { it.deviceId to it.name } }

    /**
     * 本机当前的名字。
     *
     * 兜底顺序：表里本机那行 → `CloudConfigStore` 里的旧值（升级上来的老用户）→ 派生名。
     * 旧值是 `CloudConfigStore` 在 v12 之前唯一的存处，迁移时靠它把名字接过来。
     */
    val myName: Flow<String> = flow {
        val id = deviceStore.deviceId()
        emitAll(
            combine(dao.observeAll(), cloudStore.settings) { rows, settings ->
                rows.firstOrNull { it.deviceId == id }?.name?.takeIf { it.isNotBlank() }
                    ?: settings.deviceName
            }
        )
    }

    /**
     * 保证库里有一行「本机 + 名字」。
     *
     * 拍照快照前必须调它：快照里没有本机那一行，对面就永远不知道我叫什么。
     * 已经存在就什么都不做——**它绝不能覆盖用户改过的名字**，
     * 所以只在「这一行不存在」时插入。
     */
    suspend fun ensureSelf(): String {
        val id = deviceStore.deviceId()
        dao.byId(id)?.let { if (it.name.isNotBlank()) return it.name }

        // 升级上来的老用户：名字还在 DataStore 里，接过来当作库里的第一行
        val inherited = cloudStore.current().deviceName.ifBlank { "我" }
        dao.upsert(DeviceProfile(deviceId = id, name = inherited, updatedAt = clock.now()))
        return inherited
    }

    /**
     * 改名。空名字不写（界面上等于没名字）。
     *
     * 用 HybridClock 而不是 `System.currentTimeMillis()`：另一台手机也改过自己的名字时，
     * 合并要靠这个戳决定谁的版本新。名字的时间轴必须和账共用一把尺子。
     */
    suspend fun setName(raw: String): Boolean {
        val name = raw.trim().take(MAX_NAME_LENGTH)
        if (name.isBlank()) return false
        val id = deviceStore.deviceId()
        dao.upsert(DeviceProfile(deviceId = id, name = name, updatedAt = clock.now()))
        return true
    }

    private companion object {
        const val MAX_NAME_LENGTH = 12
    }
}
