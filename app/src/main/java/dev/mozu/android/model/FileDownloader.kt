package dev.mozu.android.model

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest
import java.util.concurrent.CancellationException

/** 途中から再開でき、サイズと SHA-256 を確かめてから正式な名前にするダウンローダー。 */
class FileDownloader(private val maxAttempts: Int = 5, private val retryDelayMs: Long = 2_000L) {
    class PermanentException(message: String) : IOException(message)

    fun download(
        url: String,
        dest: File,
        size: Long,
        sha256: String,
        isCancelled: () -> Boolean = { false },
        onProgress: (Long) -> Unit = {},
    ) {
        val part = partFile(dest)
        dest.parentFile?.mkdirs()
        if (part.length() > size) part.delete()

        var failures = 0
        while (part.length() < size) {
            val before = part.length()
            try {
                fetch(url, part, size, isCancelled, onProgress)
                if (part.length() < size) throw IOException("接続が途中で切れました")
            } catch (e: PermanentException) {
                throw e
            } catch (e: IOException) {
                failures = if (part.length() > before) 1 else failures + 1
                if (failures >= maxAttempts) throw e
                waitForRetry(retryDelayMs * failures, isCancelled)
            }
        }

        onProgress(size)
        if (!sha256Of(part, isCancelled).equals(sha256, ignoreCase = true)) {
            part.delete()
            throw PermanentException("ファイルの検証に失敗しました（${dest.name}）")
        }
        if (dest.exists()) dest.delete()
        if (!part.renameTo(dest)) throw IOException("ファイルを保存できませんでした（${dest.name}）")
    }

    private fun fetch(
        url: String,
        part: File,
        size: Long,
        isCancelled: () -> Boolean,
        onProgress: (Long) -> Unit,
    ) {
        checkCancelled(isCancelled)
        val offset = part.length()
        val conn = (URI.create(url).toURL().openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            // 圧縮されると Range の位置とサイズが合わなくなる
            setRequestProperty("Accept-Encoding", "identity")
            if (offset > 0) setRequestProperty("Range", "bytes=$offset-")
        }
        try {
            val code = conn.responseCode
            val append = when {
                code == HttpURLConnection.HTTP_PARTIAL -> {
                    if (conn.getHeaderField("Content-Range")?.startsWith("bytes $offset-") !=
                        true
                    ) {
                        part.delete()
                        throw IOException("サーバーが想定外の範囲を返しました")
                    }
                    true
                }
                code == HttpURLConnection.HTTP_OK -> false
                code == 408 || code == 429 || code >= 500 -> throw IOException(
                    "サーバーエラー（HTTP $code）",
                )
                else -> throw PermanentException("ダウンロードできません（HTTP $code）")
            }
            var done = if (append) offset else 0L
            conn.inputStream.use { input ->
                FileOutputStream(part, append).use { out ->
                    val buf = ByteArray(256 * 1024)
                    while (true) {
                        checkCancelled(isCancelled)
                        val n = input.read(buf)
                        if (n < 0) break
                        done += n
                        if (done > size) throw PermanentException("ファイルサイズが一致しません（${part.name}）")
                        out.write(buf, 0, n)
                        onProgress(done)
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun waitForRetry(delayMs: Long, isCancelled: () -> Boolean) {
        val deadline = System.nanoTime() + delayMs * 1_000_000
        while (System.nanoTime() < deadline) {
            checkCancelled(isCancelled)
            Thread.sleep(minOf(200L, delayMs))
        }
    }

    private fun sha256Of(file: File, isCancelled: () -> Boolean): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(1024 * 1024)
            while (true) {
                checkCancelled(isCancelled)
                val n = input.read(buf)
                if (n < 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun checkCancelled(isCancelled: () -> Boolean) {
        if (isCancelled()) throw CancellationException()
    }

    companion object {
        fun partFile(dest: File): File = File(dest.parentFile, "${dest.name}.part")
    }
}
