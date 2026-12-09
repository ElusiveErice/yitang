package cn.yitang.tripbook.data.local.entity

import androidx.room.Entity

/**
 * 删除墓碑（v10）—— 只给同步用，界面上永远看不到它。
 *
 * 【为什么分段和支出的删除要单独记一张表，而不是给它们加一列 deletedAt】
 * 加列看起来更省事，但代价是**每一处读这两张表的地方都要记得过滤**：
 * TripWithDetails 的 @Relation 会拉到软删的行、统计页会把删掉的支出算进毛利、
 * 备份会把删掉的段也导出去。漏一处就是一笔对不上的账，而且这种错不会报错，只会数字慢慢歪掉。
 *
 * 单独开一张墓碑表，语义就变成：**表里没有的行就是不存在**。
 * 上面说的所有读路径一行都不用改，删除仍然是物理删除（界面、统计、备份看到的都是真相），
 * 只是「曾经有过这一行」这件事被记在了旁边。
 *
 * 【为什么不把主单也放进来】
 * trips 从 v8 起就有 deletedAt（软删除 + 最近删除 30 天），它自己就是自己的墓碑，
 * 再记一份只会多一个可能对不上的副本。
 *
 * 【恢复（撤销删除）怎么走】
 * 撤销时用 uuid 把墓碑删掉，再把原来那一行插回去——两步必须在一个事务里。
 * 墓碑只认 uuid 不认自增 id：id 是本机的，换一台手机就不是同一个东西了。
 */
@Entity(
    tableName = "deleted_rows",
    primaryKeys = ["uuid", "tableName"]
)
data class DeletedRow(
    /** 被删掉那一行的 uuid */
    val uuid: String,
    /** 它在哪张表里：trip_segments / expenses。用表名而不是枚举，是为了数据库里能直接读 */
    val tableName: String,
    /** 删除时刻。合并时拿它和对面那一行的 updatedAt 比，谁新听谁的 */
    val deletedAt: Long,
    /** 哪台手机删的，只用于冲突界面说明来源 */
    val originDevice: String
) {
    companion object {
        const val TABLE_SEGMENTS = "trip_segments"
        const val TABLE_EXPENSES = "expenses"
    }
}
