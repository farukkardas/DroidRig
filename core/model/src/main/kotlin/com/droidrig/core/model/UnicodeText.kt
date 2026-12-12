package com.droidrig.core.model

/** Keep UTF-16 size limits without separating the two halves of a supplementary character. */
fun String.takeSafe(limit: Int): String {
    if (length <= limit) return this
    val end = if (limit > 0 && this[limit - 1].isHighSurrogate() && this[limit].isLowSurrogate()) limit - 1 else limit
    return take(end)
}
