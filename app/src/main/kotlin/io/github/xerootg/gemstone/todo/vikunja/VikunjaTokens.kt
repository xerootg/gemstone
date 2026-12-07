package io.github.xerootg.gemstone.todo.vikunja

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
 * keeps it ends, and the owner signs in again. A renewal the server turns down ends the session
 * ([VikunjaAccount.expire]); one that finds no network keeps it, and uses the JWT while it lasts.
 * Renewals go one at a time, so a refresh token is never spent twice.
 */
class VikunjaTokens(private val account: VikunjaAccount, private val api: VikunjaApi, private val clock: () -> Long) {
    private val lock = Mutex()

    /** A server and a JWT to call it with, renewed first when due. Throws [VikunjaException] when there is no session to use. */
    suspend fun current(): Pair<HttpUrl, String> = lock.withLock {
        val (server, session) = active()
        if (!due(session.jwt)) return@withLock server to session.jwt
        try {
            server to renew(server, session).jwt
        } catch (e: VikunjaException) {
            // Out of reach, the JWT still serves while it lasts.
            if (e.kind == VikunjaException.Kind.Offline && !expired(session.jwt)) server to session.jwt else throw e
        }
    }

    /** After a call turned [jwt] down: a renewal, once, if no other call has renewed it meanwhile. */
    suspend fun afterRefusal(jwt: String): Pair<HttpUrl, String> = lock.withLock {
        val (server, session) = active()
        if (session.jwt != jwt) return@withLock server to session.jwt
        server to renew(server, session).jwt
    }

    private fun active(): Pair<HttpUrl, VikunjaSession> {
        val server = account.addresses()?.first?.toHttpUrlOrNull()
        val session = account.session()
        if (server == null || session == null) throw VikunjaException(VikunjaException.Kind.SignedOut)
        return server to session
    }

    private suspend fun renew(server: HttpUrl, session: VikunjaSession): VikunjaSession {
        // A JWT already over cannot be traded on an older server.
        if (session.refresh == null && expired(session.jwt)) {
            account.expire(session)
            throw VikunjaException(VikunjaException.Kind.SignedOut)
        }
        val issued = try {
            if (session.refresh != null) api.refresh(server, session.refresh) else api.renew(server, session.jwt)
        } catch (e: VikunjaException) {
            // Turned down, or a newer server that no longer renews this way: sign in again.
            if (e.kind == VikunjaException.Kind.SignedOut || e.status == 400) {
                account.expire(session)
                throw VikunjaException(VikunjaException.Kind.SignedOut, e.status)
            }
            throw e
        }
        val next = VikunjaSession(issued.jwt, issued.refresh ?: session.refresh)
        account.renewed(session, next)
        return next
    }

    /** Whether [jwt] should be renewed now: past half its life, or near its end. One whose times cannot be read is left as it is. */
    internal fun due(jwt: String): Boolean {
        val (issued, ends) = times(jwt) ?: return false
        val now = clock()
        val half = if (issued != null) issued + (ends - issued) / 2 else Long.MAX_VALUE
        return now >= half || now >= ends - MARGIN_MS
    }

    private fun expired(jwt: String): Boolean = times(jwt)?.let { clock() >= it.second } ?: false

    companion object {
        /** How long before its end a JWT is renewed at the latest. */
        const val MARGIN_MS = 60_000L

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
