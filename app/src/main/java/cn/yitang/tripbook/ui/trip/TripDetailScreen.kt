package cn.yitang.tripbook.ui.trip

import android.app.DatePickerDialog
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.yitang.tripbook.core.Cities
import cn.yitang.tripbook.core.Money
import cn.yitang.tripbook.core.cnFull
import cn.yitang.tripbook.data.local.entity.Expense
import cn.yitang.tripbook.data.local.entity.ExpenseCategory
import cn.yitang.tripbook.data.local.entity.TripSegment
import cn.yitang.tripbook.ui.theme.Green700
import cn.yitang.tripbook.ui.theme.Red700
import java.time.LocalDate

/**
 * 详情页 = 整个 App 唯一的编辑界面。
 *
 * ============ 结构 ============
 *
 *   Scaffold
 *   ├── topBar        返回 + 标题
 *   ├── snackbarHost  校验提示（「回家日期不能早于出发日期」这类）
 *   └── LazyColumn
 *       ├── 日期卡      出发 / 回家两行，点一下弹系统日历，选完立刻落库
 *       ├── 账目卡      运费 / 信息费 / 支出 / 毛利
 *       ├── 运输分段    每一段可点 → 弹窗改；标题行右边「加一段」
 *       ├── 本趟支出    每一笔可点 → 弹窗改；标题行右边「记一笔」
 *       └── 删除这一趟
 *
 * ============ 为什么要「即时保存」，没有底部保存按钮 ============
 * 用户是司机，通常站在车边、加油站、卸货点，一次只干一件事：
 * 要么改个日期，要么补一段运费，要么记一笔加油。
 * 所以每个动作都是「弹出来 → 填 → 保存」，保存完立即生效。
 * 没有「整趟编辑中」这个状态，也就不需要「放弃修改」。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TripDetailScreen(
    tripId: Long,
    onBack: () -> Unit,
    viewModel: TripDetailViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var askDeleteTrip by remember { mutableStateOf(false) }
    var askDeleteSegment by remember { mutableStateOf(false) }
    var askDeleteExpense by remember { mutableStateOf(false) }

    // 一次性提示：显示完立刻清空，否则同样的错误第二次不会再弹
    LaunchedEffect(state.message) {
        val message = state.message
        if (message != null) {
            snackbarHostState.showSnackbar(message)
            viewModel.dismissMessage()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("这一趟") },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            // 一点都没填就退出的话，把这条空记录一起清掉
                            viewModel.discardIfEmpty()
                            onBack()
                        }
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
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
                        DateCard(
                            departDate = detail.trip.departDate,
                            returnDate = detail.trip.returnDate,
                            statusLabel = detail.trip.status.label,
                            onDepartPick = viewModel::onDepartDateChange,
                            onReturnPick = viewModel::onReturnDateChange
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
                        SectionHeader(
                            title = "运输分段",
                            hint = if (segments.isEmpty()) "还没填，从哪装到哪卸各记一段" else "点某一段可以改",
                            actionText = "加一段",
                            onAction = { viewModel.openSegmentDialog(null) }
                        )
                    }

                    if (segments.isEmpty()) {
                        item { EmptyHint("这一趟还没填分段") }
                    } else {
                        /**
                         * key 必须带前缀：分段和支出在同一个 LazyColumn 里，
                         * 两张表的自增 id 各自从 1 开始，很容易撞成同一个值，
                         * 撞了就是 IllegalArgumentException: Key "0" was already used。
                         */
                        items(
                            count = segments.size,
                            key = { index -> "seg-${segments[index].id}" }
                        ) { index ->
                            SegmentRowView(
                                index = index,
                                segment = segments[index],
                                onClick = { viewModel.openSegmentDialog(segments[index]) }
                            )
                        }
                    }

                    item {
                        SectionHeader(
                            title = "本趟支出",
                            hint = if (detail.expenses.isEmpty()) "加油、维修、过路费、装卸费、罚款" else "点某一笔可以改",
                            actionText = "记一笔",
                            onAction = { viewModel.openExpenseDialog(null) }
                        )
                    }

                    if (detail.expenses.isEmpty()) {
                        item { EmptyHint("还没记支出") }
                    } else {
                        items(
                            count = detail.expenses.size,
                            key = { index -> "exp-${detail.expenses[index].id}" }
                        ) { index ->
                            ExpenseRowView(
                                expense = detail.expenses[index],
                                onClick = { viewModel.openExpenseDialog(detail.expenses[index]) }
                            )
                        }
                    }

                    item {
                        Spacer(modifier = Modifier.height(8.dp))
                        TextButton(onClick = { askDeleteTrip = true }) {
                            Text("删除这一趟", color = Red700)
                        }
                    }
                }
            }
        }
    }

    // ---------- 城市选择器（盖在最上层，选完回到分段弹窗） ----------

    val cityTarget = state.cityPickTarget
    if (cityTarget != null) {
        CityPickerDialog(
            title = if (cityTarget == CityTarget.FROM) "从哪里装货" else "卸到哪里",
            recent = state.recentCities,
            onPick = viewModel::onCityPicked,
            onDismiss = viewModel::closeCityPicker
        )
    } else {
        state.segmentDialog?.let { dialog ->
            SegmentDialogContent(
                dialog = dialog,
                recentCargos = state.recentCargos,
                onChange = viewModel::updateSegmentDialog,
                onFreightChange = viewModel::onSegmentFreightChange,
                onInfoFeeChange = viewModel::onSegmentInfoFeeChange,
                onOpenCityPicker = viewModel::openCityPicker,
                onSave = viewModel::saveSegmentDialog,
                onDismiss = viewModel::closeSegmentDialog,
                onAskDelete = { askDeleteSegment = true }
            )
        }
    }

    if (askDeleteSegment) {
        ConfirmDialog(
            title = "删掉这一段？",
            text = "这一段的路线、货物、运费都会一起删掉，没法恢复。",
            onConfirm = {
                askDeleteSegment = false
                viewModel.deleteSegmentInDialog()
            },
            onDismiss = { askDeleteSegment = false }
        )
    }

    state.expenseDialog?.let { dialog ->
        ExpenseDialogContent(
            dialog = dialog,
            onChange = viewModel::updateExpenseDialog,
            onAmountChange = viewModel::onExpenseAmountChange,
            onSave = viewModel::saveExpenseDialog,
            onDismiss = viewModel::closeExpenseDialog,
            onAskDelete = { askDeleteExpense = true }
        )
    }

    if (askDeleteExpense) {
        ConfirmDialog(
            title = "删掉这一笔？",
            text = "删掉之后这一笔不计入本趟支出。",
            onConfirm = {
                askDeleteExpense = false
                viewModel.deleteExpenseInDialog()
            },
            onDismiss = { askDeleteExpense = false }
        )
    }

    if (askDeleteTrip) {
        ConfirmDialog(
            title = "删除这一趟？",
            text = "删掉后不再显示在列表里，账目记录会保留。",
            onConfirm = {
                askDeleteTrip = false
                viewModel.delete(onDeleted = onBack)
            },
            onDismiss = { askDeleteTrip = false }
        )
    }
}

