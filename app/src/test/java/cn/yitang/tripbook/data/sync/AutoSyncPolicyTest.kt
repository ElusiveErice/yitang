package cn.yitang.tripbook.data.sync

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 自动同步的「什么时候动手」。
 *
 * 这一组全是「时间算术」，真机验一次要等十几秒，而且最难验的是
 * 「同步自己写库又触发一轮」——所以要能在测试里把表拨快拨慢。
 */
class AutoSyncPolicyTest {

    private val now = 1_700_000_000_000L

    private fun decide(
        trigger: AutoSyncTrigger,
        autoSyncEnabled: Boolean = true,
        configured: Boolean = true,
        lastSyncAt: Long? = now - 60 * 60_000L,
        lastAttemptAt: Long = 0L,
        lastFailureAt: Long = 0L,
        suppressUntil: Long = 0L
    ) = AutoSyncPolicy.shouldSync(
        trigger = trigger,
        autoSyncEnabled = autoSyncEnabled,
        configured = configured,
        now = now,
        lastSyncAt = lastSyncAt,
        lastAttemptAt = lastAttemptAt,
        lastFailureAt = lastFailureAt,
        suppressUntil = suppressUntil
    )

    @Test
    fun `关掉开关就什么都不做`() {
        assertFalse(decide(AutoSyncTrigger.OPEN, autoSyncEnabled = false, lastSyncAt = null))
        assertFalse(decide(AutoSyncTrigger.LOCAL_CHANGE, autoSyncEnabled = false))
    }

    @Test
    fun `没填云盘信息就不做`() {
        assertFalse(decide(AutoSyncTrigger.OPEN, configured = false, lastSyncAt = null))
        assertFalse(decide(AutoSyncTrigger.LOCAL_CHANGE, configured = false))
    }

    @Test
    fun `从没同步过 打开就拉`() {
        assertTrue(decide(AutoSyncTrigger.OPEN, lastSyncAt = null))
    }

    @Test
    fun `刚同步过四分钟 再打开不拉`() {
        assertFalse(decide(AutoSyncTrigger.OPEN, lastSyncAt = now - 4 * 60_000L))
    }

    @Test
    fun `隔了五分钟 再打开就拉`() {
        assertTrue(decide(AutoSyncTrigger.OPEN, lastSyncAt = now - 5 * 60_000L))
    }

    @Test
    fun `同步刚结束那一小段 库的变化不算数`() {
        // 这是同步自己写进去的回声，响应它就会自己触发自己
        assertFalse(
            decide(
                AutoSyncTrigger.LOCAL_CHANGE,
                lastAttemptAt = now - 60_000L,
                suppressUntil = now + 5_000L
            )
        )
        assertFalse(decide(AutoSyncTrigger.OPEN, suppressUntil = now + 1L))
    }

    @Test
    fun `改动后十秒就传太急`() {
        assertFalse(decide(AutoSyncTrigger.LOCAL_CHANGE, lastAttemptAt = now - 10_000L))
    }

    @Test
    fun `改动后过了二十秒可以传`() {
        assertTrue(decide(AutoSyncTrigger.LOCAL_CHANGE, lastAttemptAt = now - 20_000L))
    }

    @Test
    fun `从没自动同步过 改动就该传`() {
        assertTrue(decide(AutoSyncTrigger.LOCAL_CHANGE, lastAttemptAt = 0L))
    }

    @Test
    fun `刚失败过 别急着再打一次`() {
        // 断网时连改三笔，不该变成三个请求排队
        assertFalse(decide(AutoSyncTrigger.LOCAL_CHANGE, lastFailureAt = now - 30_000L))
    }

    @Test
    fun `失败两分钟后 可以再试`() {
        assertTrue(
            decide(
                AutoSyncTrigger.LOCAL_CHANGE,
                lastAttemptAt = now - 2 * 60_000L,
                lastFailureAt = now - 2 * 60_000L
            )
        )
    }

    @Test
    fun `失败不影响手动打开时的判断 只看上次同步时间`() {
        assertTrue(decide(AutoSyncTrigger.OPEN, lastSyncAt = now - 10 * 60_000L, lastFailureAt = now - 30_000L))
        assertFalse(decide(AutoSyncTrigger.OPEN, lastSyncAt = now - 60_000L, lastFailureAt = now - 30_000L))
    }
}
