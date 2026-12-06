package cn.yitang.tripbook.ui.trip

import android.app.DatePickerDialog
import android.content.Context
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.yitang.tripbook.core.Money
import cn.yitang.tripbook.core.cnFull
import cn.yitang.tripbook.data.local.entity.ExpenseCategory
import cn.yitang.tripbook.ui.theme.Green700
import cn.yitang.tripbook.ui.theme.Red700
import java.time.LocalDate

/**
 * 记一趟 / 改一趟 —— 整个 App 唯一的录入界面。
 *
 * ============ 这一屏的结构 ============
 *
 *   Scaffold
 *   ├── topBar    标题 + 返回（标题按 tripId 判断是「记一趟」还是「改这一趟」）
 *   ├── snackbarHost  错误提示
 *   ├── bottomBar SaveBar：常驻底部的 运费 / 支出 / 毛利 + 保存按钮
 *   └── content   LazyColumn
 *       ├── BasicInfoCard   日期、车牌、起终点、备注、是否跑完
 *       ├── SectionTitle    运输分段
 *       ├── SegmentEditor × N   （可增删）
 *       ├── SectionTitle    本趟支出
 *       └── ExpenseEditor × N   （可增删）
 *
 * ============ 数据是怎么流动的（UDF，单向数据流）============
 *
 *   ViewModel 里的 StateFlow（唯一真相）
 *        │  collectAsStateWithLifecycle()
 *        ▼
 *   本 Composable 的 state（只读副本）
 *        │  用户输入 → 调 viewModel.xxxChange(...)
 *        ▼
 *   ViewModel 更新 StateFlow → 触发重组 → 界面刷新
 *
 * 界面**永远不会**自己存一份可变数据（没有 remember { mutableStateOf(...) }），
 * 所以不存在「界面显示 100，实际数据是 80」这类同步问题。
 *
 * ============ 为什么日期、金额这些输入都交给 ViewModel ============
 * 因为屏幕旋转 / 切后台回来，Composable 会被重建，但 ViewModel 不会。
 * 数据全在 ViewModel 里，用户填了一半的表单就不会丢。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TripEditScreen(
    onBack: () -> Unit,
    onSaved: () -> Unit,
    viewModel: TripEditViewModel = hiltViewModel()
) {
    // collectAsStateWithLifecycle 而不是 collectAsState：
    // 前者会在页面不可见（比如切到后台）时自动停止收集，省电也不会做无用重组。
    // by 是委托语法，所以下面可以直接写 state.xxx 而不用 state.value.xxx
    val state by viewModel.state.collectAsStateWithLifecycle()

    // SnackbarHostState 是「命令式」的：remember 一次，后面调用 showSnackbar 弹提示
    val snackbarHostState = remember { SnackbarHostState() }

    /**
     * 保存成功 → 关掉这一页。
     *
     * 【为什么用 LaunchedEffect 而不是直接在点击时 popBackStack】
     * 保存是异步的（要写数据库），点击那一刻还不知道成不成功。
     * 所以 ViewModel 保存成功后会置 finished = true，界面观察到这个变化再导航。
     *
     * 【为什么 key 是 state.finished】
     * LaunchedEffect 的 key 一变就重新执行一次。
     * finished 从 false → true 才会触发一次，不会每次重组都导航。
     */
    LaunchedEffect(state.finished) {
        if (state.finished) onSaved()
    }

    /**
     * 错误提示。
     *
     * 【为什么要 dismissError()】
     * error 是 State 里的字段，如果不清空，下次重组 LaunchedEffect(state.error)
     * 的 key 没变不会重跑；但用户再犯一次同样的错时 key 也没变，提示就不弹了。
     * 所以弹完立刻清空，让它回到 null，下次才能重新触发。
     * 这就是「一次性事件」用 State 承载时的标准处理方式。
     */
    LaunchedEffect(state.error) {
        val message = state.error
        if (message != null) {
            snackbarHostState.showSnackbar(message)
            viewModel.dismissError()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (state.tripId == 0L) "记一趟" else "改这一趟") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            if (!state.loading) {
                SaveBar(state = state, onSave = viewModel::save)
            }
        }
    ) { padding ->
        if (state.loading) {
            Box(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
            return@Scaffold
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 8.dp,
                bottom = 24.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                BasicInfoCard(state = state, viewModel = viewModel)
            }

            item {
                SectionTitle(
                    title = "运输分段",
                    hint = "一趟可以有多段，从哪装、到哪卸各记一段"
                )
            }

            /**
             * 分段列表。
             *
             * 【key 为什么带 "seg-" 前缀】
             * 分段和支出**在同一个 LazyColumn 里**，两者的 key 共用同一个命名空间。
             * 之前两边的 key 都从 0 开始（分段 0,1,2…，支出 0,1,2…），
             * 一滚到支出区就撞车，抛 "Key 0 was already used"。
             * 加上前缀以后，"seg-0" 和 "exp-0" 是两个不同的 key。
             *
             * 【key 为什么是 row.key 而不是数据库 id】
             * 保存策略是「先删后插」，分段 id 每次保存都会变，新建的段还没有 id。
             * 所以用 ViewModel 里自增的本地 key。
             *
             * 【不加 key 会怎样】
             * LazyColumn 默认按位置复用 item，删掉中间一段后，
             * 下面各段的输入框状态（光标、焦点）会错位串到别的行上。
             */
            itemsIndexed(items = state.segments, key = { _, row -> "seg-${row.key}" }) { index, row ->
                SegmentEditor(
                    index = index,
                    row = row,
                    onUpdate = { transform -> viewModel.updateSegment(row.key, transform) },
                    onFreightChange = { value -> viewModel.onSegmentFreightChange(row.key, value) },
                    onInfoFeeChange = { value -> viewModel.onSegmentInfoFeeChange(row.key, value) },
                    onRemove = { viewModel.removeSegment(row.key) }
                )
            }

            item {
                TextButton(onClick = viewModel::addSegment) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("加一段运输")
                }
            }

            item {
                SectionTitle(
                    title = "本趟支出",
                    hint = "油费、过路费、装卸费、吃饭，整趟的开销都记这"
                )
            }

            // key 加 "exp-" 前缀，和上面的 "seg-" 区分开，否则两边都从 0 开始会撞
            itemsIndexed(items = state.expenses, key = { _, row -> "exp-${row.key}" }) { _, row ->
                ExpenseEditor(
                    row = row,
                    onUpdate = { transform -> viewModel.updateExpense(row.key, transform) },
                    onAmountChange = { value -> viewModel.onExpenseAmountChange(row.key, value) },
                    onRemove = { viewModel.removeExpense(row.key) }
                )
            }

            item {
                TextButton(onClick = viewModel::addExpense) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("加一笔支出")
                }
            }
        }
    }
}

