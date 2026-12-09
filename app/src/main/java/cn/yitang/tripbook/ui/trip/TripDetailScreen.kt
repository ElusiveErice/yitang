package cn.yitang.tripbook.ui.trip

import android.app.DatePickerDialog
import android.content.Context
import androidx.activity.compose.BackHandler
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
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.yitang.tripbook.core.Money
import cn.yitang.tripbook.core.cnFull
import cn.yitang.tripbook.core.weightLabel
import cn.yitang.tripbook.data.local.entity.Expense
import cn.yitang.tripbook.data.local.entity.ExpenseCategory
import cn.yitang.tripbook.data.local.entity.TripSegment
import cn.yitang.tripbook.data.regions.CityNode
import cn.yitang.tripbook.data.regions.ProvinceNode
import cn.yitang.tripbook.data.regions.searchRegions
import cn.yitang.tripbook.ui.theme.Blue700
import java.time.LocalDate

/**
 * 详情页 = 整个 App 唯一的编辑界面。
 *
 * ============ 结构 ============
 *
 *   Scaffold
 *   ├── topBar        返回 + 标题（新增一趟 / 修改这一趟） + 右上角：新建时是「保存」，编辑时是「删除」
 *   ├── snackbarHost  校验提示（「回家日期不能早于出发日期」这类）
 *   └── LazyColumn
 *       ├── 日期卡      出发 / 回家两行，点一下弹系统日历，选完立刻落库
 *       ├── 账目卡      运费 / 信息费 / 支出 / 毛利
 *       ├── 运输分段    点一行 → 弹窗改；行尾垃圾桶 → 直接删
 *       └── 本趟支出    点一行 → 弹窗改；行尾垃圾桶 → 直接删
 *
 * ============ 每一条改动仍然即时落库 ============
 * 用户是司机，通常站在车边、加油站、卸货点，一次只干一件事：
 * 要么改个日期，要么补一段运费，要么记一笔加油。
 * 所以每个动作都是「弹出来 → 填 → 保存」，保存完立即生效，
 * 不存在「填了一堆但忘了保存」这种把数据赌在用户记性上的设计。
 *
 * ============ 那右上角「确定」是干嘛的 ============
 * 它管的不是数据落库，而是「这趟算不算数」：
 * 点「记一趟」建出来的记录先以 confirmed = false 存在，列表里查不到，
 * 点了确定才翻成 1、才出现在列表里；没点就退出，整趟直接删掉。
 * 这样列表里永远不会出现一条空卡片——不靠「离开时记得删」这种会跑不完的兜底，
 * 而是在 SQL 层就挡住（见 TripDao.observeTrips）。
 *
 * ============ 为什么删除放在行上，不在弹窗里 ============
 * 弹窗是「改内容」的地方，删除是「不要这条」的动作。
 * 想删的时候要先点开、再滚到底找删除按钮，多两步还没找着；
 * 放在行尾，一眼就知道这条能删。
 *
 * ============ 删错了怎么办 ============
 * 点垃圾桶就是真删，同时在底部弹一条「已删掉第 2 段 · 撤销」，
 * 几秒内点撤销，那一行会原样插回原来的位置（连 id 和排序号一起）。
 * 所以这里不弹「确定要删吗」——多一次确认，等于每次删除都要多点一下，
 * 而真正需要后悔药的人只是少数几下。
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
    // 新建的趟还没点「保存」就要走人时，先问一句
    var askLeave by remember { mutableStateOf(false) }

    // 一次性提示：显示完立刻清空，否则同样的错误第二次不会再弹
    LaunchedEffect(state.message) {
        val message = state.message
        if (message != null) {
            snackbarHostState.showSnackbar(message)
            viewModel.dismissMessage()
        }
    }

    /**
     * 删除后的「撤销」条。
     *
     * 删完立刻落库（真删），提示条在底部停留几秒；
     * 这几秒里点「撤销」就把那一行原样插回去，不管它就自然过期，删除生效。
     *
     * 为什么用 Snackbar 而不是弹个对话框问「确定吗」：
     * 确认框每次都要看一遍、点一下，删错的时候反而还是要重填；
     * 撤销条是「先办事、事后可反悔」，删除这种高频小动作值这个优化。
     *
     * 点掉 / 过期时要把待撤销项清掉，否则用户再删一条时，
     * 上一条的收尾动作会把新的一条也清没（见 clearUndo 的 expected 参数）。
     */
    val pendingUndo = state.pendingUndo
    LaunchedEffect(pendingUndo) {
        if (pendingUndo == null) return@LaunchedEffect
        val result = snackbarHostState.showSnackbar(
            message = state.undoMessage ?: "已删除",
            actionLabel = "撤销",
            withDismissAction = false,
            duration = SnackbarDuration.Long
        )
        if (result == SnackbarResult.ActionPerformed) {
            viewModel.undoDelete()
        } else {
            viewModel.clearUndo(pendingUndo)
        }
    }

    /**
     * 离开这一页的唯一出口。返回箭头、系统返回键、手势返回都走这里。
     *
     * 只有「新建」的那一趟需要拦：
     * - 一条内容都没有 → 删掉草稿，安静回去（没有东西可丢，不必打扰）
     * - 填了东西 → 问一句，走了这一趟就没了
     *
     * 编辑已有的趟不拦，也不弹窗——每一条改动早就落库了，
     * 返回就是「看完了」，多弹一次只会碍事。
     */
    val requestExit: () -> Unit = {
        when {
            !state.isNew -> onBack()
            state.isEmpty -> viewModel.discardAndExit(onBack)
            else -> askLeave = true
        }
    }

    // 系统返回键 / 手势返回：不拦的话这里会绕过清理，空记录就是这么漏出来的
    BackHandler { requestExit() }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text(if (state.isNew) "新增一趟" else "修改这一趟") },
                navigationIcon = {
                    IconButton(onClick = requestExit) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    // 新建的趟：右上角是「保存」，点了才算真的记下来、才进列表。
                    // 编辑旧的趟：右上角换成删除，改哪条存哪条本来就是实时生效的，
                    // 顶栏空着也是空着，删这一趟才是这页唯一需要「出口」的动作。
                    if (state.isNew) {
                        TextButton(onClick = { viewModel.saveAndExit(onBack) }) {
                            Text(
                                text = "保存",
                                // 原来写死 Blue700，暗色主题下是深蓝压在深底上，几乎看不见
                                color = MaterialTheme.colorScheme.primary,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    } else if (state.detail != null) {
                        // 和左边那个「保存」用同款文字按钮：同一根顶栏里两个位置，
                        // 一个图标一个文字，看着像两种不同层级的东西。都做成文字，
                        // 只是颜色不同——保存是主色，删除是错误色。
                        TextButton(onClick = { askDeleteTrip = true }) {
                            Text(
                                text = "删除",
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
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
                                // 全收齐时传空串，那一行显示「已收齐」
                                unreceivedText = if (money.unreceivedFreight.isZero) {
                                    ""
                                } else {
                                    money.unreceivedFreight.symbol()
                                },
                                hasFreight = !money.freight.isZero
                            )
                        }
                    }

                    item {
                        SectionHeader(
                            title = "运输分段",
                            actionText = "加一段",
                            onAction = { viewModel.openSegmentDialog(null) }
                        )
                    }

                    if (segments.isEmpty()) {
                        item { EmptyHint("还没填分段") }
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
                            val segment = segments[index]
                            SegmentRowView(
                                index = index,
                                segment = segment,
                                onClick = { viewModel.openSegmentDialog(segment) },
                                // 行尾垃圾桶直接删，删完底部给一次撤销机会
                                onDelete = { viewModel.deleteSegment(segment, "第 ${index + 1} 段") },
                                onToggleReceived = { viewModel.toggleFreightReceived(segment) }
                            )
                        }
                    }

                    item {
                        SectionHeader(
                            title = "本趟支出",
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
                            val expense = detail.expenses[index]
                            ExpenseRowView(
                                expense = expense,
                                onClick = { viewModel.openExpenseDialog(expense) },
                                onDelete = { viewModel.deleteExpense(expense) }
                            )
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
            regions = state.regions,
            recent = state.recentCities,
            onPick = viewModel::onCityPicked,
            onDismiss = viewModel::closeCityPicker
        )
    } else {
        state.segmentDialog?.let { dialog ->
            SegmentDialogContent(
                dialog = dialog,
                cargoOptions = state.recentCargos,
                onChange = viewModel::updateSegmentDialog,
                onFreightChange = viewModel::onSegmentFreightChange,
                onWeightChange = viewModel::onSegmentWeightChange,
                onInfoFeeChange = viewModel::onSegmentInfoFeeChange,
                onOpenCityPicker = viewModel::openCityPicker,
                onSave = viewModel::saveSegmentDialog,
                onDismiss = viewModel::closeSegmentDialog
            )
        }
    }

    state.expenseDialog?.let { dialog ->
        ExpenseDialogContent(
            dialog = dialog,
            onChange = viewModel::updateExpenseDialog,
            onAmountChange = viewModel::onExpenseAmountChange,
            onSave = viewModel::saveExpenseDialog,
            onDismiss = viewModel::closeExpenseDialog
        )
    }

    if (askLeave) {
        ConfirmDialog(
            title = "这趟还没保存",
            text = "离开的话，刚填的分段和支出都会丢掉。",
            confirmText = "离开",
            confirmColor = MaterialTheme.colorScheme.error,
            dismissText = "取消",
            onConfirm = {
                askLeave = false
                viewModel.discardAndExit(onBack)
            },
            onDismiss = { askLeave = false }
        )
    }

    if (askDeleteTrip) {
        ConfirmDialog(
            title = "删除这一趟？",
            text = "删掉后从列表移除，30 天内可在「最近删除」里找回。",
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
                onClick = { openDatePicker(context, returnDate ?: departDate, onReturnPick) },
                trailing = {
                    if (returnDate == null) {
                        // 回来了，一键填今天，不用翻日历
                        TextButton(onClick = { onReturnPick(LocalDate.now()) }) { Text("今天") }
                    } else {
                        TextButton(onClick = { onReturnPick(null) }) { Text("清除") }
                    }
                }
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
    /** 还没收到的运费，如 "¥8,000"；空串 = 全收齐了 */
    unreceivedText: String,
    /** 这趟有没有运费可收（没运费的趟不显示收款那一行） */
    hasFreight: Boolean
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        val sc = statusColors()
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            AmountLine("运费合计", freightText)
            // 紧跟在运费合计下面：对完总数，下一行就是「这钱到手了没」
            if (hasFreight) {
                if (unreceivedText.isEmpty()) {
                    AmountLine("收款", "已收齐", valueColor = sc.receivedText)
                } else {
                    AmountLine("收款", "未收 $unreceivedText", valueColor = sc.unreceivedText)
                }
            }
            AmountLine("信息费", infoFeeText)
            AmountLine("本趟支出", costText)
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("毛利", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.weight(1f))
                Text(
                    text = profitText,
                    style = MaterialTheme.typography.titleLarge,
                    color = if (profitNegative) sc.unreceivedText else sc.receivedText
                )
            }
        }
    }
}

