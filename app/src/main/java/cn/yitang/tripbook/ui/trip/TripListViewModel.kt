package cn.yitang.tripbook.ui.trip

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cn.yitang.tripbook.data.local.model.TripWithDetails
import cn.yitang.tripbook.data.repository.TripRepository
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
    private val repository: TripRepository
) : ViewModel() {

    private val filter = MutableStateFlow(ListFilter())

    init {
        // 「最近删除」只留 30 天：开机（= 列表页第一次被创建）时清一次过期数据。
        // 不做定时任务——这个 App 没有常驻后台的理由，一次启动清一次就够，
        // 而且这条 DELETE 是幂等的，ViewModel 重建多跑几次也没有副作用。
        viewModelScope.launch {
            runCatching { repository.purgeTrash() }
        }
    }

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
}

/**
 * 一趟是否满足筛选条件。三个条件是「而且」的关系。
 */
private fun TripWithDetails.matches(f: ListFilter): Boolean {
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