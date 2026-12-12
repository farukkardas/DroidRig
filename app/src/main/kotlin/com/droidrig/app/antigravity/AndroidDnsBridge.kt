package com.droidrig.app.antigravity

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.io.Closeable
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Linux static resolvers expect /etc/resolv.conf, which Android does not supply.
 * A short-lived loopback CONNECT endpoint uses the Android resolver. The TLS
 * channel stays end-to-end between the agent and Google, including OAuth.
 */
internal class AndroidDnsBridge(private val scope: CoroutineScope) : Closeable {
    private val listener = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
    private val sockets = ConcurrentHashMap.newKeySet<Socket>()
    private val credentials = "acp:${UUID.randomUUID()}"
    private val authorization = "Basic " + Base64.getEncoder().encodeToString(credentials.toByteArray())
    val endpoint = "http://$credentials@127.0.0.1:${listener.localPort}"

    fun start() {
        scope.launch {
            while (!listener.isClosed) {
                val local = try { listener.accept() } catch (_: IOException) { break }
                if (sockets.size >= 48 || !track(local)) {
                    local.close()
                    continue
                }
                scope.launch {
                    try {
                        local.soTimeout = 5000
                        val host = target(local) ?: return@launch
                        val remote = Socket()
                        if (!track(remote)) return@launch
                        try {
                            val addresses = InetAddress.getAllByName(host).filterNot {
                                it.isAnyLocalAddress || it.isLoopbackAddress || it.isLinkLocalAddress || it.isSiteLocalAddress
                            }
                            val address = addresses.firstOrNull() ?: return@launch
                            remote.connect(InetSocketAddress(address, 443), 12_000)
                            local.getOutputStream().write("HTTP/1.1 200 Connection Established\r\n\r\n".toByteArray())
                            local.soTimeout = 0
                            val upload = launch { forward(local, remote) }
                            forward(remote, local)
                            upload.join()
                        } finally {
                            release(remote)
                        }
                    } catch (_: IOException) {
                        // The client observes a closed connection. Never log request headers.
                    } finally {
                        release(local)
                    }
                }
            }
        }
    }

    private fun target(client: Socket): String? {
        val input = client.getInputStream()
        val header = StringBuilder()
        while (!header.endsWith("\r\n\r\n")) {
            val byte = input.read()
            if (byte < 0 || header.length >= 8192) return null
            header.append(byte.toChar())
        }
        val lines = header.split("\r\n")
        val host = REQUEST.matchEntire(lines.first())?.groupValues?.get(1) ?: return null
        if (lines.none { it.substringBefore(':').equals("Proxy-Authorization", true) &&
                it.substringAfter(':').trim() == authorization }) return null
        return host.takeIf { name -> SUFFIXES.any { name == it || name.endsWith(".$it") } }
    }

    private fun forward(from: Socket, to: Socket) {
        try {
            from.getInputStream().copyTo(to.getOutputStream(), 32768)
        } catch (_: IOException) {
            // Either endpoint may close during cancellation.
        } finally {
            release(from)
            release(to)
        }
    }

    private fun track(socket: Socket): Boolean {
        sockets.add(socket)
        if (!listener.isClosed) return true
        release(socket)
        return false
    }

    private fun release(socket: Socket) {
        sockets.remove(socket)
        try { socket.close() } catch (_: IOException) { /* already disconnected */ }
    }

    override fun close() {
        try { listener.close() } finally { sockets.toList().forEach(::release) }
    }

    private companion object {
        val REQUEST = Regex("CONNECT ([a-z0-9.-]+):443 HTTP/1[.][01]")
        val SUFFIXES = listOf("googleapis.com", "google.com", "antigravity.google", "gstatic.com", "googleusercontent.com")
    }
}
