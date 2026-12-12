package com.droidrig.app.speech

import io.ktor.client.HttpClient
import java.io.IOException
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ModelFileTransferTest {
    @get:Rule val folder = TemporaryFolder()
    private val content = ByteArray(600_000) { it.toByte() }
    private val hash = MessageDigest.getInstance("SHA-256").digest(content).joinToString("") { "%02x".format(it) }

    @Test
    fun `a partial model resumes across redirects and becomes available only after verification`() {
        val client = HttpClient(MockEngine { request ->
            when (request.url.encodedPath) {
                "/start" -> respond("", HttpStatusCode.Found, headersOf("Location", "/model"))
                else -> {
                    assertEquals("/model", request.url.encodedPath)
                    assertEquals("bytes=300-", request.headers["Range"])
                    respond(
                        content.copyOfRange(300, content.size),
                        HttpStatusCode.PartialContent,
                        headersOf("Content-Range", "bytes 300-599999/600000"),
                    )
                }
            }
        })
        val part = folder.root.resolve("model.part")
        val model = folder.root.resolve("model.bin")
        part.writeBytes(content.copyOf(300))
        try {
            val states = mutableListOf<ModelStatus>()
            runBlocking {
                ModelFileTransfer(client, "https://example.test/start", content.size.toLong(), hash)
                    .save(part, model) {
                        assertFalse(model.exists())
                        states.add(it)
                    }
            }
            assertTrue(states.first() is ModelStatus.Downloading)
            assertEquals(ModelStatus.Verifying, states.last())
            assertArrayEquals(content, model.readBytes())
            assertFalse(part.exists())
        } finally {
            client.close()
        }
    }

    @Test
    fun `wrong checksum never promotes a complete partial file`() {
        val client = HttpClient(MockEngine { error("Unexpected request") })
        val part = folder.root.resolve("model.part")
        val model = folder.root.resolve("model.bin")
        part.writeBytes(ByteArray(content.size))
        try {
            runBlocking {
                ModelFileTransfer(client, "unused", content.size.toLong(), hash).save(part, model) {}
            }
            throw AssertionError("Expected checksum rejection")
        } catch (failure: IOException) {
            assertEquals("Model checksum mismatch.", failure.message)
            assertFalse(model.exists())
            assertFalse(part.exists())
        } finally {
            client.close()
        }
    }
}
