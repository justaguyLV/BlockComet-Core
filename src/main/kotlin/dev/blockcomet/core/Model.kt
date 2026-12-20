package dev.blockcomet.core

import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonParser

class RuleOs(val name: String? = null, val arch: String? = null)
class Rule(val action: String = "allow", val os: RuleOs? = null, val features: Map<String, Boolean>? = null)
class Artifact(val path: String? = null, val sha1: String? = null, val size: Long? = null, val url: String? = null)
class LibDownloads(val artifact: Artifact? = null, val classifiers: Map<String, Artifact>? = null)
class Library(
    val name: String = "",
    val url: String? = null,
    val downloads: LibDownloads? = null,
    val rules: List<Rule>? = null,
    val natives: Map<String, String>? = null,
)
class AssetIndexRef(val id: String = "", val sha1: String? = null, val size: Long? = null, val url: String? = null)
class ClientDownloads(val client: Artifact? = null)
class JavaVersion(val majorVersion: Int = 8)

/** One game or JVM argument entry: plain strings have no rules. */
class Arg(val rules: List<Rule>?, val values: List<String>)
class Arguments(val game: List<Arg>, val jvm: List<Arg>)

class VersionJson(
    val id: String,
    val inheritsFrom: String?,
    val type: String?,
    val mainClass: String?,
    val assets: String?,
    val assetIndex: AssetIndexRef?,
    val downloads: ClientDownloads?,
    val libraries: List<Library>,
    val arguments: Arguments?,
    val minecraftArguments: String?,
    val javaVersion: JavaVersion?,
) {
    /** The id of the version whose client jar is used (a loader profile points at its parent). */
    val jarId: String get() = inheritsFrom ?: id

    /** Child entries win: they come first and the first library with a given key is kept. */
    fun mergeParent(p: VersionJson) = VersionJson(
        id = id,
        inheritsFrom = inheritsFrom,
        type = type ?: p.type,
        mainClass = mainClass ?: p.mainClass,
        assets = assets ?: p.assets,
        assetIndex = assetIndex ?: p.assetIndex,
        downloads = downloads ?: p.downloads,
        libraries = libraries + p.libraries,
        arguments = when {
            arguments == null -> p.arguments
            p.arguments == null -> arguments
            else -> Arguments(p.arguments.game + arguments.game, p.arguments.jvm + arguments.jvm)
        },
        minecraftArguments = minecraftArguments ?: p.minecraftArguments,
        javaVersion = javaVersion ?: p.javaVersion,
    )
}

object VersionParser {
    private val gson = Gson()

    fun parse(json: String): VersionJson {
        val o = JsonParser.parseString(json).asJsonObject
        fun str(k: String) = o.get(k)?.takeIf { !it.isJsonNull }?.asString
        fun <T> opt(k: String, c: Class<T>): T? = o.get(k)?.takeIf { !it.isJsonNull }?.let { gson.fromJson(it, c) }
        return VersionJson(
            id = str("id") ?: error("version json has no id"),
            inheritsFrom = str("inheritsFrom"),
            type = str("type"),
            mainClass = str("mainClass"),
            assets = str("assets"),
            assetIndex = opt("assetIndex", AssetIndexRef::class.java),
            downloads = opt("downloads", ClientDownloads::class.java),
            libraries = opt("libraries", Array<Library>::class.java)?.toList() ?: emptyList(),
            arguments = o.getAsJsonObject("arguments")?.let {
                Arguments(parseArgs(it.getAsJsonArray("game")), parseArgs(it.getAsJsonArray("jvm")))
            },
            minecraftArguments = str("minecraftArguments"),
            javaVersion = opt("javaVersion", JavaVersion::class.java),
        )
    }

    private fun parseArgs(arr: com.google.gson.JsonArray?): List<Arg> = arr?.map { e: JsonElement ->
        if (e.isJsonPrimitive) Arg(null, listOf(e.asString))
        else {
            val obj = e.asJsonObject
            val rules = obj.get("rules")?.let { gson.fromJson(it, Array<Rule>::class.java).toList() }
            val v = obj.get("value")
            Arg(rules, if (v.isJsonArray) v.asJsonArray.map { it.asString } else listOf(v.asString))
        }
    } ?: emptyList()
}
