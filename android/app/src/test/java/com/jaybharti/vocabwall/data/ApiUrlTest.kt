package com.jaybharti.vocabwall.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Pure JVM test of [VocabApi.normalizeBaseUrl] (OkHttp's HttpUrl has no Android dependency). */
class ApiUrlTest {

    private fun norm(raw: String) = VocabApi.normalizeBaseUrl(raw)

    @Test fun keepsPlainHttpsUrl() {
        assertEquals("https://vocab-wall.example.workers.dev", norm("https://vocab-wall.example.workers.dev"))
    }

    @Test fun trimsWhitespace() {
        assertEquals("https://example.com", norm("  https://example.com \n"))
    }

    @Test fun stripsTrailingSlashes() {
        assertEquals("https://example.com", norm("https://example.com/"))
        assertEquals("https://example.com", norm("https://example.com///"))
        assertEquals("https://example.com/base", norm("https://example.com/base/"))
    }

    @Test fun addsHttpsWhenSchemeMissing() {
        assertEquals("https://example.com", norm("example.com"))
        assertEquals("https://example.com", norm("example.com/"))
    }

    @Test fun lowercasesScheme() {
        assertEquals("https://example.com", norm("HTTPS://example.com"))
    }

    @Test fun rejectsPlainHttpForRemoteHosts() {
        assertNull(norm("http://example.com"))
        assertNull(norm("http://vocab-wall.example.workers.dev/"))
    }

    @Test fun allowsHttpForLocalHosts() {
        assertEquals("http://localhost:8787", norm("http://localhost:8787/"))
        assertEquals("http://10.0.2.2:8787", norm("http://10.0.2.2:8787"))
        assertEquals("http://127.0.0.1:8787", norm("http://127.0.0.1:8787"))
    }

    @Test fun keepsPort() {
        assertEquals("https://example.com:8443", norm("https://example.com:8443/"))
    }

    @Test fun rejectsBlank() {
        assertNull(norm(""))
        assertNull(norm("   "))
    }

    @Test fun rejectsOtherSchemes() {
        assertNull(norm("ftp://example.com"))
        assertNull(norm("javascript://example.com"))
    }

    @Test fun rejectsCredentialsQueryAndFragment() {
        assertNull(norm("https://user:pass@example.com"))
        assertNull(norm("https://example.com/?token=abc"))
        assertNull(norm("https://example.com/#frag"))
    }

    @Test fun rejectsGarbage() {
        assertNull(norm("https://"))
        assertNull(norm("not a url"))
    }
}
