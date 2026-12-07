package cn.yitang.tripbook.ui.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cn.yitang.tripbook.core.Money
import cn.yitang.tripbook.data.local.model.TripWithDetails
import cn.yitang.tripbook.data.repository.TripRepository
import cn.yitang.tripbook.domain.ProfitCalculator
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate
import javax.inject.Inject

/** 月份切换条上的一个选项。key = "2026-12"，「全部」用 [ALL] */
data class PeriodOption(val key: String, val label: String)

/** 一条路线在这个周期里的合计 */
data class RouteStats(
    val route: String,
    val segmentCount: Int,
    val freight: Money,
    /** 平均每段（同一条线跑一次大概能挣多少运费） */
    val averageFreight: Money
)

data class StatsUiState(
    val loading: Boolean = true,
    /** 一条记录都没有：这时候整页只有一个空状态，连月份条都不显示 */
    val empty: Boolean = false,
    val periods: List<PeriodOption> = emptyList(),
    val selectedIndex: Int = 0,
    val tripCount: Int = 0,
    val freight: Money = Money.ZERO,
    val profit: Money = Money.ZERO,
    val averageProfit: Money = Money.ZERO,
    val unreceived: Money = Money.ZERO,
    val routes: List<RouteStats> = emptyList()
) {
    // 月份列表是降序的（最新在前），所以「更早」是往后走一格，「更晚」是往前一格
    val canGoEarlier: Boolean get() = selectedIndex < periods.lastIndex
    val canGoLater: Boolean get() = selectedIndex > 0
    val periodLabel: String get() = periods.getOrNull(selectedIndex)?.label.orEmpty()
    val profitNegative: Boolean get() = profit.isNegative
}

private const val ALL = "ALL"

/**
 * ============ 统计页 ============
 *
 * 【为什么在内存里算，不加 SQL 聚合】
 * 数据量是一年几百趟、上千段，全部读进内存再聚合，一次也就几毫秒。
 * 写 SQL 得给「按月、按路线、按货物」各来一条 GROUP BY，还得跟
 * `ProfitCalculator` 的口径对齐——那边一改这边就悄悄错了。
 * 现在只复用 `observeTrips()` 一个数据源 + 同一个 ProfitCalculator，
 * 统计页上的数字和详情页上的毛利不可能不一致。
 *
 * 【为什么默认停在「最新有数据的那个月」，而不是「本月」】
 * 月初打开 App 时本月还是空的，一进来看到满屏 0，会以为统计坏了。
 * 停在有数据的那月，第一眼就有内容；想切到别的月用左右箭头。
 *
 * 【「全部」为什么放在月份列表末尾】
 * 它是个总计，不是一个月，放在月份序列的前面会打断「往前翻月份」的手感。
 */
@HiltViewModel
class StatsViewModel @Inject constructor(
    repository: TripRepository
) : ViewModel() {

    /** null = 还没手动切过，用「最新有数据的月」；"ALL" = 全部 */
    private val selectedKey = MutableStateFlow<String?>(null)

    val state: StateFlow<StatsUiState> =
        combine(repository.observeTrips(), selectedKey) { trips, key ->
            build(trips, key)
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = StatsUiState()
        )

    fun earlier() = shift(+1)

    fun later() = shift(-1)

    private fun shift(delta: Int) {
        val s = state.value
        if (s.periods.isEmpty()) return
        val target = (s.selectedIndex + delta).coerceIn(0, s.periods.lastIndex)
        if (target == s.selectedIndex) return
        selectedKey.value = s.periods[target].key
    }

    private fun build(trips: List<TripWithDetails>, key: String?): StatsUiState {
        // 月份列表从数据里长出来：没记过账的月份不该出现在切换条上
        val monthKeys = trips.map { it.trip.departDate.monthKey() }.distinct().sortedDescending()
        if (monthKeys.isEmpty()) {
            return StatsUiState(loading = false, empty = true)
        }

        val periods = monthKeys.map { PeriodOption(key = it, label = it.monthLabel()) } +
            PeriodOption(key = ALL, label = "全部")
        val index = periods.indexOfFirst { it.key == key }.let { if (it >= 0) it else 0 }
        val period = periods[index]

        val inPeriod = if (period.key == ALL) {
            trips
        } else {
            trips.filter { it.trip.departDate.monthKey() == period.key }
        }

        // 逐趟算钱，再相加——不自己另写一套求和，口径永远和详情页一致
        val moneys = inPeriod.map { ProfitCalculator.compute(it.segments, it.expenses) }
        val freight = moneys.fold(Money.ZERO) { acc, m -> acc + m.freight }
        val profit = moneys.fold(Money.ZERO) { acc, m -> acc + m.grossProfit }
        val unreceived = moneys.fold(Money.ZERO) { acc, m -> acc + m.unreceivedFreight }
        val tripCount = inPeriod.size
        // 平均每趟用四舍五入到分，免得 14,000.1 / 3 显示成 4,666.7（少了那一分）
        val averageProfit = if (tripCount > 0) {
            Money(Math.round(profit.cents.toDouble() / tripCount))
        } else {
            Money.ZERO
        }

        // 路线排行：按「装货地 → 卸货地」把段归堆。
        // 没填起终点的段跳过——那多半是还没填完的草稿段，算进路线排行只会多一行「 → 」
        val routes = inPeriod
            .flatMap { it.segments }
            .filter { it.fromPlace.isNotBlank() && it.toPlace.isNotBlank() }
            .groupBy { "${it.fromPlace} → ${it.toPlace}" }
            .map { (route, segments) ->
                val sum = segments.sumOf { it.freightCents }
                RouteStats(
                    route = route,
                    segmentCount = segments.size,
                    freight = Money(sum),
                    averageFreight = Money(sum / segments.size)
                )
            }
            .sortedByDescending { it.freight.cents }
            .take(8)

        return StatsUiState(
            loading = false,
            empty = false,
            periods = periods,
            selectedIndex = index,
            tripCount = tripCount,
            freight = freight,
            profit = profit,
            averageProfit = averageProfit,
            unreceived = unreceived,
            routes = routes
        )
    }
}

/** "2026-12"，同时用来分组和排序（字典序正好等于时间序） */
private fun LocalDate.monthKey(): String = "%04d-%02d".format(year, monthValue)

private fun String.monthLabel(): String {
    val parts = split("-")
    return if (parts.size == 2) "${parts[0]}年${parts[1].toInt()}月" else this
}