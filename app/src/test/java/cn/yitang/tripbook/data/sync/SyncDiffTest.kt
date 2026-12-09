package cn.yitang.tripbook.data.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「合并结果 → 要写哪些行」的比对逻辑。
 *
 * 这里最容易犯的错不是算错，而是**多写**：每同步一次就把所有行重写一遍，
 * 界面会闪、墓碑撤销会被反复触发，而且「有没有变化」这个判断失效，
 * 后面就再也没法省掉一次上传。
 */
class SyncDiffTest {

    private fun trip(
        uuid: String,
        updatedAt: Long,
        segments: List<SyncSegment> = emptyList(),
        deletedAt: Long? = null
    ) = SyncTrip(
        uuid = uuid,
        originDevice = "dev-a",
        departDate = "2026-12-01",
        createdAt = updatedAt,
        updatedAt = updatedAt,
        deletedAt = deletedAt,
        segments = segments
    )

    private fun seg(uuid: String, updatedAt: Long, sortIndex: Int = 0) = SyncSegment(
        uuid = uuid,
        originDevice = "dev-a",
        sortIndex = sortIndex,
        updatedAt = updatedAt
    )

    private fun snapshot(trips: List<SyncTrip>, tombstones: List<SyncTombstone> = emptyList()) =
        SyncSnapshot(generatedAt = 1, deviceId = "dev", trips = trips, tombstones = tombstones)

    @Test
    fun `没有变化时计划是空的`() {
        val local = snapshot(listOf(trip("t1", 100, segments = listOf(seg("s1", 100)))))

        val plan = SyncDiff.plan(local, local)

        assertTrue(plan.isEmpty)
        assertEquals(0, plan.changeCount)
    }

    @Test
    fun `远端新增的趟要插入`() {
        val local = snapshot(emptyList())
        val merged = snapshot(listOf(trip("t1", 100)))

        val plan = SyncDiff.plan(local, merged)

        assertFalse(plan.isEmpty)
        assertEquals(listOf("t1"), plan.tripsToUpsert.map { it.uuid })
    }

    @Test
    fun `远端补的一段只会写这一段，不会把整趟判成重写`() {
        val local = snapshot(listOf(trip("t1", 100, segments = listOf(seg("s1", 100)))))
        val merged = snapshot(
            listOf(trip("t1", 100, segments = listOf(seg("s1", 100), seg("s2", 120, sortIndex = 1))))
        )

        val plan = SyncDiff.plan(local, merged)

        assertTrue(plan.tripsToUpsert.isEmpty())
        assertEquals(listOf("s2"), plan.segmentsToUpsert.map { it.segment.uuid })
        assertEquals(1, plan.changeCount)
    }

    @Test
    fun `对面删掉的段要按 uuid 删本机那一行`() {
        val local = snapshot(listOf(trip("t1", 100, segments = listOf(seg("s1", 100)))))
        val merged = snapshot(listOf(trip("t1", 100)))

        val plan = SyncDiff.plan(local, merged)

        assertEquals(listOf("s1"), plan.segmentsToDelete)
    }

    @Test
    fun `墓碑被撤销时本机那条墓碑要删掉`() {
        val tomb = SyncTombstone("s1", "trip_segments", deletedAt = 150)
        val local = snapshot(listOf(trip("t1", 100)), tombstones = listOf(tomb))
        val merged = snapshot(listOf(trip("t1", 100, segments = listOf(seg("s1", 200)))))

        val plan = SyncDiff.plan(local, merged)

        assertEquals(listOf(tomb), plan.tombstonesToDelete)
        assertEquals(listOf("s1"), plan.segmentsToUpsert.map { it.segment.uuid })
    }

    @Test
    fun `趟被软删也要算成一次改动`() {
        val local = snapshot(listOf(trip("t1", 100)))
        val merged = snapshot(listOf(trip("t1", 300, deletedAt = 300)))

        val plan = SyncDiff.plan(local, merged)

        assertEquals(listOf("t1"), plan.tripsToUpsert.map { it.uuid })
    }
}
