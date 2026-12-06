package cn.yitang.tripbook.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.time.LocalDate

enum class TripStatus(val label: String) {
    RUNNING("在途"),
    CLOSED("已结束")
}

/**
 * 行程总单 —— 你爸嘴里说的「一趟」。
 * 一次出车离家到回家，整体是一条 Trip，内部拆成多条 TripSegment。
 * 删除采用软删除（deletedAt），账目不做物理删除。
 *
 * 【v4：状态不再存库】
 * 「在途 / 已结束」本质上就是「回家日期填了没有」，
 * 存成一列就多了一个可能和事实不一致的地方（比如日期填了、状态还是"在途"）。
 * 现在改成只读的计算属性，数据库里没有这一列，也就不可能出现矛盾。
 *
 * 【v10：confirmed —— 「点确定了没」】
 * 这不是为了状态好看，而是为了解决「点记一趟、什么都没填就退出去，列表里多出一条空记录」。
 * 以前靠离开页面时删空记录兜底，但那个删除是异步的，
 * 页面一退 ViewModel 就被清理、协程跟着取消，删除经常跑不完。
 * 现在新建的趟先以 confirmed = false 落库，列表只查 confirmed = 1：
 * 没点确定的那趟**根本不会出现在列表里**，就算进程被杀也留不下脏数据。
 */
@Entity(
    tableName = "trips",
    indices = [
        Index("departDate"),
        Index("deletedAt")
    ]
)
data class Trip(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    /** 出车日期 */
    val departDate: LocalDate = LocalDate.now(),
    /** 回家日期，未结束为 null —— 它同时就是「这趟跑完没跑完」的唯一依据 */
    val returnDate: LocalDate? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val deletedAt: Long? = null,
    /** false = 刚点「记一趟」还没点确定，只存在于详情页，不进列表 */
    val confirmed: Boolean = true
) {
    /**
     * 状态是算出来的，不是存出来的。
     *
     * 注意这是一个只有 getter 的属性，Room 不会把它当成数据库列——
     * 实体里凡是「没有 backing field 的 val」，Room 都直接忽略。
     */
    val status: TripStatus
        get() = if (returnDate == null) TripStatus.RUNNING else TripStatus.CLOSED

    /** 等价于 status == CLOSED，界面判断用这个更直白 */
    val isClosed: Boolean
        get() = returnDate != null
}