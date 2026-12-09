package cn.yitang.tripbook.ui.trip

import cn.yitang.tripbook.data.sync.SyncOutcome
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 下拉刷新结束后那一句话的取舍：
 * 拉到了东西只说「有新东西」，不报行数——一趟改一个分段也算两行，报数字会让人以为多了一趟账；
 * 「传上去了」只在真的往云端写过时才提；什么都没发生就说「已经是最新的」。
 */
class RefreshSummaryTest {

    @Test
    fun `落库了行就说拉到新改动，不报行数`() {
        val outcome = SyncOutcome.Success(changedRows = 2, totalTrips = 1, uploaded = false)
        assertEquals("拉到了新改动", refreshSummary(outcome))
    }

    @Test
    fun `拉到东西且同时上传了，先说拉到新改动`() {
        val outcome = SyncOutcome.Success(changedRows = 3, totalTrips = 5, uploaded = true)
        assertEquals("拉到了新改动", refreshSummary(outcome))
    }

    @Test
    fun `没拉到东西但往云端写过，就说改动已上传`() {
        val outcome = SyncOutcome.Success(changedRows = 0, totalTrips = 5, uploaded = true)
        assertEquals("这台手机的改动已经传上去了", refreshSummary(outcome))
    }

    @Test
    fun `两边一样就直说已经是最新的`() {
        val outcome = SyncOutcome.Success(changedRows = 0, totalTrips = 5, uploaded = false)
        assertEquals("已经是最新的", refreshSummary(outcome))
    }

    @Test
    fun `失败带上原因，不吞掉`() {
        assertEquals("同步失败：连不上服务器", refreshSummary(SyncOutcome.Failed("连不上服务器")))
    }

    @Test
    fun `登录失败和普通失败分开说，用户该去改的是密码`() {
        assertEquals("登录失败：401", refreshSummary(SyncOutcome.AuthFailed("401")))
    }

    @Test
    fun `没配置云盘时指向设置页，而不是报错`() {
        assertEquals("还没配置云盘，去设置里填一下", refreshSummary(SyncOutcome.NotConfigured))
    }
}
