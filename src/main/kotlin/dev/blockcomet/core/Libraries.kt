package dev.blockcomet.core

/** A Maven coordinate: group:artifact:version[:classifier][@ext]. */
data class Coord(val group: String, val artifact: String, val version: String, val classifier: String?, val ext: String) {
    /** Same library, any version: used so a loader profile can replace the vanilla one. */
    val key: String get() = "$group:$artifact" + (classifier?.let { ":$it" } ?: "")

    val path: String
        get() = group.replace('.', '/') + "/$artifact/$version/$artifact-$version" +
            (classifier?.let { "-$it" } ?: "") + ".$ext"

    companion object {
        fun parse(name: String): Coord {
            val at = name.substringAfter('@', "jar")
            val p = name.substringBefore('@').split(':')
            require(p.size >= 3) { "bad library name: $name" }
            return Coord(p[0], p[1], p[2], p.getOrNull(3), at)
        }
    }
}

class ResolvedLib(val key: String, val path: String, val url: String?, val sha1: String?, val size: Long?, val native: Boolean)

object Libraries {
    fun resolve(v: VersionJson, p: Platform): List<ResolvedLib> {
        val out = LinkedHashMap<String, ResolvedLib>()
        for (lib in v.libraries) {
            if (!Rules.allowed(lib.rules, p)) continue
            val c = Coord.parse(lib.name)
            val classifier = lib.natives?.get(p.os)?.replace("\${arch}", if (p.arch.contains("64")) "64" else "32")
            val r = if (classifier != null) {
                val art = lib.downloads?.classifiers?.get(classifier) ?: continue
                ResolvedLib("${c.key}:$classifier", art.path ?: c.copy(classifier = classifier).path, art.url, art.sha1, art.size, true)
            } else {
                val art = lib.downloads?.artifact
                val path = art?.path ?: c.path
                val url = art?.url ?: lib.url?.let { it.trimEnd('/') + "/" + path }
                ResolvedLib(c.key, path, url, art?.sha1, art?.size, false)
            }
            out.putIfAbsent(r.key, r)
        }
        return out.values.toList()
    }
}
