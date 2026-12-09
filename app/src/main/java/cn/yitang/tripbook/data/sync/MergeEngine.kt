package cn.yitang.tripbook.data.sync

/**
 * ============ 合并引擎 ============
 *
 * 输入两张快照（本机的、云端的），输出一张「两边都认」的快照。
 * 纯函数：不碰数据库、不碰网络、不看时钟，同样的输入永远得到同样的输出——
 * 这是它最要紧的性质，因为合并算错就是账算错，而且事后没法复原。
 *
 * 【每一行怎么定输赢】
 * 同一个 uuid，谁的 `updatedAt` 更大听谁的。时间戳来自 `HybridClock`，
 * 已经保证「同一台手机上的每次改动都比上一次大」，两台手机之间的偏差靠它兜住。
 *
 * **完全打平**（两台手机在同一毫秒改了同一行，理论上几乎不可能）时，
 * 按内容指纹取字典序大的那个。为什么不用「远端优先」这种看似省事的规则：
 * A 合并 (a, b) 会选 b，B 合并 (b, a) 会选 a，两台手机各自把对方的内容抄一遍再上传，
 * 下一次又抄回来——永远在交换，永远不一致。用内容本身当裁判，两边算出来的赢家是同一个。
 *
 * 【删除怎么盖过修改，修改又怎么推翻删除】
 * 墓碑记的是「什么时候删的」，行记的是「最后一次改是什么时候」，两个戳直接比大小：
 * - 墓碑更新 → 这一行删掉，墓碑留着（对面下次拉到的就是「没有」）；
 * - 行更新 → 说明对面是在删除之后又改过它，那次修改是有效动作：
 *   行留下，墓碑丢掉（否则下次同步又会把刚救回来的删掉）。
 *
 * 【为什么段和支出要跨「两边所有的趟」合并】
 * 同一趟在两台手机上各有一份副本，副本里的段是两个独立的版本。
 * 如果先选赢的那一趟、只拿它的段，输的那边刚补上的路线就没了。
 * 所以趟先按 uuid 定输赢，段和支出则在**两边所有副本**里按段 uuid 各自定输赢。
 */
object MergeEngine {

