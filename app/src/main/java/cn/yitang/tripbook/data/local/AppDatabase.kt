package cn.yitang.tripbook.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import cn.yitang.tripbook.data.local.dao.TripDao
import cn.yitang.tripbook.data.local.entity.Expense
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
 */
@Database(
    entities = [
        Trip::class,
        TripSegment::class,
        Expense::class
    ],
    version = 9,
    exportSchema = true
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {

    abstract fun tripDao(): TripDao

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
                MIGRATION_8_9
            )
    }
}