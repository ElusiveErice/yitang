package cn.yitang.tripbook.ui.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.yitang.tripbook.core.Money
import cn.yitang.tripbook.ui.trip.statusColors
import java.util.Locale
import kotlin.math.abs

/**
 * 统计页。
 *
 * 【只回答三个问题】
 * 「这一年一共挣了多少」→ 汇总卡；「哪几个月跑起来了」→ 月度毛利图；
 * 「一年跑多少趟、忙闲是怎么分布的」→ 每月趟数图。
 *
 * 【图表为什么是柱状】
 * 十二根柱子并排，谁高谁低一眼就分出来，不需要看坐标轴。折线适合看连续变化的曲线，
 * 而卡车一个月跑几趟、月份之间本来就断断续续，连成线反而制造出「中间一直在变化」的错觉。
 * 毛利图画毛利而不是运费：运费高但油费更高，那趟是白跑，柱子的高度应该等于真正落进兜里的钱。
 *
 * 【年份为什么用左右箭头切，不用下拉菜单】
 * 下拉要「点开 → 找 → 点」，三步；箭头一步一个方向，而且不会误点到别的年份。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatsScreen(
    viewModel: StatsViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("统计") },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        contentWindowInsets = WindowInsets(0, 0, 0, 0)
    ) { padding ->
        when {
            state.loading -> Box(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }

            state.empty -> Box(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "还没有数据",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            else -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                PeriodSwitcher(
                    label = state.periodLabel,
                    canGoEarlier = state.canGoEarlier,
                    canGoLater = state.canGoLater,
                    onEarlier = viewModel::earlier,
                    onLater = viewModel::later
                )
                SummaryCard(state)
                MonthlyChart(
                    title = "按月毛利",
                    months = state.months,
                    value = { it.profit.cents },
                    barColor = { bar ->
                        val sc = statusColors()
                        when {
                            bar.profit.cents < 0L -> sc.unreceivedText
                            bar.profit.cents == 0L -> MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                            else -> sc.receivedText
                        }
                    },
                    // 十二根柱子都标金额会挤成一排小字；只给最高的那根标一个参照
                    topLabel = { bar ->
                        val peak = state.months.maxByOrNull { abs(it.profit.cents) }
                        if (bar === peak && bar.profit.cents != 0L) bar.profit.tenThousand() else ""
                    }
                )
                MonthlyChart(
                    title = "每月趟数",
                    months = state.months,
                    value = { it.tripCount.toLong() },
                    barColor = { bar ->
                        if (bar.tripCount == 0) {
                            MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                        } else {
                            MaterialTheme.colorScheme.primary
                        }
                    },
                    // 趟数最多两位数，每根都标得下
                    topLabel = { bar -> if (bar.tripCount == 0) "" else bar.tripCount.toString() }
                )
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}

/** 月份切换条：‹ 2026年12月 › */
@Composable
private fun PeriodSwitcher(
    label: String,
    canGoEarlier: Boolean,
    canGoLater: Boolean,
    onEarlier: () -> Unit,
    onLater: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        IconButton(onClick = onEarlier, enabled = canGoEarlier) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                contentDescription = "更早",
                // 到头了变淡：让用户看出「不是没反应，是没有了」
                tint = if (canGoEarlier) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.outline
                }
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            // 定个最小宽度，「2026年12月」和「全部」切换时标题不会左右跳
            modifier = Modifier.widthIn(min = 132.dp)
        )
        IconButton(onClick = onLater, enabled = canGoLater) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = "更晚",
                tint = if (canGoLater) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.outline
                }
            )
        }
    }
}

