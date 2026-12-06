package io.github.xerootg.zunelauncher.sources.ytmusic

import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.io.IOException
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The audio streams of a song as NewPipe Extractor finds them, the library the well-known
 * open-source players use for this. It is set up the first time a song is asked for, so with the
 * catalogue switched off it never runs at all. Blocks while it reads; call it off the main thread.
 */
internal class ExtractorStreams(http: OkHttpClient, off: AtomicBoolean) : AudioStreams {
    private val downloader = ExtractorDownloader(http, off)

    override fun offers(videoId: String): List<AudioOffer> {
        ready()
        return StreamInfo.getInfo(ServiceList.YouTube, YtMusicInterface.WATCH + videoId).audioStreams.map { stream ->
            AudioOffer(
                url = stream.content,
                mimeType = stream.format?.mimeType,
                bitrate = stream.averageBitrate.takeIf { it > 0 } ?: stream.bitrate,
                progressive = stream.isUrl && stream.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP,
                headers = headersFor(stream.content),
                revision = revisionOf(stream.itag, stream.itagItem?.contentLength, stream.content),
            )
        }
    }

    // The format's number and its length in bytes; the length comes from the format's details, or
    // failing that from the address's own "clen" field, which is a plain number and nothing else.
    private fun revisionOf(itag: Int, length: Long?, url: String): String? {
        if (itag <= 0) return null
        val bytes = length?.takeIf { it > 0 } ?: Regex("[?&]clen=(\\d+)").find(url)?.groupValues?.get(1)?.toLongOrNull()
        return if (bytes != null) "$itag/$bytes" else "$itag"
    }

    // The stream host checks that a stream is read by the kind of client it was found for, as
    // NewPipe's own player sends: that client's agent, and for a web client's stream the site as
    // where the request comes from.
    private fun headersFor(url: String): Map<String, String> = when {
        YoutubeParsingHelper.isVisionOsStreamingUrl(url) -> mapOf("User-Agent" to YoutubeParsingHelper.getVisionOsUserAgent(null))
        YoutubeParsingHelper.isWebStreamingUrl(url) -> mapOf(
            "User-Agent" to YtMusicInterface.EXTRACTOR_USER_AGENT,
            "Origin" to YtMusicInterface.STREAM_ORIGIN,
            "Referer" to YtMusicInterface.STREAM_ORIGIN,
        )
        else -> mapOf("User-Agent" to YtMusicInterface.EXTRACTOR_USER_AGENT)
    }

    // The library keeps its downloader in one global place, so it is handed over once.
    private fun ready() = synchronized(Lock) {
        if (NewPipe.getDownloader() !== downloader) NewPipe.init(downloader, Localization.fromLocale(Locale.getDefault()))
    }

    private companion object {
        val Lock = Any()
    }
}

/**
 * Makes the extractor's requests through the app's HTTP client, with its timeouts and no cookies.
 * The extractor sets the headers its requests need; only a request that names no agent is given
 * one. Nothing about a request is logged. Once the catalogue is switched [off] it makes none.
 */
private class ExtractorDownloader(private val http: OkHttpClient, private val off: AtomicBoolean) : Downloader() {
    override fun execute(request: Request): Response {
        if (off.get()) throw IOException("switched off")
        val method = request.httpMethod()
        val data = request.dataToSend()
        val body = when {
            data != null -> data.toRequestBody()
            method == "POST" || method == "PUT" -> ByteArray(0).toRequestBody()
            else -> null
        }
        val builder = okhttp3.Request.Builder().url(request.url()).method(method, body)
        for ((name, values) in request.headers()) {
            builder.removeHeader(name)
            values.forEach { builder.addHeader(name, it) }
        }
        if (request.headers().keys.none { it.equals("User-Agent", ignoreCase = true) }) {
            builder.header("User-Agent", YtMusicInterface.EXTRACTOR_USER_AGENT)
        }
        http.newCall(builder.build()).execute().use { reply ->
            // Asked too often: the extractor stops rather than trying again.
            if (reply.code == 429) throw ReCaptchaException("too many requests", "")
            return Response(reply.code, reply.message, reply.headers.toMultimap(), reply.body?.string(), reply.request.url.toString())
        }
    }
}
