package dev.blockcomet.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CopperLoginTest {
    private class Fake(val xsts: HttpResult? = null, val profile: HttpResult? = null) : Http {
        val calls = ArrayList<Pair<String, String?>>()
        override fun send(method: String, url: String, headers: Map<String, String>, body: String?): HttpResult {
            calls += url to body
            val claims = """"DisplayClaims":{"xui":[{"uhs":"UHS"}]}"""
            return when {
                "oauth20_token" in url -> HttpResult(200, """{"access_token":"MSA","refresh_token":"MSR","expires_in":86400}""")
                "user/authenticate" in url -> HttpResult(200, """{"Token":"XBL",$claims}""")
                "xsts/authorize" in url -> xsts ?: HttpResult(200, """{"Token":"XSTS",$claims}""")
                "login_with_xbox" in url -> HttpResult(200, """{"access_token":"MCTOKEN"}""")
                "entitlements" in url -> HttpResult(200, "{}")
                "minecraft/profile" in url -> profile ?: HttpResult(200, """{"id":"b50ad385829d3141a2167e7d7539ba7f","name":"Notch"}""")
                else -> HttpResult(404, "")
            }
        }
    }

    @Test fun fullChainFollowsCopperOrder() {
        val http = Fake()
        val a = CopperMicrosoftLogin(http).login("CODE")
        assertEquals("Notch", a.name)
        assertEquals("b50ad385-829d-3141-a216-7e7d7539ba7f", a.uuid)
        assertEquals("MCTOKEN", a.accessToken)
        assertEquals("MSR", a.refreshToken)
        assertEquals("msa", a.userType)
        val urls = http.calls.map { it.first }
        assertTrue(urls.indexOfFirst { "entitlements" in it } < urls.indexOfFirst { "minecraft/profile" in it })
        assertTrue(http.calls.first().second!!.contains("client_id=00000000402b5328"))
        assertTrue(http.calls.first().second!!.contains("grant_type=authorization_code"))
        assertTrue(http.calls.any { it.second?.contains("\"RpsTicket\":\"MSA\"") == true })
    }

    @Test fun refreshUsesRefreshGrant() {
        val http = Fake()
        val login = CopperMicrosoftLogin(http)
        login.refresh(login.login("CODE"))
        assertTrue(http.calls.any { it.second?.contains("grant_type=refresh_token") == true })
    }

    @Test fun xboxErrorsAreExplained() {
        val e = assertFailsWith<AuthException> {
            CopperMicrosoftLogin(Fake(xsts = HttpResult(401, """{"XErr":2148916236}"""))).login("C")
        }
        assertTrue(e.message!!.contains("adult"))
        assertEquals(2148916236L, e.xerr)
    }

    @Test fun accountWithoutGameIsRejected() {
        val e = assertFailsWith<AuthException> { CopperMicrosoftLogin(Fake(profile = HttpResult(404, ""))).login("C") }
        assertTrue(e.message!!.contains("does not own"))
    }

    @Test fun redirectParsing() {
        val l = CopperMicrosoftLogin(Fake())
        assertEquals("ABC", l.codeFromRedirect("https://login.live.com/oauth20_desktop.srf?code=ABC&lc=1033"))
        assertNull(l.codeFromRedirect("https://login.live.com/ppsecure/post.srf"))
        assertFailsWith<AuthException> { l.codeFromRedirect("https://login.live.com/oauth20_desktop.srf?error=access_denied&error_description=No") }
        assertTrue(l.authorizeUrl().contains("client_id=00000000402b5328"))
    }
}
