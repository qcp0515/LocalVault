package com.localvault.data.backup

/** Bound nesting before JSONObject's recursive parser sees an untrusted file. */
internal object JsonLimits {
    fun check(text: String, maxDepth: Int = 8) {
        var depth = 0
        var quoted = false
        var escaped = false
        for (char in text) {
            if (quoted) {
                if (escaped) escaped = false
                else if (char == '\\') escaped = true
                else if (char == '"') quoted = false
            } else when (char) {
                '"' -> quoted = true
                '{', '[' -> { depth++; require(depth <= maxDepth) { "JSON nesting limit exceeded" } }
                '}', ']' -> { depth--; require(depth >= 0) }
            }
        }
        require(depth == 0 && !quoted)
    }
}
