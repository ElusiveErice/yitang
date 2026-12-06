package cn.yitang.tripbook.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import cn.yitang.tripbook.core.Money
import java.time.LocalDate

/**
 * 支出类型。v2 按实际记账习惯收窄到 5 类：
 * 加油、维修、过路费、装卸费、罚款。
 *
 * 注意：这个枚举的 name 是**写进数据库的字符串**（见 Converters）。
 * 改 label 随便改，改 name 就必须同时写数据库迁移，否则老数据读不出来。
 * 所以顺序可以调整（影响界面上的 chip 排列），但 name 不能动。
 */
enum class ExpenseCategory(val label: String) {
    FUEL("加油"),
    REPAIR("维修"),
    TOLL("过路费"),
    LOADING("装卸费"),
    FINE("罚款")
}

/**
 * 支出流水。挂在整趟上；segmentId 非空时表示这笔钱属于某一段（V2 再开放该能力）。
 */
@Entity(
    tableName = "expenses",
    foreignKeys = [
        ForeignKey(
            entity = Trip::class,
            parentColumns = ["id"],
            childColumns = ["tripId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index("tripId"),
        Index("date"),
        Index("category")
    ]
)
data class Expense(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val tripId: Long = 0L,
    val segmentId: Long? = null,
    val category: ExpenseCategory = ExpenseCategory.FUEL,
    /** 金额（分），永远正数 */
    val amountCents: Long = 0L,
    val date: LocalDate = LocalDate.now(),
    /** 小票照片的本地相对路径 */
    val photoPath: String? = null,
    val createdAt: Long = System.currentTimeMillis()
)

val Expense.amount: Money get() = Money(amountCents)