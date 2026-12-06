package cn.yitang.tripbook.ui.trip

import cn.yitang.tripbook.core.cnShort
import cn.yitang.tripbook.data.local.entity.TripSegment
import cn.yitang.tripbook.data.local.entity.TripStatus
import cn.yitang.tripbook.data.local.model.TripWithDetails
import cn.yitang.tripbook.domain.ProfitCalculator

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
 * 好处：界面代码极简；格式化逻辑有 bug 只需要看这一个文件。
 * 代价：UI Model 字段偏多。这是有意为之的取舍。
 */
data class TripListItem(
    val id: Long,
    val dateText: String,        // "12-05 — 12-07"
    val chainText: String,       // "芜湖 → 长沙 → 常德 → 马鞍山"
    val goodsText: String,       // "大米 · 棉花"
    val freightText: String,     // "8,600.00"，不带 ¥，符号由界面决定
    val profitText: String,      // "3,240.00"
    val profitNegative: Boolean, // 亏钱时界面标红
    val statusText: String,      // "在途" / "已结束"
    val running: Boolean,        // 在途时显示小圆点
    val segmentText: String      // "4 段"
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

    // 只挑填了货名的段，放空的段本来就没货名
    val goods = segments
        .filter { it.cargoName.isNotBlank() }
        .joinToString(" · ") { it.cargoName }

    // v5 起不再统计空驶段数，只报总段数
    val segmentText = "${segments.size} 段"

    return TripListItem(
        id = trip.id,
        dateText = dateText,
        chainText = routeChain(segments),
        goodsText = goods,
        freightText = money.freight.plain(),
        profitText = money.grossProfit.plain(),
        profitNegative = money.grossProfit.isNegative,
        statusText = trip.status.label,
        running = trip.status == TripStatus.RUNNING,
        segmentText = segmentText
    )
}

/**
 * 把分段拼成一条路线串：芜湖 → 长沙 → 常德 → 马鞍山 → 芜湖
 *
 * 【去重逻辑】
 * 第 1 段是「芜湖→长沙」，第 2 段是「长沙→常德」，
 * 如果老老实实每段都拼两边，会变成「芜湖 → 长沙 → 长沙 → 常德」。
 * 所以只有当新地点和 places 里最后一个不同时才加入。
 *
 * 【为什么这函数是顶层函数而不是 TripWithDetails 的方法】
 * 它只需要 List<TripSegment>，不需要整趟数据。
 * 这样详情页、编辑页预览都能直接复用。
 */
fun routeChain(segments: List<TripSegment>): String {
    val places = mutableListOf<String>()
    for (segment in segments) {
        val from = segment.fromPlace.trim()
        val to = segment.toPlace.trim()
        if (from.isNotEmpty() && places.lastOrNull() != from) places.add(from)
        if (to.isNotEmpty() && places.lastOrNull() != to) places.add(to)
    }
    return if (places.isEmpty()) "未填路线" else places.joinToString(" → ")
}