package com.droidrig.core.auth

import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

object PkceUtils {
    private val random = SecureRandom()

    fun generateRandomToken(byteCount: Int = 32): String {
        val bytes = ByteArray(byteCount)
        random.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    fun generateS256Challenge(verifier: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(verifier.toByteArray(StandardCharsets.US_ASCII))
        return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
    }

    fun urlEncode(value: String): String =
        URLEncoder.encode(value, StandardCharsets.UTF_8.name())

    fun parseQueryParams(query: String): Map<String, String> {
        if (query.isBlank()) return emptyMap()
        return query.split('&').mapNotNull { pair ->
            val idx = pair.indexOf('=')
            if (idx <= 0) return@mapNotNull null
            val key = java.net.URLDecoder.decode(pair.substring(0, idx), StandardCharsets.UTF_8.name())
            val value = java.net.URLDecoder.decode(pair.substring(idx + 1), StandardCharsets.UTF_8.name())
            key to value
        }.toMap()
    }

    fun decodeJwtPayload(jwt: String): String? {
        val parts = jwt.split('.')
        if (parts.size < 2) return null
        return try {
            String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }
}
