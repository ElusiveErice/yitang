package cn.yitang.tripbook.ui.trip

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cn.yitang.tripbook.data.repository.TripRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 列表页的状态。
 * 只有一个 loading 标志 + 一个已经算好的展示列表——
 * 界面层拿到什么就画什么，不做任何计算。
 */
data class TripListUiState(
    val loading: Boolean = true,
    val items: List<TripListItem> = emptyList()
)

/**
 * 列表页的 ViewModel。
 *
 * 【这个类为什么这么短】
 * 因为它是「纯转换」：数据库变了 → 重新算一遍展示数据 → 推给界面。
 * 没有用户操作需要处理，所以没有一行事件处理代码。
 *
 * 【关键在 stateIn 这一句】
 * - map：把数据库的 TripWithDetails 转成界面要的 TripListItem（运费、毛利都算好）
 * - stateIn：把「冷流」变成「热流」（StateFlow），并且缓存最新值
 * - WhileSubscribed(5_000)：没有订阅者超过 5 秒就暂停上游查询。
 *   为什么要留 5 秒？因为横竖屏切换、页面跳转时会有短暂的无订阅间隙，
 *   立刻停止的话会白白重查一次数据库、界面还会闪一下 loading。
 * - initialValue：第一帧立即有值可画，不用等数据库返回。
 */
@HiltViewModel
class TripListViewModel @Inject constructor(
    private val repository: TripRepository
) : ViewModel() {

    val uiState: StateFlow<TripListUiState> = repository.observeTrips()
        .map { trips ->
            TripListUiState(
                loading = false,
                items = trips.map { it.toListItem() }
            )
        }
        .stateIn(
            scope = viewModelScope,                       // 跟随 ViewModel 生命周期，销毁时自动取消
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = TripListUiState()              // 默认 loading = true
        )

    /**
     * 点「记一趟」：先落一条只有今天日期的记录，拿到 id 再跳详情页。
     *
     * 为什么不直接跳一个「新建页」：
     * 详情页的日期、分段、支出都是「改完立刻写库」，
     * 没有 tripId 就无处可写。所以先建记录，详情页就是编辑页。
     *
     * 【v10：这条记录是 confirmed = false 的，列表查不到】
     * 详情页点了右上角「确定」才翻成 1；没点就退出，详情页会把它物理删掉。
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
}