package cn.yitang.tripbook.ui.trip

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cn.yitang.tripbook.core.Money
import cn.yitang.tripbook.core.sanitizeMoneyInput
import cn.yitang.tripbook.data.local.entity.ExpenseCategory
import cn.yitang.tripbook.data.repository.ExpenseDraft
import cn.yitang.tripbook.data.repository.SegmentDraft
import cn.yitang.tripbook.data.repository.TripDraft
import cn.yitang.tripbook.data.repository.TripRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

/**
 * 编辑页里「一段运输」的界面状态。
 *
 * 【为什么金额是 String 而不是 Money】
 * 用户输入过程有中间态："12." "12.3" "12.35"。
 * 如果一边输入一边转成 Money，输入 "12." 的瞬间会变成 1200 再回写成 "12"，
 * 光标乱跳，小数点根本打不进去。
 * 所以输入框绑 String，只在「要算钱」和「要保存」两个时刻才解析。
 *
 * 【key 是干什么的】
 * 这是给 Compose 列表用的「稳定身份」，不是数据库 id。
 * 新建的段还没有数据库 id，删了重加的段 id 也会变，所以用一个纯前端自增的数。
 */
data class SegmentRow(
    val key: Long,
    val fromPlace: String = "",
    val toPlace: String = "",
    val cargoName: String = "",
    val freightText: String = "",
    val infoFeeText: String = ""
) {
    /**
     * 判断这一段是不是「真的填了点东西」。
     * 保存时用它过滤掉用户加了但没填的空行，
     * 否则整趟会莫名其妙多出几段「未填路线」。
     */
    fun hasContent(): Boolean =
        fromPlace.isNotBlank() || toPlace.isNotBlank() ||
            cargoName.isNotBlank() || (Money.parse(freightText)?.cents ?: 0L) > 0L
}

/** 一笔支出的界面状态，理由同上：金额用 String */
data class ExpenseRow(
    val key: Long,
    val category: ExpenseCategory = ExpenseCategory.FUEL,
    val amountText: String = ""
)

/**
 * 编辑页的完整状态。
 *
 * 所有界面需要的东西都在这一个对象里，Composable 只需要读它。
 * 屏幕旋转、进程被回收重建后，只要 ViewModel 还在，用户填的表单一个字都不会丢。
 *
 * 【v2 精简】去掉了 plateNo / startPlace / endPlace：
 * 只有一辆车，车牌每趟都一样，填它是纯负担；起终点由分段自然体现。
 */
data class TripEditUiState(
    val loading: Boolean = false,
    val tripId: Long = 0L,          // 0 = 新建
    val createdAt: Long = 0L,       // 编辑时要原样带回数据库，不能让 @Update 覆盖成 0
    val departDate: LocalDate = LocalDate.now(),
    val returnDate: LocalDate? = null,
    val segments: List<SegmentRow> = emptyList(),
    val expenses: List<ExpenseRow> = emptyList(),
    val saving: Boolean = false,
    val finished: Boolean = false,  // 保存成功 → 界面据此关页面
    val error: String? = null       // 非空 → 界面弹 Snackbar
) {
    /**
     * 【计算属性，不是字段】
     * 每次读取都会重新算一遍。因为 State 是不可变 data class，
     * 输入一变整个对象就是新实例，这三个 getter 自然跟着更新，
     * 不需要手动维护「总运费」这种冗余字段，也就不会出现算漏的 bug。
     */
    val totalFreight: Money
        get() = segments.fold(Money.ZERO) { acc, row ->
            acc + (Money.parse(row.freightText) ?: Money.ZERO)
        }

    val totalCost: Money
        get() = expenses.fold(Money.ZERO) { acc, row ->
            acc + (Money.parse(row.amountText) ?: Money.ZERO)
        }

    /** 底部条的毛利。编辑页做粗略预估，不扣信息费（详情页才算净的） */
    val grossProfit: Money get() = totalFreight - totalCost
}

/**
 * 编辑页 ViewModel。
 *
 * 【tripId 从哪来 —— 全项目最容易看不懂的一行】
 * 构造函数里没有 tripId 参数，但下面却读到了 savedStateHandle.get<Long>("tripId")。
 * 来源是导航：navigate(TripEditRoute(tripId = 12)) 时，
 * Navigation 把路由类的字段拆开塞进这个页面的 SavedStateHandle，
 * Hilt 创建 ViewModel 时把这份 handle 注入进来。
 * 所以 "tripId" 这个字符串必须和 TripEditRoute 的字段名一模一样。
 */