@Composable
private fun SummaryCard(state: StatsUiState) {
    val sc = statusColors()
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "毛利",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.weight(1f))
                // 「平均每趟」放在毛利旁边，而不是下面单开一行：
                // 「总共挣多少」和「平均每趟挣多少」本来就是一对
                Text(
                    text = "平均每趟 ${state.averageProfit.symbol()}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = state.profit.symbol(),
                style = MaterialTheme.typography.headlineMedium,
                // 亏钱用红、挣钱用绿，和列表页的毛利同一个口径
                color = if (state.profitNegative) sc.unreceivedText else sc.receivedText
            )

            Spacer(modifier = Modifier.height(14.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            Spacer(modifier = Modifier.height(12.dp))

            Row {
                StatCell(
                    label = "趟数",
                    value = state.tripCount.toString(),
                    modifier = Modifier.weight(1f)
                )
                StatCell(
                    label = "运费",
                    value = state.freight.symbol(),
                    modifier = Modifier.weight(1f)
                )
                StatCell(
                    label = "未收",
                    value = state.unreceived.symbol(),
                    // 还有钱没到就标红，收齐了用普通字色——这里不需要表扬绿色
                    valueColor = if (state.unreceived.cents > 0L) {
                        sc.unreceivedText
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun StatCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: Color = MaterialTheme.colorScheme.onSurface
) {
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * 一张 12 根柱子的月度图。毛利和趟数共用这一套：差别只在取值、配色和柱顶文字，
 * 写两份 inevitably 会有一份忘了改（比如柱宽或间距），两张图看着就不一样了。
 *
 * 【为什么不画坐标轴和网格线】
 * 十二根柱子本身就是刻度，谁高谁低一眼看得出来；加一套网格线只会让屏幕更花。
 * 具体数字由柱顶文字和上面的汇总卡负责。
 *
 * 【为什么按「本窗口内绝对值最大的那根」缩放，而不是固定档位】
 * 一趟的毛利几千到一两万都有，趟数则是 0 到七八趟，两套量级差得远。
 * 各自按自己的峰值缩放，差异永远看得见。
 */
@Composable
private fun MonthlyChart(
    title: String,
    months: List<MonthBar>,
    value: (MonthBar) -> Long,
    barColor: @Composable (MonthBar) -> Color,
    topLabel: @Composable (MonthBar) -> String
) {
    if (months.isEmpty()) return
    // 88dp 是试出来的：再高，两张图加汇总卡就超出一屏，父亲得先滑一下才看得全
    val maxBar = 88.dp
    val maxAbs = months.maxOfOrNull { abs(value(it)) } ?: 0L

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 14.dp)) {
            Text(text = title, style = MaterialTheme.typography.titleSmall)
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                // 十二根柱子，间隙只能给 4dp，再宽每根就不到 20dp 了
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                months.forEach { bar ->
                    val fraction = if (maxAbs == 0L) {
                        0f
                    } else {
                        abs(value(bar)).toFloat() / maxAbs.toFloat()
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = topLabel(bar),
                            style = MaterialTheme.typography.bodySmall,
                            fontSize = 10.sp,
                            maxLines = 1,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(3.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                // 没跑的月份留 2dp 一条淡线，证明「这个月是空的」而不是「这块没画」
                                .height((maxBar * fraction).coerceAtLeast(2.dp))
                                .background(
                                    color = barColor(bar),
                                    shape = RoundedCornerShape(3.dp)
                                )
                        )
                        Spacer(modifier = Modifier.height(5.dp))
                        Text(
                            text = bar.label,
                            style = MaterialTheme.typography.bodySmall,
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

/** 柱子顶上那点空隙不够放「¥16,750.1」，上一万就写成「1.7万」 */
private fun Money.tenThousand(): String {
    val absCents = if (cents < 0) -cents else cents
    if (absCents < 1_000_000L) return symbol()  // 不到一万，原样显示更精确
    val wan = absCents / 1_000_000.0
    val body = if (wan >= 100) {
        String.format(Locale.CHINA, "%.0f", wan)
    } else {
        String.format(Locale.CHINA, "%.1f", wan).removeSuffix(".0")
    }
    return (if (cents < 0) "-" else "") + body + "万"
}