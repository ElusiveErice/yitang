package cn.yitang.tripbook.data.export

import cn.yitang.tripbook.data.local.model.TripWithDetails
import cn.yitang.tripbook.domain.ProfitCalculator

/**
 * ============ 两张表怎么排 ============
 *
 * 从 [ExportRepository] 里单独抽出来，只做「数据 → Sheet」这一件事。
 * 这样这部分能纯 JVM 单测：真实数据里那些边界（没填起点、放空段、没回家日期、
 * 同一趟拉两种货）在手机上很难一个个造出来，但在这里就是一个构造器调用。
 */
object ExcelSheets {

    const val SHEET_SUMMARY = "一趟汇总"
    const val SHEET_DETAIL = "分段明细"

    fun build(trips: List<TripWithDetails>): List<Sheet> =
        listOf(summarySheet(trips), detailSheet(trips))

    private fun summarySheet(trips: List<TripWithDetails>): Sheet = Sheet(SHEET_SUMMARY).apply {
        widths(12, 12, 6, 12, 10, 12, 10, 12, 10, 26, 14)
        header(
            "出车日期", "回家日期", "段数", "运费", "信息费", "净运费",
            "支出", "毛利", "未收运费", "路线", "货物"
        )
        trips.forEach { trip -> row(summaryRow(trip)) }
    }

    private fun detailSheet(trips: List<TripWithDetails>): Sheet = Sheet(SHEET_DETAIL).apply {
        widths(12, 6, 14, 14, 14, 8, 12, 10, 8, 8)
        header("出车日期", "第几段", "起点", "终点", "货物", "重量(吨)", "运费", "信息费", "收款", "里程(km)")
        trips.forEach { trip ->
            trip.orderedSegments().forEachIndexed { index, _ -> row(detailRow(trip, index)) }
        }
    }

    private fun summaryRow(trip: TripWithDetails): List<Cell> {
        val segments = trip.orderedSegments()
        val money = ProfitCalculator.compute(segments, trip.expenses)
        return listOf(
            Cell.Day(trip.trip.departDate),
            // 没填回家日期就留空格子，不要写「-」：Excel 里空格才是「没有」，横线是个字符
            trip.trip.returnDate?.let { Cell.Day(it) } ?: Cell.Text(""),
            Cell.Number(segments.size.toDouble()),
            Cell.Money(money.freight.cents),
            Cell.Money(money.infoFee.cents),
            Cell.Money(money.netFreight.cents),
            Cell.Money(money.directCost.cents),
            Cell.Money(money.grossProfit.cents),
            Cell.Money(money.unreceivedFreight.cents),
            Cell.Text(routeSummary(trip)),
            Cell.Text(segments.map { it.cargoName }.filter { it.isNotBlank() }.distinct().joinToString("、"))
        )
    }

    private fun detailRow(trip: TripWithDetails, index: Int): List<Cell> {
        val segment = trip.orderedSegments()[index]
        return listOf(
            Cell.Day(trip.trip.departDate),
            Cell.Number((index + 1).toDouble()),
            Cell.Text(segment.fromPlace),
            Cell.Text(segment.toPlace),
            Cell.Text(segment.cargoName),
            // 0 表示没填，留空比写 0 诚实
            if (segment.weightTon > 0.0) Cell.Number(segment.weightTon) else Cell.Text(""),
            Cell.Money(segment.freightCents),
            Cell.Money(segment.infoFeeCents),
            Cell.Text(
                when {
                    // 放空段本来就没钱可收，不该显示「未收」
                    segment.freightCents == 0L -> ""
                    segment.freightReceived -> "已收"
                    else -> "未收"
                }
            ),
            segment.distanceKm?.takeIf { it > 0 }?.let { Cell.Number(it.toDouble()) } ?: Cell.Text("")
        )
    }

    /**
     * 路线概要：只取首段起点和末段终点。
     *
     * 「芜湖→长沙→常德→马鞍山→芜湖」这种完整串在一格里会挤成两行，
     * 汇总表要的是「这趟大致跑了哪」，细节在第二张表里。
     */
    private fun routeSummary(trip: TripWithDetails): String {
        val segments = trip.orderedSegments()
        if (segments.isEmpty()) return ""
        val from = segments.first().fromPlace
        val to = segments.last().toPlace
        return when {
            from.isBlank() && to.isBlank() -> ""
            from.isBlank() -> to
            to.isBlank() -> from
            else -> "$from → $to"
        }
    }
}
