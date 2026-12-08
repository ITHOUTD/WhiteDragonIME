package com.whale.ime.ui.browser

import java.net.IDN
import java.net.URI
import java.net.URLEncoder

private val schemePrefix = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:")
private val webPrefix = Regex("^https?://", RegexOption.IGNORE_CASE)
private val domainWithPort = Regex("^[^/?#\\s:]+\\.[^/?#\\s:]+:[0-9]+(?:[/?#].*)?$")

internal fun explicitBrowserLink(raw: String): String? =
    raw.takeIf { it.startsWith("https://") && it.none(Char::isISOControl) }?.let(::normalizedHttps)

internal fun browserDestination(input: String): String? {
    val value = input.trim()
    if (value.isEmpty() || value.any(Char::isISOControl)) return null
    if (webPrefix.containsMatchIn(value)) {
        return normalizedHttps(value.replaceFirst(webPrefix, "https://"))
    }
    if (schemePrefix.containsMatchIn(value) && !domainWithPort.matches(value)) return null
    val authority = value.substringBefore('/').substringBefore('?').substringBefore('#')
    if ('.' in authority && !value.any(Char::isWhitespace)) {
        normalizedHttps("https://$value")?.let { return it }
    }
    return "https://www.bing.com/search?q=" + URLEncoder.encode(value, Charsets.UTF_8.name())
}

private fun normalizedHttps(candidate: String): String? = runCatching {
    val uri = URI(candidate)
    val authority = uri.rawAuthority ?: return null
    if ('@' in authority) return null
    if (uri.host != null) {
        if (uri.port == 0 || uri.port > 65535) return null
        return uri.toASCIIString()
    }
    val host = authority.substringBefore(':')
    val port = authority.substringAfter(':', "")
    if (':' in authority && (port.toIntOrNull() ?: 0) !in 1..65535) return null
    val asciiHost = IDN.toASCII(host, IDN.USE_STD3_ASCII_RULES)
    if (asciiHost.isEmpty()) return null
    val asciiAuthority = if (port.isEmpty()) asciiHost else "$asciiHost:$port"
    URI(candidate.replaceRange(8, 8 + authority.length, asciiAuthority)).toASCIIString()
}.getOrNull()
