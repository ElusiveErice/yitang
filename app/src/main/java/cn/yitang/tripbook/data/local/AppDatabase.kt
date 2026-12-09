package cn.yitang.tripbook.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import cn.yitang.tripbook.data.local.dao.DeviceProfileDao
import cn.yitang.tripbook.data.local.dao.TripDao
import cn.yitang.tripbook.data.local.entity.DeletedRow
import cn.yitang.tripbook.data.local.entity.DeviceProfile
import cn.yitang.tripbook.data.local.entity.Expense
import cn.yitang.tripbook.data.local.entity.IgnoredPair
import cn.yitang.tripbook.data.local.entity.Trip
import cn.yitang.tripbook.data.local.entity.TripSegment

/**
 * 数据库定义。
 *
 * 【version 为什么要改】
 * 实体字段一变，Room 就会在编译期算出一份新的 schema 并写进生成的代码。
 * App 启动时会拿这份 schema 和手机里真实数据库比对，
 * 对不上就抛异常。所以只要改了实体，version 必须 +1，并且提供对应的 Migration。
 * 忘了改 version 的后果：装新版本后一打开就崩，报 "Room cannot verify the data integrity"。
 *
 * 【v9 只剩三张表】
 * trips（一趟）/ trip_segments（一段运输）/ expenses（一笔支出）。
 * 原来的 receivables、payments 从没被任何界面写过，已在 MIGRATION_8_9 里删掉。
 *
 * 【v10 多了一张，但它不是账】
 * deleted_rows 是删除墓碑，只回答「这一条 uuid 什么时候被删的」。
 * 界面上没有任何入口能看到它，备份也不导出它——它存在的唯一理由是让另一台手机知道
 * 「这条不是我这边漏了，是被人删了」。
 *
 * 【v11 又多了 ignored_pairs】
 * 同样是同步的辅助表：「这一对趟不是重复的，以后别再问」。
 * 它和墓碑一样跟着快照走、只增不删，理由见实体注释。
 *
 * 【v12 多了 devices】
 * 用户名表：「这台手机叫什么」从本机 DataStore 搬进库、跟着快照走。
 * 它不是账，但它决定了别的手机怎么称呼这条账的主人，所以必须同步。
 */
@Database(
    entities = [
        Trip::class,
        TripSegment::class,
        Expense::class,
        DeletedRow::class,
        IgnoredPair::class,
        DeviceProfile::class
    ],
    version = 12,
    exportSchema = true
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {

    abstract fun tripDao(): TripDao

    abstract fun deviceProfileDao(): DeviceProfileDao

    companion object {
        const val NAME = "yitang.db"

        /**
         * 以后每次升版本，把 MIGRATION_x_y 塞进这个数组。
         * 严禁 fallbackToDestructiveMigration —— 一旦用上，用户升级一次账全没了。
         */
        val MIGRATIONS: Array<Migration> =
            arrayOf(
                MIGRATION_1_2,
                MIGRATION_2_3,
                MIGRATION_3_4,
                MIGRATION_4_5,
                MIGRATION_5_6,
                MIGRATION_6_7,
                MIGRATION_7_8,
                MIGRATION_8_9,
                MIGRATION_9_10,
                MIGRATION_10_11,
                MIGRATION_11_12
            )
    }
}