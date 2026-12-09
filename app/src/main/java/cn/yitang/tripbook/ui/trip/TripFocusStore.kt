package cn.yitang.tripbook.ui.trip

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 「刚从详情页出来，让列表把这趟亮出来」的一次性信号。
 *
 * 【为什么需要它】
 * 详情页的修改是立刻落库的，列表页只是数据库的投影，所以数据本身不需要传。
 * 但**看不见**这件事是列表自己的状态造成的：月份筛选停在 12 月，
 * 而这趟的出车日是 11 月 30 日——账好好的，人却以为丢了。
 * 这条信号只回答一个问题：回到列表时该把哪一趟摆到眼前。
 *
 * 【为什么放内存里、不落盘】
 * 它描述的是「这一次回来的这一刻」，关掉 App 就失效，
 * 持久化反而会留下一条指向旧 id 的垃圾信号。
 *
 * 【为什么不是 Event 流（SharedFlow）】
 * 列表页在导航栈里会被销毁重建，StateFlow 能在重建时把「还没被处理的那一次」
 * 再交出来一遍；用一次性事件的话，重建那一刻正好错过就永远丢了。
 */
@Singleton
class TripFocusStore @Inject constructor() {

    private val _pending = MutableStateFlow<Long?>(null)

    /** 待处理的趟 id（本机自增 id）；null = 没有 */
    val pending: StateFlow<Long?> = _pending

    fun request(tripId: Long) {
        _pending.value = tripId
    }

    fun consume() {
        _pending.value = null
    }
}
