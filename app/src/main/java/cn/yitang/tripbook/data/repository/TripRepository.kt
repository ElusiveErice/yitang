package cn.yitang.tripbook.data.repository

import androidx.room.withTransaction
import cn.yitang.tripbook.data.local.AppDatabase
import cn.yitang.tripbook.data.local.entity.DeletedRow
import cn.yitang.tripbook.data.local.entity.Expense
import cn.yitang.tripbook.data.local.entity.ExpenseCategory
import cn.yitang.tripbook.data.local.entity.Trip
import cn.yitang.tripbook.data.local.entity.TripSegment
import cn.yitang.tripbook.data.local.model.TripWithDetails
import cn.yitang.tripbook.data.settings.DeviceStore
import cn.yitang.tripbook.data.sync.HybridClock
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 下面两个 Draft 是「界面要保存的数据」的纯数据形态。
 *
 * 【为什么 ViewModel 不直接组装实体】
 * 1. 实体里有 id、sortIndex、createdAt 这些界面根本不知道的字段，
 *    让界面去填它们，迟早会填错。
 * 2. 分层：界面只描述「用户想存什么」，怎么落库是 Repository 的事。
 * 3. 金额用 cents 的 Long 传，不用文本、不用 Money——跨层只用最原始的类型。
 */

/** 一段运输的草稿（v5 起没有货主、没有「空驶」标记；v11 加了吨位） */
data class SegmentDraft(
    val fromPlace: String = "",
    val toPlace: String = "",
    val cargoName: String = "",
    /** 这一车拉了多少吨，0 = 没填 */
    val weightTon: Double = 0.0,
    val freightCents: Long = 0L,
    val infoFeeCents: Long = 0L
) {
    /** 判断用户是不是真的填了内容，挡掉「点了保存但什么都没写」的空段 */
    val hasContent: Boolean
        get() = fromPlace.isNotBlank() || toPlace.isNotBlank() ||
            cargoName.isNotBlank() || weightTon > 0.0 || freightCents > 0L
}

/** 一笔支出的草稿 */
data class ExpenseDraft(
    val category: ExpenseCategory = ExpenseCategory.FUEL,
    val amountCents: Long = 0L
)

/**
 * 行程仓库：界面层唯一能碰数据的入口。
 *
 * 【v6：从「整趟保存」改成「按动作保存」】
 * 以前界面是一个大表单，一次 save() 把主单 + 全部分段 + 全部支出重写一遍。
 * 现在编辑拆散在详情页里：改日期、改一段、改一笔，各自是独立动作，
 * 每个动作只写自己那一行（删段时多一步重排序号）。
 *
 * 好处：
 * - 弹窗里点「保存」只影响那一段，用户不用理解「整趟」的边界；
 * - 分段 id 稳定了，界面列表的 key 就不会因为「改了一段」而整体重排。
 */
