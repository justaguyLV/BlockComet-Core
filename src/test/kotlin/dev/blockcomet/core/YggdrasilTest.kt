package dev.blockcomet.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class YggdrasilTest {
    private class Fake(val handler: (String, String?) -> HttpResult) : Http {
        val calls = ArrayList<Pair<String, String?>>()
        override fun send(method: String, url: String, headers: Map<String, String>, body: String?): HttpResult {
            calls += url to body
            return handler(url, body)
        }
    }

    private val ok = HttpResult(200, """{"accessToken":"AT","clientToken":"CT","selectedProfile":{"id":"b50ad385829d3141a2167e7d7539ba7f","name":"Steve"}}""")

    @Test fun loginReturnsAuthlibAccount() {
        val http = Fake { _, _ -> ok }
        val a = YggdrasilAuth(Providers.ELY_BY + "/", http, newToken = { "tok" }).login("steve", "p\"w")
        assertEquals("authlib", a.type)
        assertEquals("Steve", a.name)
        assertEquals("b50ad385-829d-3141-a216-7e7d7539ba7f", a.uuid)
        assertEquals(Providers.ELY_BY, a.provider)
        assertEquals("mojang", a.userType)
        assertEquals("https://authserver.ely.by/api/authlib-injector/authserver/authenticate", http.calls.single().first)
        assertTrue(http.calls.single().second!!.contains("p\\\"w"))
    }

    @Test fun twoFactorCodeIsAppendedToPassword() {
        val http = Fake { _, _ -> ok }
        YggdrasilAuth(Providers.ELY_BY, http).login("steve", "secret", "123456")
        assertTrue(http.calls.single().second!!.contains("\"password\":\"secret:123456\""))
    }

    @Test fun twoFactorRequiredIsReported() {
        val http = Fake { _, _ -> HttpResult(401, """{"error":"ForbiddenOperationException","errorMessage":"Account protected with two factor auth."}""") }
        assertFailsWith<TwoFactorRequired> { YggdrasilAuth(Providers.ELY_BY, http).login("steve", "secret") }
    }

    @Test fun wrongPasswordGivesServerMessage() {
        val http = Fake { _, _ -> HttpResult(401, """{"errorMessage":"Invalid credentials."}""") }
        val e = assertFailsWith<AuthException> { YggdrasilAuth(Providers.ELY_BY, http).login("steve", "bad") }
        assertEquals("Invalid credentials.", e.message)
    }

    @Test fun refreshAndValidate() {
        val http = Fake { url, _ -> if (url.endsWith("validate")) HttpResult(204, "") else ok }
        val auth = YggdrasilAuth(Providers.ELY_BY, http)
        val a = auth.login("steve", "pw")
        assertTrue(auth.isValid(a))
        assertEquals("AT", auth.refresh(a).accessToken)
    }

    @Test fun localAccountNames() {
        assertTrue(Offline.validName("Steve_01"))
        assertFalse(Offline.validName("ab"))
        assertFalse(Offline.validName("has space"))
        assertFalse(Offline.validName("a".repeat(17)))
        assertFailsWith<IllegalArgumentException> { Offline.account("no way") }
        assertEquals("legacy", Offline.account("Steve").userType)
    }
}
