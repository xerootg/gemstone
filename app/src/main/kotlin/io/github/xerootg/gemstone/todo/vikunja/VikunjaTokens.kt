package io.github.xerootg.gemstone.todo.vikunja

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.Base64

/**
 * Keeps the session alive while the launcher uses it. Before a call, a JWT past half its life
 * (or within [MARGIN_MS] of its end) is renewed: with the refresh token on servers that issue
 * one, each used once and replaced by the next, or else by trading the JWT itself on older
 * servers. Nothing runs in the background, so a session left unused longer than the server
 * keeps it ends, and the owner signs in again. Whether a session has ended is the server's to
 * say, not the phone's clock: a renewal it turns down ends the session ([VikunjaAccount.expire]);
 * one that finds no network or a server error keeps it, and the JWT is used while the server
 * takes it. Renewals go one at a time, so a refresh token is never spent twice, and once sent
 * one always runs to its end and is kept, even if the page that asked has gone: the server may
 * already have spent the old refresh token.
 */
class VikunjaTokens(private val account: VikunjaAccount, private val api: VikunjaApi, private val clock: () -> Long) {
    private val lock = Mutex()

    /** A server and a JWT to call it with, renewed first when due. Throws [VikunjaException] when there is no session to use. */
    suspend fun current(): Pair<HttpUrl, String> = withContext(Dispatchers.IO) {
        lock.withLock {
            val (server, session) = active()
            if (!due(session.jwt)) return@withLock server to session.jwt
            try {
                server to renew(server, session).jwt
            } catch (e: VikunjaException) {
                // Out of reach or failing for now: the JWT still serves while the server takes it.
                if (e.kind == VikunjaException.Kind.Offline || e.kind == VikunjaException.Kind.Failed) server to session.jwt else throw e
            }
        }
    }

    /** After a call turned [jwt] down: a renewal, once, if no other call has renewed it meanwhile. */
    suspend fun afterRefusal(jwt: String): Pair<HttpUrl, String> = withContext(Dispatchers.IO) {
        lock.withLock {
            val (server, session) = active()
            if (session.jwt != jwt) return@withLock server to session.jwt
            server to renew(server, session).jwt
        }
    }

    /** Runs [block] while no renewal is on its way, so a session it reads is the latest one and no renewal spends it meanwhile. */
    suspend fun <T> settled(block: () -> T): T = withContext(NonCancellable) { lock.withLock { block() } }

    private fun active(): Pair<HttpUrl, VikunjaSession> {
        val server = account.addresses()?.first?.toHttpUrlOrNull()
        val session = account.session()
        if (session == null) account.dropUnopenable()
        if (server == null || session == null) throw VikunjaException(VikunjaException.Kind.SignedOut)
        return server to session
    }

    private suspend fun renew(server: HttpUrl, session: VikunjaSession): VikunjaSession = withContext(NonCancellable) {
        val issued = try {
            issue(api, server, session)
        } catch (e: VikunjaException) {
            // Turned down, or a server that no longer renews this way: sign in again.
            if (e.kind == VikunjaException.Kind.SignedOut || e.kind == VikunjaException.Kind.Missing || e.status == 400) {
                account.expire(session)
                throw VikunjaException(VikunjaException.Kind.SignedOut, e.status)
            }
            throw e
        }
        val next = VikunjaSession(issued.jwt, issued.refresh ?: session.refresh)
        account.renewed(session, next)
        next
    }

    /** Whether [jwt] should be renewed now: past half its life, or near its end. One whose times cannot be read is left as it is. */
    internal fun due(jwt: String): Boolean {
        val (issued, ends) = times(jwt) ?: return false
        val now = clock()
        val half = if (issued != null) issued + (ends - issued) / 2 else Long.MAX_VALUE
        return now >= half || now >= ends - MARGIN_MS
    }

    companion object {
        /** How long before its end a JWT is renewed at the latest. */
        const val MARGIN_MS = 60_000L

        /** A fresh JWT for [session]: through its refresh token where it has one, or by trading the JWT itself. Nothing is kept. */
        internal suspend fun issue(api: VikunjaApi, server: HttpUrl, session: VikunjaSession): Issued =
            if (session.refresh != null) api.refresh(server, session.refresh) else api.renew(server, session.jwt)

        /** When [jwt] was issued (if it says) and when it ends, in milliseconds; null when it says neither. Its signature is the server's to check. */
        internal fun times(jwt: String): Pair<Long?, Long>? = try {
            val payload = String(Base64.getUrlDecoder().decode(jwt.split('.')[1].trimEnd('=')))
            val claims = Json.parseToJsonElement(payload).jsonObject
            val ends = claims["exp"]?.jsonPrimitive?.longOrNull ?: return null
            claims["iat"]?.jsonPrimitive?.longOrNull?.times(1000) to ends * 1000
        } catch (e: Exception) {
            null
        }
    }
}
