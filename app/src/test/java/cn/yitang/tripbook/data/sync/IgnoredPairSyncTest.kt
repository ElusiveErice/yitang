package cn.yitang.tripbook.data.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「这一对不是重复」在两台手机之间怎么走。
 *
 * 这块一旦写错，表现是「点过的卡片过一会儿又回来了」——
 * 用户会以为 App 没记住他的选择，然后开始乱点。所以三个环节各钉一条：
 * 合并取并集、比对得出差异、同一本书的判断要把它算进去。
 */
class IgnoredPairSyncTest {

    private fun trip(uuid: String, updatedAt: Long = 1L) = SyncTrip(
        uuid = uuid,
        originDevice = "dev-a",
        departDate = "2026-12-01",
        createdAt = updatedAt,
        updatedAt = updatedAt
    )

    private fun snapshot(
        trips: List<SyncTrip> = emptyList(),
        pairs: List<SyncIgnoredPair> = emptyList()
    ) = SyncSnapshot(
        generatedAt = 0,
        deviceId = "dev-a",
        trips = trips,
        tombstones = emptyList(),
        ignoredPairs = pairs
    )

    @Test
    fun `合并取并集_一边判过另一边也认`() {
        val local = snapshot(pairs = listOf(SyncIgnoredPair("aaa", "bbb")))
        val remote = snapshot(pairs = listOf(SyncIgnoredPair("ccc", "ddd")))

        val merged = MergeEngine.merge(local, remote).merged

        assertEquals(
            listOf("aaa#bbb", "ccc#ddd"),
            merged.ignoredPairs.map { "${it.uuidA}#${it.uuidB}" }
        )
    }

    @Test
    fun `对面把一对写反了_合并后仍然只有一个方向`() {
        val local = snapshot(pairs = listOf(SyncIgnoredPair("aaa", "bbb")))
        // 模拟「另一台手机按自己的顺序存的」，方向相反
        val remote = snapshot(pairs = listOf(SyncIgnoredPair("bbb", "aaa")))

        val merged = MergeEngine.merge(local, remote).merged

        assertEquals(1, merged.ignoredPairs.size)
        assertEquals("aaa", merged.ignoredPairs[0].uuidA)
        assertEquals("bbb", merged.ignoredPairs[0].uuidB)
    }

    @Test
    fun `合并是可交换的_两台手机算出来一样`() {
        val a = snapshot(pairs = listOf(SyncIgnoredPair("aaa", "bbb")))
        val b = snapshot(pairs = listOf(SyncIgnoredPair("ccc", "ddd")))

        assertEquals(
            MergeEngine.merge(a, b).merged.ignoredPairs,
            MergeEngine.merge(b, a).merged.ignoredPairs
        )
    }

    @Test
    fun `本机缺这一对时_会算出要补插`() {
        val local = snapshot()
        val merged = snapshot(pairs = listOf(SyncIgnoredPair("aaa", "bbb")))

        val plan = SyncDiff.plan(local, merged)

        assertEquals(1, plan.ignoredPairsToAdd.size)
        // 只有这一件事要做：账和墓碑都没变，但这次同步仍然必须上传，
        // 否则「点过都留着」传不到对面
        assertFalse(plan.isEmpty)
    }

    @Test
    fun `两边都有的这一对_不会重复插`() {
        val local = snapshot(pairs = listOf(SyncIgnoredPair("aaa", "bbb")))
        val merged = snapshot(pairs = listOf(SyncIgnoredPair("aaa", "bbb")))

        val plan = SyncDiff.plan(local, merged)

        assertTrue(plan.ignoredPairsToAdd.isEmpty())
        assertTrue(plan.isEmpty)
    }

    @Test
    fun `同一本账的判断要把这一对算进去`() {
        val without = snapshot(trips = listOf(trip("t1")))
        val with = snapshot(trips = listOf(trip("t1")), pairs = listOf(SyncIgnoredPair("aaa", "bbb")))

        // 漏了这条比较，本机新点的「都留着」就会被判成「没有变化」，永远传不上去。
        // 两个方向都得是 false：比较的是「是不是同一本账」，不该谁问谁而改变答案
        assertFalse(sameBook(without, with))
        assertFalse(sameBook(with, without))
    }

    @Test
    fun `同一对只是排列顺序不同_还是同一本账`() {
        val one = snapshot(pairs = listOf(SyncIgnoredPair("aaa", "bbb"), SyncIgnoredPair("ccc", "ddd")))
        val other = snapshot(pairs = listOf(SyncIgnoredPair("ccc", "ddd"), SyncIgnoredPair("aaa", "bbb")))

        assertTrue(sameBook(one, other))
    }
}
