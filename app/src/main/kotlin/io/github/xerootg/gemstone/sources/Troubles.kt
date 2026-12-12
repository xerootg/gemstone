package io.github.xerootg.gemstone.sources

import io.github.xerootg.gemstone.media.SourceTrouble
import io.github.xerootg.gemstone.net.OFFLINE
import io.github.xerootg.gemstone.net.UNREACHABLE
import io.github.xerootg.gemstone.net.heldBack
import io.github.xerootg.gemstone.net.keptLine
import kotlinx.serialization.SerializationException
import java.io.IOException
import java.security.cert.CertPathValidatorException
import java.security.cert.CertificateException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException

/**
 * What went wrong with a network call, as a kind of trouble the screens can name. A call held
 * back for want of a network counts as unreachable here, as every failure to get there always
 * has, so a caller that names troubles of its own keeps working; the media sources, which say
 * offline apart, use [sourceTroubleOf].
 */
fun troubleOf(error: Throwable): SourceTrouble = when {
    error is SSLPeerUnverifiedException -> SourceTrouble.Untrusted
    // A handshake also fails when https is pointed at a plain port; only a certificate the
    // phone will not accept is "not trusted".
    error is SSLHandshakeException && error.causes().any { it is CertificateException || it is CertPathValidatorException } ->
        SourceTrouble.Untrusted
    error is SerializationException || error is IllegalArgumentException -> SourceTrouble.Failed
    error is IOException -> SourceTrouble.Unreachable
    else -> SourceTrouble.Failed
}

/** [troubleOf], but a call held back because the phone's network does not reach is [SourceTrouble.Offline], no fault of the server. */
fun sourceTroubleOf(error: Throwable): SourceTrouble = if (heldBack(error)) SourceTrouble.Offline else troubleOf(error)

private fun Throwable.causes(): Sequence<Throwable> = generateSequence(cause) { it.cause }

/**
 * The one line a screen shows for [trouble] while its lists show answers kept on the phone, the
 * oldest saved at [keptAt]: "offline · showing what was saved 2 h ago". Without any kept answers
 * ([keptAt] null) it is the line for [trouble] alone. Screens use [io.github.xerootg.gemstone.ui.troubleLineNow],
 * which keeps [now] current.
 */
fun troubleLine(trouble: SourceTrouble, keptAt: Long?, now: Long): String =
    if (keptAt == null) troubleLine(trouble) else keptLine(if (trouble == SourceTrouble.Offline) OFFLINE else UNREACHABLE, keptAt, now)

/** The one line a screen shows for [trouble]. */
fun troubleLine(trouble: SourceTrouble): String = when (trouble) {
    SourceTrouble.SignedOut -> "signed out: sign in again in settings, under media sources"
    SourceTrouble.WrongSignIn -> "the server turned down the user name, password or key"
    SourceTrouble.Offline -> "offline: the phone's network does not reach it now"
    SourceTrouble.Unreachable -> "server unreachable: check its address, and that it is up"
    SourceTrouble.Untrusted -> "the server's certificate is not trusted by this phone"
    SourceTrouble.Failed -> "the server answered with an error, or is not a media server"
}
