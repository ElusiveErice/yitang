package cn.yitang.tripbook.ui.trip

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cn.yitang.tripbook.core.Money
import cn.yitang.tripbook.core.parseWeight
import cn.yitang.tripbook.core.sanitizeMoneyInput
import cn.yitang.tripbook.core.sanitizeWeightInput
import cn.yitang.tripbook.core.weightText
import cn.yitang.tripbook.data.local.entity.Expense
import cn.yitang.tripbook.data.local.entity.ExpenseCategory
import cn.yitang.tripbook.data.local.entity.TripSegment
import cn.yitang.tripbook.data.local.model.TripWithDetails
import cn.yitang.tripbook.data.regions.ProvinceNode
import cn.yitang.tripbook.data.regions.RegionStore
import cn.yitang.tripbook.data.repository.ExpenseDraft
import cn.yitang.tripbook.data.repository.SegmentDraft
import cn.yitang.tripbook.data.repository.TripRepository
import cn.yitang.tripbook.data.settings.MemoryStore
import cn.yitang.tripbook.domain.ProfitCalculator
import cn.yitang.tripbook.domain.TripMoney
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

/**
 * 「改一段运输」弹窗的状态。
 *
 * 【金额为什么是 String】
 * 输入过程有中间态："12." "12.3"。一边输入一边转 Money 会把 "12."
 * 变成 1200 再回写成 "12"，光标乱跳、小数点打不进去。
 * 输入框绑 String，只在保存那一刻才解析成分。
 */
data class SegmentDialog(
    /** null = 新增一段；非空 = 改某一段，对应 trip_segments.id */
    val segmentId: Long? = null,
    val fromPlace: String = "",
    val toPlace: String = "",
    val cargoName: String = "",
    /** 吨位，输入过程同样保留字符串中间态（"32." 这种） */
    val weightTonText: String = "",
    val freightText: String = "",
    val infoFeeText: String = "",
    /** 非空时显示在弹窗里，比如「路线、货物、运费至少填一个」 */
    val error: String? = null
)

/** 「记一笔支出」弹窗的状态 */
data class ExpenseDialog(
    val expenseId: Long? = null,
    val category: ExpenseCategory = ExpenseCategory.FUEL,
    val amountText: String = "",
    val error: String? = null
)

/** 城市选择器当前在给哪个字段选 */
enum class CityTarget { FROM, TO }

/**
 * 「刚删掉、还允许撤回」的那一条。
 *
 * 存的是删除**之前**的完整实体，撤销时原样插回去，
 * 连 id、排序号、创建时间都不变——对用户来说就是「没删过」。
 *
 * 只保留最近删掉的一条：司机删错了会立刻点撤销，
 * 不会删三条再回头一条条恢复；留一个栈反而要处理「撤销到第几条」这种没人关心的问题。
 */
sealed interface PendingUndo {
    /** 删掉的是一段运输。tripId 是重排序号时要用的 */
    data class Segment(val tripId: Long, val segment: TripSegment) : PendingUndo

    /** 删掉的是一笔支出 */
    data class ExpenseItem(val expense: Expense) : PendingUndo
}

/** 只有弹窗、城市选择和提示这一小块是「界面自己的临时状态」，其余都来自数据库 */
private data class TransientState(
    val segmentDialog: SegmentDialog? = null,
    val expenseDialog: ExpenseDialog? = null,
    val cityPickTarget: CityTarget? = null,
    val message: String? = null,
    /** 刚删掉、还能撤销的那条；null = 没有待撤销的删除 */
    val pendingUndo: PendingUndo? = null,
    /** 撤销条上的文字，比如「已删掉第 2 段」 */
    val undoMessage: String? = null
)

