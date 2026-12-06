package cn.yitang.tripbook.data.local

import androidx.room.TypeConverter
import cn.yitang.tripbook.data.local.entity.ExpenseCategory
import cn.yitang.tripbook.data.local.entity.ReceivableStatus
import cn.yitang.tripbook.data.local.entity.TripStatus
import java.time.LocalDate

class Converters {

    @TypeConverter
    fun localDateToEpochDay(value: LocalDate?): Long? = value?.toEpochDay()

    @TypeConverter
    fun epochDayToLocalDate(value: Long?): LocalDate? = value?.let(LocalDate::ofEpochDay)

    @TypeConverter
    fun tripStatusToString(value: TripStatus): String = value.name

    @TypeConverter
    fun stringToTripStatus(value: String): TripStatus =
        runCatching { TripStatus.valueOf(value) }.getOrDefault(TripStatus.CLOSED)

    @TypeConverter
    fun expenseCategoryToString(value: ExpenseCategory): String = value.name

    /**
     * 数据库里存的旧值理论上都被 MIGRATION_1_2 归一过了，
     * 这里 getOrDefault 只是兜底，避免手工改库或以后回滚版本时崩掉。
     */
    @TypeConverter
    fun stringToExpenseCategory(value: String): ExpenseCategory =
        runCatching { ExpenseCategory.valueOf(value) }.getOrDefault(ExpenseCategory.FUEL)

    @TypeConverter
    fun receivableStatusToString(value: ReceivableStatus): String = value.name

    @TypeConverter
    fun stringToReceivableStatus(value: String): ReceivableStatus =
        runCatching { ReceivableStatus.valueOf(value) }.getOrDefault(ReceivableStatus.UNPAID)
}