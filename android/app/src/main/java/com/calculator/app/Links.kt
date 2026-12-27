package com.calculator.app

import java.net.URI

object Links {
    private val scheme = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://")

    /** Adds https:// when missing; null if the text doesn't look like a web address. */
    fun normalize(input: String): String? {
        val text = input.trim()
        if (text.isEmpty() || text.any { it.isWhitespace() }) return null
        val withScheme = if (scheme.containsMatchIn(text)) text else "https://$text"
        val host = host(withScheme) ?: return null
        return if ('.' in host || host == "localhost") withScheme else null
    }

    fun host(url: String): String? = runCatching { URI(url).host }.getOrNull()
}
