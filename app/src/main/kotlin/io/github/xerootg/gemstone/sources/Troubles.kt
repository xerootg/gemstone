package io.github.xerootg.gemstone.sources

import io.github.xerootg.gemstone.media.SourceTrouble
import kotlinx.serialization.SerializationException
import java.io.IOException
import java.security.cert.CertPathValidatorException
import java.security.cert.CertificateException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException

/** What went wrong with a network call, as a kind of trouble the screens can name. */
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

private fun Throwable.causes(): Sequence<Throwable> = generateSequence(cause) { it.cause }

/** The one line a screen shows for [trouble]. */
fun troubleLine(trouble: SourceTrouble): String = when (trouble) {
    SourceTrouble.SignedOut -> "signed out: sign in again in settings, under media sources"
    SourceTrouble.WrongSignIn -> "the server turned down the user name, password or key"
    SourceTrouble.Unreachable -> "cannot reach the server: check the address and that the phone is online"
    SourceTrouble.Untrusted -> "the server's certificate is not trusted by this phone"
    SourceTrouble.Failed -> "the server answered with an error, or is not a media server"
    SourceTrouble.Missing -> "the server answered, but what this needs is not installed on it"
}