@HiltViewModel
class TripEditViewModel @Inject constructor(
    private val repository: TripRepository,
    savedStateHandle: SavedStateHandle
) : ViewModel() {

    // 0 表示新建。用 get<Long> 而不是 get<Int>，因为路由里声明的是 Long
    private val tripId: Long = savedStateHandle.get<Long>("tripId") ?: 0L

    /**
     * 本地 key 生成器。
     * 从 1000 开始，避开从数据库读出来的 0、1、2…（init 里给已有行按 index 编号），
     * 这样「新建一行」的 key 永远不可能和「已有行」撞车。
     */
    private var nextKey: Long = 1000L

    /**
     * _state 是可变内核，state 是只读外壳。
     * 对外只暴露 StateFlow，修改只能走下面的 onXxx 方法——
     * 界面拿不到写权限，就不可能偷偷改状态。
     */
    private val _state = MutableStateFlow(
        TripEditUiState(
            loading = tripId != 0L,     // 编辑已有趟次要先查库
            tripId = tripId,
            // 新建时先给一个空分段，一进来就能直接填
            segments = if (tripId == 0L) listOf(SegmentRow(key = 0L)) else emptyList()
        )
    )
    val state: StateFlow<TripEditUiState> = _state.asStateFlow()

    /**
     * 初始化只做一件事：如果是编辑模式，把数据库里的数据搬进 State。
     */
    init {
        if (tripId != 0L) {
            viewModelScope.launch {
                /**
                 * 【为什么用 .first() 而不是持续 collect】
                 * 编辑页是「一次性载入」：进来时灌数据，
                 * 之后用户改的是 State 副本，保存时才写回数据库。
                 * 如果这里 collect 数据库，用户正在输入时外部一有变动就会把输入覆盖掉。
                 */
                val detail = repository.observeTrip(tripId).first()
                if (detail == null) {
                    _state.update { it.copy(loading = false, error = "这一趟找不到了") }
                    return@launch
                }

                // 数据库实体 → 界面行。金额从「分」转成「元」文本，空值给空串
                val segmentRows = detail.orderedSegments()
                    .mapIndexed { index, segment ->
                        SegmentRow(
                            key = index.toLong(),
                            fromPlace = segment.fromPlace,
                            toPlace = segment.toPlace,
                            cargoName = segment.cargoName,
                            freightText = if (segment.freightCents > 0L) {
                                Money(segment.freightCents).plain()
                            } else {
                                ""
                            },
                            infoFeeText = if (segment.infoFeeCents > 0L) {
                                Money(segment.infoFeeCents).plain()
                            } else {
                                ""
                            }
                        )
                    }
                    // 兜一层：真没分段就补一个空行给用户填
                    .ifEmpty { listOf(SegmentRow(key = 0L)) }

                val expenseRows = detail.expenses.mapIndexed { index, expense ->
                    ExpenseRow(
                        key = index.toLong(),
                        category = expense.category,
                        amountText = if (expense.amountCents > 0L) {
                            Money(expense.amountCents).plain()
                        } else {
                            ""
                        }
                    )
                }

                // 整体替换 State（不是 copy），因为这是「载入完成」这一次性事件
                _state.value = TripEditUiState(
                    loading = false,
                    tripId = detail.trip.id,
                    createdAt = detail.trip.createdAt,
                    departDate = detail.trip.departDate,
                    returnDate = detail.trip.returnDate,
                    segments = segmentRows,
                    expenses = expenseRows
                )
            }
        }
    }

    // ---------- 基本信息 ----------
    // 每个方法都是「算一个新 State 换掉旧的」。
    // update {} 是线程安全的原子操作，可以放心在协程里调。

    fun onDepartDateChange(date: LocalDate) = _state.update { it.copy(departDate = date) }

    fun onReturnDateChange(date: LocalDate?) = _state.update { it.copy(returnDate = date) }

    // ---------- 分段 ----------

    fun addSegment() {
        // 追加一行空段，key 用自增数，保证不和已有行冲突
        _state.update { it.copy(segments = it.segments + SegmentRow(key = nextKey++)) }
    }

    fun removeSegment(key: Long) {
        _state.update { current ->
            val remaining = current.segments.filterNot { it.key == key }
            // 删到一段不剩时自动补一个空行：界面上「零分段」没法保存，
            // 与其让用户困惑，不如立刻给回一个可填的行
            current.copy(segments = remaining.ifEmpty { listOf(SegmentRow(key = nextKey++)) })
        }
    }

    /**
     * 修改某一段的通用入口。
     *
     * 【为什么用「传一个函数」而不是每个字段写一个 onXxx】
     * 段里有 6 个字段，全写就是 6 个样板方法。
     * 这里把「怎么改」作为 transform 传进来：
     *     updateSegment(key) { it.copy(fromPlace = "芜湖") }
     * 一个方法覆盖所有字段，还保证「只改目标行、其他行原样保留」。
     */
    fun updateSegment(key: Long, transform: (SegmentRow) -> SegmentRow) {
        _state.update { current ->
            current.copy(
                segments = current.segments.map { row ->
                    if (row.key == key) transform(row) else row
                }
            )
        }
    }

    // 金额输入统一走 sanitizeMoneyInput，State 里存的永远是干净字符串
    fun onSegmentFreightChange(key: Long, value: String) =
        updateSegment(key) { it.copy(freightText = sanitizeMoneyInput(value)) }

    fun onSegmentInfoFeeChange(key: Long, value: String) =
        updateSegment(key) { it.copy(infoFeeText = sanitizeMoneyInput(value)) }

    // ---------- 支出 ----------

    fun addExpense() {
        _state.update { it.copy(expenses = it.expenses + ExpenseRow(key = nextKey++)) }
    }

    fun removeExpense(key: Long) {
        // 支出不强制留一行：这趟没花钱很正常
        _state.update { current ->
            current.copy(expenses = current.expenses.filterNot { it.key == key })
        }
    }

    fun updateExpense(key: Long, transform: (ExpenseRow) -> ExpenseRow) {
        _state.update { current ->
            current.copy(
                expenses = current.expenses.map { row ->
                    if (row.key == key) transform(row) else row
                }
            )
        }
    }

    fun onExpenseAmountChange(key: Long, value: String) =
        updateExpense(key) { it.copy(amountText = sanitizeMoneyInput(value)) }

    fun dismissError() = _state.update { it.copy(error = null) }

    /**
     * 保存。
     * 步骤：取快照 → 校验 → 转成 Draft → 交给 Repository（单事务写库）→ 置 finished。
     */
    fun save() {
        /**
         * 【为什么第一行先拍个快照】
         * 后面要连着读好几次 state，如果每次读 _state.value，
         * 中间万一有别的更新插进来，校验和实际保存的数据就可能不一致。
         */
        val snapshot = _state.value

        // 防重复点击
        if (snapshot.saving) return

        // 过滤掉「加了但没填」的空段
        val segments = snapshot.segments.filter { it.hasContent() }
        if (segments.isEmpty()) {
            _state.update { it.copy(error = "至少填一段运输，路线或运费填一个") }
            return
        }

        viewModelScope.launch {
            _state.update { it.copy(saving = true, error = null) }
            // runCatching 包住，任何异常都变成「一条提示」，不会闪退
            runCatching {
                repository.save(
                    TripDraft(
                        tripId = snapshot.tripId,
                        createdAt = snapshot.createdAt,
                        departDate = snapshot.departDate,
                        returnDate = snapshot.returnDate,
                        // 勾了「跑完了」就是 CLOSED，否则还在途
                        // 不再传 status：状态由 returnDate 推导（见 Trip.status），
                        // 填了回家日期就是已结束，没填就是在途
                        segments = segments.map { row ->
                            SegmentDraft(
                                fromPlace = row.fromPlace,
                                toPlace = row.toPlace,
                                cargoName = row.cargoName,
                                // 文本 → 分。解析失败按 0 处理，绝不抛异常中断保存。
                                // 放空的段这里天然就是 0，不用特判。
                                freightCents = Money.parse(row.freightText)?.cents ?: 0L,
                                infoFeeCents = Money.parse(row.infoFeeText)?.cents ?: 0L
                            )
                        },
                        expenses = snapshot.expenses
                            .map { row ->
                                ExpenseDraft(
                                    category = row.category,
                                    amountCents = Money.parse(row.amountText)?.cents ?: 0L
                                )
                            }
                            // 金额为 0 的支出没有意义，直接丢掉
                            .filter { it.amountCents > 0L }
                    )
                )
            }.onSuccess {
                // 不直接导航，只改状态；界面看到 finished = true 再关页面
                _state.update { it.copy(saving = false, finished = true) }
            }.onFailure { throwable ->
                _state.update {
                    it.copy(saving = false, error = throwable.message ?: "保存失败")
                }
            }
        }
    }
}