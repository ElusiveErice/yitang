package cn.yitang.tripbook.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import cn.yitang.tripbook.data.local.entity.DeviceProfile
import kotlinx.coroutines.flow.Flow

/**
 * 用户名表（v12）。只有几行——家里一共两三台手机。
 *
 * 【为什么 observeAll 返回 Map 的原料而不是 Map】
 * Room 不能直接观察 Map，只能观察 List。转成 Map 是使用方的事，
 * 这样这张表的形状保持最笨的「一行一条」，不用为了界面方便去改表结构。
 */
@Dao
interface DeviceProfileDao {

    @Query("SELECT * FROM devices ORDER BY deviceId")
    fun observeAll(): Flow<List<DeviceProfile>>

    /** 拍快照用。按主键排序，同一份库拍两次必须一模一样 */
    @Query("SELECT * FROM devices ORDER BY deviceId")
    suspend fun all(): List<DeviceProfile>

    @Query("SELECT * FROM devices WHERE deviceId = :deviceId LIMIT 1")
    suspend fun byId(deviceId: String): DeviceProfile?

    /** 合并落库时用 REPLACE：同名主键（同一台手机）直接覆盖成新的名字 */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(row: DeviceProfile)
}
