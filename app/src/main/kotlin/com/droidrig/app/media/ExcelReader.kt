package com.droidrig.app.media

import com.droidrig.core.model.excelColumnName
import com.droidrig.core.model.takeSafe
import java.net.URI
import org.xml.sax.Attributes
import org.xml.sax.SAXException

internal data class WorkbookText(val text: String, val partial: Boolean)

/** Produces compact, cell-addressed text for every provider, including text-only chat models. */
internal class ExcelReader(private val archive: WorkbookArchive) {
    private val parts = mutableMapOf<String, String>()
    private val sheets = mutableListOf<Pair<String, String>>()
    private val strings = mutableListOf<String>()
    private val formats = ExcelFormats()
    private var sharedPart: String? = null
    private var stylePart: String? = null
    private var partial = false

    fun read(): WorkbookText {
        archive.parse("xl/_rels/workbook.xml.rels", object : WorkbookHandler() {
            override fun start(tag: String, attrs: Attributes) {
                if (tag != "Relationship" || attrs["TargetMode"] == "External") return
                val kind = attrs["Type"]?.substringAfterLast('/') ?: return
                if (kind != "worksheet" && kind != "sharedStrings" && kind != "styles") return
                val target = attrs["Target"] ?: return
                val uri = URI("/xl/workbook.xml").resolve(target.replace(" ", "%20")).normalize()
                if (uri.isAbsolute || uri.authority != null || !uri.path.startsWith("/xl/")) return
                val path = uri.path.removePrefix("/")
                when (kind) {
                    "worksheet" -> {
                        require(parts.size < 512)
                        parts[attrs["Id"] ?: return] = path
                    }
                    "sharedStrings" -> sharedPart = path
                    "styles" -> stylePart = path
                }
            }
        })
        archive.parse("xl/workbook.xml", object : WorkbookHandler() {
            override fun start(tag: String, attrs: Attributes) {
                if (tag == "workbookPr") formats.epoch1904 = attrs["date1904"] in listOf("1", "true")
                if (tag != "sheet") return
                val path = parts[attrs["id"]]
                if (path == null || attrs["state"] in listOf("hidden", "veryHidden")) {
                    partial = true
                    return
                }
                require(sheets.size < 128)
                sheets.add((attrs["name"] ?: "Sheet").takeSafe(MAX_SHEET_NAME) to path)
            }
        })
        require(sheets.isNotEmpty())
        sharedPart?.let { archive.parse(it, SharedStrings(strings)) }
        stylePart?.let { archive.parse(it, formats) }

        val result = StringBuilder("Excel workbook · cell addresses and values")
        for ((index, sheet) in sheets.withIndex()) {
            val (name, path) = sheet
            result.append("\n[Sheet: ").append(name).append("]\n")
            // Reserve all remaining headers, omission notices and a share of cells for later sheets.
            val later = sheets.size - index - 1
            val available = MAX_TEXT - result.length - PARTIAL_NOTE.length - OMITTED.length -
                (later * (MAX_SHEET_NAME + 12 + OMITTED.length))
            val sheetEnd = result.length + available - minOf(later * 2048, available / 2)
            val start = result.length
            try {
                archive.parse(path, Worksheet(strings, formats) { address, value, first ->
                    if (value.isNotBlank()) {
                        val clean = value.replace("\r", "\\r").replace("\n", "\\n").replace("\t", "\\t")
                        if (result.length + address.length + clean.length + 2 > sheetEnd) throw SheetFull()
                        if (result.length != start) result.append(if (first) '\n' else '\t')
                        result.append(address).append('=').append(clean)
                    }
                })
                if (result.length == start) result.append("[empty]")
            } catch (_: SheetFull) {
                result.append(OMITTED)
                partial = true
            }
        }
        if (partial) result.append(PARTIAL_NOTE)
        return WorkbookText(result.toString(), partial)
    }

    private class SheetFull : SAXException()

    companion object {
        private const val MAX_TEXT = 64_000
        private const val MAX_SHEET_NAME = 128
        private const val OMITTED = "\n[remaining cells omitted]"
        private const val PARTIAL_NOTE =
            "\n[Partial workbook: some cells or sheets were omitted. Do not infer totals from incomplete data.]"
    }
}

private class SharedStrings(private val strings: MutableList<String>) : WorkbookHandler() {
    private val value = StringBuilder()
    private var text = false
    private var phonetic = false
    private var chars = 0
    override fun start(tag: String, attrs: Attributes) {
        when (tag) {
            "si" -> value.setLength(0)
            "rPh" -> phonetic = true
            "t" -> text = !phonetic
        }
    }

    override fun characters(ch: CharArray, start: Int, length: Int) {
        if (text) {
            chars += length
            require(chars <= 4_000_000)
            value.append(ch, start, length)
        }
    }

    override fun end(tag: String) {
        when (tag) {
            "t" -> text = false
            "rPh" -> phonetic = false
            "si" -> {
                require(strings.size < 150_000)
                strings.add(value.toString())
            }
        }
    }
}

private class Worksheet(
    private val strings: List<String>,
    private val formats: ExcelFormats,
    private val emit: (String, String, Boolean) -> Unit,
) : WorkbookHandler() {
    private var row = 0
    private var column = 0
    private var first = true
    private var address = ""
    private var type: String? = null
    private var style = 0
    private val value = StringBuilder()
    private val formula = StringBuilder()
    private var buffer: StringBuilder? = null
    private var phonetic = false

    override fun start(tag: String, attrs: Attributes) {
        when (tag) {
            "row" -> {
                row = attrs["r"]?.toIntOrNull() ?: row + 1
                require(row in 1..1_048_576)
                column = 0
                first = true
            }
            "c" -> {
                type = attrs["t"]
                style = attrs["s"]?.toIntOrNull() ?: 0
                val ref = attrs["r"]
                if (ref != null) {
                    require(CELL.matches(ref))
                    column = ref.takeWhile { it in 'A'..'Z' }.fold(0) { n, c -> n * 26 + (c - 'A') + 1 }
                } else column++
                require(column in 1..16384)
                address = ref ?: excelColumnName(column) + row
                value.setLength(0)
                formula.setLength(0)
            }
            "rPh" -> phonetic = true
            "t", "v" -> if (address.isNotEmpty() && !phonetic) buffer = value
            "f" -> if (address.isNotEmpty()) buffer = formula
        }
    }

    override fun characters(ch: CharArray, start: Int, length: Int) {
        buffer?.let {
            require(it.length + length <= 65_536)
            it.append(ch, start, length)
        }
    }

    override fun end(tag: String) {
        when (tag) {
            "t", "v", "f" -> buffer = null
            "rPh" -> phonetic = false
            "c" -> {
                val raw = value.toString()
                val displayed = if (raw.isEmpty()) "" else when (type) {
                    "s" -> strings.getOrNull(raw.trim().toInt()) ?: error("Invalid shared string.")
                    "b" -> if (raw == "1" || raw == "true") "TRUE" else "FALSE"
                    "n", null -> formats.display(raw, style)
                    else -> raw
                }
                val cell = when {
                    formula.isEmpty() -> displayed
                    displayed.isEmpty() -> "formula: =$formula (no cached value)"
                    else -> "$displayed (formula: =$formula)"
                }
                if (cell.isNotBlank()) {
                    emit(address, cell, first)
                    first = false
                }
                address = ""
            }
        }
    }

    private companion object {
        val CELL = Regex("[A-Z]{1,3}[1-9][0-9]{0,6}")
    }
}
