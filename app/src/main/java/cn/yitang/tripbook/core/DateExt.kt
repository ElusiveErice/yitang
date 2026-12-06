package cn.yitang.tripbook.core

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val ISO: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.CHINA)
private val CN_SHORT: DateTimeFormatter = DateTimeFormatter.ofPattern("M月d日", Locale.CHINA)
private val CN_FULL: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy年M月d日", Locale.CHINA)

fun LocalDate.iso(): String = format(ISO)

fun LocalDate.cnShort(): String = format(CN_SHORT)

fun LocalDate.cnFull(): String = format(CN_FULL)

fun String.toLocalDateOrNull(): LocalDate? =
    runCatching { LocalDate.parse(this, ISO) }.getOrNull()

/** 跨天趟次的天数（含首尾），用于统计在途天数 */
fun daysBetweenInclusive(start: LocalDate, end: LocalDate?): Long {
    if (end == null) return 1L
    val days = end.toEpochDay() - start.toEpochDay() + 1
    return if (days < 1) 1L else days
}