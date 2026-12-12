package io.github.xerootg.gemstone.sources.ytmusic

import io.github.xerootg.gemstone.media.Rating
import io.github.xerootg.gemstone.sources.KeyValues
import io.github.xerootg.gemstone.sources.SecretBox
import io.github.xerootg.gemstone.sources.SwitchedCatalogue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The YouTube Music catalogue, one of the two things the rest of the app takes from this package:
 * its provider for the marketplace and its source for the player, both reading through [http],
 * signed in through [account]. Making it asks nothing of the service; only the screens and the
 * player asking do.
 */
fun ytMusicCatalogue(http: OkHttpClient, account: YtMusicAccount): SwitchedCatalogue {
    val off = AtomicBoolean(false)
    return switchedCatalogue(off, YtMusicSource(ExtractorStreams(http, off), account), YtMusicClient(http, off = off, holder = account.holder), account)
}

/**
 * The other: the owner's sign-in, kept sealed in [values] by [box], which outlives the catalogue
 * being switched on and off. [phoneRatings] reads the ratings the phone keeps of this catalogue's
 * songs, by video id, for the offer to send them; [clearBrowser] wipes what the sign-in's browser
 * view keeps on the phone.
 */
fun ytMusicAccount(
    http: OkHttpClient,
    values: KeyValues,
    box: SecretBox,
    phoneRatings: suspend () -> Map<String, Rating>,
    clearBrowser: () -> Unit,
    musicEnabled: () -> Boolean = { true },
): YtMusicAccount = YtMusicAccount(
    values,
    box,
    { YtMusicClient(http, holder = it) },
    phoneRatings,
    clearBrowser,
    CoroutineScope(SupervisorJob() + Dispatchers.IO),
    musicEnabled = musicEnabled,
)

/**
 * The catalogue around its parts, all sharing [off]: closing it sets that, so the client and the
 * extractor refuse every request from then on, even one an ask already under way was about to
 * make, and stops the source's lookups. While it lives, every answer it keeps is dropped whenever
 * [account]'s session comes or goes, and every signed one whenever a rating is set on the account.
 */
internal fun switchedCatalogue(off: AtomicBoolean, source: YtMusicSource, client: YtMusicClient, account: YtMusicAccount? = null): SwitchedCatalogue {
    val market = YtMusicMarket(client, account)
    val stop = account?.onChange {
        client.forget()
        market.forget()
    }
    val unrate = account?.onRated(client::forgetSigned)
    return SwitchedCatalogue(source, YtMusicMarket.NAME, market) {
        off.set(true)
        stop?.invoke()
        unrate?.invoke()
        source.close()
    }
}
