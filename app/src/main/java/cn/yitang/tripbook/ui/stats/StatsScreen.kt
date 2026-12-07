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

/**
 * 统计页。
 *
 * 【只回答三个问题】
 * 「这个月挣了多少」→ 汇总卡；「最近几个月是在往上还是往下走」→ 按月图；
 * 「往哪儿跑挣得多」→ 目的地排行。
 *
 * 【图表为什么是柱状，而且是给毛利】
 * 六根柱子并排，谁高谁低一眼就分出来，不需要看坐标轴。折线适合看连续变化的曲线，
 * 而卡车一个月跑几趟、月份之间本来就断断续续，连成线反而制造出「中间一直在变化」的错觉。
 * 画毛利不画运费：运费高但油费更高，那趟是白跑，柱子的高度应该等于真正落进兜里的钱。
 *
 * 【月份为什么用左右箭头切，不用下拉菜单】
 * 下拉要「点开 → 找 → 点」，三步；箭头一步一个方向，而且不会误点到别的月份。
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
                    months = state.months,
                    selectedKey = state.selectedKey,
                    onSelect = viewModel::selectMonth
                )
                DestinationsCard(state.destinations)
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

@Composable
private fun DestinationsCard(items: List<DestinationStats>) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column {
            Row(
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(text = "目的地", style = MaterialTheme.typography.titleSmall)
            }

            if (items.isEmpty()) {
                Text(
                    text = "没有运输记录",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                )
            } else {
                items.forEachIndexed { index, item ->
                    if (index > 0) {
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outline,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )
                    }
                    DestinationRow(item)
                }
            }
        }
    }
}

@Composable
private fun DestinationRow(item: DestinationStats) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.place,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${item.segmentCount} 段",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = item.freight.symbol(),
                style = MaterialTheme.typography.titleSmall
            )
            Text(
                text = "平均 ${item.averageFreight.symbol()}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * 按月毛利柱状图。
 *
 * 【为什么柱子之间不画间隔线、不写坐标轴】
 * 六根柱子本身就是刻度，加一套网格线只会让屏幕更花；
 * 真正在意精度的人会点一下柱子看上方那张卡里的准确数字。
 *
 * 【为什么比例按「绝对值最大的月」缩放，而不是从 0 开始按某个固定档位】
 * 一趟的毛利几千到一两万都有，固定档位常常一半的柱子贴顶、一半贴底。
 * 按当前这几个月里的最大值缩放，差异永远看得见。
 */
@Composable
private fun MonthlyChart(
    months: List<MonthBar>,
    selectedKey: String,
    onSelect: (String) -> Unit
) {
    if (months.isEmpty()) return
    val sc = statusColors()
    val maxBar = 108.dp

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 16.dp)) {
            Text(text = "按月毛利", style = MaterialTheme.typography.titleSmall)
            Spacer(modifier = Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                months.forEach { m ->
                    val selected = m.key == selectedKey
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            // 点柱子直接切到那个月，省得再用左右箭头一格一格挪
                            .clickable { onSelect(m.key) },
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        // 只给当前这根柱子标金额：六根都标会挤成一排小字，反而看不清
                        Text(
                            text = if (selected) m.profit.tenThousand() else "",
                            style = MaterialTheme.typography.bodySmall,
                            fontSize = 10.sp,
                            maxLines = 1,
                            color = if (m.profit.isNegative) {
                                sc.unreceivedText
                            } else {
                                sc.receivedText
                            }
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Box(
                            modifier = Modifier
                                // 限个宽度：真实数据往往只有一两个月，不限宽的话一根柱子会撑满整张卡
                                .widthIn(max = 56.dp)
                                .fillMaxWidth()
                                .height((maxBar * m.fraction).coerceAtLeast(3.dp))
                                .background(
                                    color = when {
                                        m.profit.isNegative -> sc.unreceivedText
                                        selected -> sc.receivedText
                                        else -> sc.receivedText.copy(alpha = 0.35f)
                                    },
                                    shape = RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp)
                                )
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = m.label,
                            style = MaterialTheme.typography.bodySmall,
                            fontSize = 11.sp,
                            color = if (selected) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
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