package cn.yitang.tripbook.data.sync

/**
 * ============ 从「合并结果」到「具体动哪几行」 ============
 *
 * `MergeEngine` 回答「两边都认的账是什么样」，这一步回答「为了变成那样，本机要插哪些、改哪些、删哪些」。
 * 两件事分开的原因是：前者是最容易出错的地方，需要能脱离数据库反复测；
 * 后者只是比对集合，写错了立刻会在界面上看得出来。
 *
 * 【为什么比的是「内容」而不是「时间戳」】
 * 时间戳只能说明哪边新，不能说明「这条在本机已经是最新的了」。
 * 如果只看时间戳，每次同步都会把每一行都重写一遍——
 * 界面会闪、数据库会白白产生一堆写操作，而且墓碑的「撤销」会被反复触发。
 * 比内容才能得出「这次同步其实什么都不用做」这个结论，从而跳过上传。
 */
object SyncDiff {

    fun plan(local: SyncSnapshot, merged: SyncSnapshot): SyncPlan {

        // ---------- 趟 ----------
        val localTrips = local.trips.associateBy { it.uuid }
        val mergedTripUuids = merged.trips.mapTo(HashSet()) { it.uuid }

        val tripsToUpsert = merged.trips.filter { incoming ->
            val kept = localTrips[incoming.uuid]
            kept == null || kept.header() != incoming.header()
        }
        // 合并结果里没有的趟，说明它被删掉了。主单不会进墓碑表，
        // 这一条只是兜底：正常流程里删除是软删，行还在，只是 deletedAt 变了
        val tripsToDelete = localTrips.keys.filter { it !in mergedTripUuids }

        // ---------- 分段 ----------
        val localSegments = local.trips.flatMap { it.segments }.associateBy { it.uuid }
        val mergedSegments = merged.trips.flatMap { it.segments }.associateBy { it.uuid }

        // 带上「它属于哪一趟」：入库时要靠这层关系找到本机那一趟的 tripId，
        // 段自己的 uuid 只能定位段，定不了父行
        val segmentsToUpsert = merged.trips
            .flatMap { trip -> trip.segments.map { SyncSegmentRef(trip.uuid, it) } }
            .filter { localSegments[it.segment.uuid] != it.segment }
        val segmentsToDelete = localSegments.keys.filter { it !in mergedSegments }

        // ---------- 支出 ----------
        val localExpenses = local.trips.flatMap { it.expenses }.associateBy { it.uuid }
        val mergedExpenses = merged.trips.flatMap { it.expenses }.associateBy { it.uuid }

        val expensesToUpsert = merged.trips
            .flatMap { trip -> trip.expenses.map { SyncExpenseRef(trip.uuid, it) } }
            .filter { localExpenses[it.expense.uuid] != it.expense }
        val expensesToDelete = localExpenses.keys.filter { it !in mergedExpenses }

        // ---------- 墓碑 ----------
        val localTombstones = local.tombstones.associateBy { it.key() }
        val mergedTombstones = merged.tombstones.associateBy { it.key() }

        val tombstonesToUpsert = mergedTombstones.values.filter { localTombstones[it.key()] != it }
        // 合并结果里没有说明这条墓碑被撤了（对面在删除之后又改过那一行，删除作废）
        val tombstonesToDelete = localTombstones.values.filter { it.key() !in mergedTombstones }

        // ---------- 已判过的重复 ----------
        // 只可能「多」，不可能「少」：合并是并集，本机有的对面没有也照样留着。
        // 所以这里只需要算要补插哪些，没有要删的
        val localPairs = local.ignoredPairs.mapTo(HashSet()) { it.key() }
        val ignoredPairsToAdd = merged.ignoredPairs.filter { it.key() !in localPairs }

        // ---------- 用户名 ----------
        // 和应用别的行一样只看「内容一不一样」：同一份名字不该被反复写一遍
        val localDevices = local.devices.associateBy { it.deviceId }
        val devicesToUpsert = merged.devices.filter { localDevices[it.deviceId] != it }

        return SyncPlan(
            tripsToUpsert = tripsToUpsert,
            tripsToDelete = tripsToDelete,
            segmentsToUpsert = segmentsToUpsert,
            segmentsToDelete = segmentsToDelete,
            expensesToUpsert = expensesToUpsert,
            expensesToDelete = expensesToDelete,
            tombstonesToUpsert = tombstonesToUpsert,
            tombstonesToDelete = tombstonesToDelete,
            ignoredPairsToAdd = ignoredPairsToAdd,
            devicesToUpsert = devicesToUpsert
        )
    }

    /** 只比这一趟本身的字段，孩子各自单独比——否则补一段路就会被判成「整趟要重写」 */
    private fun SyncTrip.header(): SyncTrip = copy(segments = emptyList(), expenses = emptyList())

    private fun SyncTombstone.key(): String = "$tableName#$uuid"

    private fun SyncIgnoredPair.key(): String = "$uuidA#$uuidB"
}

/**
 * 一次同步要落到本机数据库上的动作。
 *
 * 全部按 uuid 描述，不出现本机自增 id：写入那层负责把 uuid 翻译成行——
 * 有就改、没有就插，插入时用这个 uuid 认领一条新行。
 */
data class SyncPlan(
    val tripsToUpsert: List<SyncTrip>,
    val tripsToDelete: List<String>,
    val segmentsToUpsert: List<SyncSegmentRef>,
    val segmentsToDelete: List<String>,
    val expensesToUpsert: List<SyncExpenseRef>,
    val expensesToDelete: List<String>,
    val tombstonesToUpsert: List<SyncTombstone>,
    val tombstonesToDelete: List<SyncTombstone>,
    /** 要补插的「这一对不是重复」，见 [SyncIgnoredPair] */
    val ignoredPairsToAdd: List<SyncIgnoredPair> = emptyList(),
    /** 要写的用户名（对面改了名，或者本机新装还没名字） */
    val devicesToUpsert: List<SyncDevice> = emptyList()
) {
    /** 什么都没变——这时连上传都该跳过，云端那份就是最新的 */
    val isEmpty: Boolean
        get() = tripsToUpsert.isEmpty() && tripsToDelete.isEmpty() &&
            segmentsToUpsert.isEmpty() && segmentsToDelete.isEmpty() &&
            expensesToUpsert.isEmpty() && expensesToDelete.isEmpty() &&
            tombstonesToUpsert.isEmpty() && tombstonesToDelete.isEmpty() &&
            ignoredPairsToAdd.isEmpty() && devicesToUpsert.isEmpty()

    val changeCount: Int
        get() = tripsToUpsert.size + tripsToDelete.size +
            segmentsToUpsert.size + segmentsToDelete.size +
            expensesToUpsert.size + expensesToDelete.size +
            tombstonesToUpsert.size + tombstonesToDelete.size +
            ignoredPairsToAdd.size + devicesToUpsert.size
}

/** 要写进库的一段路，外加它挂在哪一趟上——入库时要靠这个父 uuid 找本机的 tripId */
data class SyncSegmentRef(val tripUuid: String, val segment: SyncSegment)

/** 要写进库的一笔支出，同理需要父趟的 uuid */
data class SyncExpenseRef(val tripUuid: String, val expense: SyncExpense)