// ---------- 日期卡 ----------

@Composable
private fun DateCard(
    departDate: LocalDate,
    returnDate: LocalDate?,
    statusLabel: String,
    onDepartPick: (LocalDate) -> Unit,
    onReturnPick: (LocalDate?) -> Unit
) {
    val context = LocalContext.current
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            DateRow(
                label = "出车",
                value = departDate.cnFull(),
                onClick = { openDatePicker(context, departDate, onDepartPick) }
            )

            DateRow(
                label = "回家",
                value = returnDate?.cnFull() ?: "还没回来",
                faded = returnDate == null,
                onClick = {
                    openDatePicker(context, returnDate ?: departDate, onReturnPick)
                },
                trailing = {
                    if (returnDate == null) {
                        // 回来了，一键填今天，不用翻日历
                        TextButton(onClick = { onReturnPick(LocalDate.now()) }) { Text("今天") }
                    } else {
                        TextButton(onClick = { onReturnPick(null) }) { Text("清除") }
                    }
                }
            )

            Text(
                text = if (returnDate == null) {
                    "没填回家日期 → 这趟算「$statusLabel」"
                } else {
                    "填了回家日期 → 这趟算「$statusLabel」"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }
    }
}

@Composable
private fun DateRow(
    label: String,
    value: String,
    onClick: () -> Unit,
    faded: Boolean = false,
    trailing: @Composable (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(44.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyLarge,
            color = if (faded) {
                MaterialTheme.colorScheme.onSurfaceVariant
            } else {
                MaterialTheme.colorScheme.onSurface
            },
            modifier = Modifier.weight(1f)
        )
        if (trailing != null) {
            trailing()
        } else {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = "改日期",
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

// ---------- 账目卡 ----------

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

// ---------- 列表行 ----------

@Composable
private fun SegmentRowView(
    index: Int,
    segment: TripSegment,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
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
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (segment.cargoName.isNotBlank()) {
                    Text(
                        text = segment.cargoName,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            // 没运费的段不显示金额，避免一排 ¥0 干扰阅读
            if (segment.freightCents > 0L) {
                Text(
                    text = Money(segment.freightCents).symbol(),
                    style = MaterialTheme.typography.titleSmall
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ExpenseRowView(
    expense: Expense,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = expense.category.label,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = Money(expense.amountCents).symbol(),
                style = MaterialTheme.typography.titleSmall
            )
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SectionHeader(
    title: String,
    hint: String,
    actionText: String,
    onAction: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            Text(
                text = hint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        TextButton(onClick = onAction) {
            Icon(Icons.Filled.Add, contentDescription = null)
            Spacer(modifier = Modifier.width(4.dp))
            Text(actionText)
        }
    }
}

@Composable
private fun EmptyHint(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

// ---------- 通用输入框 ----------

/**
 * 弹窗里的输入框。
 *
 * 【为什么要自定义样式，不直接用默认 OutlinedTextField】
 * 本项目的 `outline` 被定义成了分隔线的浅灰（#E4E7EC），
 * OutlinedTextField 默认就用它画边框 —— 在白色弹窗上等于没有边框，
 * 用户根本不知道哪里能点、能填。
 * 所以这里显式指定：白底 + 中灰边框（onSurfaceVariant 半透明），
 * 聚焦时边框变主题蓝。底色用 surface 而不是 surfaceVariant，
 * 是为了和浅蓝色的弹窗底区分开，让框自己「浮」出来。
 */
@Composable
private fun DialogField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        shape = RoundedCornerShape(10.dp),
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = MaterialTheme.colorScheme.primary,
            unfocusedBorderColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
            focusedContainerColor = MaterialTheme.colorScheme.surface,
            unfocusedContainerColor = MaterialTheme.colorScheme.surface
        ),
        modifier = modifier.fillMaxWidth()
    )
}

/**
 * 城市选择框：长得像输入框，但点它不弹键盘，而是打开城市选择器。
 *
 * 【为什么不让用户手打】
 * 「芜湖」「芜糊」「Wuhu」都会被打出来，一路记下来全是脏数据，
 * 以后想统计「芜湖跑了多少趟」就统计不出来。
 * 城市从列表里选，永远是规范写法。
 */
@Composable
private fun CityField(
    label: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .height(58.dp)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
        )
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = value.ifBlank { "点这里选城市" },
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (value.isBlank()) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

// ---------- 分段弹窗 ----------

@Composable
private fun SegmentDialogContent(
    dialog: SegmentDialog,
    recentCargos: List<String>,
    onChange: ((SegmentDialog) -> SegmentDialog) -> Unit,
    onFreightChange: (String) -> Unit,
    onInfoFeeChange: (String) -> Unit,
    onOpenCityPicker: (CityTarget) -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
    onAskDelete: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        // 白底：默认的 surfaceContainerHigh 会掺一点主题蓝，白底更干净，也让输入框的边框更清楚
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text(if (dialog.segmentId == null) "加一段运输" else "改这一段") },
        text = {
            // 键盘弹出后可用高度会缩一半，加滚动保证「保存」永远够得着
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CityField(
                        label = "从哪装",
                        value = dialog.fromPlace,
                        onClick = { onOpenCityPicker(CityTarget.FROM) },
                        modifier = Modifier.weight(1f)
                    )
                    CityField(
                        label = "到哪卸",
                        value = dialog.toPlace,
                        onClick = { onOpenCityPicker(CityTarget.TO) },
                        modifier = Modifier.weight(1f)
                    )
                }

                DialogField(
                    value = dialog.cargoName,
                    onValueChange = { v -> onChange { it.copy(cargoName = v, error = null) } },
                    label = "货物"
                )

                // 常装的货物点一下就填，省得每次都打字
                if (recentCargos.isNotEmpty()) {
                    CargoChips(
                        cargos = recentCargos,
                        selected = dialog.cargoName,
                        onPick = { name -> onChange { it.copy(cargoName = name, error = null) } }
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DialogField(
                        value = dialog.freightText,
                        onValueChange = onFreightChange,
                        label = "运费 (元)",
                        keyboardType = KeyboardType.Decimal,
                        modifier = Modifier.weight(1f)
                    )
                    DialogField(
                        value = dialog.infoFeeText,
                        onValueChange = onInfoFeeChange,
                        label = "信息费 (元)",
                        keyboardType = KeyboardType.Decimal,
                        modifier = Modifier.weight(1f)
                    )
                }

                Text(
                    text = dialog.error ?: "放空回来的段，运费留空就行",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (dialog.error != null) {
                        Red700
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )

                if (dialog.segmentId != null) {
                    TextButton(onClick = onAskDelete) {
                        Icon(Icons.Filled.Delete, contentDescription = null, tint = Red700)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("删掉这一段", color = Red700)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onSave) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

/** 常用货物 chip 组，点一下覆盖输入框内容 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CargoChips(
    cargos: List<String>,
    selected: String,
    onPick: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = "常装的货",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            // 最多 6 个，再多弹窗会被撑很长，反而找不到下面的输入框
            cargos.take(6).forEach { cargo ->
                FilterChip(
                    selected = cargo == selected,
                    onClick = { onPick(cargo) },
                    label = { Text(cargo) }
                )
            }
        }
    }
}

// ---------- 支出弹窗 ----------

@Composable
private fun ExpenseDialogContent(
    dialog: ExpenseDialog,
    onChange: ((ExpenseDialog) -> ExpenseDialog) -> Unit,
    onAmountChange: (String) -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
    onAskDelete: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text(if (dialog.expenseId == null) "记一笔支出" else "改这一笔") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // 5 类支出，手机宽度放不下就横向滚动
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ExpenseCategory.entries.forEach { category ->
                        FilterChip(
                            selected = dialog.category == category,
                            onClick = { onChange { it.copy(category = category) } },
                            label = { Text(category.label) }
                        )
                    }
                }

                DialogField(
                    value = dialog.amountText,
                    onValueChange = onAmountChange,
                    label = "金额 (元)",
                    keyboardType = KeyboardType.Decimal
                )

                if (dialog.error != null) {
                    Text(
                        text = dialog.error,
                        style = MaterialTheme.typography.bodySmall,
                        color = Red700
                    )
                }

                if (dialog.expenseId != null) {
                    TextButton(onClick = onAskDelete) {
                        Icon(Icons.Filled.Delete, contentDescription = null, tint = Red700)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("删掉这一笔", color = Red700)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onSave) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

// ---------- 城市选择器 ----------

/**
 * 城市选择器。
 *
 * 三块内容：常用（最近选过的，一点就走）、搜索框（也接受自定义地名）、全量列表。
 * 列表限高 360dp，超出内部滚动，弹窗本身不会被撑爆。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CityPickerDialog(
    title: String,
    recent: List<String>,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val keyword = query.trim()
    val matches = remember(keyword) { Cities.search(keyword) }
    // 输入的地名在库里没有时，给一个「就用输入的这个词」的出口
    val customName = keyword.takeIf { it.isNotEmpty() && it !in matches }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (recent.isNotEmpty() && keyword.isEmpty()) {
                    Text(
                        text = "常用",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        recent.forEach { city ->
                            FilterChip(
                                selected = false,
                                onClick = { onPick(city) },
                                label = { Text(city) }
                            )
                        }
                    }
                }

                DialogField(
                    value = query,
                    onValueChange = { query = it },
                    label = "搜城市，也可以直接输入"
                )

                LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                    customName?.let { name ->
                        item(key = "custom") {
                            CityRow(text = "直接用「$name」", onClick = { onPick(name) })
                        }
                    }
                    items(count = matches.size, key = { index -> "city-${matches[index]}" }) { index ->
                        val city = matches[index]
                        CityRow(text = city, onClick = { onPick(city) })
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
private fun CityRow(text: String, onClick: () -> Unit) {
    // 高度够大，戴着手套也好点
    Text(
        text = text,
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 4.dp)
    )
}

// ---------- 确认框 ----------

@Composable
private fun ConfirmDialog(
    title: String,
    text: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text("删除", color = Red700) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("算了") }
        }
    )
}

// ---------- 日期选择 ----------

private fun openDatePicker(
    context: Context,
    initial: LocalDate,
    onPicked: (LocalDate) -> Unit
) {
    DatePickerDialog(
        context,
        { _, year, monthIndex, day ->
            onPicked(LocalDate.of(year, monthIndex + 1, day))
        },
        initial.year,
        initial.monthValue - 1,
        initial.dayOfMonth
    ).show()
}