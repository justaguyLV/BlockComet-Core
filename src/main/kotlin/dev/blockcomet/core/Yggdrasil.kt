package dev.blockcomet.core

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.nio.file.Path
import java.security.MessageDigest
import java.util.UUID

object Providers {
    const val ELY_BY = "https://authserver.ely.by/api/authlib-injector"
}

/** Sign-in for any Yggdrasil / authlib-injector server (Ely.by, LittleSkin, ...). */
class YggdrasilAuth(
    apiRoot: String,
    private val http: Http = JdkHttp(),
    private val newToken: () -> String = { UUID.randomUUID().toString().replace("-", "") },
    private val now: () -> Long = { System.currentTimeMillis() },
) {
    private val root = apiRoot.trimEnd('/')
    private val json = mapOf("Content-Type" to "application/json", "Accept" to "application/json")

    /** With two-factor protection, pass the current code as [totp]; it is sent as "password:code". */
    fun login(username: String, password: String, totp: String? = null): Account {
        val body = JsonObject().apply {
            add("agent", JsonObject().apply { addProperty("name", "Minecraft"); addProperty("version", 1) })
            addProperty("username", username)
            addProperty("password", if (totp != null) "$password:$totp" else password)
            addProperty("clientToken", newToken())
            addProperty("requestUser", true)
        }
        return account(post("/authserver/authenticate", body))
    }

    fun refresh(a: Account): Account {
        val body = JsonObject().apply {
            addProperty("accessToken", a.accessToken)
            addProperty("clientToken", a.clientToken ?: throw AuthException("account has no client token"))
            addProperty("requestUser", true)
        }
        return account(post("/authserver/refresh", body))
    }

    fun isValid(a: Account): Boolean {
        val body = JsonObject().apply { addProperty("accessToken", a.accessToken); addProperty("clientToken", a.clientToken) }
        return http.send("POST", "$root/authserver/validate", json, body.toString()).status == 204
    }

    private fun post(path: String, body: JsonObject): JsonObject {
        val r = http.send("POST", root + path, json, body.toString())
        if (r.status == 200) return JsonParser.parseString(r.body).asJsonObject
        val msg = runCatching { JsonParser.parseString(r.body).asJsonObject.get("errorMessage")?.asString }.getOrNull()
            ?: "HTTP ${r.status}"
        if (msg.contains("two factor", ignoreCase = true) || msg.contains("two-factor", ignoreCase = true)) throw TwoFactorRequired(msg)
        throw AuthException(msg)
    }

    private fun account(o: JsonObject): Account {
        val p = o.get("selectedProfile")?.takeIf { !it.isJsonNull }?.asJsonObject
            ?: throw AuthException("this account has no game profile")
        return Account("authlib", p["name"].asString, dashUuid(p["id"].asString), o["accessToken"].asString,
            null, Long.MAX_VALUE, root, o["clientToken"].asString)
    }
}

/** authlib-injector is the Java agent that makes the game talk to a third-party auth server. */
object AuthlibInjector {
    const val LATEST = "https://authlib-injector.yushi.moe/artifact/latest.json"

    fun ensure(root: Path, dl: Downloader = Downloader()): Path {
        val meta = JsonParser.parseString(dl.getString(LATEST)).asJsonObject
        val url = meta["download_url"].asString
        val dest = root.resolve("authlib-injector").resolve(url.substringAfterLast('/'))
        dl.fetch(Task(url, dest, null))
        meta.getAsJsonObject("checksums")?.get("sha256")?.asString?.let { want ->
            val got = MessageDigest.getInstance("SHA-256").digest(java.nio.file.Files.readAllBytes(dest)).joinToString("") { "%02x".format(it) }
            check(got.equals(want, ignoreCase = true)) { "authlib-injector checksum mismatch" }
        }
        return dest
    }

    /** Put this in LaunchConfig.extraJvm when the account's provider is not Mojang. */
    fun jvmArg(jar: Path, apiRoot: String) = "-javaagent:$jar=$apiRoot"
}
