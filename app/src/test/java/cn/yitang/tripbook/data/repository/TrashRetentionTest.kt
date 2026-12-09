package cn.yitang.tripbook.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 两个保留期的边界。
 *
 * 30 天是「界面还列不列」、60 天是「库里还留不留」，两者必须错开：
 * 一样长的话，另一台手机隔一个多月再打开，会把已删的趟当成本机缺数据推回来。
 */
class TrashRetentionTest {

    private val day = 24L * 60 * 60 * 1000

    /** 假装「现在是第 100 天」，界面上只列第 70 天之后删的 */
    private val since = 70 * day

    @Test
    fun `刚删的还在列表里`() {
        assertTrue(isVisibleInTrash(99 * day, since))
    }

    @Test
    fun `正好卡在 30 天那一天仍然留着`() {
        assertTrue(isVisibleInTrash(since, since))
    }

    @Test
    fun `早一毫秒就不列了`() {
        assertFalse(isVisibleInTrash(since - 1, since))
    }

    @Test
    fun `没删过的行不算最近删除`() {
        assertFalse(isVisibleInTrash(null, since))
    }

    @Test
    fun `墓碑必须比界面列出的窗口活得更久`() {
        assertEquals(60L, TripRepository.TOMBSTONE_KEEP_DAYS)
        assertEquals(30L, TripRepository.TRASH_KEEP_DAYS)
        assertTrue(TripRepository.TOMBSTONE_KEEP_DAYS > TripRepository.TRASH_KEEP_DAYS)
    }
}
