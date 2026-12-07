package io.github.xerootg.gemstone.keep

import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class GoogleAuthTest {
    private val google = FakeGoogle()
    private val auth = GoogleAuth(google.auth, google.url("/auth"))

    @After
    fun close() = google.close()

    @Test
    fun `the sign-in page's token is traded for a master token, with the fields the phone's account manager sends`() = runBlocking {
        val master = auth.exchange("oauth2_4/one-time", "0123456789abcdef")
        assertEquals("owner@example.com", master.email)
        assertEquals("aas_et/master-1", master.token)
        val sent = FakeGoogle.form(google.bodies("/auth").single())
        assertEquals("oauth2_4/one-time", sent["Token"])
        assertEquals("ac2dm", sent["service"])
        assertEquals("1", sent["ACCESS_TOKEN"])
        assertEquals("1", sent["add_account"])
        assertEquals("HOSTED_OR_GOOGLE", sent["accountType"])
        assertEquals("0123456789abcdef", sent["androidId"])
        assertEquals(GoogleAuth.CLIENT_SIG, sent["client_sig"])
        assertFalse("no password goes anywhere", sent.containsKey("EncryptedPasswd"))
        assertFalse(master.toString().contains("aas_et"))
    }

    @Test
    fun `the master token is traded for an access token to the notes app's scopes`() = runBlocking {
        val access = auth.access(GoogleAuth.Master("owner@example.com", "aas_et/master-1"), "0123456789abcdef", KeepApi.SCOPES, KeepApi.APP) { 0 }
        assertEquals("ya29.access-1", access.token)
        assertEquals(9_999_999_999L, access.expires)
        val sent = FakeGoogle.form(google.bodies("/auth").single())
        assertEquals("aas_et/master-1", sent["EncryptedPasswd"])
        assertEquals(KeepApi.SCOPES, sent["service"])
        assertEquals("com.google.android.keep", sent["app"])
        assertEquals("owner@example.com", sent["Email"])
        assertFalse(access.toString().contains("ya29"))
    }

    @Test
    fun `an access token without an expiry is taken to last a little under an hour`() = runBlocking {
        google.access = "Auth=ya29.access-1\n"
        val access = auth.access(GoogleAuth.Master("owner@example.com", "aas_et/master-1"), "id", KeepApi.SCOPES, KeepApi.APP) { 1_000 }
        assertTrue(access.expires in 1_000 + 40 * 60..1_000 + 60 * 60)
    }

    @Test
    fun `a refusal is read from the body of a 403`() = runBlocking {
        google.authStatus = 403
        google.access = "Error=BadAuthentication\n"
        try {
            auth.access(GoogleAuth.Master("owner@example.com", "aas_et/master-1"), "id", KeepApi.SCOPES, KeepApi.APP) { 0 }
            fail("refused")
        } catch (e: GoogleAuth.Failure) {
            assertEquals(GoogleAuth.Failure.Kind.Refused, e.kind)
        }
    }

    @Test
    fun `a refusal, a sign-in to make again, something unknown and no answer are told apart`() = runBlocking {
        val master = GoogleAuth.Master("owner@example.com", "aas_et/master-1")
        for ((answer, kind) in listOf(
            "Error=BadAuthentication\n" to GoogleAuth.Failure.Kind.Refused,
            "Error=NeedsBrowser\nUrl=https://accounts.example\n" to GoogleAuth.Failure.Kind.NeedsSignIn,
            "Error=SomethingNew\n" to GoogleAuth.Failure.Kind.Changed,
        )) {
            google.access = answer
            try {
                auth.access(master, "id", KeepApi.SCOPES, KeepApi.APP) { 0 }
                fail("no token in $answer")
            } catch (e: GoogleAuth.Failure) {
                assertEquals(answer, kind, e.kind)
            }
        }
        google.close()
        try {
            auth.exchange("oauth2_4/one-time", "id")
            fail("nobody answers")
        } catch (e: GoogleAuth.Failure) {
            assertEquals(GoogleAuth.Failure.Kind.Unreachable, e.kind)
        }
    }
}
