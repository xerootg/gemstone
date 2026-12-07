package io.github.xerootg.gemstone.todo.vikunja

import io.github.xerootg.gemstone.sources.ServerAddress
import io.github.xerootg.gemstone.sources.feeds.Blobs
import okhttp3.HttpUrl

/**
 * The owner's Vikunja: signing in and out, and the to-do read with the account. Signing out ends
 * the session at the server as its web pages do, then forgets the account and every task kept.
 */
class Vikunja(val account: VikunjaAccount, private val api: VikunjaApi, cache: Blobs, clock: () -> Long) {
    private val tokens = VikunjaTokens(account, api, clock)
    val todo = VikunjaTodo(account, api, tokens, cache, clock)

    /** How the server signs in, as its public facts say: the providers it offers, and whether a user name and password will do. */
    sealed interface LookUp {
        data class Found(val server: HttpUrl, val frontend: HttpUrl, val providers: List<OidcProvider>, val local: Boolean) : LookUp
        data class Problem(val line: String) : LookUp
    }

    /** Asks the server at [typed] how one signs in there. */
    suspend fun lookUp(typed: String): LookUp {
        val server = VikunjaSignIn.server(typed) ?: return LookUp.Problem(ServerAddress.BAD_ADDRESS)
        return try {
            val info = api.info(server)
            val providers = if (info.auth.openId.enabled) info.auth.openId.providers.filter { it.key.isNotBlank() && it.authUrl.isNotBlank() } else emptyList()
            if (providers.isEmpty() && !info.auth.local.enabled) return LookUp.Problem("this server offers no way to sign in that the launcher can use")
            LookUp.Found(server, VikunjaSignIn.frontend(info, server), providers, info.auth.local.enabled)
        } catch (e: VikunjaException) {
            LookUp.Problem(
                when (e.kind) {
                    VikunjaException.Kind.Offline -> if (ServerAddress.guessedHttps(typed)) ServerAddress.NO_HTTPS else "cannot reach the server: check the address and that the phone is online"
                    else -> "that address does not answer as a vikunja server"
                },
            )
        }
    }

    /** Trades the code [provider]'s page sent back to [redirect] for a session, and keeps it; null once signed in, or the line why not. */
    suspend fun signInWithCode(found: LookUp.Found, provider: OidcProvider, code: String, redirect: String): String? =
        keep(found, provider.name.ifBlank { provider.key }) { api.openIdCallback(found.server, provider.key, code, redirect) }

    /** Signs in with a user name and password; neither is kept. Null once signed in, or the line why not. */
    suspend fun signInWithPassword(found: LookUp.Found, user: String, password: String, totp: String): String? =
        keep(found, "user name and password") { api.login(found.server, user.trim(), password, totp) }

    /** Ends the session at the server (whether or not it answers), then forgets the account and every task kept. */
    suspend fun signOut() {
        val server = account.addresses()?.first?.let { ServerAddress.of(it) }
        val session = account.session()
        account.forget()
        todo.clear()
        if (server != null && session != null) {
            try {
                api.logout(server, session.jwt)
            } catch (e: VikunjaException) {
                // Signed out here all the same; the server ends an unused session on its own.
            }
        }
    }

    private suspend fun keep(found: LookUp.Found, via: String, issue: suspend () -> Issued): String? = try {
        val issued = issue()
        val user = api.user(found.server, issued.jwt)
        account.save(found.server.toString(), found.frontend.toString(), user.name.ifBlank { user.username }, via, VikunjaSession(issued.jwt, issued.refresh))
        todo.clear()
        todo.accountChanged()
        null
    } catch (e: VikunjaException) {
        when (e.kind) {
            VikunjaException.Kind.Offline -> "cannot reach the server: check that the phone is online, then try again"
            VikunjaException.Kind.SignedOut -> "vikunja turned the sign-in down"
            else -> if (e.status in 400..499) "vikunja turned the sign-in down" else "vikunja answered with an error"
        }
    }
}
