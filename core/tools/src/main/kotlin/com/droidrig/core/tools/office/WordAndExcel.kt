package com.droidrig.core.tools.office

import com.droidrig.core.model.DocumentSpec
import com.droidrig.core.model.excelColumnName
import java.text.Bidi

internal fun isRtl(text: String) = !Bidi(text, Bidi.DIRECTION_DEFAULT_LEFT_TO_RIGHT).baseIsLeftToRight()

internal fun OfficePackage.word(spec: DocumentSpec) {
    val file = "word/document.xml"
    relations("", "officeDocument" to file)
    part(file, "wordprocessingml.document.main", buildString {
        append("""<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>""")
        fun paragraph(text: String, size: Int, heading: Boolean) {
            val rtl = isRtl(text)
            append("<w:p><w:pPr>")
            if (heading) append("<w:keepNext/>")
            if (rtl) append("<w:bidi/>")
            append("""<w:spacing w:before="${if (heading) 220 else 0}" w:after="140" w:line="300" w:lineRule="auto"/></w:pPr><w:r><w:rPr>""")
            if (heading) append("<w:b/><w:bCs/>")
            append("""<w:color w:val="${if (heading) "183859" else "242B34"}"/><w:sz w:val="$size"/><w:szCs w:val="$size"/>""")
            if (rtl) append("<w:rtl/>")
            append("""</w:rPr><w:t xml:space="preserve">${text.xml()}</w:t></w:r></w:p>""")
        }
        paragraph(spec.title, 40, true)
        spec.content.lineSequence().forEach { line ->
            val heading = line.startsWith("#")
            if (line.isNotBlank()) paragraph(line.trimStart('#').trimStart(), if (heading) 29 else 23, heading)
        }
        append("""<w:sectPr><w:pgSz w:w="11906" w:h="16838"/></w:sectPr></w:body></w:document>""")
    })
}

// Never interpret untrusted cells as formulas. Preserve leading zeroes and long identifiers as text.
private val decimal = Regex("""-?(?:0|[1-9][0-9]*)(?:\.[0-9]+)?""")

internal fun OfficePackage.excel(spec: DocumentSpec) {
    val rows = spec.content.trimEnd('\n').lines().map { it.split('\t') }
    val width = rows.maxOf { it.size }
    require(width <= 100 && rows.size <= 5000 && rows.sumOf { it.size } <= 20000) { "Use at most 100 columns, 5,000 rows and 20,000 cells." }
    val file = "xl/workbook.xml"
    relations("", "officeDocument" to file)
    relations(file, "worksheet" to "worksheets/sheet1.xml", "styles" to "styles.xml", "sharedStrings" to "sharedStrings.xml")
    val columnNames = (1..width).map(::excelColumnName)
    val extent = if (width == 1 && rows.size == 1) "A1" else "A1:${columnNames.last()}${rows.size}"
    val strings = linkedMapOf<String, Int>()
    var stringCount = 0
    part(file, "spreadsheetml.sheet.main", """<workbook xmlns="$SHEET_NS" xmlns:r="$DOC_NS"><bookViews><workbookView activeTab="0"/></bookViews><sheets><sheet name="Sheet1" sheetId="1" r:id="rId1"/></sheets></workbook>""")
    part("xl/styles.xml", "spreadsheetml.styles", """
        <styleSheet xmlns="$SHEET_NS">
          <fonts count="2"><font><sz val="11"/><name val="Calibri"/></font><font><b/><sz val="11"/><color rgb="FFFFFFFF"/><name val="Calibri"/></font></fonts>
          <fills count="3"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill><fill><patternFill patternType="solid"><fgColor rgb="FF183859"/><bgColor indexed="64"/></patternFill></fill></fills>
          <borders count="1"><border><left/><right/><top/><bottom/><diagonal/></border></borders>
          <cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>
          <cellXfs count="2"><xf xfId="0" numFmtId="0" fontId="0" fillId="0" borderId="0"/><xf xfId="0" numFmtId="0" fontId="1" fillId="2" borderId="0" applyFont="1" applyFill="1"/></cellXfs>
          <cellStyles count="1"><cellStyle name="Normal" xfId="0" builtinId="0"/></cellStyles>
        </styleSheet>""".trimIndent())
    part("xl/worksheets/sheet1.xml", "spreadsheetml.worksheet", buildString {
        append("""<worksheet xmlns="$SHEET_NS"><dimension ref="$extent"/><sheetViews><sheetView workbookViewId="0" rightToLeft="${isRtl(rows.first().joinToString(" "))}"><pane ySplit="1" topLeftCell="A2" activePane="bottomLeft" state="frozen"/><selection pane="bottomLeft" activeCell="A2" sqref="A2"/></sheetView></sheetViews><sheetFormatPr defaultRowHeight="15"/><cols>""")
        repeat(width) { i ->
            val chars = (rows.maxOf { it.getOrNull(i)?.length ?: 0 } * 1.4 + 4).toInt().coerceIn(14, 64)
            append("""<col min="${i + 1}" max="${i + 1}" width="$chars" customWidth="1"/>""")
        }
        append("</cols><sheetData>")
        rows.forEachIndexed { row, columns ->
            append("""<row r="${row + 1}">""")
            columns.forEachIndexed { column, value ->
                val address = columnNames[column] + (row + 1)
                require(value.length <= 32767) { "Cell text exceeds the Excel limit." }
                if (row > 0 && value.length <= 15 && decimal.matches(value)) {
                    append("""<c r="$address" t="n"><v>$value</v></c>""")
                } else {
                    val index = strings.getOrPut(value) { strings.size }
                    stringCount++
                    append("""<c r="$address" t="s" s="${if (row == 0) 1 else 0}"><v>$index</v></c>""")
                }
            }
            append("</row>")
        }
        append("</sheetData></worksheet>")
    })
    part("xl/sharedStrings.xml", "spreadsheetml.sharedStrings", buildString {
        append("""<sst xmlns="$SHEET_NS" count="$stringCount" uniqueCount="${strings.size}">""")
        for (value in strings.keys) append("""<si><t xml:space="preserve">${value.xml()}</t></si>""")
        append("</sst>")
    })
}
