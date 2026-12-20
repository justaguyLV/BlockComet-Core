package dev.blockcomet.core

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.net.URI
import java.net.URLEncoder
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID

class HttpResult(val status: Int, val body: String)

interface Http {
    fun send(method: String, url: String, headers: Map<String, String> = emptyMap(), body: String? = null): HttpResult
}

/** Plain HttpURLConnection, so the same code runs on the JVM and on Android. Redirects are not followed. */
class JdkHttp : Http {
    override fun send(method: String, url: String, headers: Map<String, String>, body: String?): HttpResult {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = method
            c.connectTimeout = 30_000
            c.readTimeout = 60_000
            c.instanceFollowRedirects = false
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            if (body != null) {
                c.doOutput = true
                c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = c.responseCode
            val stream = if (code >= 400) c.errorStream else c.inputStream
            return HttpResult(code, stream?.reader(Charsets.UTF_8)?.use { it.readText() } ?: "")
        } finally { c.disconnect() }
    }
}

class Account(
    val type: String,
    val name: String,
    val uuid: String,
    val accessToken: String,
    val refreshToken: String?,
    val expiresAt: Long,
    val provider: String? = null,
    val clientToken: String? = null,
) {
    /** The value the game expects for its user type argument. */
    val userType: String get() = when (type) { "microsoft" -> "msa"; "authlib" -> "mojang"; else -> "legacy" }
}

open class AuthException(message: String, val xerr: Long? = null) : Exception(message)

/** The server wants a two-factor code: sign in again with it. */
class TwoFactorRequired(message: String) : AuthException(message)

fun dashUuid(id: String) =
    "${id.substring(0, 8)}-${id.substring(8, 12)}-${id.substring(12, 16)}-${id.substring(16, 20)}-${id.substring(20)}"

object Offline {
    /** The same id the game and servers derive for an offline player name. */
    fun uuid(name: String): String = UUID.nameUUIDFromBytes("OfflinePlayer:$name".toByteArray()).toString()

    /** Game names are 3 to 16 letters, digits or underscores. */
    fun validName(name: String) = Regex("^[A-Za-z0-9_]{3,16}$").matches(name)

    fun account(name: String): Account {
        require(validName(name)) { "invalid player name: $name" }
        return Account("offline", name, uuid(name), "0", null, Long.MAX_VALUE)
    }

}

class DeviceCode(val deviceCode: String, val userCode: String, val verificationUri: String, val interval: Int, val expiresIn: Int)
class MsTokens(val access: String, val refresh: String?)

/**
 * Microsoft sign-in with the device code flow. The caller supplies the application client id.
 *
 * A registered Azure application uses the current endpoints. The older Xbox/Minecraft application id
 * ([LEGACY_CLIENT_ID]) belongs to the previous sign-in system, so it uses the live.com endpoints and an "MBI_SSL"
 * token; that mode is chosen automatically from the id.
 */
