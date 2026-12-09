package cn.yitang.tripbook.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.time.LocalDate
import java.util.UUID

/**
 * 行程总单 —— 你爸嘴里说的「一趟」。
 * 一次出车离家到回家，整体是一条 Trip，内部拆成多条 TripSegment。
 * 删除采用软删除（deletedAt），账目不做物理删除。
 *
 * 【v13：彻底没有「状态」了】
 * v4 把 status 列删掉、改成按 returnDate 推导之后，「在途 / 已结束」还是被印在列表卡片上。
 * 可真到了用的时候才发现：这个信息没有用——司机当然知道自己回没回家。
 * 于是连计算属性也删了，列表卡片右上角那个位置改给「这趟钱收齐了没」。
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
        Index("deletedAt"),
        Index(value = ["uuid"], unique = true)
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
    val confirmed: Boolean = true,

    /**
     * 【v10：跨设备身份】
     *
     * 自增 id 是「本机第几条」，两台手机各从 1 数起，id=5 在父亲那边完全是另一趟账。
     * 一旦要同步，id 就不能再当身份用了——合并时按 id 对齐必然把两条不同的账当成一条。
     *
     * 所以每条记录出生时生成一个 UUID，**从此不再改变**，
     * 自增 id 退回它本来的角色：本机行号，只给外键和界面 key 用。
     * `updatedAt` 也不再只是「最后改动时间」，它是同步时判定谁更新的唯一依据。
     */
    @ColumnInfo(defaultValue = "")
    val uuid: String = UUID.randomUUID().toString(),

    /**
     * 这条记录是在哪台手机上创建的（v10）。
     *
     * 只记「出生地」，不随后续修改而变：同步时两边对同一条改出两个版本，
     * 界面要能说清「这条是妈那台记的」，而不是给用户看两个 uuid。
     * 具体是父亲的手机还是母亲的手机，由 deviceId 在设置页里对应的名字决定。
     */
    @ColumnInfo(defaultValue = "")
    val originDevice: String = ""
)