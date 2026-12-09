package cn.yitang.tripbook.data.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * 判重的单测。
 *
 * 这块的错法有两种，都很难看：
 * - 该问的不问：两条真重复的账都留在列表里，运费被算两遍，而且没人知道自己少看了一条
 * - 不该问的问：一天两趟短途被判成重复，用户点错一次就删掉一趟真账
 *
 * 所以下面每条用例都在钉一个具体的日期关系，不追求覆盖率。
 */
class ConflictDetectorTest {

    private fun trip(
        uuid: String,
        device: String,
        depart: String,
        ret: String? = null
    ) = ConflictDetector.Candidate(
        uuid = uuid,
        originDevice = device,
        departDate = LocalDate.parse(depart),
        returnDate = ret?.let { LocalDate.parse(it) }
    )

    @Test
    fun `两台手机同一天各记一趟_应该问`() {
        val pairs = ConflictDetector.find(
            listOf(
                trip("aaa", "dev-dad", "2026-12-09"),
                trip("bbb", "dev-mom", "2026-12-09")
            ),
            ignoredKeys = emptySet()
        )

        assertEquals(1, pairs.size)
        assertEquals("aaa", pairs[0].first)
        assertEquals("bbb", pairs[0].second)
    }

    @Test
    fun `同一台手机同一天记两趟_不该问`() {
        val pairs = ConflictDetector.find(
            listOf(
                trip("aaa", "dev-dad", "2026-12-09"),
                trip("bbb", "dev-dad", "2026-12-09")
            ),
            ignoredKeys = emptySet()
        )

        assertTrue(pairs.isEmpty())
    }

    @Test
    fun `相邻但不重叠的两天_不该问`() {
        val pairs = ConflictDetector.find(
            listOf(
                trip("aaa", "dev-dad", "2026-12-09"),
                trip("bbb", "dev-mom", "2026-12-10")
            ),
            ignoredKeys = emptySet()
        )

        assertTrue(pairs.isEmpty())
    }

    @Test
    fun `区间只在边界那一天重叠_应该问`() {
        val pairs = ConflictDetector.find(
            listOf(
                trip("aaa", "dev-dad", "2026-12-02", ret = "2026-12-04"),
                trip("bbb", "dev-mom", "2026-12-04", ret = "2026-12-06")
            ),
            ignoredKeys = emptySet()
        )

        assertEquals(1, pairs.size)
    }

    @Test
    fun `长趟把短趟包在里面_应该问`() {
        // 这是最容易漏的一种：父亲跑了 5 天，母亲记的 1 天完全落在里面
        val pairs = ConflictDetector.find(
            listOf(
                trip("aaa", "dev-dad", "2026-12-01", ret = "2026-12-05"),
                trip("bbb", "dev-mom", "2026-12-03")
            ),
            ignoredKeys = emptySet()
        )

        assertEquals(1, pairs.size)
    }

    @Test
    fun `已经点过都留着的一对_不再问`() {
        val ignored = setOf(ConflictDetector.pairKey("aaa", "bbb"))
        val pairs = ConflictDetector.find(
            listOf(
                trip("aaa", "dev-dad", "2026-12-09"),
                trip("bbb", "dev-mom", "2026-12-09")
            ),
            ignoredKeys = ignored
        )

        assertTrue(pairs.isEmpty())
    }

    @Test
    fun `空设备号和 legacy 是同一件事_不该互相判成跨设备`() {
        val pairs = ConflictDetector.find(
            listOf(
                trip("aaa", "", "2026-12-09"),
                trip("bbb", ConflictDetector.UNKNOWN_DEVICE, "2026-12-09")
            ),
            ignoredKeys = emptySet()
        )

        assertTrue(pairs.isEmpty())
    }

    @Test
    fun `一对里的两个 uuid 永远按字典序排_合并不受输入顺序影响`() {
        val forward = ConflictDetector.find(
            listOf(
                trip("aaa", "dev-dad", "2026-12-09"),
                trip("zzz", "dev-mom", "2026-12-09")
            ),
            ignoredKeys = emptySet()
        )
        val backward = ConflictDetector.find(
            listOf(
                trip("zzz", "dev-mom", "2026-12-09"),
                trip("aaa", "dev-dad", "2026-12-09")
            ),
            ignoredKeys = emptySet()
        )

        assertEquals(forward, backward)
        assertEquals("aaa", forward[0].first)
        assertEquals("zzz", forward[0].second)
    }

    @Test
    fun `三台手机同一个日期_两两都成对_而不是合成一组`() {
        // 组内合并（A,B,C 一条卡片）会让「留哪条」变得没法表达，
        // 所以宁可问两遍，也不做成三元组
        val pairs = ConflictDetector.find(
            listOf(
                trip("aaa", "dev-dad", "2026-12-09"),
                trip("bbb", "dev-mom", "2026-12-09"),
                trip("ccc", "dev-third", "2026-12-09")
            ),
            ignoredKeys = emptySet()
        )

        assertEquals(3, pairs.size)
    }
}