@Singleton
class TripRepository @Inject constructor(
    private val database: AppDatabase,
    private val clock: HybridClock,
    private val deviceStore: DeviceStore
) {

    private val tripDao get() = database.tripDao()

    /**
     * 每次写库前先取这两样：这台手机是谁、现在是什么时刻。
     *
     * 【为什么时间戳不能各方法自己调 System.currentTimeMillis()】
     * 一次用户动作往往要写好几行（删一段要重排后面所有段），
     * 用同一个戳才能让对面看到「这一批是同一次改动」，
     * 否则会出现「第 3 段新、第 2 段旧」这种半截状态，合并后顺序会乱。
     */
    private suspend fun device(): String = deviceStore.deviceId()

    fun observeTrips(): Flow<List<TripWithDetails>> = tripDao.observeTrips()

    fun observeTrip(tripId: Long): Flow<TripWithDetails?> = tripDao.observeTrip(tripId)

    /**
     * 新建一趟：立刻落一条只有出车日期的记录，返回 id。
     *
     * 为什么先插库，而不是「在内存里攒着、第一次保存时再插」？
     * 因为详情页的每个弹窗都是「改完立刻写库」，页面底部没有总保存按钮。
     * 没有已存在的 tripId，分段就无处可挂。
     *
     * 【v10：这条记录先以 confirmed = false 落库】
     * 它现在还**不是一个真正的趟**，只是详情页的落脚点：
     * 列表查询带 confirmed = 1，所以它根本不会出现在列表里。
     * 用户点了右上角「确定」才把 confirmed 翻成 1（见 [confirmTrip]），
     * 没点就直接走人，就用 [discardTrip] 物理删掉——
     * 这次删除是**同步等它删完再退出页面**，不会再出现「删一半页面就退了」。
     */
    suspend fun createTrip(departDate: LocalDate = LocalDate.now()): Long {
        val now = clock.now()
        return tripDao.insertTrip(
            Trip(
                departDate = departDate,
                returnDate = null,
                createdAt = now,
                updatedAt = now,
                confirmed = false,
                uuid = UUID.randomUUID().toString(),
                originDevice = device()
            )
        )
    }

    /** 点「确定」：这趟正式生效，开始出现在列表里 */
    suspend fun confirmTrip(tripId: Long) = tripDao.confirmTrip(tripId, clock.now())

    /**
     * 丢掉这一趟（物理删除，连同分段、支出、欠款一起）。
     *
     * 只用于「新建了但没点确定」：那种趟是详情页的草稿落脚点，
     * 丢了不损失任何用户已经认可的账。
     * 已经确认过的趟要走 [softDelete]，账目不能物理删。
     */
    suspend fun discardTrip(tripId: Long) = tripDao.deleteTripHard(tripId)

    /** 改出发 / 回家日期。填了回家日期，这趟就自动算「已结束」（状态是推导出来的） */
    suspend fun updateDates(tripId: Long, departDate: LocalDate, returnDate: LocalDate?) =
        tripDao.updateDates(
            tripId = tripId,
            departDate = departDate,
            returnDate = returnDate,
            now = clock.now()
        )

    /**
     * 新增或修改一段运输。
     *
     * [segmentId] 为空 = 新增：sortIndex 取当前最大值 +1，追加到末尾。
     * 不为空 = 修改：把库里那一行读出来，只覆盖用户能编辑的字段。
     *
     * 【为什么修改时要「读出来再 copy」，而不是直接拼一个新实体】
     * @Update 是整行覆盖。新拼的实体如果漏了 tripId 或 sortIndex，
     * 这一行就会变成「不属于任何趟、排序为 0」，在列表里直接消失。
     */
    suspend fun saveSegment(tripId: Long, segmentId: Long?, draft: SegmentDraft) =
        database.withTransaction {
            val now = clock.now()
            if (segmentId == null) {
                tripDao.insertSegment(
                    TripSegment(
                        tripId = tripId,
                        sortIndex = tripDao.maxSortIndex(tripId) + 1,
                        fromPlace = draft.fromPlace.trim(),
                        toPlace = draft.toPlace.trim(),
                        cargoName = draft.cargoName.trim(),
                        weightTon = draft.weightTon,
                        freightCents = draft.freightCents,
                        infoFeeCents = draft.infoFeeCents,
                        uuid = UUID.randomUUID().toString(),
                        originDevice = device(),
                        updatedAt = now
                    )
                )
            } else {
                val existing = tripDao.segmentById(segmentId) ?: return@withTransaction
                tripDao.updateSegment(
                    existing.copy(
                        fromPlace = draft.fromPlace.trim(),
                        toPlace = draft.toPlace.trim(),
                        cargoName = draft.cargoName.trim(),
                        weightTon = draft.weightTon,
                        freightCents = draft.freightCents,
                        infoFeeCents = draft.infoFeeCents,
                        updatedAt = now
                    )
                )
            }
        }

    /**
     * 删一段，并把剩下各段重新编号成 0,1,2…
     *
     * 为什么要重排：界面上显示的是「第 N 段」，编号直接来自 sortIndex。
     * 删掉第 2 段后如果不重排，剩下的会显示成「第 1 段、第 3 段、第 4 段」。
     * 同一事务里做，不会出现「删了但没排完」的中间状态。
     *
     * 【v10：删之前先立墓碑】
     * 行本身还是真删——界面、统计、备份看到的都是「这一行不存在」，
     * 只是顺手在 deleted_rows 里记一条「这个 uuid 在某时刻没了」。
     * 没有它，另一台手机拉到快照看不见这一段，只会以为自己这边缺了数据，
     * 然后把它重新插回来——删掉的段就这么复活了。
     *
     * 重排也要用同一个 now：整批改动共用一个戳，对面才知道这是一次动作的产物。
     */
    suspend fun deleteSegment(tripId: Long, segmentId: Long) = database.withTransaction {
        val now = clock.now()
        tripDao.segmentById(segmentId)?.let { row ->
            tripDao.insertTombstone(
                DeletedRow(
                    uuid = row.uuid,
                    tableName = DeletedRow.TABLE_SEGMENTS,
                    deletedAt = now,
                    originDevice = device()
                )
            )
        }
        tripDao.deleteSegment(segmentId)
        tripDao.segmentIdsInOrder(tripId).forEachIndexed { index, id ->
            tripDao.setSortIndex(id, index, now)
        }
    }

    /**
     * 撤销「删掉这一段」。
     *
     * 直接把删掉的那一行原样插回去，**连 id 一起**：
     * 界面上的 key、用户正在看的第几段，都还原成删除前的样子，
     * 不像「重新新增一段」那样跑到底部。
     *
     * 插回去之后还要重排 sortIndex —— 删除时后面的段已经往前挪过一位，
     * 不重排会出现两段同一个序号，顺序就成了随机。
     *
     * 为什么撤销是一行 INSERT，而不是「先别删，等几秒再删」：
     * 后者要维护一个定时任务，页面一退就没人负责删了（会留下幽灵记录）；
     * 现在删是真删，撤销是重新插回来，任何时刻数据库里都只有一份真相。
     */
    suspend fun restoreSegment(tripId: Long, segment: TripSegment) = database.withTransaction {
        val now = clock.now()
        // v10：撤销删除要把墓碑一起撤掉，否则对面会认为「这条已经被删了」，
        // 下一次同步又把刚救回来的这一段删掉一遍
        tripDao.dropTombstone(segment.uuid, DeletedRow.TABLE_SEGMENTS)
        tripDao.insertSegment(segment.copy(updatedAt = now))
        tripDao.segmentIdsInOrder(tripId).forEachIndexed { index, id ->
            tripDao.setSortIndex(id, index, now)
        }
    }

    /**
     * 标记这一段运费收到 / 没收到。
     *
     * 一个动作、一列数据，没有金额和日期：司机点一下就完事，
     * 界面上那个标签翻个颜色就是全部反馈。
     */
    suspend fun setFreightReceived(segmentId: Long, received: Boolean) =
        tripDao.setFreightReceived(segmentId = segmentId, received = received, now = clock.now())

    suspend fun saveExpense(
        tripId: Long,
        expenseId: Long?,
        draft: ExpenseDraft,
        date: LocalDate
    ) = database.withTransaction {
        val now = clock.now()
        if (expenseId == null) {
            tripDao.insertExpense(
                Expense(
                    tripId = tripId,
                    category = draft.category,
                    amountCents = draft.amountCents,
                    date = date,
                    createdAt = now,
                    uuid = UUID.randomUUID().toString(),
                    originDevice = device(),
                    updatedAt = now
                )
            )
        } else {
            val existing = tripDao.expenseById(expenseId) ?: return@withTransaction
            tripDao.updateExpense(
                existing.copy(
                    category = draft.category,
                    amountCents = draft.amountCents,
                    updatedAt = now
                )
            )
        }
    }

    /**
     * 删一笔支出（v10 起先立墓碑再真删，理由同 [deleteSegment]）。
     * 支出没有排序，不需要重排。
     */
    suspend fun deleteExpense(expenseId: Long) = database.withTransaction {
        val now = clock.now()
        tripDao.expenseById(expenseId)?.let { row ->
            tripDao.insertTombstone(
                DeletedRow(
                    uuid = row.uuid,
                    tableName = DeletedRow.TABLE_EXPENSES,
                    deletedAt = now,
                    originDevice = device()
                )
            )
        }
        tripDao.deleteExpense(expenseId)
    }

    /**
     * 撤销「删掉这一笔支出」：把原来那一行连 id 一起插回去。
     *
     * 支出挂在整趟上、没有排序概念，所以不像分段那样还要重排。
     */
    suspend fun restoreExpense(expense: Expense) = database.withTransaction {
        val now = clock.now()
        tripDao.dropTombstone(expense.uuid, DeletedRow.TABLE_EXPENSES)
        tripDao.insertExpense(expense.copy(updatedAt = now))
    }

    /**
     * 软删除，真正的 SQL 在 DAO 里（只打 deletedAt 时间戳）。
     *
     * v10 起，这个 deletedAt 同时就是这一趟的**墓碑**：
     * 主单不走 deleted_rows，因为它自己那行还在库里，deletedAt 已经说明了一切。
     */
    suspend fun softDelete(tripId: Long) = tripDao.softDeleteTrip(tripId, clock.now())

    // ---------- 最近删除（v26） ----------

    /**
     * 「最近删除」里还躺着的东西。
     *
     * 软删除从 v8 就有了，但一直没有任何界面能看见这些行——
     * 删掉的趟等于直接消失，只剩数据库里一堆谁也不读的数据。
     * 这个 Flow 就是给那些行开的唯一一个窗口。
     *
     * 【v11 起只给最近 30 天的】
     * 趟被删之后，那一行要留 [TOMBSTONE_KEEP_DAYS]（60 天）——它是这一趟的墓碑，
     * 另一台手机靠它知道「这趟已经没了」，否则隔了一个多月再打开，
     * 对方会把已经删掉的趟当成「本机缺数据」重新传回来（复活）。
     * 但界面上的承诺还是 30 天：超过这个窗口就不再列出来，让用户看到的和以前一致。
     * 所以这里按 [TRASH_KEEP_DAYS] 过滤一层，库里的行不动。
     */
    fun observeDeletedTrips(): Flow<List<TripWithDetails>> =
        tripDao.observeDeletedTrips().map { rows ->
            val since = clock.now() - TRASH_KEEP_DAYS * DAY_MS
            rows.filter { isVisibleInTrash(it.trip.deletedAt, since) }
        }

    /**
     * 从「最近删除」捞回来。
     *
     * 恢复只需要清掉 deletedAt：分段和支出当初根本没被删，
     * 所以捞回来是完完整整的一趟，连 sortIndex 和收款标记都在。
     */
    suspend fun restoreTrip(tripId: Long) = tripDao.restoreTrip(tripId, clock.now())

    /**
     * 清掉删除超过 [TOMBSTONE_KEEP_DAYS] 天的趟和墓碑。
     *
     * 【为什么现在按 60 天，而不是界面上那个 30 天】
     * 趟被删之后，`trips.deletedAt` 那一列就是它的墓碑——主单不走 `deleted_rows`，
     * 因为它自己那行还在库里，时间戳已经说明一切。所以**物理删掉这行 = 抹掉这条删除记录**。
     *
     * 只留 30 天会出真问题：另一台手机要是这一个多月没打开过 App，
     * 它那边的这趟还活着，一同步就把「活着的版本」推回来；本机已经没了墓碑，
     * 只能收下——删掉的账就这样复活了。所以两个窗口分开：
     * - 30 天：只是「最近删除」里不再列出来（见 [observeDeletedTrips]），用户视角和以前一样
     * - 60 天：才真删行、真删墓碑，给对面留出足够长的窗口把它也删掉
     *
     * 误删本身通常当天或第二天就会发现（对账、翻上个月的账），
     * 30 天够覆盖「月底结算时才想起来」；多留那 30 天不占界面、也不占注意力，
     * 只是几百行数据，一年删过的东西撑死几百 KB。
     *
     * 幂等、开销很小（一条带索引条件的 DELETE），
     * 每次列表页初始化跑一次即可，不需要定时任务。
     */
    suspend fun purgeTrash(): Int {
        // v10：用混合时钟而不是系统时间——「多久以前」这个概念也得跟写库时用的是同一把尺子，
        // 否则手机时间往回跳过之后，一批刚删的东西会被当成过期数据立刻清掉
        val before = clock.now() - TOMBSTONE_KEEP_DAYS * DAY_MS
        val deleted = tripDao.purgeDeletedBefore(before)
        // 分段/支出的墓碑（deleted_rows）也要一起留够 60 天：
        // 删段比删趟更隐蔽，对面要是没收到，这段账会自己长回来
        tripDao.purgeTombstonesBefore(before)
        return deleted
    }

    companion object {
        /** 界面「最近删除」列多久：30 天。超过就不再显示，但库里还留着（见 [TOMBSTONE_KEEP_DAYS]） */
        const val TRASH_KEEP_DAYS = 30L

        /** 删除标记（趟的 `deletedAt`、`deleted_rows` 里的行）真留多久：60 天，必须比 [TRASH_KEEP_DAYS] 长 */
        const val TOMBSTONE_KEEP_DAYS = 60L

        private const val DAY_MS = 24L * 60 * 60 * 1000
    }

    /**
     * 离开详情页时的兜底：这一趟如果一段运输、一笔支出都没有，
     * 说明是点「记一趟」之后什么都没填就退出了，直接物理删掉，
     * 免得列表里堆一串空记录。
     *
     * 返回 true 表示确实删了。
     *
     * 【v10 起基本用不上了】
     * 空记录已经在 SQL 层被 confirmed = 1 挡在列表外，
     * 不删也不会显示。这个方法留着给「没填内容就直接返回」那一刻收尾，
     * 让表里别攒没人用的行。
     */
    suspend fun discardIfEmpty(tripId: Long): Boolean = database.withTransaction {
        if (tripDao.countSegments(tripId) == 0 && tripDao.countExpenses(tripId) == 0) {
            tripDao.deleteTripHard(tripId)
            true
        } else {
            false
        }
    }
}

/**
 * 这一趟还该不该出现在「最近删除」里。
 *
 * 单独抽成函数是为了能直接测边界：正好卡在 30 天那一毫秒上的行留不留。
 * 留（`>=`）——满 30 天那一天仍然找得到。多留一会儿不会有人抱怨，少留一天才会。
 */
internal fun isVisibleInTrash(deletedAt: Long?, since: Long): Boolean =
    deletedAt != null && deletedAt >= since