package cn.yitang.tripbook.data.repository

import androidx.room.withTransaction
import cn.yitang.tripbook.data.local.AppDatabase
import cn.yitang.tripbook.data.local.entity.Expense
import cn.yitang.tripbook.data.local.entity.ExpenseCategory
import cn.yitang.tripbook.data.local.entity.Trip
import cn.yitang.tripbook.data.local.entity.TripSegment
import cn.yitang.tripbook.data.local.model.TripWithDetails
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 下面三个 Draft 是「界面要保存的数据」的纯数据形态。
 *
 * 【为什么 ViewModel 不直接组装 Trip / TripSegment 实体】
 * 1. 实体里有 id、createdAt、sortIndex 这些界面根本不知道的字段，
 *    让界面去填它们，迟早会填错。
 * 2. 分层：界面只描述「用户想存什么」，怎么落库是 Repository 的事。
 *    以后加字段（比如 ETC 费用），改实体和 Repository 就行，界面不受影响。
 * 3. 金额用 cents 的 Long 传，不用文本、不用 Money——跨层只用最原始的类型。
 */

/** 一段运输的草稿，来自编辑页（v5 起没有货主、没有「空驶」标记） */
data class SegmentDraft(
    val fromPlace: String = "",
    val toPlace: String = "",
    val cargoName: String = "",
    val freightCents: Long = 0L,
    val infoFeeCents: Long = 0L,
    val distanceKm: Int? = null
)

/** 一笔支出的草稿 */
data class ExpenseDraft(
    val category: ExpenseCategory = ExpenseCategory.FUEL,
    val amountCents: Long = 0L
)

/**
 * 一次保存的完整输入。
 * tripId = 0 表示新建；createdAt 只在编辑已有趟次时有用（要保留原始创建时间）。
 *
 * 注意它比实体少了很多字段：startPlace / endPlace / plateNo 这些
 * 在 v2 里已经从实体删掉了，路线由分段推导。
 */
data class TripDraft(
    val tripId: Long = 0L,
    val createdAt: Long = 0L,
    val departDate: LocalDate,
    val returnDate: LocalDate?,
    val segments: List<SegmentDraft>,
    val expenses: List<ExpenseDraft>
)

/**
 * 行程仓库：界面层唯一能碰数据的入口。
 *
 * 【为什么要有 Repository 这一层，而不是 ViewModel 直接用 DAO】
 * - 有的操作要跨多张表（保存一趟 = 1 主单 + N 分段 + M 支出），这个「组合动作」得有地方放。
 * - 事务边界属于业务规则，不该让 ViewModel 关心。
 * - 将来数据来源变了（比如加云同步），只改这里，界面不用动。
 */
@Singleton
class TripRepository @Inject constructor(
    private val database: AppDatabase
) {

    private val tripDao get() = database.tripDao()

    fun observeTrips(): Flow<List<TripWithDetails>> = tripDao.observeTrips()

    fun observeTrip(tripId: Long): Flow<TripWithDetails?> = tripDao.observeTrip(tripId)

    /**
     * 【整个 App 最重要的一段代码】
     * 主单 + 分段 + 支出 一次性写入，必须在同一个事务里。
     *
     * 为什么？假设没有事务：
     * 主单插进去了 → 分段插到一半 App 被系统杀掉 → 数据库里留下一条「没有任何分段」的趟次。
     * 用户下次打开看到一趟空的，毛利是 0，还以为自己记错了。
     *
     * database.withTransaction 保证：要么全成功，要么全回滚，绝不留半条脏数据。
     * 它是 suspend 的，内部切到 Room 的 IO 线程池执行，不阻塞主线程。
     */
    suspend fun save(draft: TripDraft): Long = database.withTransaction {
        val now = System.currentTimeMillis()

        // ---- 第一步：主单（新建 or 更新） ----
        val tripId = if (draft.tripId == 0L) {
            tripDao.insertTrip(
                Trip(
                    departDate = draft.departDate,
                    returnDate = draft.returnDate,
                    createdAt = now,
                    updatedAt = now
                )
            )
        } else {
            // 更新时必须把 createdAt 原样带回：@Update 是整行覆盖，不传就变成 0。
            // deletedAt = null 是兜底：万一这行之前被软删过，编辑保存等于复活它。
            tripDao.updateTrip(
                Trip(
                    id = draft.tripId,
                    departDate = draft.departDate,
                    returnDate = draft.returnDate,
                    createdAt = draft.createdAt,
                    updatedAt = now,
                    deletedAt = null
                )
            )
            draft.tripId
        }

        // ---- 第二步：分段，先全删再全插 ----
        // 不做差异对比，简单可靠。整段代码在事务里，用户看到的是「瞬间替换」。
        tripDao.clearSegments(tripId)
        if (draft.segments.isNotEmpty()) {
            tripDao.insertSegments(
                // mapIndexed 的 index 直接当 sortIndex，界面上第几段就是第几段
                draft.segments.mapIndexed { index, item ->
                    TripSegment(
                        tripId = tripId,
                        sortIndex = index,
                        fromPlace = item.fromPlace.trim(),
                        toPlace = item.toPlace.trim(),
                        cargoName = item.cargoName.trim(),
                        // 没拉到货的段，界面传进来就是 0，这里不再做额外处理
                        freightCents = item.freightCents,
                        infoFeeCents = item.infoFeeCents,
                        distanceKm = item.distanceKm
                    )
                }
            )
        }

        // ---- 第三步：支出，同样是先删后插 ----
        tripDao.clearExpenses(tripId)
        if (draft.expenses.isNotEmpty()) {
            tripDao.insertExpenses(
                draft.expenses.map { item ->
                    Expense(
                        tripId = tripId,
                        category = item.category,
                        amountCents = item.amountCents,
                        // V1 支出只挂整趟，日期统一用出车日期
                        date = draft.departDate
                    )
                }
            )
        }

        // 事务块的返回值 = 新建或更新后的 tripId
        tripId
    }

    /** 软删除，真正的 SQL 在 DAO 里（只打 deletedAt 时间戳） */
    suspend fun softDelete(tripId: Long) = tripDao.softDeleteTrip(tripId)
}