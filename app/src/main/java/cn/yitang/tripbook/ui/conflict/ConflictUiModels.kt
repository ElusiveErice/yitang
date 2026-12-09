package cn.yitang.tripbook.ui.conflict

import cn.yitang.tripbook.core.Money
import cn.yitang.tripbook.core.cnShort
import cn.yitang.tripbook.data.repository.ConflictRepository
import cn.yitang.tripbook.domain.ProfitCalculator
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 冲突卡片上的一边（一条趟）。
 *
 * 【为什么全是字符串】
 * 和其他界面模型同一个理由：Composable 里不该出现 Money(...).plain()、
 * cnShort()、ProfitCalculator.compute(...) 这些东西，界面只管排版。
 */
data class ConflictSideUi(
    val uuid: String,
    /** "12-09" 或 "12-02 — 12-04" */
    val dateText: String,
    /** "1 段" */
    val segmentText: String,
    /** "1,200"，不带 ¥ */
    val freightText: String,
    val profitText: String,
    /** 第一段的 "芜湖 → 长沙"，没填就空串 */
    val routeText: String,
    /** "张三" / "另一台手机" / "老版本记的" */
    val deviceLabel: String,
    /** "12-09 17:41"，让人认出「这是刚记的那条」 */
    val updatedText: String
)

data class ConflictGroupUi(
    val key: String,
    val first: ConflictSideUi,
    val second: ConflictSideUi
)

private val UPDATED_FORMAT = DateTimeFormatter.ofPattern("MM-dd HH:mm")

/**
 * 一组冲突 → 界面模型。
 *
 * 名字已经在 [ConflictRepository.ConflictGroup] 里翻好了，
 * 这里只负责排版。originDevice 存的是 uuid，界面上永远不出现它。
 */
fun ConflictRepository.ConflictGroup.toUi(): ConflictGroupUi = ConflictGroupUi(
    key = key,
    first = first.toSideUi(owner = firstOwner),
    second = second.toSideUi(owner = secondOwner)
)

private fun cn.yitang.tripbook.data.local.model.TripWithDetails.toSideUi(owner: String): ConflictSideUi {
    val ordered = orderedSegments()
    val money = ProfitCalculator.compute(ordered, expenses)
    val head = ordered.firstOrNull()

    return ConflictSideUi(
        uuid = trip.uuid,
        dateText = buildString {
            append(trip.departDate.cnShort())
            trip.returnDate?.let { append(" — ").append(it.cnShort()) }
        },
        segmentText = "${ordered.size} 段",
        freightText = money.freight.plain(),
        profitText = money.grossProfit.plain(),
        routeText = if (head == null || (head.fromPlace.isBlank() && head.toPlace.isBlank())) {
            ""
        } else {
            "${head.fromPlace.ifBlank { "—" }} → ${head.toPlace.ifBlank { "—" }}"
        },
        deviceLabel = owner,
        updatedText = UPDATED_FORMAT.format(
            Instant.ofEpochMilli(trip.updatedAt).atZone(ZoneId.systemDefault())
        )
    )
}