data class TripDetailUiState(
    val loading: Boolean = true,
    val detail: TripWithDetails? = null,
    val money: TripMoney? = null,
    val segmentDialog: SegmentDialog? = null,
    val expenseDialog: ExpenseDialog? = null,
    /** 非空时显示城市选择器（盖在分段弹窗之上） */
    val cityPickTarget: CityTarget? = null,
    /** 最近用过的城市，最新的在最前 */
    val recentCities: List<String> = emptyList(),
    /** 装得最多的货物，次数从多到少 */
    val recentCargos: List<String> = emptyList(),
    /** 内置地名树；首次读 assets 需要几十毫秒，期间为空列表 */
    val regions: List<ProvinceNode> = emptyList(),
    /** true = 刚点「记一趟」进来的，右上角才有「保存」 */
    val isNew: Boolean = false,
    /** 分段和支出都还是空的 */
    val isEmpty: Boolean = true,
    val message: String? = null,
    /** 刚删掉、还能撤销的那条；界面据此弹「撤销」提示条 */
    val pendingUndo: PendingUndo? = null,
    /** 撤销条上的文字，比如「已删掉第 2 段」 */
    val undoMessage: String? = null
)

/**
 * 详情页 ViewModel —— 现在整个 App 只有这一个编辑入口。
 *
 * ========== 数据从哪来 ==========
 *
 *   repository.observeTrip(tripId)  ← 数据库实况（唯一真相）
 *              │
 *              ├─ combine ─┬─ 弹窗/提示的临时状态（TransientState）
 *              ▼           ▼
 *        TripDetailUiState → 界面
 *
 * 为什么不做成「进页面拷一份数据到内存里改，最后统一保存」：
 * 详情页每个动作（改日期、存一段、存一笔）都是独立的、立刻落库的。
 * 数据永远只有数据库一份，界面是它的投影，
 * 所以不存在「页面上显示 8000，库里其实是 7000」这种不同步。
 */