@Composable
private fun AmountLine(
    label: String,
    value: String,
    valueColor: Color = Color.Unspecified
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.weight(1f))
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall,
            color = if (valueColor == Color.Unspecified) {
                MaterialTheme.colorScheme.onSurface
            } else {
                valueColor
            }
        )
    }
}

// ---------- 列表行 ----------

@Composable
private fun SegmentRowView(
    index: Int,
    segment: TripSegment,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    onToggleReceived: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            // 和列表页同一套：未收的段淡蓝、已收的段淡绿，没运费的白底
            containerColor = segmentBlockColor(
                hasFreight = segment.freightCents > 0L,
                received = segment.freightReceived
            )
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${index + 1}",
                style = MaterialTheme.typography.titleSmall,
                // 和列表页一致：序号用中性灰，别和红绿抢
                color = MaterialTheme.colorScheme.onSurfaceVariant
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
                // 「棉花 · 32.5 吨」：没填吨位的段落就只显示货物，不留空点
                val sub = listOfNotNull(
                    segment.cargoName.takeIf { it.isNotBlank() },
                    weightLabel(segment.weightTon).takeIf { it.isNotBlank() }
                ).joinToString(" · ")
                if (sub.isNotBlank()) {
                    Text(
                        text = sub,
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
                // 有运费才有「收到没」。点一下切换，点错了再点回去
                Spacer(modifier = Modifier.width(8.dp))
                ReceivedTag(
                    received = segment.freightReceived,
                    onClick = onToggleReceived
                )
            }
            DeleteIcon(contentDescription = "删掉这一段", onClick = onDelete)
        }
    }
}

