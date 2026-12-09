package cn.yitang.tripbook.ui.trip

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cn.yitang.tripbook.data.local.model.TripWithDetails
import cn.yitang.tripbook.data.repository.TripRepository
import cn.yitang.tripbook.data.sync.SyncOutcome
import cn.yitang.tripbook.data.sync.SyncRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

/** 月份筛选里的一个选项，key = "2026-12" */
data class MonthOption(val key: String, val label: String)

/**
 * 列表页当前的筛选条件。
 *
 * 【为什么没有搜索词】
 * 有了「城市」这一格，再留一个搜索框就是同一件事说两遍：
 * 想找「上个月往长沙那趟」，点城市比打字快，而且不用想该打「长沙」还是「长沙市」。
 * 货物不值得单独筛——一条线上拉的货常换，按货物筛出来往往就一两趟，翻两下就找到了。
 */
data class ListFilter(
    val onlyUnreceived: Boolean = false,
    /** null = 不限月份 */
    val monthKey: String? = null,
    /** null = 不限城市 */
    val city: String? = null
) {
    /** 有没有任何一个条件生效，用来决定那三个格子要不要变色 */
    val active: Boolean get() = onlyUnreceived || monthKey != null || city != null
}

/**
 * 列表页的状态。
 * 界面层拿到什么就画什么，不做任何计算。
 */
data class TripListUiState(
    val loading: Boolean = true,
    val items: List<TripListItem> = emptyList(),
    val filter: ListFilter = ListFilter(),
    /** 可选的月份：只列真有记录的月份，有多少列多少 */
    val months: List<MonthOption> = emptyList(),
    /** 可选的城市：从已经录过的分段里长出来，按跑过的次数从多到少 */
    val cities: List<String> = emptyList(),
    /** 库里一条记录都没有。要跟「筛完没结果」分开：前者该引导记账，后者该提示换个条件 */
    val empty: Boolean = false,
    /** 「最近删除」里的趟，空列表时界面上不出现入口 */
    val deleted: List<DeletedTripItem> = emptyList()
)

/**
 * 下拉刷新那一下的状态。
 *
 * 【为什么不塞进 [TripListUiState]】
 * 那个 state 是「数据库 + 筛选条件」算出来的纯投影，每次数据一变整份重建。
 * 把「正在拉取」「刚才那句话」混进去，就得在 combine 里带上一个跟账目无关的流，
 * 以后每加一个临时状态都要再动一次那条 combine。两件事分开放。
 */
data class RefreshState(
    val running: Boolean = false,
    /** 一次性提示，界面弹完 snackbar 就调 consumeRefreshMessage 清掉 */
    val message: String? = null
)

/**
 * 列表页的 ViewModel。
 *
 * 【这个类为什么这么短】
 * 因为它是「纯转换」：数据库变了、或者筛选条件变了 → 重新算一遍展示数据 → 推给界面。
 *
 * 【关键在 stateIn 这一句】
 * - combine：数据库 + 筛选条件，任意一个变就重算
 * - stateIn：把「冷流」变成「热流」（StateFlow），并且缓存最新值
 * - WhileSubscribed(5_000)：没有订阅者超过 5 秒就暂停上游查询。
 *   为什么要留 5 秒？因为横竖屏切换、页面跳转时会有短暂的无订阅间隙，
 *   立刻停止的话会白白重查一次数据库、界面还会闪一下 loading。
 * - initialValue：第一帧立即有值可画，不用等数据库返回。
 *
 * 【为什么筛选在内存里做，不加 SQL】
 * 一年几百趟，全读进内存再筛一次是毫秒级的；走 SQL 就得给「搜索词、只看未收、月份」
 * 拼一段动态 WHERE，还要把 `freightReceived` 的判断搬进 SQL——那套口径在
 * ProfitCalculator 里已经有一份了，写第二份迟早对不上。
 */
