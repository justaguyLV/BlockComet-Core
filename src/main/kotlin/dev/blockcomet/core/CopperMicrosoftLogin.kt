/*
 * Derived from Copper-Android (https://github.com/CopperLauncher/Copper-Android), commit 6e1057b:
 *   MicrosoftBackgroundLogin.java, CommonLoginUtils.java and MicrosoftLoginFragment.java
 * Licensed under the GNU Lesser General Public License v3.0 (see third-party/LICENSE-LGPL-3.0).
 * Modified by BlockComet: ported to Kotlin, Android/UI code removed, HTTP abstracted. See third-party/COPPER-NOTICE.md.
 */
package dev.blockcomet.core

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.net.URLEncoder

/**
 * Microsoft sign-in through the browser flow Copper/MojoLauncher use: the app opens [authorizeUrl] in a web view,
 * waits for the redirect to [REDIRECT], and passes the code to [login]. The client id is a parameter on purpose:
 * the default is the one Copper ships, which is not registered to BlockComet.
 */
class CopperMicrosoftLogin(
    private val http: Http = JdkHttp(),
    private val clientId: String = DEFAULT_CLIENT_ID,
    private val now: () -> Long = { System.currentTimeMillis() },
) {
    companion object {
        const val DEFAULT_CLIENT_ID = "00000000402b5328"
        const val REDIRECT = "https://login.live.com/oauth20_desktop.srf"
        private const val TOKEN_URL = "https://login.live.com/oauth20_token.srf"
        private const val XBL_URL = "https://user.auth.xboxlive.com/user/authenticate"
        private const val XSTS_URL = "https://xsts.auth.xboxlive.com/xsts/authorize"
        private const val MC_LOGIN_URL = "https://api.minecraftservices.com/authentication/login_with_xbox"
        private const val MC_PROFILE_URL = "https://api.minecraftservices.com/minecraft/profile"
        private const val MC_STORE_URL = "https://api.minecraftservices.com/entitlements/mcstore"
        private const val SCOPE = "service::user.auth.xboxlive.com::MBI_SSL"

        private val XSTS_ERRORS = mapOf(
            2148916233L to "You don't seem to have an Xbox Live account. Please log in once on https://minecraft.net/ and try again.",
            2148916235L to "Xbox Live is not available in your country.",
            2148916236L to "An adult needs to verify your account.",
            2148916237L to "An adult needs to verify your account.",
            2148916238L to "Your account is a child account, and needs to be added into a Family in order to log in.",
        )
    }

    private val formHeaders = mapOf("Content-Type" to "application/x-www-form-urlencoded")
    private val jsonHeaders = mapOf("Content-Type" to "application/json", "Accept" to "application/json")

    /** The page to show the user. */
    fun authorizeUrl(): String =
        "https://login.live.com/oauth20_authorize.srf?client_id=$clientId&response_type=code" +
            "&scope=" + URLEncoder.encode(SCOPE, "UTF-8") + "&redirect_url=" + URLEncoder.encode(REDIRECT, "UTF-8")

    /** Returns the code if [url] is the final redirect, null if it is any other page. */
    fun codeFromRedirect(url: String): String? {
        if (!url.startsWith(REDIRECT)) return null
        val q = url.substringAfter('?', "").substringBefore('#').split('&')
            .mapNotNull { it.split('=', limit = 2).takeIf { p -> p.size == 2 } }
            .associate { java.net.URLDecoder.decode(it[0], "UTF-8") to java.net.URLDecoder.decode(it[1], "UTF-8") }
        q["error"]?.let { throw AuthException("Microsoft sign-in was refused: ${q["error_description"] ?: it}") }
        return q["code"]
    }

    fun login(code: String): Account = acquire(code, isRefresh = false)

    fun refresh(a: Account): Account = acquire(a.refreshToken ?: throw AuthException("account has no refresh token"), isRefresh = true)

    private fun acquire(code: String, isRefresh: Boolean): Account {
        val tokens = exchange(isRefresh, code)
        val xbl = acquireXbl(tokens.first)
        val (uhs, xsts) = acquireXsts(xbl)
        val mcToken = acquireMcToken(uhs, xsts)
        fetchOwnedItems(mcToken)
        val (name, uuid) = checkProfile(mcToken)
        return Account("microsoft", name, uuid, mcToken, tokens.second, now() + 86_400_000L)
    }

    private fun exchange(isRefresh: Boolean, code: String): Pair<String, String?> {
        val body = listOf(
            "client_id" to clientId,
            (if (isRefresh) "refresh_token" else "code") to code,
            "grant_type" to (if (isRefresh) "refresh_token" else "authorization_code"),
            "redirect_url" to REDIRECT,
            "scope" to SCOPE,
        ).joinToString("&") { URLEncoder.encode(it.first, "UTF-8") + "=" + URLEncoder.encode(it.second, "UTF-8") }
        val r = http.send("POST", TOKEN_URL, formHeaders, body)
        if (r.status !in 200..299) throw failure(r)
        val o = JsonParser.parseString(r.body).asJsonObject
        return o["access_token"].asString to o.get("refresh_token")?.takeIf { !it.isJsonNull }?.asString
    }

    private fun acquireXbl(accessToken: String): String {
        val data = JsonObject().apply {
            add("Properties", JsonObject().apply {
                addProperty("AuthMethod", "RPS"); addProperty("SiteName", "user.auth.xboxlive.com"); addProperty("RpsTicket", accessToken)
            })
            addProperty("RelyingParty", "http://auth.xboxlive.com"); addProperty("TokenType", "JWT")
        }
        val r = http.send("POST", XBL_URL, jsonHeaders, data.toString())
        if (r.status !in 200..299) throw failure(r)
        return JsonParser.parseString(r.body).asJsonObject["Token"].asString
    }

    /** Returns [uhs, token]. */
    private fun acquireXsts(xblToken: String): Pair<String, String> {
        val data = JsonObject().apply {
            add("Properties", JsonObject().apply {
                addProperty("SandboxId", "RETAIL"); add("UserTokens", JsonArray().apply { add(xblToken) })
            })
            addProperty("RelyingParty", "rp://api.minecraftservices.com/"); addProperty("TokenType", "JWT")
        }
        val r = http.send("POST", XSTS_URL, jsonHeaders, data.toString())
        if (r.status in 200..299) {
            val o = JsonParser.parseString(r.body).asJsonObject
            val uhs = o["DisplayClaims"].asJsonObject["xui"].asJsonArray[0].asJsonObject["uhs"].asString
            return uhs to o["Token"].asString
        }
        if (r.status == 401) {
            val x = runCatching { JsonParser.parseString(r.body).asJsonObject.get("XErr")?.asLong }.getOrNull() ?: -1L
            throw AuthException(XSTS_ERRORS[x] ?: "Unknown Xbox Live API error $x", x)
        }
        throw failure(r)
    }

    private fun acquireMcToken(uhs: String, xsts: String): String {
        val data = JsonObject().apply { addProperty("identityToken", "XBL3.0 x=$uhs;$xsts") }
        val r = http.send("POST", MC_LOGIN_URL, jsonHeaders, data.toString())
        if (r.status !in 200..299) throw failure(r)
        return JsonParser.parseString(r.body).asJsonObject["access_token"].asString
    }

    /** The data is not used, but Copper makes this call so the Microsoft servers behave. */
    private fun fetchOwnedItems(mcToken: String) {
        val r = http.send("GET", MC_STORE_URL, mapOf("Authorization" to "Bearer $mcToken"))
        if (r.status !in 200..299) throw failure(r)
    }

    private fun checkProfile(mcToken: String): Pair<String, String> {
        val r = http.send("GET", MC_PROFILE_URL, mapOf("Authorization" to "Bearer $mcToken"))
        if (r.status !in 200..299) throw AuthException("This Microsoft account does not own Minecraft: Java Edition.")
        val o = JsonParser.parseString(r.body).asJsonObject
        return o["name"].asString to dashUuid(o["id"].asString)
    }

    private fun failure(r: HttpResult) = AuthException(
        if (r.status == 429) "Too many attempts. Please try again later." else "Microsoft sign-in failed (HTTP ${r.status}).")
}
