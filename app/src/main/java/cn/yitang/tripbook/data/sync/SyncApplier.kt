package cn.yitang.tripbook.data.sync

import androidx.room.withTransaction
import cn.yitang.tripbook.data.local.AppDatabase
import cn.yitang.tripbook.data.local.entity.DeletedRow
import cn.yitang.tripbook.data.local.entity.DeviceProfile
import cn.yitang.tripbook.data.local.entity.Expense
import cn.yitang.tripbook.data.local.entity.ExpenseCategory
import cn.yitang.tripbook.data.local.entity.IgnoredPair
import cn.yitang.tripbook.data.local.entity.Trip
import cn.yitang.tripbook.data.local.entity.TripSegment
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/**
 * ============ 把「要动哪几行」落进数据库 ============
 *
 * 【为什么整段放在一个事务里】
 * 合并结果是一个整体：要么这趟账连同它的段和支出一起变成新的，
 * 要么一行都别动。中途失败留下「趟改了、段没改」的库，比同步失败糟糕得多——
 * 下次同步会把它当成用户的本地修改再传回云端，错误就被固化了。
 *
 * 【绝不碰 updatedAt】
 * 写进去的 `updatedAt` 必须是快照里那个值，不是 `System.currentTimeMillis()`。
 * 一旦在这里「刷新」时间戳，本机就变成「我刚改过这一行」，
 * 对面拉下去又会认为它更新——两台手机来回抄，永远收敛不了。
 * 也就是说：**入库即认账，认账即不再变动。**
 *
 * 【uuid 有就改、没有就插】
 * 自增 id 只是本机行号，每次都要重新问一遍库里现在是什么：
 * 拿不到就交给 SQLite 分配，拿到了就原地覆盖（`id` 必须带回去，否则会插成新行）。
 */
@Singleton
class SyncApplier @Inject constructor(
    private val database: AppDatabase
) {

    private val dao get() = database.tripDao()

    /** 返回真正写下去的动作条数，供界面显示「本次更新了 N 项」 */
    suspend fun apply(plan: SyncPlan): Int {
        if (plan.isEmpty) return 0

        database.withTransaction {
            // ---------- 删 ----------
            // 删趟会级联带走它的段和支出，所以趟先删
            plan.tripsToDelete.forEach { dao.deleteTripByUuid(it) }
            plan.segmentsToDelete.forEach { dao.deleteSegmentByUuid(it) }
            plan.expensesToDelete.forEach { dao.deleteExpenseByUuid(it) }
            plan.tombstonesToDelete.forEach { dao.deleteTombstoneByKey(it.uuid, it.tableName) }

            // ---------- 写趟 ----------
            plan.tripsToUpsert.forEach { dto ->
                val existing = dao.tripByUuid(dto.uuid)
                val row = dto.toEntity(existing?.id ?: 0L)
                if (existing == null) dao.insertTrip(row) else dao.updateTrip(row)
            }

            // ---------- 写段 ----------
            plan.segmentsToUpsert.forEach { ref ->
                // 父趟找不到就不写：孤儿段在库里没有意义，写进去也读不出来
                val parent = dao.tripByUuid(ref.tripUuid) ?: return@forEach
                val existing = dao.segmentByUuid(ref.segment.uuid)
                val row = ref.segment.toEntity(parent.id, existing?.id ?: 0L)
                if (existing == null) dao.insertSegment(row) else dao.updateSegment(row)
            }

            // ---------- 写支出 ----------
            plan.expensesToUpsert.forEach { ref ->
                val parent = dao.tripByUuid(ref.tripUuid) ?: return@forEach
                val existing = dao.expenseByUuid(ref.expense.uuid)
                // 段可能已在对面被删掉：这时挂到整趟上，不跟着删钱
                val segmentId = ref.expense.segmentUuid?.let { dao.segmentByUuid(it)?.id }
                val row = ref.expense.toEntity(parent.id, segmentId, existing?.id ?: 0L)
                if (existing == null) dao.insertExpense(row) else dao.updateExpense(row)
            }

            // ---------- 写墓碑 ----------
            plan.tombstonesToUpsert.forEach {
                dao.insertTombstone(
                    DeletedRow(
                        uuid = it.uuid,
                        tableName = it.tableName,
                        deletedAt = it.deletedAt,
                        originDevice = it.originDevice
                    )
                )
            }

            // ---------- 写「已判过的重复」 ----------
            // onConflict = IGNORE：两台手机先后点了同一个结论时不该报错。
            // createdAt 只写本机时间、不进快照，就是为了不参与合并——
            // 一旦它也参与比对，两边各存一个不同时间，这一行会被反复覆盖、每次同步都「有变化」
            val now = System.currentTimeMillis()
            plan.ignoredPairsToAdd.forEach {
                val (a, b) = IgnoredPair.ordered(it.uuidA, it.uuidB)
                dao.insertIgnoredPair(IgnoredPair(uuidA = a, uuidB = b, createdAt = now))
            }

            // ---------- 写用户名 ----------
            // 按 deviceId 覆盖。updatedAt 一定用快照里那个值：
            // 在这里盖「现在」会把本机改名判成最新的，把对面真正新的名字顶掉
            plan.devicesToUpsert.forEach {
                database.deviceProfileDao().upsert(
                    DeviceProfile(deviceId = it.deviceId, name = it.name, updatedAt = it.updatedAt)
                )
            }
        }
        return plan.changeCount
    }
}

// ---------- 快照 → 实体 ----------
// 日期是字符串（见 SyncModels 的理由），解析失败一律给「今天」/ null，
// 不让一条坏数据把整次同步炸掉：账目宁可差一天，也不能一整天同步不了。

private fun SyncTrip.toEntity(id: Long): Trip = Trip(
    id = id,
    departDate = departDate.toDateOrToday(),
    returnDate = returnDate.toDateOrNull(),
    createdAt = createdAt,
    updatedAt = updatedAt,
    deletedAt = deletedAt,
    confirmed = confirmed,
    uuid = uuid,
    originDevice = originDevice
)

private fun SyncSegment.toEntity(tripId: Long, id: Long): TripSegment = TripSegment(
    id = id,
    tripId = tripId,
    sortIndex = sortIndex,
    fromPlace = fromPlace,
    toPlace = toPlace,
    cargoName = cargoName,
    weightTon = weightTon,
    freightCents = freightCents,
    infoFeeCents = infoFeeCents,
    freightReceived = freightReceived,
    distanceKm = distanceKm,
    uuid = uuid,
    originDevice = originDevice,
    updatedAt = updatedAt
)

private fun SyncExpense.toEntity(tripId: Long, segmentId: Long?, id: Long): Expense = Expense(
    id = id,
    tripId = tripId,
    segmentId = segmentId,
    // 对面版本比这边新、加了新分类时，不认识的落回「加油」而不是崩掉
    category = ExpenseCategory.entries.firstOrNull { it.name == category } ?: ExpenseCategory.FUEL,
    amountCents = amountCents,
    date = date.toDateOrToday(),
    photoPath = photoPath,
    createdAt = createdAt,
    uuid = uuid,
    originDevice = originDevice,
    updatedAt = updatedAt
)

private fun String.toDateOrToday(): LocalDate =
    runCatching { LocalDate.parse(this) }.getOrElse { LocalDate.now() }

private fun String?.toDateOrNull(): LocalDate? =
    this?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
