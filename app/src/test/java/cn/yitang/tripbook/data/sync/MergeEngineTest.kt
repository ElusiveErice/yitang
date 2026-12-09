package cn.yitang.tripbook.data.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 合并引擎的单测。
 *
 * 这些用例不是为了覆盖率，而是把「两台手机同时改同一本账」时最要命的几种情况钉死：
 * 删除被复活、旧版本盖掉新版本、合并结果跟「谁先调用」有关。
 * 账算错是没法事后补救的，所以这块必须有测试，而且测试要能独立于数据库跑。
 */
class MergeEngineTest {

    // ---------- 造数据的小工具 ----------

    private fun trip(
        uuid: String,
        updatedAt: Long,
        departDate: String = "2026-12-01",
        deletedAt: Long? = null,
        segments: List<SyncSegment> = emptyList(),
        expenses: List<SyncExpense> = emptyList()
    ) = SyncTrip(
        uuid = uuid,
        originDevice = "dev-a",
        departDate = departDate,
        createdAt = updatedAt,
        updatedAt = updatedAt,
        deletedAt = deletedAt,
        segments = segments,
        expenses = expenses
    )

    private fun seg(
        uuid: String,
        updatedAt: Long,
        sortIndex: Int = 0,
        from: String = "芜湖",
        to: String = "长沙"
    ) = SyncSegment(
        uuid = uuid,
        originDevice = "dev-a",
        sortIndex = sortIndex,
        fromPlace = from,
        toPlace = to,
        updatedAt = updatedAt
    )

    private fun exp(uuid: String, updatedAt: Long, segmentUuid: String? = null) = SyncExpense(
        uuid = uuid,
        originDevice = "dev-a",
        segmentUuid = segmentUuid,
        category = "FUEL",
        amountCents = 120_000,
        date = "2026-12-01",
        createdAt = updatedAt,
        updatedAt = updatedAt
    )

    private fun snapshot(
        trips: List<SyncTrip>,
        tombstones: List<SyncTombstone> = emptyList()
    ) = SyncSnapshot(
        generatedAt = trips.maxOfOrNull { it.updatedAt } ?: 0L,
        deviceId = "dev",
        trips = trips,
        tombstones = tombstones
    )

    // ---------- 用例 ----------

    @Test
    fun `对面新增的趟会被收进来`() {
        val local = snapshot(emptyList())
        val remote = snapshot(listOf(trip("t1", 100)))

        val result = MergeEngine.merge(local, remote)

        assertEquals(1, result.merged.trips.size)
        assertEquals("t1", result.merged.trips.first().uuid)
        assertEquals(1, result.stats.trips)
    }

    @Test
    fun `本地更新更晚时不会被旧版本盖掉`() {
        val local = snapshot(listOf(trip("t1", 200)))
        val remote = snapshot(listOf(trip("t1", 100)))

        val result = MergeEngine.merge(local, remote)

        assertEquals(1, result.merged.trips.size)
        assertEquals(200L, result.merged.trips.first().updatedAt)
    }

    @Test
    fun `远端更新更晚时用远端那份`() {
        val local = snapshot(listOf(trip("t1", 100)))
        val remote = snapshot(listOf(trip("t1", 200, departDate = "2026-12-05")))

        val result = MergeEngine.merge(local, remote)

        assertEquals(200L, result.merged.trips.first().updatedAt)
        assertEquals("2026-12-05", result.merged.trips.first().departDate)
    }

    @Test
    fun `墓碑比行新时段被删掉，墓碑留下`() {
        val local = snapshot(listOf(trip("t1", 100, segments = listOf(seg("s1", 100)))))
        val remote = snapshot(
            trips = listOf(trip("t1", 100, segments = listOf(seg("s1", 100)))),
            tombstones = listOf(SyncTombstone("s1", "trip_segments", deletedAt = 150))
        )

        val result = MergeEngine.merge(local, remote)

        assertTrue(result.merged.trips.first().segments.isEmpty())
        assertEquals(1, result.merged.tombstones.size)
        assertEquals(1, result.stats.deletedSegments)
    }

