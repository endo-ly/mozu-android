package dev.mozu.android.model

import dev.mozu.android.util.ignoreFailure
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.security.MessageDigest
import java.util.concurrent.CancellationException
import kotlin.concurrent.thread
import kotlin.random.Random
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FileDownloaderTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val content = Random(1).nextBytes(3_000_000)
    private val sha = MessageDigest.getInstance("SHA-256").digest(content).joinToString("") {
        "%02x".format(it)
    }
    private val ranges = mutableListOf<String?>()
    private val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    private var handler: (OutputStream, Int?) -> Unit = ::serve
    private val downloader = FileDownloader(maxAttempts = 3, retryDelayMs = 1)

    private val url get() = "http://127.0.0.1:${server.localPort}/m"
    private val dest get() = File(tmp.root, "dir/model.bin")
    private val part get() = FileDownloader.partFile(dest)

    /** 1 接続につき 1 応答だけ返す最小の HTTP サーバー。 */
    @Before
    fun setUp() {
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = try {
                    server.accept()
                } catch (_: IOException) {
                    return@thread
                }
                socket.use {
                    val headers = it.getInputStream().bufferedReader().lineSequence().takeWhile(
                        String::isNotEmpty,
                    ).toList()
                    val range = headers.firstOrNull { h ->
                        h.startsWith("Range: ")
                    }?.removePrefix("Range: ")
                    ranges += range
                    val from = range?.removePrefix("bytes=")?.removeSuffix("-")?.toInt()
                    ignoreFailure { handler(it.getOutputStream(), from) }
                }
            }
        }
    }

    @After
    fun tearDown() = server.close()

    private fun head(out: OutputStream, status: String, length: Int, extra: String = "") =
        out.write(
            "HTTP/1.1 $status\r\nContent-Length: $length\r\n${extra}Connection: close\r\n\r\n"
                .toByteArray(),
        )

    private fun serve(out: OutputStream, from: Int?) {
        if (from == null) {
            head(out, "200 OK", content.size)
            out.write(content)
        } else {
            head(
                out,
                "206 Partial Content",
                content.size - from,
                "Content-Range: bytes $from-${content.size - 1}/${content.size}\r\n",
            )
            out.write(content, from, content.size - from)
        }
    }

    private fun download(expected: String = sha, isCancelled: () -> Boolean = { false }) =
        downloader.download(url, dest, content.size.toLong(), expected, isCancelled)

    @Test
    fun downloadsAndVerifies() {
        download()
        assertArrayEquals(content, dest.readBytes())
        assertFalse(part.exists())
    }

    @Test
    fun resumesFromPartialFile() {
        part.parentFile!!.mkdirs()
        part.writeBytes(content.copyOf(1_000_000))
        download()
        assertEquals(listOf<String?>("bytes=1000000-"), ranges)
        assertArrayEquals(content, dest.readBytes())
    }

    @Test
    fun restartsWhenServerIgnoresRange() {
        part.parentFile!!.mkdirs()
        part.writeBytes(ByteArray(1_000_000))
        handler = { out, _ -> serve(out, null) }
        download()
        assertArrayEquals(content, dest.readBytes())
    }

    @Test
    fun resumesAfterConnectionDrop() {
        handler = { out, _ ->
            handler = ::serve
            head(out, "200 OK", content.size)
            out.write(content, 0, 1_500_000)
        }
        download()
        assertEquals(2, ranges.size)
        assertArrayEquals(content, dest.readBytes())
    }

    @Test
    fun hashMismatchDiscardsFile() {
        assertThrows(FileDownloader.PermanentException::class.java) {
            download(expected = "0".repeat(64))
        }
        assertFalse(dest.exists())
        assertFalse(part.exists())
    }

    @Test
    fun notFoundIsNotRetried() {
        handler = { out, _ -> head(out, "404 Not Found", 0) }
        assertThrows(FileDownloader.PermanentException::class.java) { download() }
        assertEquals(1, ranges.size)
    }

    @Test
    fun serverErrorIsRetriedUpToLimit() {
        handler = { out, _ -> head(out, "503 Service Unavailable", 0) }
        assertThrows(IOException::class.java) { download() }
        assertEquals(3, ranges.size)
    }

    @Test
    fun cancelKeepsPartialFileForResume() {
        part.parentFile!!.mkdirs()
        part.writeBytes(content.copyOf(1_000_000))
        assertThrows(CancellationException::class.java) { download(isCancelled = { true }) }
        assertTrue(part.length() == 1_000_000L)
        assertFalse(dest.exists())
    }
}
