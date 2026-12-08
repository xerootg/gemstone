package io.github.xerootg.gemstone.todo.vikunja

import io.github.xerootg.gemstone.todo.vikunja.VikunjaSignIn.Landing
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class VikunjaSignInTest {
    private lateinit var server: MockWebServer
    private lateinit var rig: VikunjaRig

    @Before
    fun start() {
        server = MockWebServer().apply { start() }
        rig = VikunjaRig(server)
    }

    @After
    fun stop() = server.shutdown()

    private val authentik = """{"name":"authentik","key":"authentik","auth_url":"https://id.example/application/o/authorize/","client_id":"abc","scope":"openid email profile offline_access","logout_url":""}"""

    private fun info(providers: String, local: Boolean = false, frontend: String = "https://tasks.example/") =
        """{"version":"v2.8.0","frontend_url":"$frontend","auth":{"local":{"enabled":$local,"registration_enabled":false},"ldap":{"enabled":false},"openid_connect":{"enabled":true,"providers":[$providers]}}}"""

    @Test
    fun oneProviderIsFoundWithTheFrontendTheServerNames() {
        server.enqueue(json(info(authentik)))
        val found = runBlocking { rig.vikunja.lookUp(rig.address) } as Vikunja.LookUp.Found
        assertEquals("/api/v1/info", server.takeRequest().requestUrl!!.encodedPath)
        val provider = found.providers.single()
        assertEquals("authentik", provider.name)
        assertEquals("authentik", provider.key)
        assertEquals("https://id.example/application/o/authorize/", provider.authUrl)
        assertEquals("abc", provider.clientId)
        assertEquals("https://tasks.example/", found.frontend.toString())
        assertFalse(found.local)
    }

    @Test
    fun severalProvidersAreAllFoundInOrderWithLocalSignInWhenOffered() {
        val other = """{"name":"Work SSO","key":"work","auth_url":"https://sso.example/auth","client_id":"w"}"""
        server.enqueue(json(info("$authentik,$other", local = true)))
        val found = runBlocking { rig.vikunja.lookUp(rig.address) } as Vikunja.LookUp.Found
        assertEquals(listOf("authentik", "work"), found.providers.map { it.key })
        assertEquals("Work SSO", found.providers[1].name)
        // A server from before scopes could be set sends none.
        assertEquals("", found.providers[1].scope)
        assertTrue(found.local)
    }

    @Test
    fun aServerWithoutAFrontendAddressServesItsPagesItselfAndTheApiPathTypedIsTakenOff() {
        server.enqueue(json(info(authentik, frontend = "")))
        val found = runBlocking { rig.vikunja.lookUp(server.url("/api/v1/").toString()) } as Vikunja.LookUp.Found
        assertEquals("/api/v1/info", server.takeRequest().requestUrl!!.encodedPath)
        assertEquals(server.url("/").toString(), found.frontend.toString())
    }

    @Test
    fun aServerOfferingNoWayInIsSaidPlainly() {
        server.enqueue(json("""{"auth":{"local":{"enabled":false},"openid_connect":{"enabled":false,"providers":null}}}"""))
        assertTrue(runBlocking { rig.vikunja.lookUp(rig.address) } is Vikunja.LookUp.Problem)
    }

    @Test
    fun aServerWithOnlyLdapOffersAUserNameAndPassword() {
        server.enqueue(json("""{"auth":{"local":{"enabled":false},"ldap":{"enabled":true},"openid_connect":{"enabled":false}}}"""))
        val found = runBlocking { rig.vikunja.lookUp(rig.address) } as Vikunja.LookUp.Found
        assertTrue(found.local)
        assertTrue(found.providers.isEmpty())
    }

    @Test
    fun anAnswerThatIsNotVikunjasIsAProblemNotACrash() {
        server.enqueue(json("<html>hello</html>"))
        assertTrue(runBlocking { rig.vikunja.lookUp(rig.address) } is Vikunja.LookUp.Problem)
    }

    @Test
    fun theReturnAddressIsTheFrontendsOwnUnderAuthOpenid() {
        val provider = OidcProvider("authentik", "authentik", "https://id.example/authorize", "abc")
        assertEquals("https://tasks.example/auth/openid/authentik", VikunjaSignIn.redirectUri("https://tasks.example/".toHttpUrl(), provider))
        assertEquals("https://example.org/vikunja/auth/openid/authentik", VikunjaSignIn.redirectUri("https://example.org/vikunja/".toHttpUrl(), provider))
    }

    @Test
    fun theProvidersPageIsAskedForACodeWithTheReturnAddressStateAndScope() {
        val provider = OidcProvider("authentik", "authentik", "https://id.example/authorize", "abc")
        val url = VikunjaSignIn.authorizeUrl(provider, "https://tasks.example/auth/openid/authentik", "s1")!!.toHttpUrl()
        assertEquals("id.example", url.host)
        assertEquals("abc", url.queryParameter("client_id"))
        assertEquals("https://tasks.example/auth/openid/authentik", url.queryParameter("redirect_uri"))
        assertEquals("code", url.queryParameter("response_type"))
        assertEquals(OidcProvider.DEFAULT_SCOPE, url.queryParameter("scope"))
        assertEquals("s1", url.queryParameter("state"))
        val scoped = VikunjaSignIn.authorizeUrl(provider.copy(scope = "openid offline_access"), "r", "s")!!.toHttpUrl()
        assertEquals("openid offline_access", scoped.queryParameter("scope"))
        assertNull(VikunjaSignIn.authorizeUrl(provider.copy(authUrl = "not an address"), "r", "s"))
    }

    @Test
    fun theReturnIsCaughtOnlyAtTheReturnAddressAndItsStateIsChecked() {
        val back = "https://tasks.example/auth/openid/authentik"
        assertEquals(Landing.NotYet, VikunjaSignIn.landing("https://id.example/flows/login?next=x", back, "s1"))
        // The same path on another host, or another path on the same host, is not the return.
        assertEquals(Landing.NotYet, VikunjaSignIn.landing("https://evil.example/auth/openid/authentik?code=c&state=s1", back, "s1"))
        assertEquals(Landing.NotYet, VikunjaSignIn.landing("https://tasks.example/auth/openid/other?code=c&state=s1", back, "s1"))
        assertEquals(Landing.NotYet, VikunjaSignIn.landing("http://tasks.example/auth/openid/authentik?code=c&state=s1", back, "s1"))
        assertEquals(Landing.Code("c0de"), VikunjaSignIn.landing("$back?code=c0de&state=s1", back, "s1"))
        assertEquals(Landing.Code("c0de"), VikunjaSignIn.landing("$back/?state=s1&code=c0de&session_state=x", back, "s1"))
        assertEquals(Landing.WrongState, VikunjaSignIn.landing("$back?code=c0de&state=s2", back, "s1"))
        assertEquals(Landing.WrongState, VikunjaSignIn.landing("$back?code=c0de", back, "s1"))
        assertEquals(Landing.Refused("access_denied"), VikunjaSignIn.landing("$back?error=access_denied&state=s1", back, "s1"))
        assertTrue(VikunjaSignIn.landing("$back?state=s1", back, "s1") is Landing.Refused)
    }

    @Test
    fun eachStateIsFreshAndOnlyLettersAndDigits() {
        val a = VikunjaSignIn.newState()
        val b = VikunjaSignIn.newState()
        assertEquals(24, a.length)
        assertTrue(a.all { it.isLetterOrDigit() })
        assertNotEquals(a, b)
    }

    @Test
    fun theBrowserViewOpensWebPagesOnly() {
        assertTrue(VikunjaSignIn.mayOpen("https://id.example/login"))
        assertFalse(VikunjaSignIn.mayOpen("intent://scan#Intent;end"))
        assertFalse(VikunjaSignIn.mayOpen("file:///sdcard/x"))
    }
}