@HiltViewModel
class TripListViewModel @Inject constructor(
    private val repository: TripRepository,
    private val sync: SyncRepository,
    private val focus: TripFocusStore
) : ViewModel() {

    private val filter = MutableStateFlow(ListFilter())

    /** 让列表滚到某一趟。界面滚完调 [consumeScrollTarget] 清掉；null = 不用滚 */
    private val _scrollToTripId = MutableStateFlow<Long?>(null)
    val scrollToTripId: StateFlow<Long?> = _scrollToTripId

    init {
        // 「最近删除」只留 30 天：开机（= 列表页第一次被创建）时清一次过期数据。
        // 不做定时任务——这个 App 没有常驻后台的理由，一次启动清一次就够，
        // 而且这条 DELETE 是幂等的，ViewModel 重建多跑几次也没有副作用。
        viewModelScope.launch {
            runCatching { repository.purgeTrash() }
        }

        // 从详情页回来：把刚动过的那一趟摆到眼前。
        //
        // 【为什么在这里改筛选条件，而不是在详情页改】
        // 筛选是列表页自己的状态，详情页不该知道列表停在哪个月。
        // 这里收到 id 只做两件事：把它从筛选之外捞回可见范围、给界面一个滚动目标。
        viewModelScope.launch {
            focus.pending.collect { id ->
                if (id == null) return@collect
                // 先清信号：下面的查询要等 Room 发一次数据，别让它在这期间被重复处理
                focus.consume()
                val detail = runCatching { repository.observeTrip(id).first() }.getOrNull()
                    ?: return@collect
                filter.update { adjustFilterToShow(it, detail) }
                _scrollToTripId.value = id
            }
        }
    }

    /** 界面滚到了目标位置，把这次请求收掉，免得每次列表刷新又滚一遍 */
    fun consumeScrollTarget() = _scrollToTripId.update { null }

    val uiState: StateFlow<TripListUiState> =
        combine(
            repository.observeTrips(),
            repository.observeDeletedTrips(),
            filter
        ) { trips, deleted, f ->
            // 月份和城市选项都从全部数据里长出来，不受当前筛选影响——
            // 否则筛过一次，可选项就只剩筛完的那几个月/几个城市，再也选不回去了
            val months = trips
                .map { it.trip.departDate.monthKey() to it.trip.departDate.monthLabel() }
                .distinctBy { it.first }
                .sortedByDescending { it.first }
                .map { MonthOption(key = it.first, label = it.second) }

            // 城市按「跑过多少次」排：常跑的地方排前面，选起来少滑一屏
            val cities = trips
                .flatMap { t -> t.segments.flatMap { listOf(it.fromPlace, it.toPlace) } }
                .filter { it.isNotBlank() }
                .groupingBy { it }
                .eachCount()
                .entries
                .sortedByDescending { it.value }
                .map { it.key }

            TripListUiState(
                loading = false,
                items = trips.filter { it.matches(f) }.map { it.toListItem() },
                filter = f,
                months = months,
                cities = cities,
                empty = trips.isEmpty(),
                deleted = deleted.map { it.toDeletedItem() }
            )
        }.stateIn(
            scope = viewModelScope,                       // 跟随 ViewModel 生命周期，销毁时自动取消
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = TripListUiState()              // 默认 loading = true
        )

    fun toggleOnlyUnreceived() = filter.update { it.copy(onlyUnreceived = !it.onlyUnreceived) }

    /** 传 null 表示「不限月份」 */
    fun setMonth(monthKey: String?) = filter.update { it.copy(monthKey = monthKey) }

    /** 传 null 表示「不限城市」 */
    fun setCity(city: String?) = filter.update { it.copy(city = city) }

    /** 三个格子一起清空 */
    fun clearFilter() = filter.update { ListFilter() }

    /**
     * 点「记一趟」：先落一条只有今天日期的记录，拿到 id 再跳详情页。
     *
     * 为什么不直接跳一个「新建页」：
     * 详情页的日期、分段、支出都是「改完立刻写库」，
     * 没有 tripId 就无处可写。所以先建记录，详情页就是编辑页。
     *
     * 【v10：这条记录是 confirmed = false 的，列表查不到】
     * 详情页点了右上角「保存」才翻成 1；没点就退出，详情页会把它物理删掉。
     */
    fun createTrip(onCreated: (Long) -> Unit) {
        viewModelScope.launch {
            val id = repository.createTrip()
            onCreated(id)
        }
    }

    /**
     * 在列表上直接点「未收 → 已收」。
     *
     * 为什么列表页也要能点：钱到账那一刻，人多半正拿着手机看列表，
     * 为了标一下专门进详情页再退出来，纯属多余动作。
     *
     * 界面不用自己改状态：标签是数据库的投影，
     * UPDATE 一落地 observeTrips() 就会推一份新数据上来，标签自己变色。
     */
    fun setFreightReceived(segmentId: Long, received: Boolean) {
        viewModelScope.launch {
            // 本地库的一条 UPDATE，失败几乎没有可操作性，不打扰用户
            runCatching { repository.setFreightReceived(segmentId, received) }
        }
    }

    /**
     * 从「最近删除」里捞回一趟。
     *
     * 不用传回调：恢复之后 observeTrips / observeDeletedTrips 都会推新值，
     * 回收站里那一条自己消失、列表里那一条自己出现，比任何 Toast 都直接。
     */
    fun restoreTrip(tripId: Long) {
        viewModelScope.launch {
            runCatching { repository.restoreTrip(tripId) }
        }
    }

    // ---------- 下拉刷新 ----------

    private val _refresh = MutableStateFlow(RefreshState())
    val refresh: StateFlow<RefreshState> = _refresh

    /** 上一次下拉的时刻，用来挡掉手指一抖连拉两下 */
    private var lastRefreshAt = 0L

    /**
     * 下拉 = 「我现在就要最新的」。
     *
     * 【为什么直接调 sync.sync() 而不是新写一套拉取】
     * 同步是一整圈「读云端 → 合并 → 落库 → 回传」。只拉不传会让本机的新账一直挂在本地，
     * 而用户按不下拉的这一刻，正是他最可能刚记完一笔的时候。
     * SyncRepository 里那把 mutex 保证它和自动同步、设置页的手动同步不会同时上传。
     *
     * 【为什么关掉自动同步也允许下拉】
     * 那个开关管的是「App 自己什么时候花流量」，下拉是用户明确要求的，
     * 用一个开关把显式动作也锁死，只会让人以为坏了。
     *
     * 【结果为什么是一句话而不是弹框】
     * 弹框是手动同步的产物（他专门去点了一个按钮，值得一个确认）。
     * 下拉是随手动作，做完了给一句「已经是最新的」就够，失败也只用一句话说清。
     */
    fun refreshFromCloud() {
        if (_refresh.value.running) return
        val now = System.currentTimeMillis()
        // 手一抖容易连拉两下；5 秒内只认第一次
        if (now - lastRefreshAt < REFRESH_COOLDOWN_MS) return
        lastRefreshAt = now
        _refresh.value = RefreshState(running = true)

        viewModelScope.launch {
            val outcome = runCatching { sync.sync() }
                .getOrElse { SyncOutcome.Failed(it.message ?: "未知错误") }
            _refresh.value = RefreshState(running = false, message = refreshSummary(outcome))
        }
    }

    fun consumeRefreshMessage() {
        _refresh.update { it.copy(message = null) }
    }

    private companion object {
        const val REFRESH_COOLDOWN_MS = 5_000L
    }
}

