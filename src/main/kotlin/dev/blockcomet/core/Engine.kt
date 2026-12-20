package dev.blockcomet.core

import com.google.gson.JsonParser
import java.nio.file.Files
import java.nio.file.Path

class Prepared(val version: VersionJson, val javaMajor: Int, val command: List<String>)

object Engine {
    const val MANIFEST = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"
    const val ASSET_HOST = "https://resources.download.minecraft.net/"

    /** Loads a version json from <root>/versions, fetching vanilla ones from Mojang, and merges its parent. */
    fun loadVersion(id: String, root: Path, dl: Downloader): VersionJson {
        val file = root.resolve("versions/$id/$id.json")
        if (!Files.exists(file)) {
            val entry = JsonParser.parseString(dl.getString(MANIFEST)).asJsonObject["versions"].asJsonArray
                .map { it.asJsonObject }.firstOrNull { it["id"].asString == id } ?: error("unknown version: $id")
            Files.createDirectories(file.parent)
            file.toFile().writeText(dl.getString(entry["url"].asString))
        }
        val v = VersionParser.parse(file.toFile().readText())
        return v.inheritsFrom?.let { v.mergeParent(loadVersion(it, root, dl)) } ?: v
    }

    /** Downloads the client, libraries and (optionally) assets, and returns the launch command after "java". */
    fun prepare(
        id: String, root: Path, platform: Platform, dl: Downloader = Downloader(),
        withAssets: Boolean = true, base: (nativesDir: String, assetsIndex: String) -> LaunchConfig,
        onProgress: (Int, Int) -> Unit = { _, _ -> },
    ): Prepared {
        val v = loadVersion(id, root, dl)
        val tasks = ArrayList<Task>()
        val jar = root.resolve("versions/${v.jarId}/${v.jarId}.jar")
        v.downloads?.client?.let { tasks += Task(it.url!!, jar, it.sha1) }
        val libs = Libraries.resolve(v, platform)
        for (l in libs) l.url?.let { tasks += Task(it, root.resolve("libraries/${l.path}"), l.sha1) }

        val indexName = v.assetIndex?.id ?: v.assets ?: "legacy"
        if (withAssets && v.assetIndex?.url != null) {
            val indexFile = root.resolve("assets/indexes/$indexName.json")
            dl.fetch(Task(v.assetIndex.url, indexFile, v.assetIndex.sha1))
            val objects = JsonParser.parseString(indexFile.toFile().readText()).asJsonObject["objects"].asJsonObject
            for ((_, o) in objects.entrySet()) {
                val hash = o.asJsonObject["hash"].asString
                tasks += Task(ASSET_HOST + hash.take(2) + "/" + hash, root.resolve("assets/objects/${hash.take(2)}/$hash"), hash)
            }
        }
        dl.fetchAll(tasks, onProgress = onProgress)

        val natives = root.resolve("versions/${v.id}/natives")
        val cp = LaunchBuilder.classpath(v, platform, root.resolve("libraries"), jar)
        val cfg = base(natives.toString(), indexName)
        return Prepared(v, v.javaVersion?.majorVersion ?: 8, LaunchBuilder.build(v, cfg, platform, cp))
    }
}
