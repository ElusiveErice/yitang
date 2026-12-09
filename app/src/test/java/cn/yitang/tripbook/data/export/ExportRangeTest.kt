package cn.yitang.tripbook.data.export

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExportRangeTest {

    private val today = LocalDate.of(2026, 12, 9)

    @Test
    fun `本月从上月一号到今天月底`() {
        val range = RangePreset.THIS_MONTH.toRange(today)!!
        assertEquals(LocalDate.of(2026, 12, 1), range.from)
        assertEquals(LocalDate.of(2026, 12, 31), range.to)
    }

    @Test
    fun `上月跨年也算对`() {
        val range = RangePreset.LAST_MONTH.toRange(LocalDate.of(2026, 1, 15))!!
        assertEquals(LocalDate.of(2025, 12, 1), range.from)
        assertEquals(LocalDate.of(2025, 12, 31), range.to)
    }

    @Test
    fun `上月遇到二月短月取最后一天`() {
        val range = RangePreset.LAST_MONTH.toRange(LocalDate.of(2027, 3, 31))!!
        assertEquals(LocalDate.of(2027, 2, 1), range.from)
        assertEquals(LocalDate.of(2027, 2, 28), range.to)
    }

    @Test
    fun `今年覆盖全年`() {
        val range = RangePreset.THIS_YEAR.toRange(today)!!
        assertEquals(LocalDate.of(2026, 1, 1), range.from)
        assertEquals(LocalDate.of(2026, 12, 31), range.to)
    }

    @Test
    fun `自定义没有预设区间`() {
        assertNull(RangePreset.CUSTOM.toRange(today))
    }

    @Test
    fun `整月文件名只写年月`() {
        val range = RangePreset.LAST_MONTH.toRange(today)!!
        assertEquals("账本-2026-11.xlsx", defaultExportFileName(range))
    }

    @Test
    fun `一月文件名补零`() {
        val range = RangePreset.THIS_MONTH.toRange(LocalDate.of(2027, 1, 3))!!
        assertEquals("账本-2027-01.xlsx", defaultExportFileName(range))
    }

    @Test
    fun `整年文件名只写年`() {
        assertEquals("账本-2026.xlsx", defaultExportFileName(RangePreset.THIS_YEAR.toRange(today)!!))
    }

    @Test
    fun `全部不写 1970`() {
        assertEquals("账本-全部.xlsx", defaultExportFileName(RangePreset.ALL.toRange(today)!!))
    }

    @Test
    fun `自定义区间文件名写起止`() {
        val range = ExportRange(LocalDate.of(2026, 11, 3), LocalDate.of(2026, 11, 30))
        assertEquals("账本-2026-11-03-至-2026-11-30.xlsx", defaultExportFileName(range))
    }

    @Test
    fun `单日区间也算自定义`() {
        val day = LocalDate.of(2026, 12, 9)
        assertEquals("账本-2026-12-09-至-2026-12-09.xlsx", defaultExportFileName(ExportRange(day, day)))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `开始晚于结束直接拒绝`() {
        ExportRange(LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 1))
    }
}