    @Test
    fun `行比墓碑新时行留下，墓碑撤掉（删除之后又被改过）`() {
        val local = snapshot(listOf(trip("t1", 200, segments = listOf(seg("s1", 200)))))
        val remote = snapshot(
            trips = listOf(trip("t1", 200, segments = listOf(seg("s1", 200)))),
            tombstones = listOf(SyncTombstone("s1", "trip_segments", deletedAt = 150))
        )

        val result = MergeEngine.merge(local, remote)

        assertEquals(1, result.merged.trips.first().segments.size)
        assertTrue(result.merged.tombstones.isEmpty())
        assertEquals(1, result.stats.revivedSegments)
    }

    @Test
    fun `整趟被删时段还留在快照里，最近删除才能还原`() {
        val local = snapshot(emptyList())
        val remote = snapshot(
            listOf(trip("t1", 300, deletedAt = 300, segments = listOf(seg("s1", 100))))
        )

        val result = MergeEngine.merge(local, remote)

        val merged = result.merged.trips.single()
        assertEquals(300L, merged.deletedAt)
        assertEquals(1, merged.segments.size)
    }

    @Test
    fun `段被删时挂在它上面的支出不跟着删，只是脱离它`() {
        val local = snapshot(
            listOf(
                trip(
                    "t1", 100,
                    segments = listOf(seg("s1", 100)),
                    expenses = listOf(exp("e1", 100, segmentUuid = "s1"))
                )
            )
        )
        val remote = snapshot(
            trips = listOf(
                trip(
                    "t1", 100,
                    segments = listOf(seg("s1", 100)),
                    expenses = listOf(exp("e1", 100, segmentUuid = "s1"))
                )
            ),
            tombstones = listOf(SyncTombstone("s1", "trip_segments", deletedAt = 150))
        )

        val result = MergeEngine.merge(local, remote)

        val merged = result.merged.trips.single()
        assertTrue(merged.segments.isEmpty())
        assertEquals(1, merged.expenses.size)
        assertNull(merged.expenses.single().segmentUuid)
    }

    @Test
    fun `两边各自补的段都保留，并按 sortIndex 排好`() {
        val local = snapshot(
            listOf(trip("t1", 100, segments = listOf(seg("s1", 100, sortIndex = 0))))
        )
        val remote = snapshot(
            listOf(trip("t1", 100, segments = listOf(seg("s2", 110, sortIndex = 1, from = "长沙", to = "常德"))))
        )

        val result = MergeEngine.merge(local, remote)

        val segments = result.merged.trips.single().segments
        assertEquals(listOf("s1", "s2"), segments.map { it.uuid })
        assertEquals(listOf(0, 1), segments.map { it.sortIndex })
    }

    @Test
    fun `完全打平时两个方向的合并结果一致`() {
        // 同一毫秒改同一行、内容不同：现实中几乎不可能，但一旦发生不能让两台手机互相覆盖到永远
        val a = snapshot(listOf(trip("t1", 100, departDate = "2026-12-01")))
        val b = snapshot(listOf(trip("t1", 100, departDate = "2026-12-02")))

        val ab = MergeEngine.merge(a, b).merged
        val ba = MergeEngine.merge(b, a).merged

        assertEquals(ab.trips, ba.trips)
        assertEquals(ab.tombstones, ba.tombstones)
    }

    @Test
    fun `合并是幂等的，同一份快照合并两次不会再变`() {
        val merged = MergeEngine.merge(
            snapshot(
                listOf(
                    trip("t1", 100, segments = listOf(seg("s1", 100))),
                    trip("t2", 120, departDate = "2026-12-03")
                )
            ),
            snapshot(listOf(trip("t1", 110, segments = listOf(seg("s2", 115, sortIndex = 1)))))
        ).merged

        val again = MergeEngine.merge(merged, merged).merged

        assertEquals(merged.trips, again.trips)
        assertEquals(merged.tombstones, again.tombstones)
    }

    @Test
    fun `没有冲突时统计数字对得上`() {
        val local = snapshot(listOf(trip("t1", 100, segments = listOf(seg("s1", 100)))))
        val remote = snapshot(
            listOf(trip("t2", 200, departDate = "2026-12-02", expenses = listOf(exp("e1", 200))))
        )

        val result = MergeEngine.merge(local, remote)

        assertEquals(2, result.stats.trips)
        assertEquals(1, result.stats.segments)
        assertEquals(1, result.stats.expenses)
        assertEquals(0, result.stats.deletedSegments)
        assertEquals(0, result.stats.revivedSegments)
    }
}
