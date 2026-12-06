package com.erikraft.tool.downloads

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class DownloadInputValidatorTest {
    @Test
    fun acceptsHttpAndHttpsUrls() {
        assertEquals("https://example.com/file.zip", DownloadInputValidator.httpUrl(" https://example.com/file.zip "))
        assertEquals("http://example.com:8080/file", DownloadInputValidator.httpUrl("http://example.com:8080/file"))
    }

    @Test
    fun rejectsNonHttpSchemesAndCredentials() {
        assertThrows(IllegalArgumentException::class.java) {
            DownloadInputValidator.httpUrl("file:///etc/passwd")
        }
        assertThrows(IllegalArgumentException::class.java) {
            DownloadInputValidator.httpUrl("https://user:pass@example.com/file")
        }
    }

    @Test
    fun acceptsValidV1Magnet() {
        val hash = "0123456789abcdef0123456789abcdef01234567"
        val value = "magnet:?xt=urn:btih:$hash&dn=sample"
        assertEquals(value, DownloadInputValidator.magnetUri(value))
    }

    @Test
    fun rejectsMagnetWithoutValidInfoHash() {
        assertThrows(IllegalArgumentException::class.java) {
            DownloadInputValidator.magnetUri("magnet:?dn=missing-hash")
        }
        assertThrows(IllegalArgumentException::class.java) {
            DownloadInputValidator.magnetUri("magnet:?xt=urn:btih:short")
        }
    }

    @Test
    fun enforcesTorrentFileSizeLimit() {
        DownloadInputValidator.requireTorrentFileSize(1)
        DownloadInputValidator.requireTorrentFileSize(DownloadInputValidator.MAX_TORRENT_FILE_BYTES)
        assertThrows(IllegalArgumentException::class.java) {
            DownloadInputValidator.requireTorrentFileSize(0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            DownloadInputValidator.requireTorrentFileSize(DownloadInputValidator.MAX_TORRENT_FILE_BYTES + 1)
        }
    }
}
