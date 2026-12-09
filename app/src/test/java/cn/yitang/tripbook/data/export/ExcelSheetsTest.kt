package cn.yitang.tripbook.data.export

import cn.yitang.tripbook.data.local.entity.Expense
import cn.yitang.tripbook.data.local.entity.Trip
import cn.yitang.tripbook.data.local.entity.TripSegment
import cn.yitang.tripbook.data.local.model.TripWithDetails
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 测「每张表每格放什么」，不测 XML（那在 XlsxWriterTest 里）。
 * 用 Sheet 里已经算好的 Cell 断言，读起来就是一列一列对账本。
 */
class ExcelSheetsTest {

    private fun trip(
        depart: LocalDate,
        returnDate: LocalDate? = null,
        segments: List<TripSegment> = emptyList(),
        expenses: List<Expense> = emptyList()
    ) = TripWithDetails(Trip(departDate = depart, returnDate = returnDate), segments, expenses)

    private fun segment(
        sortIndex: Int,
        from: String,
        to: String,
        cargo: String = "",
        weight: Double = 0.0,
        freight: Long = 0L,
        infoFee: Long = 0L,
        received: Boolean = false,
        distance: Int? = null
    ) = TripSegment(
        sortIndex = sortIndex,
        fromPlace = from,
        toPlace = to,
        cargoName = cargo,
        weightTon = weight,
        freightCents = freight,
        infoFeeCents = infoFee,
        freightReceived = received,
        distanceKm = distance
    )

    /** 跑到一半、两段、一段已收一段未收、有油费的典型一趟 */
    private fun typicalTrip() = trip(
        depart = LocalDate.of(2026, 12, 9),
        returnDate = null,
        segments = listOf(
            segment(0, "芜湖", "长沙", "化肥", 32.0, 600_00, 20_00, received = true, distance = 900),
            segment(1, "长沙", "芜湖", "空车", 0.0, 600_00, 0L, received = false, distance = 900)
        ),
        expenses = listOf(Expense(category = cn.yitang.tripbook.data.local.entity.ExpenseCategory.FUEL, amountCents = 500_00))
    )

    @Test
    fun `汇总表一行一趟且列序固定`() {
        val sheet = ExcelSheets.build(listOf(typicalTrip())).first()
        assertEquals("一趟汇总", sheet.name)
        assertEquals(
            listOf(
                "出车日期", "回家日期", "段数", "运费", "信息费", "净运费",
                "支出", "毛利", "未收运费", "路线", "货物"
            ),
            sheet.rows.first().map { (it as Cell.Text).text }
        )
        assertEquals(2, sheet.rows.size)
    }

    @Test
    fun `汇总表金额走全 App 同一套利润口径`() {
        val row = ExcelSheets.build(listOf(typicalTrip())).first().rows[1]
        // 运费 1200、信息费 20、净运费 1180、支出 500、毛利 680
        assertEquals(Cell.Money(1200_00), row[3])
        assertEquals(Cell.Money(20_00), row[4])
        assertEquals(Cell.Money(1180_00), row[5])
        assertEquals(Cell.Money(500_00), row[6])
        assertEquals(Cell.Money(680_00), row[7])
        // 只有第二段 600 没收到
        assertEquals(Cell.Money(600_00), row[8])
    }

    @Test
    fun `路线只写起点到终点`() {
        val row = ExcelSheets.build(listOf(typicalTrip())).first().rows[1]
        assertEquals(Cell.Text("芜湖 → 芜湖"), row[9])
    }

    @Test
    fun `同一趟拉两种货都列出来且去重`() {
        val trip = trip(
            depart = LocalDate.of(2026, 12, 1),
            segments = listOf(
                segment(0, "芜湖", "合肥", "化肥"),
                segment(1, "合肥", "南京", "钢材"),
                segment(2, "南京", "芜湖", "化肥")
            )
        )
        val row = ExcelSheets.build(listOf(trip)).first().rows[1]
        assertEquals(Cell.Text("化肥、钢材"), row[10])
    }

    @Test
    fun `没填回家日期就是空格子`() {
        val row = ExcelSheets.build(listOf(typicalTrip())).first().rows[1]
        assertEquals(Cell.Text(""), row[1])
    }

    @Test
    fun `分段明细按段号重排而不是按查询顺序`() {
        // 故意把 sortIndex 打乱给进去：Room 的 @Relation 不保证顺序
        val trip = trip(
            depart = LocalDate.of(2026, 12, 1),
            segments = listOf(
                segment(2, "南京", "芜湖"),
                segment(0, "芜湖", "长沙"),
                segment(1, "长沙", "南京")
            )
        )
        val rows = ExcelSheets.build(listOf(trip)).last().rows
        assertEquals("芜湖", (rows[1][2] as Cell.Text).text)
        assertEquals(1.0, (rows[1][1] as Cell.Number).value, 0.0)
        assertEquals("长沙", (rows[2][2] as Cell.Text).text)
        assertEquals("南京", (rows[3][2] as Cell.Text).text)
        assertEquals(3.0, (rows[3][1] as Cell.Number).value, 0.0)
    }

    @Test
    fun `收款列区分已收未收和放空`() {
        val rows = ExcelSheets.build(listOf(typicalTrip())).last().rows
        assertEquals("已收", (rows[1][8] as Cell.Text).text)
        assertEquals("未收", (rows[2][8] as Cell.Text).text)
    }

    @Test
    fun `运费为零的段不显示未收`() {
        val trip = trip(
            depart = LocalDate.of(2026, 12, 1),
            segments = listOf(segment(0, "芜湖", "南京", freight = 0L, received = false))
        )
        val row = ExcelSheets.build(listOf(trip)).last().rows[1]
        assertEquals("", (row[8] as Cell.Text).text)
    }

    @Test
    fun `重量和里程没填就留空`() {
        val trip = trip(
            depart = LocalDate.of(2026, 12, 1),
            segments = listOf(segment(0, "芜湖", "南京"))
        )
        val row = ExcelSheets.build(listOf(trip)).last().rows[1]
        assertEquals(Cell.Text(""), row[5])
        assertEquals(Cell.Text(""), row[9])
    }

    @Test
    fun `两趟各占汇总表一行 分段明细累加`() {
        val sheets = ExcelSheets.build(
            listOf(
                typicalTrip(),
                trip(depart = LocalDate.of(2026, 12, 11), segments = listOf(segment(0, "芜湖", "马鞍山")))
            )
        )
        assertEquals(3, sheets[0].rows.size)   // 表头 + 2 趟
        assertEquals(4, sheets[1].rows.size)   // 表头 + 2 段 + 1 段
    }

    @Test
    fun `没有段的一趟汇总表也占一行 明细表不加行`() {
        val sheets = ExcelSheets.build(listOf(trip(depart = LocalDate.of(2026, 12, 1))))
        assertEquals(2, sheets[0].rows.size)
        assertEquals(1, sheets[1].rows.size)
        // 段数为 0，金额全 0，路线和货物是空串
        val row = sheets[0].rows[1]
        assertEquals(Cell.Number(0.0), row[2])
        assertEquals(Cell.Money(0L), row[3])
        assertEquals(Cell.Text(""), row[9])
    }
}
