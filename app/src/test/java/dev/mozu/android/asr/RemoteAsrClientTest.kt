package dev.mozu.android.asr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class RemoteAsrClientTest {
    @Test
    fun resolveTranscriptionsUrl_normalizesAllFormats() {
        assertEquals("", RemoteAsrClient.resolveTranscriptionsUrl("   "))
        assertEquals(
            "https://example.com/v1/audio/transcriptions",
            RemoteAsrClient.resolveTranscriptionsUrl("https://example.com"),
        )
        assertEquals(
            "https://example.com/v1/audio/transcriptions",
            RemoteAsrClient.resolveTranscriptionsUrl("https://example.com/"),
        )
        assertEquals(
            "https://example.com/v1/audio/transcriptions",
            RemoteAsrClient.resolveTranscriptionsUrl("https://example.com/v1"),
        )
        assertEquals(
            "https://example.com/v1/audio/transcriptions",
            RemoteAsrClient.resolveTranscriptionsUrl("https://example.com/v1/audio/transcriptions"),
        )
    }

    @Test
    fun resolveBaseUrl_stripsApiPaths() {
        assertEquals(
            "https://host:8445",
            RemoteAsrClient.resolveBaseUrl("https://host:8445/v1/audio/transcriptions"),
        )
        assertEquals("https://host:8445", RemoteAsrClient.resolveBaseUrl("https://host:8445/v1/"))
        assertEquals("https://host:8445", RemoteAsrClient.resolveBaseUrl("https://host:8445"))
    }

    @Test
    fun validateHttpUrl_acceptsHttpAndHttpsOnly() {
        assertEquals("example.com", RemoteAsrClient.validateHttpUrl("https://example.com/v1").host)
        assertEquals("127.0.0.1", RemoteAsrClient.validateHttpUrl("http://127.0.0.1:8445").host)

        assertThrows(IllegalArgumentException::class.java) {
            RemoteAsrClient.validateHttpUrl("ftp://example.com")
        }
        assertThrows(IllegalArgumentException::class.java) {
            RemoteAsrClient.validateHttpUrl("not a url")
        }
    }
}