    fun merge(local: SyncSnapshot, remote: SyncSnapshot): MergeResult {

        // ---------- 1. 趟：按 uuid 取更新的那份 ----------
        val trips = LinkedHashMap<String, SyncTrip>()
        local.trips.forEach { trips[it.uuid] = it }
        remote.trips.forEach { incoming ->
            val kept = trips[incoming.uuid]
            trips[incoming.uuid] =
                if (kept == null) incoming
                else pickNewer(kept, incoming, SyncTrip::updatedAt, SyncTrip::fingerprint)
        }

        // ---------- 2. 段：跨所有副本按段 uuid 取更新的那份，同时记住它属于哪一趟 ----------
        val segments = LinkedHashMap<String, SyncSegment>()
        val segmentOwner = HashMap<String, String>()
        fun collectSegments(from: List<SyncTrip>) {
            from.forEach { trip ->
                trip.segments.forEach { seg ->
                    segmentOwner[seg.uuid] = trip.uuid
                    val kept = segments[seg.uuid]
                    segments[seg.uuid] =
                        if (kept == null) seg
                        else pickNewer(kept, seg, SyncSegment::updatedAt, SyncSegment::fingerprint)
                }
            }
        }
        collectSegments(local.trips)
        collectSegments(remote.trips)

        // ---------- 3. 支出：同上 ----------
        val expenses = LinkedHashMap<String, SyncExpense>()
        val expenseOwner = HashMap<String, String>()
        fun collectExpenses(from: List<SyncTrip>) {
            from.forEach { trip ->
                trip.expenses.forEach { exp ->
                    expenseOwner[exp.uuid] = trip.uuid
                    val kept = expenses[exp.uuid]
                    expenses[exp.uuid] =
                        if (kept == null) exp
                        else pickNewer(kept, exp, SyncExpense::updatedAt, SyncExpense::fingerprint)
                }
            }
        }
        collectExpenses(local.trips)
        collectExpenses(remote.trips)

        // ---------- 4. 墓碑：同一个 (表, uuid) 只留最晚的那条 ----------
        val tombstones = LinkedHashMap<String, SyncTombstone>()
        (local.tombstones + remote.tombstones).forEach { incoming ->
            val key = key(incoming.tableName, incoming.uuid)
            val kept = tombstones[key]
            tombstones[key] =
                if (kept == null) incoming
                else pickNewer(kept, incoming, SyncTombstone::deletedAt, SyncTombstone::fingerprint)
        }

        // ---------- 5. 用墓碑裁掉被删的行；被更新的改动推翻的墓碑要撤掉 ----------
        var deletedSegments = 0
        var revivedSegments = 0
        segments.entries.toList().forEach { (uuid, seg) ->
            val tomb = tombstones[key(DELETED_TABLE_SEGMENTS, uuid)] ?: return@forEach
            if (seg.updatedAt > tomb.deletedAt) {
                tombstones.remove(key(DELETED_TABLE_SEGMENTS, uuid))
                revivedSegments++
            } else {
                segments.remove(uuid)
                deletedSegments++
            }
        }

        var deletedExpenses = 0
        var revivedExpenses = 0
        expenses.entries.toList().forEach { (uuid, exp) ->
            val tomb = tombstones[key(DELETED_TABLE_EXPENSES, uuid)] ?: return@forEach
            if (exp.updatedAt > tomb.deletedAt) {
                tombstones.remove(key(DELETED_TABLE_EXPENSES, uuid))
                revivedExpenses++
            } else {
                expenses.remove(uuid)
                deletedExpenses++
            }
        }

        // 段被删掉之后，挂在它上面的支出**不跟着删**，只是脱离它：
        // 那笔钱是真的花出去了，段删了不代表钱没花；挂在 null 上仍然算进这一趟的毛利。
        val liveSegmentUuids = segments.keys
        val fixedExpenses = expenses.mapValues { (_, exp) ->
            if (exp.segmentUuid != null && exp.segmentUuid !in liveSegmentUuids) exp.copy(segmentUuid = null)
            else exp
        }

        // ---------- 6. 装回每一趟里 ----------
        val segmentsByTrip = segments.values.groupBy { segmentOwner[it.uuid]!! }
        val expensesByTrip = fixedExpenses.values.groupBy { expenseOwner[it.uuid]!! }

        val mergedTrips = trips.values
            .sortedWith(compareBy({ it.departDate }, { it.uuid }))
            .map { trip ->
                trip.copy(
                    segments = (segmentsByTrip[trip.uuid] ?: emptyList())
                        // sortIndex 可能因为两边各删各的而撞车，第二关键字用 uuid 保证稳定
                        .sortedWith(compareBy({ it.sortIndex }, { it.uuid })),
                    expenses = (expensesByTrip[trip.uuid] ?: emptyList())
                        .sortedWith(compareBy({ it.createdAt }, { it.uuid }))
                )
            }

        // ---------- 7. 已判过的重复：两边取并集 ----------
        // 只增不删，所以不需要比时间戳：一台点过「都留着」就是结论，
        // 另一台不点也得认，否则同一个问题会在两台手机上来回问
        val ignoredPairs = LinkedHashMap<String, SyncIgnoredPair>()
        (local.ignoredPairs + remote.ignoredPairs).forEach { incoming ->
            val (a, b) = normalizePair(incoming.uuidA, incoming.uuidB)
            ignoredPairs["$a#$b"] = SyncIgnoredPair(a, b)
        }

        // ---------- 8. 用户名：同一个设备取更新的名字 ----------
        // 一台设备只有一行，所以「谁赢」就是「这台手机最后一次改名是什么时候」。
        // 不用并集：名字是单值，两台手机各存一个不同的旧名只留最新的那个
        val devices = LinkedHashMap<String, SyncDevice>()
        (local.devices + remote.devices).forEach { incoming ->
            val kept = devices[incoming.deviceId]
            devices[incoming.deviceId] =
                if (kept == null) incoming
                else pickNewer(kept, incoming, SyncDevice::updatedAt, SyncDevice::fingerprint)
        }

        val merged = SyncSnapshot(
            generatedAt = maxOf(local.generatedAt, remote.generatedAt),
            // 谁上传谁再盖章，这里留空：合并结果不该因为「谁先调用了 merge」而不同
            deviceId = "",
            trips = mergedTrips,
            tombstones = tombstones.values.sortedWith(compareBy({ it.tableName }, { it.uuid })),
            ignoredPairs = ignoredPairs.values.sortedWith(compareBy({ it.uuidA }, { it.uuidB })),
            devices = devices.values.sortedWith(compareBy { it.deviceId })
        )

        return MergeResult(
            merged = merged,
            stats = MergeStats(
                trips = mergedTrips.size,
                segments = segments.size,
                expenses = fixedExpenses.size,
                tombstones = merged.tombstones.size,
                deletedSegments = deletedSegments,
                deletedExpenses = deletedExpenses,
                revivedSegments = revivedSegments,
                revivedExpenses = revivedExpenses
            )
        )
    }

    /**
     * 时间戳大的赢；打平就按内容指纹比，保证「A 合并 B」和「B 合并 A」选出同一份。
     * 指纹只用于裁决，不写进任何结果。
     */
    private fun <T> pickNewer(a: T, b: T, stamp: (T) -> Long, print: (T) -> String): T {
        val sa = stamp(a)
        val sb = stamp(b)
        return when {
            sa > sb -> a
            sb > sa -> b
            print(a) >= print(b) -> a
            else -> b
        }
    }

    private fun key(tableName: String, uuid: String) = "$tableName#$uuid"

    /** 见 [SyncIgnoredPair]：进来时可能是反的，合并结果里必须统一方向 */
    private fun normalizePair(one: String, other: String): Pair<String, String> =
        if (one <= other) one to other else other to one

    // 这两个常量来自实体，但合并引擎要能在纯 JVM 单测里跑，所以不直接引 Room 的类
    private const val DELETED_TABLE_SEGMENTS = "trip_segments"
    private const val DELETED_TABLE_EXPENSES = "expenses"
}

data class MergeResult(
    val merged: SyncSnapshot,
    val stats: MergeStats
)

/**
 * 合并完的账目情况，只用于日志和同步状态显示。
 *
 * [deletedSegments] / [revivedSegments] 是两个方向：前者是「这次合并终于把对面删掉的那段删了」，
 * 后者是「对面在删除之后改过它，所以救回来了」。正常使用里两个都应该是 0，
 * 一旦常年不为 0，说明有东西在反复复活，得回头看墓碑保留期够不够。
 */
data class MergeStats(
    val trips: Int,
    val segments: Int,
    val expenses: Int,
    val tombstones: Int,
    val deletedSegments: Int,
    val deletedExpenses: Int,
    val revivedSegments: Int,
    val revivedExpenses: Int
)
