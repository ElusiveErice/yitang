package cn.yitang.tripbook.data.sync

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「云端那份和合并结果是不是同一本账」的判断。
 *
 * 这个判断写错过的代价很具体：真机上第一版是拿「本机要不要改」来替代它的，
 * 结果新记的那趟永远传不上去，界面还喜滋滋地报「两边本来就是一样的」。
 * 所以它值得单独钉四条用例。
 */
class SameBookTest {

    private fun trip(uuid: String, updatedAt: Long = 100L) = SyncTrip(
        uuid = uuid,
        departDate = "2026-12-09",
        createdAt = 1L,
        updatedAt = updatedAt
    )

    private fun snapshot(
        trips: List<SyncTrip> = emptyList(),
        tombstones: List<SyncTombstone> = emptyList(),
        generatedAt: Long = 1L,
        deviceId: String = "a"
    ) = SyncSnapshot(
        generatedAt = generatedAt,
        deviceId = deviceId,
        trips = trips,
        tombstones = tombstones
    )

    @Test
    fun `生成时间和设备不同不算不一样`() {
        val a = snapshot(listOf(trip("t1")), generatedAt = 1L, deviceId = "phone-a")
        val b = snapshot(listOf(trip("t1")), generatedAt = 999L, deviceId = "phone-b")
        assertTrue(sameBook(a, b))
    }

    @Test
    fun `对面少一趟就是不一样`() {
        val local = snapshot(listOf(trip("t1"), trip("t2")))
        val cloud = snapshot(listOf(trip("t1")))
        assertFalse(sameBook(cloud, local))
    }

    @Test
    fun `顺序不同不算不一样`() {
        val a = snapshot(listOf(trip("t1"), trip("t2")))
        val b = snapshot(listOf(trip("t2"), trip("t1")))
        assertTrue(sameBook(a, b))
    }

    @Test
    fun `同一趟的内容改了就是不一样`() {
        val a = snapshot(listOf(trip("t1", updatedAt = 100L)))
        val b = snapshot(listOf(trip("t1", updatedAt = 200L)))
        assertFalse(sameBook(a, b))
    }

    @Test
    fun `墓碑少一条就是不一样`() {
        val tombstone = SyncTombstone(uuid = "s1", tableName = "trip_segments", deletedAt = 5L)
        val a = snapshot(trips = listOf(trip("t1")), tombstones = listOf(tombstone))
        val b = snapshot(trips = listOf(trip("t1")))
        assertFalse(sameBook(a, b))
    }
}