@HiltViewModel
class TripDetailViewModel @Inject constructor(
    private val repository: TripRepository,
    private val memory: MemoryStore,
    private val focus: TripFocusStore,
    regions: RegionStore,
    savedStateHandle: SavedStateHandle
) : ViewModel() {

    private val tripId: Long = savedStateHandle.get<Long>("tripId") ?: 0L

    /** 是不是「刚点记一趟」进来的。新建时未点确定就退出 = 整趟丢掉 */
    private val isNew: Boolean = savedStateHandle.get<Boolean>("isNew") ?: false

    private val transient = MutableStateFlow(TransientState())

    val state: StateFlow<TripDetailUiState> =
        combine(
            repository.observeTrip(tripId),
            transient,
            memory.recentCities,
            memory.recentCargos,
            regions.tree
        ) { detail, extra, cities, cargos, tree ->
            if (detail == null) {
                TripDetailUiState(
                    loading = false,
                    segmentDialog = extra.segmentDialog,
                    expenseDialog = extra.expenseDialog,
                    cityPickTarget = extra.cityPickTarget,
                    recentCities = cities,
                    recentCargos = cargos,
                    regions = tree,
                    isNew = isNew,
                    message = extra.message,
                    pendingUndo = extra.pendingUndo,
                    undoMessage = extra.undoMessage
                )
            } else {
                TripDetailUiState(
                    loading = false,
                    detail = detail,
                    // 每次数据库一变就重算一遍：改一段运费，毛利立刻跟着动
                    money = ProfitCalculator.compute(
                        segments = detail.orderedSegments(),
                        expenses = detail.expenses
                    ),
                    segmentDialog = extra.segmentDialog,
                    expenseDialog = extra.expenseDialog,
                    cityPickTarget = extra.cityPickTarget,
                    recentCities = cities,
                    recentCargos = cargos,
                    regions = tree,
                    isNew = isNew,
                    isEmpty = detail.segments.isEmpty() && detail.expenses.isEmpty(),
                    message = extra.message,
                    pendingUndo = extra.pendingUndo,
                    undoMessage = extra.undoMessage
                )
            }
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            // 首帧也带上 isNew：顶栏标题要按它显示「新增一趟 / 修改这一趟」，
            // 用默认值（false）会让新建页闪一下「修改这一趟」
            initialValue = TripDetailUiState(loading = true, isNew = isNew)
        )

    // ---------- 日期（点一下就改，立刻落库） ----------

    fun onDepartDateChange(date: LocalDate) {
        val trip = state.value.detail?.trip ?: return
        val returnDate = trip.returnDate
        if (returnDate != null && returnDate.isBefore(date)) {
            showMessage("回家日期比出发日期早，先把回家日期改掉")
            return
        }
        viewModelScope.launch {
            runCatching { repository.updateDates(tripId, date, returnDate) }
                .onSuccess { focus.request(tripId) }
                .onFailure { showMessage(it.message ?: "保存失败") }
        }
    }

    fun onReturnDateChange(date: LocalDate?) {
        val trip = state.value.detail?.trip ?: return
        if (date != null && date.isBefore(trip.departDate)) {
            showMessage("回家日期不能早于出发日期")
            return
        }
        viewModelScope.launch {
            runCatching { repository.updateDates(tripId, trip.departDate, date) }
                .onSuccess { focus.request(tripId) }
                .onFailure { showMessage(it.message ?: "保存失败") }
        }
    }

    // ---------- 分段弹窗 ----------

    /** 传 null = 新加一段；传实体 = 改那一段，字段先按库里现值填好 */
    fun openSegmentDialog(segment: TripSegment? = null) {
        updateTransient {
            it.copy(
                segmentDialog = if (segment == null) {
                    SegmentDialog()
                } else {
                    SegmentDialog(
                        segmentId = segment.id,
                        fromPlace = segment.fromPlace,
                        toPlace = segment.toPlace,
                        cargoName = segment.cargoName,
                        // weightText()：32 吨回填成 "32"，不是 "32.0"
                        weightTonText = weightText(segment.weightTon),
                        // editText()：整数元回填成 "8000" 而不是 "8000.00"
                        freightText = if (segment.freightCents > 0L) {
                            Money(segment.freightCents).editText()
                        } else {
                            ""
                        },
                        infoFeeText = if (segment.infoFeeCents > 0L) {
                            Money(segment.infoFeeCents).editText()
                        } else {
                            ""
                        }
                    )
                }
            )
        }
    }

    fun updateSegmentDialog(transform: (SegmentDialog) -> SegmentDialog) {
        updateTransient { current ->
            current.copy(segmentDialog = current.segmentDialog?.let(transform))
        }
    }

    fun onSegmentFreightChange(value: String) =
        updateSegmentDialog { it.copy(freightText = sanitizeMoneyInput(value), error = null) }

    fun onSegmentWeightChange(value: String) =
        updateSegmentDialog { it.copy(weightTonText = sanitizeWeightInput(value), error = null) }

    fun onSegmentInfoFeeChange(value: String) =
        updateSegmentDialog { it.copy(infoFeeText = sanitizeMoneyInput(value), error = null) }

    fun closeSegmentDialog() = updateTransient { it.copy(segmentDialog = null) }

    // ---------- 城市选择器 ----------

    /** 打开城市选择，记住这次是要填「从哪装」还是「到哪卸」 */
    fun openCityPicker(target: CityTarget) = updateTransient { it.copy(cityPickTarget = target) }

    fun closeCityPicker() = updateTransient { it.copy(cityPickTarget = null) }

    fun onCityPicked(city: String) {
        val target = transient.value.cityPickTarget ?: return
        updateTransient { current ->
            val dialog = current.segmentDialog
            if (dialog == null) {
                current.copy(cityPickTarget = null)
            } else {
                current.copy(
                    cityPickTarget = null,
                    segmentDialog = when (target) {
                        CityTarget.FROM -> dialog.copy(fromPlace = city, error = null)
                        CityTarget.TO -> dialog.copy(toPlace = city, error = null)
                    }
                )
            }
        }
        // 选了就记下来，下次出现在「常用」里。写 DataStore 不阻塞界面
        viewModelScope.launch { memory.rememberCity(city) }
    }

    fun saveSegmentDialog() {
        val dialog = transient.value.segmentDialog ?: return
        val draft = SegmentDraft(
            fromPlace = dialog.fromPlace,
            toPlace = dialog.toPlace,
            cargoName = dialog.cargoName,
            weightTon = parseWeight(dialog.weightTonText) ?: 0.0,
            freightCents = Money.parse(dialog.freightText)?.cents ?: 0L,
            infoFeeCents = Money.parse(dialog.infoFeeText)?.cents ?: 0L
        )
        // 三个都空就等于没填，不让它落库变成一段「未填路线」
        if (!draft.hasContent) {
            updateSegmentDialog { it.copy(error = "路线、货物、运费至少填一个") }
            return
        }
        viewModelScope.launch {
            runCatching { repository.saveSegment(tripId, dialog.segmentId, draft) }
                .onSuccess {
                    closeSegmentDialog()
                    // 存成功了才记，免得把输错的货物记成常用
                    viewModelScope.launch {
                        memory.rememberCity(draft.fromPlace)
                        memory.rememberCity(draft.toPlace)
                        memory.rememberCargo(draft.cargoName)
                    }
                }
                .onFailure { e ->
                    updateSegmentDialog { it.copy(error = e.message ?: "保存失败") }
                }
        }
    }

    /**
     * 删掉一段运输，并把「撤销」的机会交给界面。
     *
     * [label] 是界面上这一段的名字（「第 2 段」），直接拼进提示条——
     * 只说「已删除」的话，用户没法确认删掉的是不是刚才想删的那条。
     *
     * 【为什么不再弹「确定要删吗」】
     * 删错了点一下「撤销」就回来了，比每次删除都先确认一次省一半点击。
     * 确认框只在「真的回不来」时才值得弹。
     */
    fun deleteSegment(segment: TripSegment, label: String) {
        viewModelScope.launch {
            runCatching { repository.deleteSegment(tripId, segment.id) }
                .onSuccess {
                    updateTransient {
                        it.copy(
                            pendingUndo = PendingUndo.Segment(tripId, segment),
                            undoMessage = "已删掉$label"
                        )
                    }
                }
                .onFailure { showMessage(it.message ?: "删除失败") }
        }
    }

    /**
     * 点标签切换「这段运费收到没」。
     *
     * 传整段进来而不是只传 id：当前状态就在实体里，
     * 取反比让界面去猜「现在是什么、该变成什么」更不容易错。
     * 失败也不弹窗，走页面底部的提示条——这是点一下的小动作，不值得打断。
     */
    fun toggleFreightReceived(segment: TripSegment) {
        viewModelScope.launch {
            runCatching { repository.setFreightReceived(segment.id, !segment.freightReceived) }
                .onFailure { showMessage(it.message ?: "没保存上") }
        }
    }

    // ---------- 支出弹窗 ----------

    fun openExpenseDialog(expense: Expense? = null) {
        updateTransient {
            it.copy(
                expenseDialog = if (expense == null) {
                    ExpenseDialog()
                } else {
                    ExpenseDialog(
                        expenseId = expense.id,
                        category = expense.category,
                        amountText = if (expense.amountCents > 0L) {
                            Money(expense.amountCents).editText()
                        } else {
                            ""
                        }
                    )
                }
            )
        }
    }

    fun updateExpenseDialog(transform: (ExpenseDialog) -> ExpenseDialog) {
        updateTransient { current ->
            current.copy(expenseDialog = current.expenseDialog?.let(transform))
        }
    }

    fun onExpenseAmountChange(value: String) =
        updateExpenseDialog { it.copy(amountText = sanitizeMoneyInput(value), error = null) }

    fun closeExpenseDialog() = updateTransient { it.copy(expenseDialog = null) }

    fun saveExpenseDialog() {
        val dialog = transient.value.expenseDialog ?: return
        val cents = Money.parse(dialog.amountText)?.cents ?: 0L
        // 0 元的支出没有意义，挡在弹窗里，别让它进库后再被过滤
        if (cents <= 0L) {
            updateExpenseDialog { it.copy(error = "金额要大于 0") }
            return
        }
        val date = state.value.detail?.trip?.departDate ?: LocalDate.now()
        viewModelScope.launch {
            runCatching {
                repository.saveExpense(
                    tripId = tripId,
                    expenseId = dialog.expenseId,
                    draft = ExpenseDraft(category = dialog.category, amountCents = cents),
                    date = date
                )
            }.onSuccess {
                closeExpenseDialog()
            }
                .onFailure { e ->
                    updateExpenseDialog { it.copy(error = e.message ?: "保存失败") }
                }
        }
    }

    /** 删掉一笔支出，同样留一次撤销。提示条上写清是哪一类、多少钱 */
    fun deleteExpense(expense: Expense) {
        viewModelScope.launch {
            runCatching { repository.deleteExpense(expense.id) }
                .onSuccess {
                    updateTransient {
                        it.copy(
                            pendingUndo = PendingUndo.ExpenseItem(expense),
                            undoMessage = "已删掉${expense.category.label} " +
                                Money(expense.amountCents).symbol()
                        )
                    }
                }
                .onFailure { showMessage(it.message ?: "删除失败") }
        }
    }

    /** 撤销刚才那次删除：把删掉的那一行原样插回去（连 id 和顺序一起） */
    fun undoDelete() {
        val pending = transient.value.pendingUndo ?: return
        updateTransient { it.copy(pendingUndo = null, undoMessage = null) }
        viewModelScope.launch {
            runCatching {
                when (pending) {
                    is PendingUndo.Segment -> repository.restoreSegment(pending.tripId, pending.segment)
                    is PendingUndo.ExpenseItem -> repository.restoreExpense(pending.expense)
                }
            }.onFailure { showMessage(it.message ?: "撤销失败") }
        }
    }

    /**
     * 撤销条自己消失了，把这次机会收掉。
     *
     * [expected] 用来防误清：用户可能已经删了下一条，
     * 那时 state 里躺的是新的那条，不能被上一条提示条的收尾动作清掉。
     */
    fun clearUndo(expected: PendingUndo) {
        updateTransient { current ->
            if (current.pendingUndo == expected) {
                current.copy(pendingUndo = null, undoMessage = null)
            } else {
                current
            }
        }
    }

    // ---------- 页面级动作 ----------

    fun delete(onDeleted: () -> Unit) {
        viewModelScope.launch {
            runCatching { repository.softDelete(tripId) }
                .onSuccess { onDeleted() }
                .onFailure { showMessage(it.message ?: "删除失败") }
        }
    }

    /**
     * 右上角「保存」：新建的这趟正式记下来，然后退出。
     *
     * 空趟点保存没意义（列表里会出现一条什么都没有的卡片），
     * 所以拦一下，让用户先加一段运输。
     *
     * 【为什么先写库再 onExit】
     * 出栈会立刻销毁页面、清理 ViewModel，viewModelScope 跟着取消。
     * 先出栈再写库，写库的协程根本没机会跑（老版本空记录就是这么留下来的）。
     * 现在等 confirmed = 1 写成功，才回调退出。
     */
    fun saveAndExit(onExit: () -> Unit) {
        val ui = state.value
        if (ui.isEmpty) {
            showMessage("还没填内容，先加一段运输")
            return
        }
        viewModelScope.launch {
            runCatching { repository.confirmTrip(tripId) }
                .onSuccess {
                    // 先记账，再告诉列表「把这趟亮出来」：列表的月份筛选可能停在别的月份，
                    // 不处理的话这趟刚进库就又被筛掉，看起来就像没保存上
                    focus.request(tripId)
                    onExit()
                }
                .onFailure { showMessage(it.message ?: "保存失败") }
        }
    }

    /**
     * 丢掉这一趟：物理删除后退出。
     *
     * 只有「新建了、没点保存」的趟才走这里——
     * 它本来就还没进过列表，删掉不损失任何已经认可的账。
     * 同样等删完了才回调退出，避免「删一半页面先没了」。
     */
    fun discardAndExit(onExit: () -> Unit) {
        viewModelScope.launch {
            runCatching { repository.discardTrip(tripId) }
                .onFailure { showMessage(it.message ?: "删除失败") }
            onExit()
        }
    }

    fun dismissMessage() = updateTransient { it.copy(message = null) }

    private fun showMessage(text: String) = updateTransient { it.copy(message = text) }

    /** 弹窗状态和提示共用这一个入口，避免多处 _state.update 写重 */
    private fun updateTransient(transform: (TransientState) -> TransientState) =
        transient.update(transform)
}