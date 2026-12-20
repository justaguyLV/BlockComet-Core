package dev.blockcomet.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class AuthTest {
    private class Fake(val xstsStatus: Int = 200, val xstsBody: String? = null) : Http {
        val calls = ArrayList<Pair<String, String?>>()
        override fun send(method: String, url: String, headers: Map<String, String>, body: String?): HttpResult {
            calls += url to body
            val xui = """"DisplayClaims":{"xui":[{"uhs":"UHS"}]}"""
            return when {
                "devicecode" in url -> HttpResult(200, """{"device_code":"dc","user_code":"AB12","verification_uri":"https://microsoft.com/link","interval":1,"expires_in":900}""")
                "oauth2/v2.0/token" in url -> HttpResult(200, """{"access_token":"MSA","refresh_token":"MSR"}""")
                "user.auth.xboxlive.com" in url -> HttpResult(200, """{"Token":"XBL",$xui}""")
                "xsts" in url -> HttpResult(xstsStatus, xstsBody ?: """{"Token":"XSTS",$xui}""")
                "login_with_xbox" in url -> HttpResult(200, """{"access_token":"MCTOKEN","expires_in":86400}""")
                "minecraft/profile" in url -> HttpResult(200, """{"id":"b50ad385829d3141a2167e7d7539ba7f","name":"Notch"}""")
                else -> HttpResult(404, "")
            }
        }
    }

    @Test fun offlineUuidIsStableAndVersion3() {
        val u = Offline.uuid("Notch")
        assertEquals(u, Offline.uuid("Notch"))
        assertEquals('3', u[14])
        assertTrue(Offline.uuid("Notch") != Offline.uuid("notch"))
    }

    @Test fun fullMicrosoftChain() {
        val http = Fake()
        val auth = MicrosoftAuth("cid", http)
        val dc = auth.startDeviceFlow()
        assertEquals("AB12", dc.userCode)
        val acc = auth.login(auth.pollDeviceFlow(dc, sleep = {}))
        assertEquals("Notch", acc.name)
        assertEquals("b50ad385-829d-3141-a216-7e7d7539ba7f", acc.uuid)
        assertEquals("MCTOKEN", acc.accessToken)
        assertEquals("MSR", acc.refreshToken)
        assertTrue(http.calls.any { it.second?.contains("\"d=MSA\"") == true })
        assertTrue(http.calls.any { it.second?.contains("XBL3.0 x=UHS;XSTS") == true })
    }

    @Test fun legacyClientIdUsesLiveEndpointsAndTicket() {
        val calls = ArrayList<Pair<String, String?>>()
        val http = object : Http {
            override fun send(method: String, url: String, headers: Map<String, String>, body: String?): HttpResult {
                calls += url to body
                val xui = """"DisplayClaims":{"xui":[{"uhs":"UHS"}]}"""
                return when {
                    "oauth20_connect.srf" in url -> HttpResult(200, """{"device_code":"dc","user_code":"AB12","verification_uri":"https://www.microsoft.com/link","interval":1,"expires_in":900}""")
                    "oauth20_token.srf" in url -> HttpResult(200, """{"access_token":"MSA","refresh_token":"MSR"}""")
                    "user.auth.xboxlive.com" in url -> HttpResult(200, """{"Token":"XBL",$xui}""")
                    "xsts" in url -> HttpResult(200, """{"Token":"XSTS",$xui}""")
                    "login_with_xbox" in url -> HttpResult(200, """{"access_token":"MCTOKEN","expires_in":86400}""")
                    "minecraft/profile" in url -> HttpResult(200, """{"id":"b50ad385829d3141a2167e7d7539ba7f","name":"Notch"}""")
                    else -> HttpResult(404, "")
                }
            }
        }
        val auth = MicrosoftAuth(MicrosoftAuth.LEGACY_CLIENT_ID, http)
        val dc = auth.startDeviceFlow()
        assertTrue(calls.first().second!!.contains("response_type=device_code"))
        assertTrue(calls.first().second!!.contains("MBI_SSL"))
        val acc = auth.login(auth.pollDeviceFlow(dc, sleep = {}))
        assertEquals("Notch", acc.name)
        assertTrue(calls.any { it.second?.contains("\"t=MSA\"") == true })
        assertTrue(calls.none { it.first.contains("login.microsoftonline.com") })
    }

    @Test fun xboxErrorIsExplained() {
        val e = assertFailsWith<AuthException> {
            MicrosoftAuth("cid", Fake(401, """{"XErr":2148916233}""")).login(MsTokens("MSA", null))
        }
        assertEquals(2148916233L, e.xerr)
        assertTrue(e.message!!.contains("no Xbox profile"))
    }

    @Test fun adoptiumUrls() {
        assertEquals("https://api.adoptium.net/v3/binary/latest/17/ga/linux/aarch64/jre/hotspot/normal/eclipse",
            JavaRuntime.adoptiumUrl(17, Platform.ANDROID_ARM64))
    }
}
