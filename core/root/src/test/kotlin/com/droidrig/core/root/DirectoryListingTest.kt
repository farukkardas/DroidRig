package com.droidrig.core.root

import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectoryListingTest {
    private fun encode(records: String): String =
        Base64.getEncoder().encodeToString(records.toByteArray()).chunked(32).joinToString("\n")

    @Test
    fun keepsWhitespaceAndNonLatinNamesAcrossWrappedShellOutput() {
        val dir = "ملفات المشروع"
        val file = " total 42\n資料 🚀.txt "
        val output = encode("-rw-r--r-- 17 $file\u0000drwx------ 4096 $dir\u0000")
        val entries = DirectoryListing.decode("/data/", output)
        assertEquals(listOf(dir, file), entries.map { it.name })
        assertTrue(entries.first().isDirectory)
        assertEquals("/data/$file", entries.last().path)
        assertEquals(17L, entries.last().sizeBytes)
    }

    @Test(expected = IllegalArgumentException::class)
    fun refusesTruncatedNames() {
        DirectoryListing.decode("/", encode("-rw------- 12 partial"))
    }
}
