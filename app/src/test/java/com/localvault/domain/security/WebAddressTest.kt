package com.localvault.domain.security

import com.localvault.domain.model.WebAddress
import org.junit.Assert.*
import org.junit.Test

class WebAddressTest {
    @Test fun matchesExactHttpsHost() {
        assertEquals("login.example.org", WebAddress.host("https://Login.Example.Org:443/a", true))
        assertEquals("example.org", WebAddress.host("example.org/path", true))
        assertNotEquals("example.org", WebAddress.host("https://example.org.attacker.test", true))
        assertNotEquals("example.org", WebAddress.host("https://sub.example.org", true))
    }
    @Test fun ambiguousOrInsecureOriginsAreRejected() {
        listOf("http://example.org", "https://example.org@elsewhere.test", "https://example.org:444",
            "file:///data/example.org", "https://example%2eorg", "//example.org", "https://example.org\\@elsewhere.test")
            .forEach { assertNull(it, WebAddress.host(it, true)) }
    }
}
