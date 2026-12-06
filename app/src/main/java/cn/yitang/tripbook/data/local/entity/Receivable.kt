package cn.yitang.tripbook.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.time.LocalDate

enum class ReceivableStatus(val label: String) {
    UNPAID("未收"),
    PARTIAL("部分收款"),
    PAID("已结清")
}

/**
 * 应收款：一笔运费一条记录，创建后金额不再修改。
 * 收回来的钱一律记到 Payment，不去覆盖这里的金额，对账才有据可查。
 *
 * 【v2 精简】
 * 去掉了 cargoOwnerId / cargoOwnerName。
 * 没有货主档案以后，「谁欠我钱」是按趟看的：
 * 打开某一趟，看这趟的运费收了没有。所以欠款汇总以后走「按趟」，不再按货主。
 */
@Entity(
    tableName = "receivables",
    foreignKeys = [
        ForeignKey(
            entity = TripSegment::class,
            parentColumns = ["id"],
            childColumns = ["segmentId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index("segmentId"),
        Index("status")
    ]
)
data class Receivable(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val segmentId: Long = 0L,
    val amountCents: Long = 0L,
    val dueDate: LocalDate? = null,
    val status: ReceivableStatus = ReceivableStatus.UNPAID,
    val createdAt: Long = System.currentTimeMillis()
)

/**
 * 回款流水：只增不改不删（删除走软标记）。
 * 一笔运费可以对应多条回款（分批结账）。
 */
@Entity(
    tableName = "payments",
    foreignKeys = [
        ForeignKey(
            entity = Receivable::class,
            parentColumns = ["id"],
            childColumns = ["receivableId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index("receivableId"),
        Index("paidAt")
    ]
)
data class Payment(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val receivableId: Long = 0L,
    val amountCents: Long = 0L,
    val paidAt: LocalDate = LocalDate.now(),
    val createdAt: Long = System.currentTimeMillis()
)