package dev.blockcomet.core

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

class Task(val url: String, val dest: Path, val sha1: String?)

class Downloader {
    /** Opens a GET connection and follows up to 8 redirects (also http to https, which HttpURLConnection does not do alone). */
    private fun open(url: String): HttpURLConnection {
        var u = URL(url)
        repeat(8) {
            val c = u.openConnection() as HttpURLConnection
            c.connectTimeout = 30_000
            c.readTimeout = 60_000
            c.instanceFollowRedirects = false
            c.setRequestProperty("User-Agent", "BlockComet-Core")
            val code = c.responseCode
            if (code in intArrayOf(301, 302, 303, 307, 308)) {
                val loc = c.getHeaderField("Location") ?: throw IOException("redirect without location for $url")
                c.disconnect()
                u = URL(u, loc)
            } else return c
        }
        throw IOException("too many redirects for $url")
    }

    fun getString(url: String): String {
        val c = open(url)
        try {
            if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode} for $url")
            return c.inputStream.reader(Charsets.UTF_8).use { it.readText() }
        } finally { c.disconnect() }
    }

    fun sha1Of(path: Path): String {
        val md = MessageDigest.getInstance("SHA-1")
        Files.newInputStream(path).use { ins ->
            val buf = ByteArray(65536)
            while (true) { val n = ins.read(buf); if (n < 0) break; md.update(buf, 0, n) }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun valid(t: Task) =
        Files.isRegularFile(t.dest) && (t.sha1 == null || sha1Of(t.dest).equals(t.sha1, ignoreCase = true))

    /** Downloads one file to a .part file, checks its hash, then moves it into place. Skips valid files. */
    fun fetch(t: Task, retries: Int = 3) {
        if (valid(t)) return
        Files.createDirectories(t.dest.parent)
        val tmp = t.dest.resolveSibling(t.dest.fileName.toString() + ".part")
        var last: Exception? = null
        repeat(retries) {
            try {
                val c = open(t.url)
                try {
                    if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode} for ${t.url}")
                    c.inputStream.use { ins -> Files.newOutputStream(tmp).use { out -> ins.copyTo(out, 65536) } }
                } finally { c.disconnect() }
                if (t.sha1 != null && !sha1Of(tmp).equals(t.sha1, ignoreCase = true)) throw IOException("hash mismatch for ${t.url}")
                Files.move(tmp, t.dest, StandardCopyOption.REPLACE_EXISTING)
                return
            } catch (e: Exception) {
                last = e
                Files.deleteIfExists(tmp)
            }
        }
        throw IOException("failed after $retries tries: ${t.url}", last)
    }

    fun fetchAll(tasks: List<Task>, threads: Int = 8, onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }) {
        val pool = Executors.newFixedThreadPool(threads)
        try {
            val done = AtomicInteger()
            pool.invokeAll(tasks.map { t -> Callable { fetch(t); onProgress(done.incrementAndGet(), tasks.size) } })
                .forEach { it.get() }
        } finally {
            pool.shutdown()
        }
    }
}