/**
 * 下拉结束后那句话。和设置页弹框是同一套口径，只是更短——
 * 弹出的 snackbar 只有一行，长了会被截断。
 *
 * 【为什么这里不报条数】
 * `changedRows` 数的是「落库的行」：一趟里改了一个分段也算两行。
 * 报给用户就变成「改了一趟却说同步过来 2 项」，像是多出一趟账。
 * 所以下拉只说「有没有拉到新东西」，具体的行数留给设置页那次手动同步去说。
 */
internal fun refreshSummary(outcome: SyncOutcome): String = when (outcome) {
    is SyncOutcome.Success -> when {
        outcome.changedRows > 0 -> "拉到了新改动"
        outcome.uploaded -> "这台手机的改动已经传上去了"
        else -> "已经是最新的"
    }

    is SyncOutcome.AuthFailed -> "登录失败：${outcome.reason}"
    is SyncOutcome.Failed -> "同步失败：${outcome.reason}"
    SyncOutcome.NotConfigured -> "还没配置云盘，去设置里填一下"
}

/**
 * 把筛选条件调整到「至少能看见这一趟」。
 *
 * 【为什么按单条趟反推，而不是把筛选整份清空】
 * 清空最简单，但会顺手抹掉用户自己点出来的条件（比如他正只看「未收」）。
 * 只放开**恰好挡住这一趟**的那一项，其余原样保留——
 * 改完之后这趟一定在列表里，别的条件也不至于莫名其妙全没了。
 *
 * 三个条件都按 [matches] 的同一套口径判断，不另写一份规则：
 * 改完再拿 matches 验一次，必须为 true（单测钉住了这一点）。
 */
internal fun adjustFilterToShow(f: ListFilter, trip: TripWithDetails): ListFilter {
    var out = f

    // 月份：只有「确实是月份把它挡掉了」才动它。原来就不限月份的话，保持不限
    val month = trip.trip.departDate.monthKey()
    val monthKey = out.monthKey
    if (monthKey != null && monthKey != month) {
        out = out.copy(monthKey = month)
    }

    val city = out.city
    if (city != null && trip.segments.none { it.fromPlace == city || it.toPlace == city }) {
        out = out.copy(city = null)
    }

    if (out.onlyUnreceived && trip.segments.none { it.freightCents > 0L && !it.freightReceived }) {
        out = out.copy(onlyUnreceived = false)
    }

    return out
}

/**
 * 一趟是否满足筛选条件。三个条件是「而且」的关系。
 */
internal fun TripWithDetails.matches(f: ListFilter): Boolean {
    if (f.monthKey != null && trip.departDate.monthKey() != f.monthKey) return false

    if (f.onlyUnreceived) {
        val owes = segments.any { it.freightCents > 0L && !it.freightReceived }
        if (!owes) return false
    }

    if (f.city != null) {
        // 城市是精确相等，不是包含：选项本身来自已录入的数据，不会出现「长沙」和「长沙市」两种写法
        val hit = segments.any { it.fromPlace == f.city || it.toPlace == f.city }
        if (!hit) return false
    }

    return true
}

/** "2026-12"，字典序正好等于时间序 */
private fun LocalDate.monthKey(): String = "%04d-%02d".format(year, monthValue)

/** 月份选项上显示的字 */
private fun LocalDate.monthLabel(): String = "${year}年${monthValue}月"