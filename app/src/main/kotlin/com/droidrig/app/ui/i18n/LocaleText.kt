package com.droidrig.app.ui.i18n

import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import java.text.Normalizer
import java.text.SimpleDateFormat

/** Search human-readable text without modifying the stored value or protocol identifier. */
internal fun String.matchesSearch(query: String): Boolean =
    query.isBlank() || Normalizer.normalize(this, Normalizer.Form.NFC)
        .contains(Normalizer.normalize(query.trim(), Normalizer.Form.NFC), ignoreCase = true)

@Composable
internal fun rememberTimestampFormat(seconds: Boolean = false): SimpleDateFormat {
    val locale = LocalAppStrings.current.locale
    val use24Hour = DateFormat.is24HourFormat(LocalContext.current)
    return remember(locale, use24Hour, seconds) {
        val time = if (use24Hour) "Hm" else "hm"
        val skeleton = "MMMd" + time + if (seconds) "s" else ""
        SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, skeleton), locale)
    }
}
