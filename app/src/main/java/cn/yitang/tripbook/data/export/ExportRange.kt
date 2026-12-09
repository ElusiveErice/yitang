package cn.yitang.tripbook.data.export

import java.time.LocalDate

/**
 * 导出的时间范围（按出车日期）。
 *
 * 单独一个数据类而不是两个参数，是为了让「从哪天到哪天」在调用链上一直是一件事，
 * 也方便测试文件名的拼法。
 */
data class ExportRange(val from: LocalDate, val to: LocalDate) {
    init {
        require(!from.isAfter(to)) { "开始日期不能晚于结束日期" }
    }

    /** 包含边界。数据库里是 epochDay，直接转过去比较 */
    val fromEpochDay: Long get() = from.toEpochDay()
    val toEpochDay: Long get() = to.toEpochDay()
}

/**
 * 界面上那几个快捷按钮。
 *
 * 【为什么没有「上月」以外的月度选项】
 * 司机问得最多的是「上个月跑了多少钱」，其次是「今年」。给一年十二个按钮，
 * 屏幕上放不下，也没人愿意翻。要更细的区间有「自定义」。
 */
enum class RangePreset(val label: String) {
    THIS_MONTH("本月"),
    LAST_MONTH("上月"),
    THIS_YEAR("今年"),
    ALL("全部"),
    CUSTOM("自定义")
}

/**
 * 预设 → 具体区间。
 *
 * 纯函数，[today] 从外面传进来而不是取 `LocalDate.now()`：
 * 不然一跨零点测试就会偶发失败，也没法验「去年 12 月」这种边界。
 */
fun RangePreset.toRange(today: LocalDate): ExportRange? = when (this) {
    RangePreset.THIS_MONTH -> ExportRange(today.withDayOfMonth(1), today.withDayOfMonth(today.lengthOfMonth()))
    RangePreset.LAST_MONTH -> {
        val lastMonth = today.minusMonths(1)
        ExportRange(lastMonth.withDayOfMonth(1), lastMonth.withDayOfMonth(lastMonth.lengthOfMonth()))
    }

    RangePreset.THIS_YEAR -> ExportRange(LocalDate.of(today.year, 1, 1), LocalDate.of(today.year, 12, 31))

    // 用一个足够宽的区间代表「全部」：按出车日期筛，1970 以前的账不存在
    RangePreset.ALL -> ExportRange(LocalDate.of(1970, 1, 1), LocalDate.of(2999, 12, 31))

    // 自定义由界面自己给，走不到这里
    RangePreset.CUSTOM -> null
}

/**
 * 默认文件名。
 *
 * 为什么要这么讲究：父亲把文件发到微信里，一周之后他自己也分不清
 * 「账本(1).xlsx」是几月的。文件名带区间，靠文件名就能找到。
 */
fun defaultExportFileName(range: ExportRange): String {
    val from = range.from
    val to = range.to
    val lastDayOfMonth = from.withDayOfMonth(from.lengthOfMonth())
    return when {
        // 「全部」：区间是个假边界，文件名里写 1970 会吓人
        to == LocalDate.of(2999, 12, 31) -> "账本-全部.xlsx"

        // 整月
        from.dayOfMonth == 1 && to == lastDayOfMonth && from.year == to.year && from.month == to.month ->
            "账本-${from.year}-${two(from.monthValue)}.xlsx"

        // 整年
        from == LocalDate.of(from.year, 1, 1) && to == LocalDate.of(from.year, 12, 31) ->
            "账本-${from.year}.xlsx"

        else -> "账本-${from}-至-${to}.xlsx"
    }
}

private fun two(value: Int): String = if (value < 10) "0$value" else value.toString()
