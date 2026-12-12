package com.droidrig.core.root

import com.droidrig.core.model.FileEntry
import java.util.Base64

/** Frame each name with NUL. Base64 keeps embedded line breaks intact through libsu's line-based output. */
internal object DirectoryListing {
    // Some older Android releases have toybox find without -printf.
    val command = """
        set -o pipefail
        if /system/bin/toybox find . -maxdepth 0 -printf '' >/dev/null 2>&1; then
            /system/bin/toybox find . -mindepth 1 -maxdepth 1 -printf '%M %s %f\000'
        else
            for entry in ./* ./.[!.]* ./..?*; do
                [ -e "${'$'}entry" ] || [ -L "${'$'}entry" ] || continue
                metadata=$(/system/bin/toybox stat -c '%A %s' "${'$'}entry") || exit 1
                printf '%s %s\000' "${'$'}metadata" "${'$'}{entry#./}"
            done
        fi | /system/bin/toybox base64
    """.trimIndent()

    fun decode(directory: String, output: String): List<FileEntry> {
        val bytes = Base64.getDecoder().decode(output.replace("\n", ""))
        val records = bytes.toString(Charsets.UTF_8)
        require(records.isEmpty() || records.endsWith('\u0000')) { "Incomplete directory listing." }
        return records.splitToSequence('\u0000').filter { it.isNotEmpty() }.map { record ->
            val fields = record.split(' ', limit = 3)
            require(fields.size == 3) { "Invalid directory record." }
            val (mode, size, name) = fields
            require(name.isNotEmpty() && '/' !in name && name != "." && name != "..") { "Invalid directory entry." }
            FileEntry(
                name = name,
                path = "${directory.trimEnd('/')}/$name",
                isDirectory = mode.startsWith('d'),
                sizeBytes = if (mode.startsWith('-')) size.toLong() else 0L,
                permissions = mode,
            )
        }.sortedWith(compareByDescending<FileEntry> { it.isDirectory }.thenBy { it.name }).toList()
    }
}
