package cn.yitang.tripbook.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import cn.yitang.tripbook.data.local.entity.Payment
import cn.yitang.tripbook.data.local.entity.Receivable
import kotlinx.coroutines.flow.Flow

/**
 * 应收 / 回款。
 * 表已经建好，但 V1 还没有界面（M3 才做），现在只有数据层。
 */
@Dao
interface ReceivableDao {

    @Insert
    suspend fun insertReceivable(receivable: Receivable): Long

    @Insert
    suspend fun insertPayment(payment: Payment): Long

    /** 还没结清的应收，按创建时间倒序 */
    @Query("SELECT * FROM receivables WHERE status != 'PAID' ORDER BY createdAt DESC")
    fun observeOpen(): Flow<List<Receivable>>

    /** 某一笔应收已经收回来多少（分） */
    @Query("SELECT COALESCE(SUM(amountCents), 0) FROM payments WHERE receivableId = :receivableId")
    suspend fun receivedCentsOf(receivableId: Long): Long

    /**
     * 全部未结清金额合计（分）。
     * v2 去掉货主以后，「还欠我多少钱」只看一个总数，不再按人拆。
     */
    @Query(
        """
        SELECT COALESCE(SUM(r.amountCents), 0) - COALESCE(
            (SELECT SUM(p.amountCents) FROM payments p
             JOIN receivables r2 ON r2.id = p.receivableId
             WHERE r2.status != 'PAID'), 0)
        FROM receivables r
        WHERE r.status != 'PAID'
        """
    )
    fun observeOutstandingTotal(): Flow<Long>
}