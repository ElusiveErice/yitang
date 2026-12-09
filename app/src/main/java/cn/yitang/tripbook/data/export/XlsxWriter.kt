package cn.yitang.tripbook.data.export

import java.io.OutputStream
import java.math.BigDecimal
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * ============ 够用就好的 xlsx 生成器 ============
 *
 * 【为什么不引第三方库】
 * 导出的需求只有三件事：多个 sheet、表头加粗、金额/日期是「数」而不是文本。
 * 为这三件事引 POI（Android 上要先吃 10 MB 依赖和一堆 AWT 类）或者
 * 引一个只有几百 star 的 xlsx 库，都会让包体和混淆规则一起变复杂。
 * xlsx 本质是一个 zip 里装几份 XML，手写这几份 XML 是可控的。
 *
 * 【哪些东西故意不做】
 * 公式、合并单元格、图片、条件格式、共享字符串表（sharedStrings）。
 * 文本一律写成 inlineStr——文件会大一些，但少一张需要维护索引的表，
 * 也避免「同一段文字出现两次，索引对不上」这类经典错误。
 * 几百趟的规模，文件大几十 KB 完全无所谓。
 *
 * 【金额和日期为什么必须写成数字】
 * 写成 "¥1,200.00" 的文本，在 Excel 里没法求和、没法排序，
 * 老人拿它做年度合计时只能自己按计算器——那这个导出就白做了。
 * 所以金额写「元」的数值 + `#,##0.00` 格式，日期写 Excel 序列号 + `yyyy-mm-dd` 格式。
 */
sealed interface Cell {
    data class Text(val text: String) : Cell

    /** 普通数值，界面显示原样（重量、段数、里程用这个） */
    data class Number(val value: Double) : Cell

    /** 金额（分）→ 元，带两位小数、千分位 */
    data class Money(val cents: Long) : Cell

    /** 日期 → Excel 序列号，单元格格式化成 yyyy-mm-dd */
    data class Day(val date: LocalDate) : Cell
}

/**
 * 一张表。
 *
 * 【为什么列宽在 Sheet 上而不是每个 Cell 上】
 * xlsx 的列宽是 `<cols>` 里按列号声明的，跟单元格没关系。
 * 让它当 Sheet 的属性，调用点只需要写一次 `widths(12, 10, 10)`。
 */
class Sheet internal constructor(val name: String) {

    internal val rows = mutableListOf<List<Cell>>()
    internal var columnWidths: List<Int> = emptyList()

    fun widths(vararg widths: Int) {
        columnWidths = widths.toList()
    }

    fun header(vararg titles: String) {
        rows += titles.map { Cell.Text(it) }
    }

    fun row(vararg cells: Cell) {
        rows += cells.toList()
    }

    fun row(cells: List<Cell>) {
        rows += cells
    }

    internal val columnCount: Int get() = rows.maxOfOrNull { it.size } ?: 0
}

object Xlsx {

    /** Excel 的日期原点。1900 年那个假的闰年不影响 1970 年之后的日期 */
    private val EXCEL_EPOCH: LocalDate = LocalDate.of(1899, 12, 30)

    // 样式索引，和 styles.xml 里的 cellXfs 顺序一致
    private const val STYLE_NORMAL = 0
    private const val STYLE_HEADER = 1
    private const val STYLE_MONEY = 2
    private const val STYLE_DAY = 3

    fun write(out: OutputStream, sheets: List<Sheet>) {
        require(sheets.isNotEmpty()) { "至少要有 一张表" }
        ZipOutputStream(out).use { zip ->
            zip.put("[Content_Types].xml", contentTypes(sheets.size))
            zip.put("_rels/.rels", rootRels())
            zip.put("xl/workbook.xml", workbook(sheets))
            zip.put("xl/_rels/workbook.xml.rels", workbookRels(sheets.size))
            zip.put("xl/styles.xml", styles())
            sheets.forEachIndexed { index, sheet ->
                zip.put("xl/worksheets/sheet${index + 1}.xml", worksheet(sheet))
            }
        }
    }

    private fun ZipOutputStream.put(name: String, xml: String) {
        putNextEntry(ZipEntry(name))
        write(xml.toByteArray(Charsets.UTF_8))
        closeEntry()
    }