class MicrosoftAuth(
    private val clientId: String,
    private val http: Http = JdkHttp(),
    private val now: () -> Long = { System.currentTimeMillis() },
) {
    private val legacy = clientId == LEGACY_CLIENT_ID
    private val deviceUrl = if (legacy) "https://login.live.com/oauth20_connect.srf" else "$MS/devicecode"
    private val tokenUrl = if (legacy) "https://login.live.com/oauth20_token.srf" else "$MS/token"
    private val scope = if (legacy) "service::user.auth.xboxlive.com::MBI_SSL" else SCOPE
    /** The Xbox Live ticket prefix: "t=" for the older system, "d=" for Azure applications. */
    private val ticketPrefix = if (legacy) "t=" else "d="

    companion object {
        /** The id of the older sign-in system; it needs the live.com endpoints. */
        const val LEGACY_CLIENT_ID = "00000000402b5328"
        private const val MS = "https://login.microsoftonline.com/consumers/oauth2/v2.0"
        private const val SCOPE = "XboxLive.signin offline_access"
        private val FORM = mapOf("Content-Type" to "application/x-www-form-urlencoded")
        private val JSON = mapOf("Content-Type" to "application/json", "Accept" to "application/json")
    }

    private fun form(vararg p: Pair<String, String>) =
        p.joinToString("&") { URLEncoder.encode(it.first, "UTF-8") + "=" + URLEncoder.encode(it.second, "UTF-8") }

    private fun obj(s: String): JsonObject = JsonParser.parseString(s).asJsonObject
    private fun JsonObject.s(k: String): String? = get(k)?.takeIf { !it.isJsonNull }?.asString

    fun startDeviceFlow(): DeviceCode {
        val r = http.send("POST", deviceUrl, FORM,
            if (legacy) form("client_id" to clientId, "scope" to scope, "response_type" to "device_code")
            else form("client_id" to clientId, "scope" to scope))
        if (r.status != 200) throw AuthException("device code request failed: HTTP ${r.status} ${runCatching { obj(r.body).s("error_description")?.lineSequence()?.first() }.getOrNull() ?: ""}".trim())
        val o = obj(r.body)
        return DeviceCode(o.s("device_code")!!, o.s("user_code")!!, o.s("verification_uri")!!,
            o.get("interval")?.asInt ?: 5, o.get("expires_in")?.asInt ?: 900)
    }

    /** Waits until the user finishes signing in at the verification page. */
    fun pollDeviceFlow(dc: DeviceCode, sleep: (Long) -> Unit = { Thread.sleep(it) }): MsTokens {
        var interval = dc.interval
        val deadline = now() + dc.expiresIn * 1000L
        while (now() < deadline) {
            sleep(interval * 1000L)
            val r = http.send("POST", tokenUrl, FORM, form(
                "grant_type" to "urn:ietf:params:oauth:grant-type:device_code",
                "client_id" to clientId, "device_code" to dc.deviceCode))
            val o = obj(r.body)
            if (r.status == 200) return MsTokens(o.s("access_token")!!, o.s("refresh_token"))
            when (o.s("error")) {
                "authorization_pending" -> {}
                "slow_down" -> interval += 5
                else -> throw AuthException("sign-in failed: ${o.s("error")}")
            }
        }
        throw AuthException("sign-in timed out")
    }

    fun refreshTokens(refresh: String): MsTokens {
        val r = http.send("POST", tokenUrl, FORM, form(
            "grant_type" to "refresh_token", "client_id" to clientId, "refresh_token" to refresh, "scope" to scope))
        if (r.status != 200) throw AuthException("refresh failed: HTTP ${r.status}")
        val o = obj(r.body)
        return MsTokens(o.s("access_token")!!, o.s("refresh_token") ?: refresh)
    }

    fun refresh(a: Account): Account =
        login(refreshTokens(a.refreshToken ?: throw AuthException("account has no refresh token")))

    /** Microsoft token -> Xbox Live -> XSTS -> Minecraft services -> profile. */
    fun login(ms: MsTokens): Account {
        val xbl = obj(post("https://user.auth.xboxlive.com/user/authenticate",
            """{"Properties":{"AuthMethod":"RPS","SiteName":"user.auth.xboxlive.com","RpsTicket":"$ticketPrefix${ms.access}"},"RelyingParty":"http://auth.xboxlive.com","TokenType":"JWT"}"""))
        val xblToken = xbl.s("Token")!!
        val xsts = obj(post("https://xsts.auth.xboxlive.com/xsts/authorize",
            """{"Properties":{"SandboxId":"RETAIL","UserTokens":["$xblToken"]},"RelyingParty":"rp://api.minecraftservices.com/","TokenType":"JWT"}"""))
        val uhs = xsts["DisplayClaims"].asJsonObject["xui"].asJsonArray[0].asJsonObject.s("uhs")!!
        val mc = obj(post("https://api.minecraftservices.com/authentication/login_with_xbox",
            """{"identityToken":"XBL3.0 x=$uhs;${xsts.s("Token")}"}"""))
        val token = mc.s("access_token")!!
        val p = http.send("GET", "https://api.minecraftservices.com/minecraft/profile", mapOf("Authorization" to "Bearer $token"))
        if (p.status == 404) throw AuthException("this account has no Minecraft: Java Edition profile")
        if (p.status != 200) throw AuthException("profile request failed: HTTP ${p.status}")
        val po = obj(p.body)
        val id = po.s("id")!!
        val uuid = "${id.substring(0, 8)}-${id.substring(8, 12)}-${id.substring(12, 16)}-${id.substring(16, 20)}-${id.substring(20)}"
        return Account("microsoft", po.s("name")!!, uuid, token, ms.refresh, now() + (mc.get("expires_in")?.asLong ?: 86400L) * 1000)
    }

    private fun post(url: String, body: String): String {
        val r = http.send("POST", url, JSON, body)
        if (r.status == 401) {
            val x = runCatching { obj(r.body).get("XErr")?.asLong }.getOrNull()
            throw AuthException(xerrMessage(x), x)
        }
        if (r.status != 200) throw AuthException("request to $url failed: HTTP ${r.status}")
        return r.body
    }

    private fun xerrMessage(x: Long?) = when (x) {
        2148916233L -> "This Microsoft account has no Xbox profile. Sign in once at xbox.com to create one."
        2148916235L -> "Xbox Live is not available in your country."
        2148916238L -> "Child account: an adult must add it to a Microsoft family first."
        else -> "Xbox error $x"
    }
}

/** Accounts kept in one JSON file. */
class AccountStore(private val file: Path) {
    private val gson = com.google.gson.GsonBuilder().setPrettyPrinting().create()

    fun load(): List<Account> =
        if (Files.exists(file)) gson.fromJson(file.toFile().readText(), Array<Account>::class.java).toList() else emptyList()

    fun save(accounts: List<Account>) {
        file.parent?.let { Files.createDirectories(it) }
        file.toFile().writeText(gson.toJson(accounts))
    }
}
