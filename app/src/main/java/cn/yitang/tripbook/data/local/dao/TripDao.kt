package cn.yitang.tripbook.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import cn.yitang.tripbook.data.local.entity.Expense
import cn.yitang.tripbook.data.local.entity.Trip
import cn.yitang.tripbook.data.local.entity.TripSegment
import cn.yitang.tripbook.data.local.model.TripWithDetails
import kotlinx.coroutines.flow.Flow

/**
 * 行程相关的数据库操作。
 *
 * 【DAO 是什么】
 * 只写接口，不写实现。Room 在编译期（构建流程里的 kspDebugKotlin 任务）
 * 自动生成 AppDatabase_TripDao_Impl，把接口方法翻译成真正的 SQL 执行代码。
 * 好处：SQL 写错是**编译报错**，不是运行时崩溃。
 *
 * 【为什么返回 Flow 而不是 List】
 * Flow 是「可观察查询」：trips 表一变，Room 自动重跑这条 SQL 并推新结果。
 * 界面层不需要任何「手动刷新」逻辑——保存完页面自动就是最新的。
 */
@Dao
interface TripDao {

    /**
     * 列表页的数据源。
     *
     * @Transaction 在这里很关键：查询返回 TripWithDetails（主单 + 分段 + 支出），
     * Room 内部要发好几条 SQL。加上 @Transaction 保证它们跑在同一个事务快照里，
     * 否则可能出现「主单查到了，但那一刻分段正被另一个事务改到一半」的不一致。
     *
     * deletedAt IS NULL 是软删除过滤：删掉的趟次还在表里，只是不显示。
     */
    @Transaction
    @Query("SELECT * FROM trips WHERE deletedAt IS NULL ORDER BY departDate DESC, id DESC")
    fun observeTrips(): Flow<List<TripWithDetails>>

    /** 详情页 / 编辑页的数据源。id 不存在时列表为空，Flow 会推 null 出来 */
    @Transaction
    @Query("SELECT * FROM trips WHERE id = :tripId AND deletedAt IS NULL")
    fun observeTrip(tripId: Long): Flow<TripWithDetails?>

    /** 返回新插入行的自增 id，Repository 用它继续往子表插数据 */
    @Insert
    suspend fun insertTrip(trip: Trip): Long

    /**
     * 按主键整行更新。
     * 注意：@Update 是「整行覆盖」，没赋值的字段会变成默认值。
     * 所以 Repository 更新时会把 createdAt 这些不该变的字段一起带上。
     */
    @Update
    suspend fun updateTrip(trip: Trip)

    /** 软删除：只打时间戳，不真删。账目数据不做物理删除，误删还能捞回来 */
    @Query("UPDATE trips SET deletedAt = :timestamp, updatedAt = :timestamp WHERE id = :tripId")
    suspend fun softDeleteTrip(tripId: Long, timestamp: Long = System.currentTimeMillis())

    @Insert
    suspend fun insertSegments(segments: List<TripSegment>)

    /**
     * 清空某一趟的所有分段——这是「先删后插」策略的一半。
     *
     * 保存时不管哪一段改了，全部清掉重插：
     * 好处是不用写复杂的差异对比（哪段新增、哪段修改、哪段删除）；
     * 代价是分段数据库 id 每次保存都会变。
     * 所以界面上列表的 key 不能用数据库 id，用的是 ViewModel 自己维护的本地 key
     * （见 SegmentRow.key 和 nextKey）。
     */
    @Query("DELETE FROM trip_segments WHERE tripId = :tripId")
    suspend fun clearSegments(tripId: Long)

    @Insert
    suspend fun insertExpenses(expenses: List<Expense>)

    @Query("DELETE FROM expenses WHERE tripId = :tripId")
    suspend fun clearExpenses(tripId: Long)

    /** 备用：只想要运费总额时直接 SQL 汇总，不用把整趟对象查出来 */
    @Query("SELECT COALESCE(SUM(freightCents), 0) FROM trip_segments WHERE tripId = :tripId")
    suspend fun freightCentsOf(tripId: Long): Long
}