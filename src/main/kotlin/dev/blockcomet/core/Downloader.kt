package dev.blockcomet.core

import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

class Task(val url: String, val dest: Path, val sha1: String?)

class Downloader(
    private val http: HttpClient = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).build(),
) {
    fun getString(url: String): String {
        val r = http.send(HttpRequest.newBuilder(URI.create(url)).GET().build(), HttpResponse.BodyHandlers.ofString())
        if (r.statusCode() != 200) throw IOException("HTTP ${r.statusCode()} for $url")
        return r.body()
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
                val r = http.send(HttpRequest.newBuilder(URI.create(t.url)).GET().build(), HttpResponse.BodyHandlers.ofFile(tmp))
                if (r.statusCode() != 200) throw IOException("HTTP ${r.statusCode()} for ${t.url}")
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
