package com.droidrig.core.agent

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SecretRedactorTest {

    private val redactor = SecretRedactor()

    @Test
    fun `redacts known secrets and common api key patterns`() {
        val sample = "abc123XYZ_-".repeat(3)
        val raw = """
            ANTHROPIC=sk-ant-api03-$sample
            OPENAI=sk-proj-$sample
            GEMINI=AIzaSy$sample
            CUSTOM=my-super-secret-custom-token-999
            Authorization: Bearer eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.payload.sig
        """.trimIndent()

        val redacted = redactor.redact(raw, listOf("my-super-secret-custom-token-999"))
        assertFalse(redacted.contains("sk-ant-api03"))
        assertFalse(redacted.contains("sk-proj-"))
        assertFalse(redacted.contains("AIzaSy"))
        assertFalse(redacted.contains("my-super-secret-custom-token-999"))
        assertFalse(redacted.contains("eyJhbGciOiJIUzI1NiIs"))
        assertTrue(redacted.contains("[REDACTED]"))
    }
}
