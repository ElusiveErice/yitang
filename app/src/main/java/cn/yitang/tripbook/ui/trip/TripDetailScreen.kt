package cn.yitang.tripbook.ui.trip

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.yitang.tripbook.core.Money
import cn.yitang.tripbook.core.cnFull
import cn.yitang.tripbook.data.local.entity.Expense
import cn.yitang.tripbook.data.local.entity.TripSegment
import cn.yitang.tripbook.ui.theme.Green700
import cn.yitang.tripbook.ui.theme.Red700

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TripDetailScreen(
    tripId: Long,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    viewModel: TripDetailViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var askDelete by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("这一趟") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    IconButton(onClick = onEdit) {
                        Icon(Icons.Filled.Edit, contentDescription = "修改")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { padding ->
        val detail = state.detail
        when {
            state.loading -> Box(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }

            detail == null -> Box(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center
            ) {
                Text("这一趟找不到了", style = MaterialTheme.typography.titleMedium)
            }

            else -> {
                val segments = detail.orderedSegments()
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(padding),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        HeaderCard(
                            dateText = buildString {
                                append(detail.trip.departDate.cnFull())
                                detail.trip.returnDate?.let {
                                    append("  →  ").append(it.cnFull())
                                }
                            },
                            chain = routeChain(segments),
                            statusLabel = detail.trip.status.label
                        )
                    }

                    item {
                        state.money?.let { money ->
                            MoneyCard(
                                freightText = money.freight.symbol(),
                                infoFeeText = money.infoFee.symbol(),
                                costText = money.directCost.symbol(),
                                profitText = money.grossProfit.symbol(),
                                profitNegative = money.grossProfit.isNegative,
                                segmentText = "共 ${money.segmentCount} 段"
                            )
                        }
                    }

                    item {
                        Text("运输分段", style = MaterialTheme.typography.titleMedium)
                    }

                    if (segments.isEmpty()) {
                        item { HintText("这一趟还没填分段") }
                    } else {
                        /**
                         * key 必须带前缀：分段和支出在同一个 LazyColumn 里，
                         * 两张表的自增 id 各自从 1 开始，很容易撞成同一个值。
                         */
                        items(
                            count = segments.size,
                            key = { index -> "seg-${segments[index].id}" }
                        ) { index ->
                            SegmentRowView(index = index, segment = segments[index])
                        }
                    }

                    item {
                        Text("本趟支出", style = MaterialTheme.typography.titleMedium)
                    }

                    if (detail.expenses.isEmpty()) {
                        item { HintText("还没记支出") }
                    } else {
                        items(
                            count = detail.expenses.size,
                            key = { index -> "exp-${detail.expenses[index].id}" }
                        ) { index ->
                            ExpenseRowView(expense = detail.expenses[index])
                        }
                    }

                    item {
                        Spacer(modifier = Modifier.width(1.dp))
                        TextButton(onClick = { askDelete = true }) {
                            Text("删除这一趟", color = Red700)
                        }
                    }
                }
            }
        }
    }

    if (askDelete) {
        AlertDialog(
            onDismissRequest = { askDelete = false },
            title = { Text("删除这一趟？") },
            text = { Text("删掉后不再显示在列表里，账目记录会保留。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        askDelete = false
                        viewModel.delete(onDeleted = onBack)
                    }
                ) {
                    Text("删除", color = Red700)
                }
            },
            dismissButton = {
                TextButton(onClick = { askDelete = false }) {
                    Text("算了")
                }
            }
        )
    }
}

@Composable
private fun HeaderCard(
    dateText: String,
    chain: String,
    statusLabel: String
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(text = dateText, style = MaterialTheme.typography.titleSmall)
                Spacer(modifier = Modifier.weight(1f))
                Text(
                    text = statusLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Text(
                text = chain,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
            }
    }
}

@Composable
private fun MoneyCard(
    freightText: String,
    infoFeeText: String,
    costText: String,
    profitText: String,
    profitNegative: Boolean,
    segmentText: String
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            AmountLine("运费合计", freightText)
            AmountLine("信息费", infoFeeText)
            AmountLine("本趟支出", costText)
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("毛利", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.weight(1f))
                Text(
                    text = profitText,
                    style = MaterialTheme.typography.titleLarge,
                    color = if (profitNegative) Red700 else Green700
                )
            }
            Text(
                text = segmentText + "  ·  毛利 = 运费 − 信息费 − 本趟支出",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun AmountLine(label: String, value: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.weight(1f))
        Text(text = value, style = MaterialTheme.typography.titleSmall)
    }
}

@Composable
private fun SegmentRowView(index: Int, segment: TripSegment) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${index + 1}",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = buildString {
                        append(segment.fromPlace.ifBlank { "—" })
                        append(" → ")
                        append(segment.toPlace.ifBlank { "—" })
                    },
                    style = MaterialTheme.typography.bodyLarge
                )
                val sub = buildString {
                    if (segment.cargoName.isNotBlank()) append(segment.cargoName)
                }
                if (sub.isNotEmpty()) {
                    Text(
                        text = sub,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            // 没运费的段不显示金额，避免一排 ¥0.00 干扰阅读
            if (segment.freightCents > 0L) {
                Text(
                    text = Money(segment.freightCents).symbol(),
                    style = MaterialTheme.typography.titleSmall
                )
            }
        }
    }
}

@Composable
private fun ExpenseRowView(expense: Expense) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = expense.category.label, style = MaterialTheme.typography.bodyLarge)
            }
            Text(
                text = Money(expense.amountCents).symbol(),
                style = MaterialTheme.typography.titleSmall
            )
        }
    }
}

@Composable
private fun HintText(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}