    private fun contentTypes(sheetCount: Int): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        append("""<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">""")
        append("""<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>""")
        append("""<Default Extension="xml" ContentType="application/xml"/>""")
        append("""<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>""")
        for (i in 1..sheetCount) {
            append("""<Override PartName="/xl/worksheets/sheet$i.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>""")
        }
        append("""<Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>""")
        append("</Types>")
    }

    private fun rootRels(): String =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
            """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""" +
            """<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>""" +
            "</Relationships>"

    private fun workbook(sheets: List<Sheet>): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        append("""<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">""")
        append("<sheets>")
        sheets.forEachIndexed { index, sheet ->
            // 表名最长 31 字符、不能含 : \ / ? * [ ]，这里由调用方保证；非法字符 Excel 会直接报文件损坏
            append("""<sheet name="${escape(sheet.name.take(31))}" sheetId="${index + 1}" r:id="rId${index + 1}"/>""")
        }
        append("</sheets></workbook>")
    }

    private fun workbookRels(sheetCount: Int): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        append("""<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""")
        for (i in 1..sheetCount) {
            append("""<Relationship Id="rId$i" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet$i.xml"/>""")
        }
        append("""<Relationship Id="rId${sheetCount + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>""")
        append("</Relationships>")
    }

    private fun styles(): String =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
            """<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""" +
            """<numFmts count="2">""" +
            """<numFmt numFmtId="164" formatCode="#,##0.00"/>""" +
            """<numFmt numFmtId="165" formatCode="yyyy\-mm\-dd"/>""" +
            "</numFmts>" +
            """<fonts count="2">""" +
            """<font><sz val="11"/><name val="等线"/></font>""" +
            """<font><b/><sz val="11"/><color rgb="FF1F2329"/><name val="等线"/></font>""" +
            "</fonts>" +
            """<fills count="3">""" +
            """<fill><patternFill patternType="none"/></fill>""" +
            """<fill><patternFill patternType="gray125"/></fill>""" +
            """<fill><patternFill patternType="solid"><fgColor rgb="FFEFF3FA"/><bgColor indexed="64"/></patternFill></fill>""" +
            "</fills>" +
            """<borders count="1"><border><left/><right/><top/><bottom/><diagonal/></border></borders>""" +
            """<cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>""" +
            """<cellXfs count="4">""" +
            """<xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>""" +
            """<xf numFmtId="0" fontId="1" fillId="2" borderId="0" xfId="0" applyFont="1" applyFill="1"/>""" +
            """<xf numFmtId="164" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1"/>""" +
            """<xf numFmtId="165" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1"/>""" +
            "</cellXfs>" +
            """<cellStyles count="1"><cellStyle name="常规" xfId="0" builtinId="0"/></cellStyles>""" +
            "</styleSheet>"

    private fun worksheet(sheet: Sheet): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")

        // 冻结首行：几百趟的表，往下翻看不到表头就不知道哪列是哪列
        append("""<sheetViews><sheetView workbookViewId="0">""")
        append("""<pane ySplit="1" topLeftCell="A2" activePane="bottomLeft" state="frozen"/>""")
        append("</sheetView></sheetViews>")

        if (sheet.columnWidths.isNotEmpty()) {
            append("<cols>")
            sheet.columnWidths.forEachIndexed { index, width ->
                append("""<col min="${index + 1}" max="${index + 1}" width="$width" customWidth="1"/>""")
            }
            append("</cols>")
        }

        append("<sheetData>")
        sheet.rows.forEachIndexed { rowIndex, cells ->
            val r = rowIndex + 1
            append("""<row r="$r">""")
            cells.forEachIndexed { colIndex, cell ->
                append(cellXml(cell, r, colIndex + 1, isHeader = rowIndex == 0))
            }
            append("</row>")
        }
        append("</sheetData></worksheet>")
    }

    private fun cellXml(cell: Cell, row: Int, column: Int, isHeader: Boolean): String {
        val ref = "${columnLetter(column)}$row"
        return when (cell) {
            is Cell.Text -> {
                // 表头只有第一行会加粗；正文里的文本走普通样式
                val style = if (isHeader) STYLE_HEADER else STYLE_NORMAL
                if (cell.text.isEmpty()) {
                    """<c r="$ref" s="$style"/>"""
                } else {
                    """<c r="$ref" s="$style" t="inlineStr"><is><t xml:space="preserve">${escape(cell.text)}</t></is></c>"""
                }
            }

            is Cell.Number -> """<c r="$ref" s="$STYLE_NORMAL"><v>${trimNumber(cell.value)}</v></c>"""

            is Cell.Money -> """<c r="$ref" s="$STYLE_MONEY"><v>${yuanText(cell.cents)}</v></c>"""

            is Cell.Day -> """<c r="$ref" s="$STYLE_DAY"><v>${cell.date.toEpochDay() - EXCEL_EPOCH.toEpochDay()}</v></c>"""
        }
    }

    /** 分 → 元的十进制文本。用 BigDecimal 而不是 cents / 100.0，避免 0.1 那种浮点尾巴 */
    private fun yuanText(cents: Long): String =
        BigDecimal.valueOf(cents).movePointLeft(2).toPlainString()

    /** 重量这类小数，去掉多余的 .0，但保留 32.5 */
    private fun trimNumber(value: Double): String =
        BigDecimal.valueOf(value).stripTrailingZeros().toPlainString()

    private fun columnLetter(index: Int): String {
        var n = index
        val sb = StringBuilder()
        while (n > 0) {
            val rem = (n - 1) % 26
            sb.insert(0, ('A' + rem))
            n = (n - 1) / 26
        }
        return sb.toString()
    }

    /**
     * XML 转义 + 干掉控制字符。
     *
     * 控制字符（除了 \t \n）在 XML 1.0 里根本不合法，
     * 从输入法或粘贴里带进来一个就会让 Excel 报「文件已损坏」，
     * 而用户完全不知道自己做错了什么。
     */
    private fun escape(raw: String): String {
        val sb = StringBuilder(raw.length + 16)
        raw.forEach { c ->
            when {
                c == '&' -> sb.append("&amp;")
                c == '<' -> sb.append("&lt;")
                c == '>' -> sb.append("&gt;")
                c == '"' -> sb.append("&quot;")
                c == '\'' -> sb.append("&apos;")
                c == '\t' || c == '\n' || c == '\r' -> sb.append(c)
                c.code < 0x20 -> Unit
                else -> sb.append(c)
            }
        }
        return sb.toString()
    }
}
