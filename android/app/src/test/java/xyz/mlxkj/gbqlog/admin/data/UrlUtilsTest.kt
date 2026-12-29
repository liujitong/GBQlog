package xyz.mlxkj.gbqlog.admin.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class UrlUtilsTest {

    @Test
    fun normalizesAnySelfHostedServer() {
        assertEquals("https://ham.example.com", UrlUtils.normalizeServerUrl("https://ham.example.com/"))
        assertEquals("http://192.168.1.20:8080", UrlUtils.normalizeServerUrl("192.168.1.20:8080"))
        assertEquals("http://my-gbqlog.local", UrlUtils.normalizeServerUrl("http://my-gbqlog.local/api/"))
        assertEquals("https://example.com/gbq", UrlUtils.normalizeServerUrl("https://example.com/gbq/api"))
    }

    @Test
    fun rejectsInvalidServer() {
        assertThrows(IllegalArgumentException::class.java) { UrlUtils.normalizeServerUrl("  ") }
        assertThrows(IllegalArgumentException::class.java) { UrlUtils.normalizeServerUrl("ftp://example.com") }
        assertThrows(IllegalArgumentException::class.java) { UrlUtils.normalizeServerUrl("http://example.com/a b") }
    }

    @Test
    fun encodesQueryString() {
        assertEquals("", UrlUtils.queryString(mapOf("a" to null)))
        assertEquals("?keyword=BG2GBQ&qslVia=B", UrlUtils.queryString(mapOf("keyword" to "BG2GBQ", "qslVia" to "B")))
        assertEquals("?keyword=%E5%93%88%E5%B0%94%E6%BB%A8", UrlUtils.queryString(mapOf("keyword" to "哈尔滨")))
    }
}