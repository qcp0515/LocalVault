package com.localvault.domain.model

import java.net.IDN
import java.net.URI
import java.util.Locale

/** Exact host matching. No suffix matching, userinfo, or inferred subdomains. */
object WebAddress {
    fun host(value: String, secureOnly: Boolean = false): String? = runCatching {
        val input = value.trim()
        require(input.isNotEmpty() && input.none { it.isWhitespace() || it == '\\' })
        val uri = URI(if ("://" in input) input else "https://$input")
        val scheme = uri.scheme.lowercase(Locale.ROOT)
        require(scheme == "https" || (!secureOnly && scheme == "http"))
        val authority = requireNotNull(uri.rawAuthority)
        require('@' !in authority && '%' !in authority && '[' !in authority)
        val port = authority.substringAfter(':', "")
        if (':' in authority) require(port.toIntOrNull() in 1..65535 && (!secureOnly || port == "443"))
        IDN.toASCII(authority.substringBefore(':').removeSuffix("."), IDN.USE_STD3_ASCII_RULES)
            .lowercase(Locale.ROOT).also { require(it.isNotBlank() && it.length <= 253) }
    }.getOrNull()
}

internal fun matchesEntrySearch(title: String, username: String, website: String, term: String): Boolean =
    term.isEmpty() || title.contains(term, ignoreCase = true) || username.contains(term, ignoreCase = true) ||
        WebAddress.host(website)?.contains(term, ignoreCase = true) == true
