package cn.yitang.tripbook.ui.trip

import cn.yitang.tripbook.core.cnShort
import cn.yitang.tripbook.core.weightLabel
import cn.yitang.tripbook.data.local.entity.TripStatus
import cn.yitang.tripbook.data.local.model.TripWithDetails
import cn.yitang.tripbook.domain.ProfitCalculator

/**
 * 列表卡片里的一行分段。
 *
 * 【为什么要有这个模型，而不是直接拿 TripSegment】
 * 卡片上要的是「芜湖 → 长沙」「棉花」「¥8,000」这种成品字符串，
 * 而实体里是 Long 的分和可能为空的地名。
 * 转换放在 ViewModel 侧做，卡片只管排版。
 *
 * 【received 三态】
 * null = 这一段没运费（放空），没有「收不收」的问题，界面不画标签；
 * false / true = 有运费，画「未收 / 已收」。
 */
data class TripSegmentLine(
    /** 点标签切换收款状态时要回传的 id */
    val id: Long,
    val from: String,
    val to: String,
    val cargo: String,
    /** 没运费的段是空串，界面上就不显示金额 */
    val freightText: String,
    val received: Boolean? = null
)

/**
 * 列表卡片专用的展示模型（UI Model）。
 *
 * 【为什么不让 Composable 直接吃 TripWithDetails】
 * 因为实体里全是 Long 的分、LocalDate、枚举，Composable 里就要写一堆：
 *   Money(item.freight).plain()、trip.departDate.cnShort()、ProfitCalculator.compute(...)
 * 这会让界面代码变成「一半排版一半业务」，既难读也难测。
 *
 * 这里的做法是把「算 + 格式化」全部在 ViewModel 侧做完，
 * 到 Composable 手里只剩**已经可以直接 Text() 的字符串**和几个布尔开关。
 */
data class TripListItem(
    val id: Long,
    val dateText: String,        // "12-02 — 12-04"
    val statusText: String,      // "在途" / "已结束"
    val running: Boolean,        // 在途时显示高亮色标签
    /** 一趟里每一段单独一行，卡片按段展示 */
    val segments: List<TripSegmentLine>,
    val freightText: String,     // "13,000"，不带 ¥，符号由界面决定
    val profitText: String,      // "11,700"
    val profitNegative: Boolean, // 亏钱时界面标红
    val segmentText: String,     // "2 段"
    /** 还没收到的运费，如 "8,000"；空串 = 全收齐（或压根没运费） */
    val unreceivedText: String
)

/**
 * 实体 → 展示模型的转换。
 * 这是一个扩展函数：调用点写 `detail.toListItem()`，读起来像实体自己的方法。
 */
fun TripWithDetails.toListItem(): TripListItem {
    // 必须用 orderedSegments()，不能用 segments——顺序不可靠
    val segments = orderedSegments()

    // 利润口径统一走 ProfitCalculator，界面层绝不自己写 freight - cost
    val money = ProfitCalculator.compute(segments, expenses)

    val dateText = buildString {
        append(trip.departDate.cnShort())
        // 没回程日期（还在路上）就只显示出发日
        trip.returnDate?.let { append(" — ").append(it.cnShort()) }
    }

    val lines = segments.map { segment ->
        TripSegmentLine(
            id = segment.id,
            from = segment.fromPlace.ifBlank { "—" },
            to = segment.toPlace.ifBlank { "—" },
            // 「棉花 · 32.5 吨」，没填重量就只显示货物名（v11）
            cargo = listOfNotNull(
                segment.cargoName.takeIf { it.isNotBlank() },
                weightLabel(segment.weightTon).takeIf { it.isNotBlank() }
            ).joinToString(" · "),
            freightText = if (segment.freightCents > 0L) {
                cn.yitang.tripbook.core.Money(segment.freightCents).plain()
            } else {
                ""
            },
            // 放空的段没有运费，也就没有「收不收」这回事
            received = if (segment.freightCents > 0L) segment.freightReceived else null
        )
    }

    return TripListItem(
        id = trip.id,
        dateText = dateText,
        statusText = trip.status.label,
        running = trip.status == TripStatus.RUNNING,
        segments = lines,
        freightText = money.freight.plain(),
        profitText = money.grossProfit.plain(),
        profitNegative = money.grossProfit.isNegative,
        // v5 起不再统计空驶段数，只报总段数
        segmentText = "${segments.size} 段",
        // 一分钱没欠时留空串，卡片上少画一行
        unreceivedText = if (money.unreceivedFreight.isZero) "" else money.unreceivedFreight.plain()
    )
}