@Composable
private fun ExpenseRowView(
    expense: Expense,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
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
            DeleteIcon(contentDescription = "删掉这一笔", onClick = onDelete)
        }
    }
}

/**
 * 行尾的删除按钮。
 * 用 40dp 的点击区（比图标大一圈），手指粗、戴手套也点得中；
 * 颜色用次要灰而不是红，避免满屏红点像报错。
 */
@Composable
private fun DeleteIcon(contentDescription: String, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.width(40.dp)) {
        Icon(
            imageVector = Icons.Filled.Delete,
            contentDescription = contentDescription,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun SectionHeader(
    title: String,
    actionText: String,
    onAction: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = title, style = MaterialTheme.typography.titleMedium)
        Spacer(modifier = Modifier.weight(1f))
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
 * 聚焦时边框变主题蓝。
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
        colors = fieldColors(),
        modifier = modifier.fillMaxWidth()
    )
}

/** 输入框配色，DialogField 和 CargoField 共用，保证两个框长得一样 */
@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = MaterialTheme.colorScheme.primary,
    unfocusedBorderColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
    focusedContainerColor = MaterialTheme.colorScheme.surface,
    unfocusedContainerColor = MaterialTheme.colorScheme.surface
)

/**
 * 城市选择框：长得和输入框完全一样，但点它不弹键盘，而是打开城市选择器。
 *
 * 【为什么不让用户手打】
 * 「芜湖」「芜糊」「Wuhu」都会被打出来，一路记下来全是脏数据，
 * 以后想统计「芜湖跑了多少趟」就统计不出来。
 * 城市从列表里选，永远是规范写法。
 *
 * 【为什么用 OutlinedTextField 而不是自己拼一个 Surface】
 * 自己拼的时候 label 只能摆在框里面，和运费、信息费、货物那几个框
 * 那种「label 浮在边框上、填充值在下面」的样式对不上，一排放着像两种控件。
 * 现在直接借 OutlinedTextField 的浮动 label，四类框视觉上完全统一。
 *
 * readOnly + 一层透明罩子：readOnly 挡住键盘，罩子挡住「点到输入框本身」
 * （不加罩子会聚焦、闪光标，看起来像是能打字，其实打不进去）。
 */
