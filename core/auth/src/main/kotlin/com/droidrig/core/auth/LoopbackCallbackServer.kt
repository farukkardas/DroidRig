package com.droidrig.core.auth

import com.droidrig.core.model.AppDispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.nio.charset.StandardCharsets

data class LoopbackCallbackResult(
    val code: String?,
    val state: String?,
    val error: String?,
    val params: Map<String, String>,
)

class LoopbackCallbackServer(
    private val callbackPath: String,
    private val dispatchers: AppDispatchers,
    private val timeoutMillis: Int = 240_000,
) : AutoCloseable {

    private val serverSocket = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1")).apply {
        soTimeout = timeoutMillis
    }

    // Capture port eagerly before close(); Android's ServerSocket.localPort returns -1 after close().
    val port: Int = serverSocket.localPort
    val redirectUri: String = "http://127.0.0.1:$port$callbackPath"

    suspend fun awaitCallback(): LoopbackCallbackResult = withContext(dispatchers.io) {
        try {
            while (true) {
                val socket = serverSocket.accept()
                val callbackResult = socket.use { client ->
                    client.soTimeout = 10_000
                    val reader = BufferedReader(InputStreamReader(client.getInputStream(), StandardCharsets.UTF_8))
                    val requestLine = reader.readLine().orEmpty()
                    // Drain headers
                    while (true) {
                        val line = reader.readLine()
                        if (line.isNullOrEmpty()) break
                    }

                    val rawTarget = requestLine.split(' ').getOrNull(1).orEmpty()
                    val pathPart = rawTarget.substringBefore('?')
                    val queryPart = rawTarget.substringAfter('?', "")

                    if (pathPart != callbackPath) {
                        writeHttpResponse(client, 404, "Not Found", "Invalid callback path.")
                        return@use null
                    }

                    val params = PkceUtils.parseQueryParams(queryPart)
                    val code = params["code"]
                    val error = params["error"]
                    val ok = !code.isNullOrBlank() && error.isNullOrBlank()

                    writeHttpResponse(
                        socket = client,
                        statusCode = if (ok) 200 else 400,
                        title = if (ok) "Authorization received" else "Sign-in failed",
                        bodyText = if (ok) {
                            "Returning to DroidRig to finish sign-in. You can close this tab now."
                        } else {
                            "Authentication failed (${error ?: "missing code"}). Return to DroidRig and try again."
                        },
                    )

                    LoopbackCallbackResult(
                        code = code,
                        state = params["state"],
                        error = error,
                        params = params,
                    )
                }
                if (callbackResult != null) {
                    return@withContext callbackResult
                }
            }
            @Suppress("UNREACHABLE_CODE")
            error("Unreachable")
        } catch (ce: CancellationException) {
            close()
            throw ce
        } catch (_: SocketTimeoutException) {
            LoopbackCallbackResult(null, null, "timeout", emptyMap())
        } finally {
            close()
        }
    }

    private fun writeHttpResponse(
        socket: java.net.Socket,
        statusCode: Int,
        title: String,
        bodyText: String,
    ) {
        val autoReturnTag = if (statusCode == 200) {
            """<meta http-equiv="refresh" content="0;url=droidrig://oauth-done"/>"""
        } else ""
        val returnButton = if (statusCode == 200) {
            """<p style="margin-top:18px"><a href="droidrig://oauth-done" style="display:inline-block;padding:10px 16px;background:#ffffff;color:#0a0a0a;border-radius:10px;text-decoration:none;font-weight:600;font-size:14px;">Return to DroidRig</a></p>"""
        } else ""
        val html = """
            <!doctype html>
            <html>
            <head>
              <meta charset="utf-8"/>
              <meta name="viewport" content="width=device-width,initial-scale=1"/>
              $autoReturnTag
              <title>DroidRig — $title</title>
              <style>
                body { background:#0a0a0a; color:#f2f2f2; font-family:-apple-system,sans-serif; display:flex; align-items:center; justify-content:center; min-height:100vh; margin:0; padding:24px; }
                .card { max-width:420px; border:1px solid #2a2a2a; border-radius:14px; padding:28px; background:#121212; }
                h1 { font-size:20px; margin:0 0 10px 0; }
                p { font-size:14px; color:#a3a3a3; line-height:1.5; margin:0; }
              </style>
            </head>
            <body><div class="card"><h1>#_ $title</h1><p>$bodyText</p>$returnButton</div></body>
            </html>
        """.trimIndent()
        val bodyBytes = html.toByteArray(StandardCharsets.UTF_8)
        val statusText = if (statusCode == 200) "OK" else if (statusCode == 404) "Not Found" else "Bad Request"
        val header = buildString {
            append("HTTP/1.1 $statusCode $statusText\r\n")
            append("Content-Type: text/html; charset=utf-8\r\n")
            append("Content-Length: ${bodyBytes.size}\r\n")
            append("Connection: close\r\n\r\n")
        }
        socket.getOutputStream().apply {
            write(header.toByteArray(StandardCharsets.US_ASCII))
            write(bodyBytes)
            flush()
        }
    }

    override fun close() {
        try {
            serverSocket.close()
        } catch (_: Exception) {
            // Safe close
        }
    }
}