@Composable
private fun BasicInfoCard(
    state: TripEditUiState,
    viewModel: TripEditViewModel
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            DatePickField(
                label = "出车日期",
                value = state.departDate,
                onPick = viewModel::onDepartDateChange
            )

            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(modifier = Modifier.weight(1f)) {
                    DatePickField(
                        label = "回家日期",
                        value = state.returnDate,
                        placeholder = "还没回就空着",
                        onPick = { date -> viewModel.onReturnDateChange(date) }
                    )
                }
                if (state.returnDate == null) {
                    // 回来了，一键填今天，不用翻日历
                    TextButton(onClick = { viewModel.onReturnDateChange(LocalDate.now()) }) {
                        Text("今天")
                    }
                } else {
                    TextButton(onClick = { viewModel.onReturnDateChange(null) }) {
                        Text("清除")
                    }
                }
            }

            // v2 起这里不再有「车牌 / 出发地 / 终点」：
            // 一辆车，车牌恒定；起终点交给分段去表达，总单不再重复存一份。

            /* 状态是算出来的，这里只解释规则，不给开关。
               原来那个「这趟已经跑完了」的勾选是冗余的：
               填了回家日期就是已结束，没填就是在途，不存在第三种情况。 */
            Text(
                text = if (state.returnDate == null) {
                    "还没填回家日期 → 这趟算「在途」"
                } else {
                    "已填回家日期 → 这趟算「已结束」"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SegmentEditor(
    index: Int,
    row: SegmentRow,
    onUpdate: ((SegmentRow) -> SegmentRow) -> Unit,
    onFreightChange: (String) -> Unit,
    onInfoFeeChange: (String) -> Unit,
    onRemove: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "第 ${index + 1} 段",
                    style = MaterialTheme.typography.titleSmall
                )
                // v5 去掉了「空驶」开关：没拉到货的段，运费留空就行
                Spacer(modifier = Modifier.weight(1f))
                IconButton(onClick = onRemove) {
                    Icon(
                        imageVector = Icons.Filled.Delete,
                        contentDescription = "删除这一段",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = row.fromPlace,
                    onValueChange = { value -> onUpdate { it.copy(fromPlace = value) } },
                    label = { Text("从哪装") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = row.toPlace,
                    onValueChange = { value -> onUpdate { it.copy(toPlace = value) } },
                    label = { Text("到哪卸") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }

            // v2 起不再要货主，货物名占满整行，少一次输入
            OutlinedTextField(
                value = row.cargoName,
                onValueChange = { value -> onUpdate { it.copy(cargoName = value) } },
                label = { Text("货物") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            // 运费和信息费永远显示，没有「空驶」这个分支了
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = row.freightText,
                    onValueChange = onFreightChange,
                    label = { Text("运费 (元)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = row.infoFeeText,
                    onValueChange = onInfoFeeChange,
                    label = { Text("信息费 (元)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f)
                )
            }
            Text(
                text = "放空回来的段，运费留空就行",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ExpenseEditor(
    row: ExpenseRow,
    onUpdate: ((ExpenseRow) -> ExpenseRow) -> Unit,
    onAmountChange: (String) -> Unit,
    onRemove: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ExpenseCategory.entries.forEach { category ->
                    FilterChip(
                        selected = row.category == category,
                        onClick = { onUpdate { it.copy(category = category) } },
                        label = { Text(category.label) }
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = row.amountText,
                    onValueChange = onAmountChange,
                    label = { Text("金额 (元)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                IconButton(onClick = onRemove) {
                    Icon(
                        imageVector = Icons.Filled.Delete,
                        contentDescription = "删除这笔支出",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(title: String, hint: String) {
    Column(modifier = Modifier.padding(top = 8.dp)) {
        Text(text = title, style = MaterialTheme.typography.titleMedium)
        Text(
            text = hint,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/**
 * 底部常驻的汇总条。
 *
 * 【为什么放在 Scaffold 的 bottomBar 而不是 LazyColumn 最后一项】
 * 放在列表里，要滚到底才能看到毛利、才能点保存。
 * 司机在加油站边记边看，最需要的就是「随时知道这趟挣多少」，
 * 所以做成常驻：内容滚动，汇总条不动。
 *
 * 【数字为什么是实时算的】
 * state.totalFreight / totalCost / grossProfit 是 TripEditUiState 的计算属性，
 * 每次输入框变化 → State 变 → 重组 → 这三个数重新算一遍。
 * 没有「刷新」按钮，也不需要。
 */
@Composable
private fun SaveBar(state: TripEditUiState, onSave: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 12.dp
    ) {
        Column(
            modifier = Modifier
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth()) {
                SummaryCell("运费", state.totalFreight, Modifier.weight(1f))
                SummaryCell("支出", state.totalCost, Modifier.weight(1f))
                SummaryCell(
                    label = "毛利",
                    value = state.grossProfit,
                    modifier = Modifier.weight(1f),
                    color = if (state.grossProfit.isNegative) Red700 else Green700
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Button(
                onClick = onSave,
                enabled = !state.saving,
                modifier = Modifier.fillMaxWidth().height(52.dp)
            ) {
                Text(if (state.saving) "保存中…" else "保存这一趟")
            }
        }
    }
}

@Composable
private fun SummaryCell(
    label: String,
    value: Money,
    modifier: Modifier = Modifier,
    color: androidx.compose.ui.graphics.Color? = null
) {
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value.symbol(),
            style = MaterialTheme.typography.titleSmall,
            color = color ?: MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun DatePickField(
    label: String,
    value: LocalDate?,
    placeholder: String = "未选",
    onPick: (LocalDate) -> Unit
) {
    val context = LocalContext.current
    OutlinedButton(
        onClick = { openDatePicker(context, value ?: LocalDate.now(), onPick) },
        modifier = Modifier.fillMaxWidth().height(54.dp),
        shape = RoundedCornerShape(8.dp)
    ) {
        Text(
            text = "$label：${value?.cnFull() ?: placeholder}",
            style = MaterialTheme.typography.bodyMedium
        )
    }
}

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