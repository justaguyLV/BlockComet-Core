package dev.blockcomet.core

import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.zip.GZIPInputStream

/** A small .tar.gz reader (ustar, GNU long names, pax paths) that keeps symlinks and the executable bit. */
object TarGz {
    fun extract(archive: Path, dest: Path, strip: Int = 1) {
        val root = dest.toAbsolutePath().normalize()
        Files.createDirectories(root)
        GZIPInputStream(Files.newInputStream(archive).buffered(1 shl 16)).use { ins ->
            val h = ByteArray(512)
            var longName: String? = null
            var paxPath: String? = null
            var paxLink: String? = null
            while (readFully(ins, h) && !h.all { it == 0.toByte() }) {
                val size = octal(h, 124, 12)
                val padding = (512 - size % 512) % 512
                when (h[156].toInt().toChar()) {
                    'L' -> { longName = String(read(ins, size.toInt())).trimEnd('\u0000', '\n'); skip(ins, padding); continue }
                    'x' -> {
                        for (line in String(read(ins, size.toInt())).split('\n')) {
                            val kv = line.substringAfter(' ', "")
                            when (kv.substringBefore('=')) { "path" -> paxPath = kv.substringAfter('='); "linkpath" -> paxLink = kv.substringAfter('=') }
                        }
                        skip(ins, padding); continue
                    }
                    'g' -> { skip(ins, size + padding); continue }
                }
                var name = str(h, 0, 100)
                if (str(h, 257, 5) == "ustar" && str(h, 345, 155).isNotEmpty()) name = str(h, 345, 155) + "/" + name
                name = paxPath ?: longName ?: name
                val link = paxLink ?: str(h, 157, 100)
                paxPath = null; longName = null; paxLink = null

                val parts = name.split('/').filter { it.isNotEmpty() }.drop(strip)
                val target = if (parts.isEmpty()) null else root.resolve(parts.joinToString("/")).normalize()
                if (target == null || !target.startsWith(root)) { skip(ins, size + padding); continue }
                val mode = octal(h, 100, 8).toInt()
                when (h[156].toInt().toChar()) {
                    '5' -> Files.createDirectories(target)
                    '2' -> { Files.createDirectories(target.parent); Files.deleteIfExists(target); Files.createSymbolicLink(target, java.nio.file.Paths.get(link)) }
                    '1' -> {
                        val src = root.resolve(link.split('/').filter { it.isNotEmpty() }.drop(strip).joinToString("/")).normalize()
                        Files.createDirectories(target.parent); Files.copy(src, target, StandardCopyOption.REPLACE_EXISTING)
                    }
                    '0', '\u0000' -> {
                        Files.createDirectories(target.parent)
                        Files.newOutputStream(target).use { out ->
                            var left = size
                            val buf = ByteArray(1 shl 16)
                            while (left > 0) {
                                val n = ins.read(buf, 0, minOf(left, buf.size.toLong()).toInt())
                                if (n < 0) error("truncated archive")
                                out.write(buf, 0, n); left -= n
                            }
                        }
                        if (mode and 0b001001001 != 0) target.toFile().setExecutable(true, false)
                        skip(ins, padding); continue
                    }
                }
                skip(ins, size + padding)
            }
        }
    }

    private fun str(b: ByteArray, off: Int, len: Int): String {
        var end = off; while (end < off + len && b[end] != 0.toByte()) end++
        return String(b, off, end - off)
    }

    private fun octal(b: ByteArray, off: Int, len: Int): Long = str(b, off, len).trim().ifEmpty { "0" }.toLong(8)

    private fun readFully(i: InputStream, b: ByteArray): Boolean {
        var n = 0
        while (n < b.size) { val r = i.read(b, n, b.size - n); if (r < 0) return false; n += r }
        return true
    }

    private fun read(i: InputStream, n: Int): ByteArray { val b = ByteArray(n); if (n > 0 && !readFully(i, b)) error("truncated archive"); return b }

    private fun skip(i: InputStream, n: Long) { var left = n; while (left > 0) { val s = i.skip(left); if (s <= 0) { if (i.read() < 0) return; left-- } else left -= s } }
}
