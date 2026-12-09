package cn.yitang.tripbook.data.export

import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.util.zip.ZipInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * xlsx 是我们自己拼的 zip，没有第三方库帮忙校验结构。
 * 这里把生成结果拆回来，检查几个「错了 Excel 就会报文件损坏」的点：
 * 必需条目齐全、表名对上、文本走 inlineStr、金额是数字不是文本、日期是序列号。
 */
class XlsxWriterTest {

    private fun build(sheets: List<Sheet>): Map<String, String> {
        val bytes = ByteArrayOutputStream()
        Xlsx.write(bytes, sheets)
        val entries = mutableMapOf<String, String>()
        ZipInputStream(bytes.toByteArray().inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                entries[entry.name] = zip.readBytes().toString(Charsets.UTF_8)
            }
        }
        return entries
    }

    private fun sampleSheets(): List<Sheet> = listOf(
        Sheet("一趟汇总").apply {
            widths(12, 10)
            header("出车日期", "运费")
            row(Cell.Day(LocalDate.of(2026, 12, 9)), Cell.Money(120000))
            row(Cell.Day(LocalDate.of(2026, 12, 11)), Cell.Money(80050))
        },
        Sheet("分段明细").apply {
            header("起点", "终点", "重量(吨)", "备注")
            row(Cell.Text("芜湖"), Cell.Text("长沙 & 常德"), Cell.Number(32.5), Cell.Text(""))
        }
    )

    @Test
    fun `包含 xlsx 必需的条目`() {
        val entries = build(sampleSheets())
        listOf(
            "[Content_Types].xml",
            "_rels/.rels",
            "xl/workbook.xml",
            "xl/_rels/workbook.xml.rels",
            "xl/styles.xml",
            "xl/worksheets/sheet1.xml",
            "xl/worksheets/sheet2.xml"
        ).forEach { assertTrue("缺 $it", entries.containsKey(it)) }
    }

    @Test
    fun `表名写进 workbook 且顺序与入参一致`() {
        val workbook = build(sampleSheets()).getValue("xl/workbook.xml")
        assertTrue(workbook.contains("""name="一趟汇总" sheetId="1" r:id="rId1""""))
        assertTrue(workbook.contains("""name="分段明细" sheetId="2" r:id="rId2""""))
    }

    @Test
    fun `文本走 inlineStr 且做 XML 转义`() {
        val sheet2 = build(sampleSheets()).getValue("xl/worksheets/sheet2.xml")
        assertTrue(sheet2.contains("""t="inlineStr""""))
        assertTrue(sheet2.contains("长沙 &amp; 常德"))
        // 空字符串是「有格式没内容」的格子，不能写成一个空 <t></t>
        assertTrue(sheet2.contains("""<c r="D2" s="0"/>"""))
    }

    @Test
    fun `金额写成元为单位的数字而不是带符号的文本`() {
        val sheet1 = build(sampleSheets()).getValue("xl/worksheets/sheet1.xml")
        // 1200 元 = 120000 分，样式 2（#,##0.00），且没有 inlineStr
        assertTrue(sheet1.contains("""<c r="B2" s="2"><v>1200.00</v></c>"""))
        // 800.50 元，末尾的 0 不能丢，否则 Excel 里就是 800.5 元
        assertTrue(sheet1.contains("""<c r="B3" s="2"><v>800.50</v></c>"""))
    }

    @Test
    fun `日期写成 Excel 序列号`() {
        val sheet1 = build(sampleSheets()).getValue("xl/worksheets/sheet1.xml")
        // 2026-12-09 距 1899-12-30 是 46365 天，和 Excel 的序列号一致
        assertTrue(sheet1.contains("""<c r="A2" s="3"><v>46365</v></c>"""))
    }

    @Test
    fun `表头加粗、首行冻结、列宽按声明写`() {
        val sheet1 = build(sampleSheets()).getValue("xl/worksheets/sheet1.xml")
        assertTrue(sheet1.contains("""s="1""""))
        assertTrue(sheet1.contains("""state="frozen""""))
        assertTrue(sheet1.contains("""<col min="2" max="2" width="10" customWidth="1"/>"""))
    }

    @Test
    fun `小数去掉多余的零`() {
        val sheet2 = build(sampleSheets()).getValue("xl/worksheets/sheet2.xml")
        assertTrue(sheet2.contains("<v>32.5</v>"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `一张表都不给会直接报错`() {
        Xlsx.write(ByteArrayOutputStream(), emptyList())
    }
}
