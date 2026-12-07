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
import java.time.YearMonth
import javax.inject.Inject

/** 年份切换条上的一个选项。key = "2026"，「全部」用 [ALL] */
data class PeriodOption(val key: String, val label: String)

/** 柱状图上的一根柱子 */
data class MonthBar(
    /** 柱子底下的字，纯月份数字："1".."12"。12 根柱子一格只有二十来 dp，"1月"放不下 */
    val label: String,
    val profit: Money,
    val tripCount: Int
)

data class StatsUiState(
    val loading: Boolean = true,
    /** 一条记录都没有：这时候整页只有一个空状态，连年份条都不显示 */
    val empty: Boolean = false,
    val periods: List<PeriodOption> = emptyList(),
    val selectedIndex: Int = 0,
    val tripCount: Int = 0,
    val freight: Money = Money.ZERO,
    val profit: Money = Money.ZERO,
    val averageProfit: Money = Money.ZERO,
    val unreceived: Money = Money.ZERO,
    /** 图表窗口：固定 12 根柱子，从左到右时间递增 */
    val months: List<MonthBar> = emptyList()
) {
    // 年份列表是降序的（最新在前），所以「更早」是往后走一格，「更晚」是往前一格
    val canGoEarlier: Boolean get() = selectedIndex < periods.lastIndex
    val canGoLater: Boolean get() = selectedIndex > 0
    val periodLabel: String get() = periods.getOrNull(selectedIndex)?.label.orEmpty()
    val profitNegative: Boolean get() = profit.isNegative
}

private const val ALL = "ALL"

/**
 * ============ 统计页 ============
 *
 * 【为什么按年，不按月】
 * 「这个月挣多少」在详情页和列表页都看得到，进统计页是为了看一年的节奏：
 * 哪几个月跑得多、哪几个月空着、今年比去年怎么样。按月切的话，
 * 一年要点十二次箭头才看得全，而且每次只有孤零零一个数字。
 *
 * 【为什么在内存里算，不加 SQL 聚合】
 * 数据量是一年几百趟、上千段，全部读进内存再聚合，一次也就几毫秒。
 * 写 SQL 得给「按年、按月」各来一条 GROUP BY，还得跟
 * `ProfitCalculator` 的口径对齐——那边一改这边就悄悄错了。
 * 现在只复用 `observeTrips()` 一个数据源 + 同一个 ProfitCalculator，
 * 统计页上的数字和详情页上的毛利不可能不一致。
 *
 * 【为什么默认停在「最新有数据的那个年」，而不是今年】
 * 跨年那几天打开 App 时今年还是空的，一进来看到满屏 0，会以为统计坏了。
 *
 * 【「全部」为什么放在年份列表末尾】
 * 它是个总计，不是某一年，放在年份序列前面会打断「往前翻」的手感。
 */
@HiltViewModel
class StatsViewModel @Inject constructor(
    repository: TripRepository
) : ViewModel() {

    /** null = 还没手动切过，用「最新有数据的年」；"ALL" = 全部 */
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
        // 年份列表从数据里长出来：没记过账的年份不该出现在切换条上
        val years = trips.map { it.trip.departDate.year.toString() }.distinct().sortedDescending()
        if (years.isEmpty()) {
            return StatsUiState(loading = false, empty = true)
        }

        val periods = years.map { PeriodOption(key = it, label = "${it}年") } +
            PeriodOption(key = ALL, label = "全部")
        val index = periods.indexOfFirst { it.key == key }.let { if (it >= 0) it else 0 }
        val period = periods[index]

        val inPeriod = if (period.key == ALL) {
            trips
        } else {
            trips.filter { it.trip.departDate.year.toString() == period.key }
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

        // 图表永远是 12 根柱子。
        // 选了某年 → 就是这个年的 1–12 月，没跑的月份留一根扁柱子；
        // 选「全部」→ 最近 12 个月（以最新一趟所在月为终点往回数），因为全部没有「年初」可对齐。
        val byMonth = trips.groupBy { it.trip.departDate.monthKey() }
        val window: List<YearMonth> = if (period.key == ALL) {
            val end = YearMonth.from(trips.maxOf { it.trip.departDate })
            (11 downTo 0).map { end.minusMonths(it.toLong()) }
        } else {
            val year = period.key.toInt()
            (1..12).map { YearMonth.of(year, it) }
        }
        val months = window.map { ym ->
            val monthTrips = byMonth[ym.monthKey()].orEmpty()
            MonthBar(
                label = ym.monthValue.toString(),
                profit = monthTrips
                    .map { ProfitCalculator.compute(it.segments, it.expenses) }
                    .fold(Money.ZERO) { acc, m -> acc + m.grossProfit },
                tripCount = monthTrips.size
            )
        }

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
            months = months
        )
    }
}

/** "2026-12"，同时用来分组和排序（字典序正好等于时间序） */
private fun LocalDate.monthKey(): String = "%04d-%02d".format(year, monthValue)

/** 同上，给 [YearMonth] 也来一份，图表窗口是按年月推的 */
private fun YearMonth.monthKey(): String = "%04d-%02d".format(year, monthValue)