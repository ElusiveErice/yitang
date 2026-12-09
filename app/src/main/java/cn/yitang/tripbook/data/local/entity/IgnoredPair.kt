package cn.yitang.tripbook.data.local.entity

import androidx.room.Entity

/**
 * 「这一对趟不是重复的，以后别再问」（v11）。
 *
 * 【为什么需要一张表】
 * 两台手机各记一次同一次出车，合并层是没能力判断的：
 * 两条 uuid 不同、日期区间重叠，看起来就是重复；
 * 但也可能真的是同一天跑了两趟短途。机器只能把判断交给人。
 *
 * 人点过「都留着」之后，必须把结论记住——否则每同步一次就再问一遍，
 * 第一次还有耐心点，第三次就开始烦，最后连真的有重复的那次也随手点掉。
 *
 * 【为什么存两个 uuid 而不是「忽略标记」】
 * 结论是**成对**的：A 和 B 不是重复，不代表 A 和 C 不是。
 * 主键用排序后的 (uuidA, uuidB)，同一对无论从哪边写进来都只有一行。
 *
 * 【这张表要跟着快照走】
 * 在父亲那台点过「都留着」，母亲那台不该再问一次——
 * 所以它和墓碑一样进快照、参与合并，合并规则就是「两边取并集」。
 * 它从不删除：一个判断一旦做过就一直有效，删掉只会让同一个问题再来一遍。
 */
@Entity(
    tableName = "ignored_pairs",
    primaryKeys = ["uuidA", "uuidB"]
)
data class IgnoredPair(
    /** 字典序小的那个 uuid */
    val uuidA: String,
    /** 字典序大的那个 uuid */
    val uuidB: String,
    /** 什么时候点的「都留着」，只用于排查 */
    val createdAt: Long
) {
    companion object {
        /**
         * 把任意两个 uuid 排成主键顺序。
         *
         * 不排的话，(A,B) 和 (B,A) 在数据库里是两行，
         * 两台手机各点一次「都留着」就会各存一行，同步时永远对不上。
         */
        fun ordered(one: String, other: String): Pair<String, String> =
            if (one <= other) one to other else other to one
    }
}
