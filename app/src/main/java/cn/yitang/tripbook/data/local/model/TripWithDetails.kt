package cn.yitang.tripbook.data.local.model

import androidx.room.Embedded
import androidx.room.Relation
import cn.yitang.tripbook.data.local.entity.Expense
import cn.yitang.tripbook.data.local.entity.Trip
import cn.yitang.tripbook.data.local.entity.TripSegment

/**
 * 「一趟」的完整聚合对象：主单 + 所有路段 + 所有支出。
 *
 * 【它为什么不是一张表】
 * 数据库里是 3 张独立的表（trips / trip_segments / expenses），
 * 但界面上「一趟」是一个整体，要一起展示。这个类就是给 Room 看的「组装说明书」。
 *
 * 【@Embedded 和 @Relation 的区别】
 * - @Embedded：同一个表里的列直接摊平塞进来。trip 的字段本来就在 trips 表里，不需要额外查。
 * - @Relation：Room 会**额外发一条 SQL** 去子表捞数据，再按 parentColumn = childColumn 对上。
 *
 * 所以一次 observeTrips() 背后实际是 1 + 2N 条查询（N = 趟数）。
 * 个人使用一年几百趟，完全无所谓，换来的是代码极简。
 * 将来数据到几万条，再改成手写 JOIN + 分页。
 */
data class TripWithDetails(
    @Embedded val trip: Trip,

    // 去 trip_segments 表，捞 tripId 等于本趟 id 的所有行
    @Relation(parentColumn = "id", entityColumn = "tripId")
    val segments: List<TripSegment>,

    // 去 expenses 表，捞本趟的所有支出
    @Relation(parentColumn = "id", entityColumn = "tripId")
    val expenses: List<Expense>
) {
    /**
     * @Relation 不支持 ORDER BY，查出来的顺序是数据库内部顺序，不可靠。
     * 所以所有需要「第 1 段、第 2 段」的地方，都必须走这个方法按 sortIndex 重排。
     *
     * 这也是实体里专门放 sortIndex 字段的原因：
     * 不能依赖自增 id 的顺序，因为用户以后会拖动排序。
     */
    fun orderedSegments(): List<TripSegment> = segments.sortedBy { it.sortIndex }
}