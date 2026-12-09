package cn.yitang.tripbook.data.sync

import java.time.LocalDate

/**
 * ============ 哪些趟「看起来是同一次出车」 ============
 *
 * 两台手机各记一遍同一次出车，合并层没法自动收掉：
 * 两条记录 uuid 不同、内容也未必一样（一边记了 1200，另一边记了 800），
 * 机器分不清「同一趟记了两次」和「同一天真的跑了两趟」。
 * 所以这里只负责**找出来**，怎么处理交给人。
 *
 * 【判重规则（已和用户确认过）】
 * 1. 跨设备：两条的 `originDevice` 不同——同一台手机自己记的两条，那是真的两趟
 * 2. 日期区间有交集：`[出车, 回家]` 和 `[出车, 回家]` 至少重叠一天（没填回家日 = 当天）
 * 3. 这一对没被判过「都留着」
 *
 * 【为什么不做「内容相似度」】
 * 一旦开始比金额、比路线，就会漏掉「同一趟但两边填的不一样」这种最该被问的情况；
 * 而且阈值调高了没人问、调低了天天问。日期重叠是硬事实，宁多问，不放过。
 *
 * 【为什么同一天的短途会被问】
 * 真实的漏洞：一天跑两趟短途，父亲记一趟、母亲记一趟，日期确实重叠。
 * 这时界面上给的是「都留着」，点一次之后再也不问——这个代价比「自动合并掉一趟真账」小得多。
 */
object ConflictDetector {

    /** 老数据（9→10 升级时回填的）没有真实设备 id，用它占位 */
    const val UNKNOWN_DEVICE = "legacy"

    /**
     * 一趟的最小信息。刻意不用 Room 的 Trip 实体：
     * 这里要能在纯 JVM 单测里跑，也不想让「判重」依赖数据库长什么样。
     */
    data class Candidate(
        val uuid: String,
        val originDevice: String,
        val departDate: LocalDate,
        val returnDate: LocalDate?
    ) {
        /** 没填回家日 = 当天往返，区间退化成一天 */
        val endDate: LocalDate get() = returnDate ?: departDate

        fun overlaps(other: Candidate): Boolean =
            !departDate.isAfter(other.endDate) && !other.departDate.isAfter(endDate)
    }

    /** 一对疑似重复。uuid 已按字典序排好，和 [cn.yitang.tripbook.data.local.entity.IgnoredPair] 一致 */
    data class Pair(val first: String, val second: String) {
        val key: String get() = "$first#$second"
    }

    fun pairKey(one: String, other: String): String =
        if (one <= other) "$one#$other" else "$other#$one"

    /**
     * @param candidates 本机**看得见的**趟（已过滤软删除和未确认的草稿）
     * @param ignoredKeys 判过的对，来自 `ignored_pairs`，形如 `uuidA#uuidB`
     */
    fun find(
        candidates: List<Candidate>,
        ignoredKeys: Set<String>
    ): List<Pair> {
        // 按出车日排好：只要盯着「结束日 >= 下一条的出车日」这一条，
        // 后面的都比当前这条晚出车，不可能再和它重叠，可以直接 break
        val sorted = candidates.sortedWith(compareBy({ it.departDate }, { it.uuid }))
        val result = ArrayList<Pair>()

        for (i in sorted.indices) {
            val a = sorted[i]
            for (j in i + 1 until sorted.size) {
                val b = sorted[j]
                if (b.departDate.isAfter(a.endDate)) break

                if (deviceOf(a) == deviceOf(b)) continue
                if (pairKey(a.uuid, b.uuid) in ignoredKeys) continue
                result += normalize(a.uuid, b.uuid)
            }
        }
        return result
    }

    /**
     * 空字符串按老数据算：v9 及以前的账升级上来才有 originDevice，
     * 值可能是 legacy 也可能是空——两者是同一件事，不能当成两台不同手机。
     */
    private fun deviceOf(candidate: Candidate): String =
        candidate.originDevice.ifBlank { UNKNOWN_DEVICE }

    private fun normalize(one: String, other: String): Pair =
        if (one <= other) Pair(one, other) else Pair(other, one)
}
