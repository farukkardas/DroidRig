package com.droidrig.app.media

import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.roundToLong
import org.xml.sax.Attributes

/** Interpret common built-in and custom cell formats without executing formulas or macros. */
internal class ExcelFormats : WorkbookHandler() {
    var epoch1904 = false
    private enum class Kind { RAW, DATE, TIME, DATE_TIME, PERCENT }
    private val custom = mutableMapOf<Int, Kind>()
    private val styles = mutableListOf<Kind>()
    private var inCells = false

    override fun start(tag: String, attrs: Attributes) {
        when (tag) {
            "numFmt" -> {
                require(custom.size < 16384)
                val id = attrs["numFmtId"]?.toIntOrNull() ?: return
                val code = attrs["formatCode"]?.take(512)?.lowercase()?.replace(literals, "") ?: return
                val date = 'y' in code || 'd' in code
                val time = 'h' in code || 's' in code
                custom[id] = when {
                    date && time -> Kind.DATE_TIME
                    date -> Kind.DATE
                    time -> Kind.TIME
                    '%' in code -> Kind.PERCENT
                    else -> Kind.RAW
                }
            }
            "cellXfs" -> inCells = true
            "xf" -> if (inCells) {
                require(styles.size < 65536)
                val id = attrs["numFmtId"]?.toIntOrNull() ?: 0
                styles += custom[id] ?: when (id) {
                    9, 10 -> Kind.PERCENT
                    in 14..17, in 27..31, in 34..36, in 50..58 -> Kind.DATE
                    in 18..21, 32, 33, 45, 47 -> Kind.TIME
                    22 -> Kind.DATE_TIME
                    else -> Kind.RAW
                }
            }
        }
    }

    override fun end(tag: String) {
        if (tag == "cellXfs") inCells = false
    }

    fun display(raw: String, index: Int): String {
        val kind = styles.getOrNull(index) ?: return raw
        if (kind == Kind.RAW || raw.length > 64) return raw
        val value = raw.toDoubleOrNull()?.takeIf { it.isFinite() } ?: return raw
        if (kind == Kind.PERCENT) return BigDecimal.valueOf(value).movePointRight(2).stripTrailingZeros().toPlainString() + "%"
        if (value !in 0.0..2958465.0) return raw
        val days = value.toLong()
        val seconds = ((value - days) * 86400).roundToLong()
        val time = LocalTime.ofSecondOfDay(seconds % 86400)
        if (kind == Kind.TIME) return time.toString()
        val date = when {
            epoch1904 -> LocalDate.of(1904, 1, 1).plusDays(days)
            days == 60L -> return raw // Excel's fictitious leap day.
            days < 60L -> LocalDate.of(1899, 12, 31).plusDays(days)
            else -> LocalDate.of(1899, 12, 30).plusDays(days)
        }
        return if (kind == Kind.DATE_TIME) date.plusDays(seconds / 86400).atTime(time).toString() else date.toString()
    }

    private companion object {
        val literals = Regex(""""[^"]*"|\[[^\]]*]|\\.""")
    }
}
