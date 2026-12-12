package com.droidrig.core.llm

import com.droidrig.core.model.WebFetcher
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

class KtorWebFetcher(
    private val httpClient: HttpClient,
) : WebFetcher {

    override suspend fun search(query: String, maxResults: Int): Result<String> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return Result.failure(IllegalArgumentException("Search query cannot be empty."))

        return try {
            val encoded = URLEncoder.encode(trimmed, StandardCharsets.UTF_8.name())
            val url = "https://html.duckduckgo.com/html/?q=$encoded"
            val response = httpClient.get(url)
            if (!response.status.isSuccess()) {
                return Result.failure(IllegalStateException("Search HTTP ${response.status.value}"))
            }
            val html = response.bodyAsText()
            val results = parseDuckDuckGoHtml(html, maxResults.coerceIn(1, 10))
            if (results.isEmpty()) {
                Result.success("No web results found for: $trimmed")
            } else {
                val formatted = results.mapIndexed { idx, r ->
                    buildString {
                        appendLine("${idx + 1}. ${r.title}")
                        appendLine("   URL: ${r.url}")
                        if (r.snippet.isNotBlank()) appendLine("   ${r.snippet}")
                    }.trimEnd()
                }.joinToString("\n\n")
                Result.success(formatted)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun fetchUrl(url: String, maxChars: Int): Result<String> {
        val trimmed = url.trim()
        val uri = try {
            URI(trimmed)
        } catch (e: Exception) {
            return Result.failure(IllegalArgumentException("Invalid URL: $trimmed"))
        }
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") {
            return Result.failure(IllegalArgumentException("Only http/https URLs are supported."))
        }
        val host = uri.host?.lowercase().orEmpty()
        if (host.isEmpty() || host == "localhost" || host == "127.0.0.1" || host == "::1") {
            return Result.failure(IllegalArgumentException("Loopback addresses are blocked for web_fetch."))
        }

        return try {
            val response = httpClient.get(trimmed) {
                header(HttpHeaders.Accept, "text/html,application/json,text/plain,*/*")
            }
            if (!response.status.isSuccess()) {
                return Result.failure(IllegalStateException("HTTP ${response.status.value} fetching $trimmed"))
            }
            val raw = response.bodyAsText()
            val contentType = response.headers[HttpHeaders.ContentType].orEmpty().lowercase()
            val clean = if (contentType.contains("html") || raw.trimStart().startsWith("<")) {
                htmlToPlainText(raw)
            } else {
                raw
            }
            val bounded = if (clean.length > maxChars) {
                clean.take(maxChars) + "\n... [truncated at $maxChars chars]"
            } else {
                clean
            }
            Result.success(bounded)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private data class SearchItem(val title: String, val url: String, val snippet: String)

    private fun parseDuckDuckGoHtml(html: String, limit: Int): List<SearchItem> {
        val linkRegex = Regex(
            """<a[^>]*class="result__a"[^>]*href="([^"]+)"[^>]*>(.*?)</a>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
        val snippetRegex = Regex(
            """<a[^>]*class="result__snippet"[^>]*>(.*?)</a>|<div[^>]*class="result__snippet"[^>]*>(.*?)</div>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
        val links = linkRegex.findAll(html).toList()
        val snippets = snippetRegex.findAll(html).map { m ->
            val inner = m.groupValues[1].ifBlank { m.groupValues[2] }
            decodeHtmlEntities(inner.replace(Regex("<[^>]+>"), " ")).replace(Regex("\\s+"), " ").trim()
        }.toList()

        return links.take(limit).mapIndexed { idx, m ->
            val rawHref = decodeHtmlEntities(m.groupValues[1])
            val resolvedUrl = unwrapDuckDuckGoRedirect(rawHref)
            val title = decodeHtmlEntities(m.groupValues[2].replace(Regex("<[^>]+>"), " "))
                .replace(Regex("\\s+"), " ")
                .trim()
            SearchItem(
                title = title.ifBlank { resolvedUrl },
                url = resolvedUrl,
                snippet = snippets.getOrNull(idx).orEmpty(),
            )
        }
    }

    private fun unwrapDuckDuckGoRedirect(href: String): String {
        val uddgIdx = href.indexOf("uddg=")
        if (uddgIdx >= 0) {
            val encoded = href.substring(uddgIdx + 5).substringBefore('&')
            return try {
                java.net.URLDecoder.decode(encoded, StandardCharsets.UTF_8.name())
            } catch (_: Exception) {
                href
            }
        }
        return if (href.startsWith("//")) "https:$href" else href
    }

    private fun htmlToPlainText(html: String): String {
        val withoutNoise = html
            .replace(Regex("<(script|style|noscript|svg)[^>]*>.*?</\\1>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), " ")
            .replace(Regex("<(br|p|div|li|tr|h[1-6])[^>]*>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("<[^>]+>"), " ")
        return decodeHtmlEntities(withoutNoise)
            .lines()
            .map { it.replace(Regex("\\s+"), " ").trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
    }

    private fun decodeHtmlEntities(text: String): String = text
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&nbsp;", " ")
}
