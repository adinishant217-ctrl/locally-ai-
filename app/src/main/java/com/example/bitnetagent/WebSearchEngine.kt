package com.example.bitnetagent

import android.text.Html
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale

data class WebSearchSource(
    val title: String,
    val url: String,
    val content: String,
)

/** Keyless live retrieval: DuckDuckGo HTML results plus short extracts from public HTTPS pages. */
object WebSearchEngine {
    suspend fun search(query: String): List<WebSearchSource> = withContext(Dispatchers.IO) {
        require(query.isNotBlank()) { "Search query is empty." }
        val encoded = URLEncoder.encode(query.take(300), StandardCharsets.UTF_8.name())
        val html = request("https://html.duckduckgo.com/html/?q=$encoded", MAX_SEARCH_BYTES)
        val links = parseResultLinks(html).distinctBy { it.first }.take(MAX_RESULTS)
        if (links.isEmpty()) return@withContext emptyList()
        val snippets = parseSnippets(html)
        coroutineScope {
            links.mapIndexed { index, (url, title) ->
                async(Dispatchers.IO) {
                    val pageText = runCatching { fetchPageText(url) }.getOrDefault("")
                    val fallback = snippets.getOrNull(index).orEmpty()
                    WebSearchSource(title.ifBlank { url }, url, pageText.ifBlank { fallback }.take(MAX_EXTRACT_CHARS))
                }
            }.awaitAll().filter { it.content.isNotBlank() }
        }
    }

    private fun parseResultLinks(html: String): List<Pair<String, String>> {
        val pattern = Regex("""(?is)<a\b(?=[^>]*\bclass=["'][^"']*result__a[^"']*["'])(?=[^>]*\bhref=["']([^"']+)["'])[^>]*>(.*?)</a>""")
        return pattern.findAll(html).mapNotNull { match ->
            val href = decodeHtml(match.groupValues[1])
            val target = unwrapDuckDuckGoUrl(href) ?: return@mapNotNull null
            val safe = safeHttpsUrl(target) ?: return@mapNotNull null
            safe to stripMarkup(match.groupValues[2]).ifBlank { safe }
        }.toList()
    }

    private fun parseSnippets(html: String): List<String> {
        val pattern = Regex("""(?is)<(?:a|div|span)[^>]*class=["'][^"']*result__snippet[^"']*["'][^>]*>(.*?)</(?:a|div|span)>""")
        return pattern.findAll(html).map { stripMarkup(it.groupValues[1]) }
            .filter { it.isNotBlank() }.take(MAX_RESULTS).toList()
    }

    private fun unwrapDuckDuckGoUrl(raw: String): String? {
        val uri = runCatching { URI(raw) }.getOrNull() ?: return null
        val query = uri.rawQuery ?: return raw
        val uddg = query.split("&").firstOrNull { it.startsWith("uddg=") } ?: return raw
        return runCatching { URLDecoder.decode(uddg.substringAfter('='), StandardCharsets.UTF_8.name()) }.getOrNull()
    }

    private fun safeHttpsUrl(raw: String): String? {
        val uri = runCatching { URI(raw) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase(Locale.ROOT)
        val host = uri.host?.lowercase(Locale.ROOT) ?: return null
        if (scheme != "https") return null
        if (host == "localhost" || host.endsWith(".localhost") || host == "127.0.0.1" || host == "::1") return null
        if (host.startsWith("10.") || host.startsWith("192.168.") || host.startsWith("169.254.") ||
            host.matches(Regex("172\\.(1[6-9]|2[0-9]|3[01])\\..*"))) return null
        return uri.toASCIIString()
    }

    private fun fetchPageText(url: String): String {
        val html = request(url, MAX_PAGE_BYTES)
        val title = Regex("""(?is)<title[^>]*>(.*?)</title>""").find(html)?.groupValues?.get(1)?.let(::stripMarkup).orEmpty()
        val description = Regex("""(?is)<meta[^>]+name=["']description["'][^>]+content=["'](.*?)["']""")
            .find(html)?.groupValues?.get(1)?.let(::decodeHtml).orEmpty()
        val body = Regex("""(?is)<body[^>]*>(.*?)</body>""").find(html)?.groupValues?.get(1) ?: html
        val cleaned = body.replace(Regex("""(?is)<(script|style|noscript|svg|nav|footer|header)[^>]*>.*?</\1>"""), " ")
        val text = stripMarkup(cleaned)
        return listOf(title, description, text).filter { it.isNotBlank() }
            .joinToString("\n").take(MAX_EXTRACT_CHARS)
    }

    private fun request(rawUrl: String, maxBytes: Int): String {
        val connection = (URL(rawUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "text/html,application/xhtml+xml")
        }
        try {
            val status = connection.responseCode
            check(status in 200..299) { "Web request returned HTTP $status." }
            val bytes = connection.inputStream.use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    check(total <= maxBytes) { "Web page exceeded the safe download limit." }
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            }
            return bytes.toString(StandardCharsets.UTF_8)
        } finally {
            connection.disconnect()
        }
    }

    private fun stripMarkup(value: String): String =
        decodeHtml(value.replace(Regex("(?is)<[^>]+>"), " "))
            .replace(Regex("\\s+"), " ").trim()

    private fun decodeHtml(value: String): String =
        Html.fromHtml(value, Html.FROM_HTML_MODE_COMPACT).toString().replace("\u00a0", " ").trim()

    private const val MAX_RESULTS = 4
    private const val MAX_EXTRACT_CHARS = 4_000
    private const val MAX_SEARCH_BYTES = 1_500_000
    private const val MAX_PAGE_BYTES = 1_000_000
    private const val CONNECT_TIMEOUT_MS = 5_000
    private const val READ_TIMEOUT_MS = 6_000
    private const val USER_AGENT = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/124 Mobile Safari/537.36"
}
