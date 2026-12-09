package cn.yitang.tripbook.ui.trip

import cn.yitang.tripbook.data.local.entity.Trip
import cn.yitang.tripbook.data.local.entity.TripSegment
import cn.yitang.tripbook.data.local.model.TripWithDetails
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * 「保存完回到列表，这趟必须在眼前」这条承诺的单测。
 *
 * 修的是真事：一趟 11 月 30 日出门的账，在筛选停在「2026年12月」时保存，
 * 账进了库却看不见，用户以为记丢了。这里钉住的是——
 * 调完 [adjustFilterToShow] 之后，这趟**一定**满足筛选条件。
 */
class TripFilterFocusTest {

    private fun trip(
        id: Long = 1L,
        depart: LocalDate = LocalDate.of(2026, 11, 30),
        ret: LocalDate? = LocalDate.of(2026, 12, 10),
        segments: List<TripSegment> = listOf(
            TripSegment(tripId = id, fromPlace = "北京", toPlace = "合肥", freightCents = 800_000L)
        )
    ) = TripWithDetails(
        trip = Trip(id = id, departDate = depart, returnDate = ret),
        segments = segments,
        expenses = emptyList()
    )

    @Test
    fun `月份筛选停在别的月时切到这趟所在的月份`() {
        val t = trip()
        val before = ListFilter(monthKey = "2026-12")
        assertFalse("前提：12 月筛选下这趟本来是不可见的", t.matches(before))

        val after = adjustFilterToShow(before, t)

        assertEquals("2026-11", after.monthKey)
        assertTrue(t.matches(after))
    }

    @Test
    fun `没有月份筛选时不要凭空加一个`() {
        val after = adjustFilterToShow(ListFilter(monthKey = null), trip())
        assertEquals(null, after.monthKey)
    }

    @Test
    fun `城市筛选挡住时放开城市`() {
        val t = trip()
        val before = ListFilter(city = "芜湖")
        assertFalse(t.matches(before))

        val after = adjustFilterToShow(before, t)

        assertEquals(null, after.city)
        assertTrue(t.matches(after))
    }

    @Test
    fun `城市恰好命中时不动它`() {
        val after = adjustFilterToShow(ListFilter(city = "合肥"), trip())
        assertEquals("合肥", after.city)
    }

    @Test
    fun `只看未收但这趟没有未收时把这个开关关掉`() {
        // 运费 0 的段不参与「收没收」，所以这趟没有任何未收
        val t = trip(segments = listOf(TripSegment(tripId = 1L, fromPlace = "北京", toPlace = "合肥")))
        val before = ListFilter(onlyUnreceived = true)
        assertFalse(t.matches(before))

        val after = adjustFilterToShow(before, t)

        assertFalse(after.onlyUnreceived)
        assertTrue(t.matches(after))
    }

    @Test
    fun `三个条件同时挡住也要一次放开到可见`() {
        val t = trip()
        val before = ListFilter(onlyUnreceived = true, monthKey = "2026-12", city = "芜湖")
        assertFalse(t.matches(before))

        val after = adjustFilterToShow(before, t)

        assertTrue(t.matches(after))
        assertEquals("2026-11", after.monthKey)
    }

    @Test
    fun `本来就能看见的趟不要白改筛选`() {
        val t = trip()
        val before = ListFilter(monthKey = "2026-11", city = "北京")
        assertTrue(t.matches(before))

        assertEquals(before, adjustFilterToShow(before, t))
    }
}