@Composable
private fun CityField(
    label: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier) {
        OutlinedTextField(
            value = value,
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            label = { Text(label) },
            shape = RoundedCornerShape(10.dp),
            colors = fieldColors(),
            trailingIcon = {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            modifier = Modifier.fillMaxWidth()
        )
        Box(
            modifier = Modifier
                .matchParentSize()
                .clickable(onClick = onClick)
        )
    }
}

/**
 * 货物输入框：可以直接打字，也可以点右侧箭头从「装得最多的货」里挑一个。
 *
 * 【为什么不是纯下拉】
 * 下拉只能选已有的，新货种永远录不进来；纯输入又每次都要打字。
 * 可输入 + 建议列表两头都占。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CargoField(
    value: String,
    options: List<String>,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { if (options.isNotEmpty()) expanded = it },
        modifier = modifier
    ) {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            label = { Text("货物") },
            singleLine = true,
            shape = RoundedCornerShape(10.dp),
            colors = fieldColors(),
            trailingIcon = {
                if (options.isNotEmpty()) {
                    ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded)
                }
            },
            modifier = Modifier
                .menuAnchor(MenuAnchorType.PrimaryEditable)
                .fillMaxWidth()
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option) },
                    onClick = {
                        onValueChange(option)
                        expanded = false
                    }
                )
            }
        }
    }
}

// ---------- 分段弹窗 ----------

@Composable
private fun SegmentDialogContent(
    dialog: SegmentDialog,
    cargoOptions: List<String>,
    onChange: ((SegmentDialog) -> SegmentDialog) -> Unit,
    onFreightChange: (String) -> Unit,
    onWeightChange: (String) -> Unit,
    onInfoFeeChange: (String) -> Unit,
    onOpenCityPicker: (CityTarget) -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        /*
         * 点蒙层不关：这一屏填的是「起终点 + 运费 + 重量 + 信息费」，一项一项敲进去，
         * 手指从输入框往下滑到「保存」时很容易先擦到蒙层。一擦就关，好不容易填的半段全没了，
         * 而且用户往往以为是「保存失败」。要退出必须点取消或按返回键——那是明确动作。
         */
        properties = DialogProperties(dismissOnClickOutside = false),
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

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // 货物和重量是同一件事的两个面（拉什么、拉多少），排一行
                    CargoField(
                        value = dialog.cargoName,
                        // 只露前 5 个：再长就要滚，反而找不到最常用的那个
                        options = cargoOptions.take(5),
                        onValueChange = { v -> onChange { it.copy(cargoName = v, error = null) } },
                        modifier = Modifier.weight(1f)
                    )
                    DialogField(
                        value = dialog.weightTonText,
                        onValueChange = onWeightChange,
                        label = "重量 (吨)",
                        keyboardType = KeyboardType.Decimal,
                        // 和上下两行一样各占一半：三行竖着看，分隔线都在同一条竖线上
                        modifier = Modifier.weight(1f)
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

                if (dialog.error != null) {
                    Text(
                        text = dialog.error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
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

// ---------- 支出弹窗 ----------

@Composable
private fun ExpenseDialogContent(
    dialog: ExpenseDialog,
    onChange: ((ExpenseDialog) -> ExpenseDialog) -> Unit,
    onAmountChange: (String) -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        // 同上：金额和备注已经敲进去了，误触蒙层就关掉等于白填
        properties = DialogProperties(dismissOnClickOutside = false),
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
                        color = MaterialTheme.colorScheme.error
                    )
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
 * 城市选择器：省 → 市 → 区县 三级下钻，任何一级都能直接搜。
 *
 * 【为什么改成下钻，而不是把 3000 多个地名拉成一张平表】
 * 加了区县以后全表 3398 条，平铺着翻基本翻不到。
 * 下钻是「知道在哪就点，不知道就搜」：找芜湖点 安徽 → 芜湖；
 * 找繁昌直接搜「繁昌」。两条路都短。
 *
 * 【为什么市这一级可以单独选】
 * 很多趟只知道到「芜湖」，具体哪个区无所谓。
 * 所以进到市里第一行就是「就用芜湖」，点它直接落「芜湖」。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CityPickerDialog(
    title: String,
    regions: List<ProvinceNode>,
    recent: List<String>,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    var provinceName by remember { mutableStateOf<String?>(null) }
    var cityName by remember { mutableStateOf<String?>(null) }

    val keyword = query.trim()
    val province = regions.firstOrNull { it.name == provinceName }
    val city = province?.cities?.firstOrNull { it.name == cityName }
    val hits = remember(keyword, regions) { searchRegions(regions, keyword) }
    val customName = keyword.takeIf { it.isNotEmpty() && hits.none { it.name == keyword } }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DialogField(
                    value = query,
                    onValueChange = { query = it },
                    label = "搜省 / 市 / 区县"
                )

                // 面包屑：进到第二、三级时给一条退回去的路
                if (keyword.isEmpty() && (province != null || city != null)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (city != null) {
                                    cityName = null
                                } else {
                                    provinceName = null
                                }
                            }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "返回上一级",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = city?.let { "${province?.name.orEmpty()} · ${it.name}" }
                                ?: province?.name.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                LazyColumn(modifier = Modifier.heightIn(max = 420.dp)) {
                    when {
                        regions.isEmpty() -> item { CityRow("正在加载地名…", null, {}) }

                        keyword.isNotEmpty() -> {
                            customName?.let { name ->
                                item(key = "custom") {
                                    CityRow("直接用「$name」", null, { onPick(name) })
                                }
                            }
                            items(count = hits.size, key = { "hit-${hits[it].name}-${hits[it].city}" }) { index ->
                                val hit = hits[index]
                                CityRow(
                                    text = hit.name,
                                    trail = if (hit.isCity) hit.province else hit.trail,
                                    onClick = { onPick(hit.name) }
                                )
                            }
                        }

                        city != null -> {
                            // 市本身也是一个合法答案，放在第一行
                            item(key = "city-self") {
                                CityRow("就用「${city.name}」", null, { onPick(city.name) })
                            }
                            items(count = city.counties.size, key = { "c-${city.name}-${city.counties[it]}" }) { index ->
                                CityRow(city.counties[index], null, { onPick(city.counties[index]) })
                            }
                        }

                        province != null -> {
                            items(count = province.cities.size, key = { "p-${province.name}-${province.cities[it].name}" }) { index ->
                                val node: CityNode = province.cities[index]
                                CityRow(node.name, null) {
                                    // 没有区县的市（比如直辖县）点一下直接选掉
                                    if (node.counties.isEmpty()) {
                                        onPick(node.name)
                                    } else {
                                        cityName = node.name
                                    }
                                }
                            }
                        }

                        else -> {
                            // 第一屏两块：最近用过的、全部省份（安徽 / 湖南 / 江西排最前）
                            if (recent.isNotEmpty()) {
                                item(key = "recent") {
                                    ChipBlock(title = "最近", names = recent.take(8), onPick = onPick)
                                }
                            }
                            item(key = "all-label") {
                                GroupTitle("全部省份")
                            }
                            items(count = regions.size, key = { "prov-${regions[it].name}" }) { index ->
                                val node = regions[index]
                                CityRow(node.name, null) { provinceName = node.name }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

/** 一组小标题 + chip，第一屏的「最近」用这个 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChipBlock(title: String, names: List<String>, onPick: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        GroupTitle(title)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            names.forEach { name ->
                FilterChip(
                    selected = false,
                    onClick = { onPick(name) },
                    label = { Text(name) }
                )
            }
        }
    }
}

@Composable
private fun GroupTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun CityRow(text: String, trail: String?, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            // 高度够大，戴着手套也好点
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = text, style = MaterialTheme.typography.bodyLarge)
        if (trail != null) {
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = trail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

// ---------- 确认框 ----------

@Composable
private fun ConfirmDialog(
    title: String,
    text: String,
    confirmText: String = "删除",
    confirmColor: Color = Color.Unspecified,
    dismissText: String = "算了",
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    // 危险操作的红色跟着主题走：暗色主题下用更亮的浅红，深红铺在深底上根本看不见
    val dangerColor = if (confirmColor == Color.Unspecified) MaterialTheme.colorScheme.error else confirmColor
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(confirmText, color = dangerColor) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(dismissText) }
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
