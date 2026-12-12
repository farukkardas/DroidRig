package com.droidrig.app.artifacts

import com.droidrig.core.model.ImageService
import com.droidrig.core.model.ToolExecutionOutput
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.*
import io.ktor.http.*
import io.ktor.http.content.TextContent
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class ImageApiTest {
    @Test fun sendsOnlyTheImagePromptToTheSelectedProvider() = runBlocking {
        for (service in ImageService.entries) {
            val client = HttpClient(MockEngine { request ->
                val body = (request.body as TextContent).text
                assertTrue(body.contains("hello 🦊"))
                assertFalse(body.contains("local-key"))
                assertTrue(body.contains(service.model) || request.url.encodedPath.contains(service.model))
                if (service == ImageService.GOOGLE) {
                    assertEquals("generativelanguage.googleapis.com", request.url.host)
                    assertEquals("local-key", request.headers["x-goog-api-key"])
                    assertNull(request.headers[HttpHeaders.Authorization])
                    respond("""{"candidates":[{"content":{"parts":[{"thought":true,"inlineData":{"data":"AQ=="}},{"text":"done"},{"inlineData":{"data":"Ag=="}}]}}]}""")
                } else {
                    assertEquals("api.openai.com", request.url.host)
                    assertEquals("Bearer local-key", request.headers[HttpHeaders.Authorization])
                    respond("""{"data":[{"b64_json":"Ag=="}]}""")
                }
            })
            client.use {
                val result = ImageApi(it, Json).generate(service, "local-key", "hello 🦊")
                assertArrayEquals(byteArrayOf(2), (result as ImageResponse.Content).bytes)
            }
        }
    }

    @Test fun failedRequestHasNoImplicitRetryOrOtherProvider() = runBlocking {
        var calls = 0
        HttpClient(MockEngine {
            calls++
            respond("sensitive response", HttpStatusCode.TooManyRequests)
        }).use {
            assertEquals(ImageResponse.Rejected(429), ImageApi(it, Json).generate(ImageService.OPENAI, "key", "test"))
        }
        assertEquals(1, calls)
    }

    @Test fun requiresFreshConsentAndKeepsPromptsOutOfSummaries() = runBlocking {
        val tool = GenerateImageTool(ImageService.GOOGLE, Json) { ToolExecutionOutput(it) }
        val args = """{"prompt":"private text","url":"https://invalid.example"}"""
        assertTrue(tool.assessBaseRisk(args).alwaysAsk)
        assertFalse(tool.inspectCommandSummary(args).contains("private"))
        assertEquals("private text", tool.prompt(args))
        assertTrue(tool.execute("""{"prompt":""}""").isError)
    }
}
