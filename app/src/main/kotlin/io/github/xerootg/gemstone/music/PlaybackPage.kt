package io.github.xerootg.gemstone.music

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.audiodev.PlaybackNoiseSection
import io.github.xerootg.gemstone.media.MediaId
import io.github.xerootg.gemstone.media.PlayState
import io.github.xerootg.gemstone.media.Playable
import io.github.xerootg.gemstone.media.SleepChoice
import io.github.xerootg.gemstone.media.SleepMinutes
import io.github.xerootg.gemstone.media.SleepState
import io.github.xerootg.gemstone.media.SleepTimer
import io.github.xerootg.gemstone.media.sleepLeftWords
import io.github.xerootg.gemstone.media.sleepMinutesWords
import io.github.xerootg.gemstone.settings.SettingPageFrame
import io.github.xerootg.gemstone.ui.ChoiceGroup
import io.github.xerootg.gemstone.ui.ChoiceOption
import io.github.xerootg.gemstone.ui.Explain
import io.github.xerootg.gemstone.ui.GroupGap
import io.github.xerootg.gemstone.ui.Heading
import kotlinx.coroutines.delay
import kotlin.math.abs

/**
 * The playback page, opened by holding now playing's corner control (or tapping it while no set
 * with noise control is connected): the sleep timer, the connected set's noise control with each
 * mode's icon beside its name, and the listening speed while a book or an episode plays. Each
 * choice applies at once and the page stays up.
 */
@Composable
fun PlaybackPage(app: GemApp) {
    val playback = app.playback
    val current by playback.current.collectAsState()
    val playState by playback.state.collectAsState()
    SettingPageFrame("playback") {
        SleepTimerSection(app, current, playState == PlayState.Playing)
        PlaybackNoiseSection(app)
        if (current?.spoken == true) {
            Heading("listening speed", gap = GroupGap)
            Explain("for books and podcasts. music always plays as it was recorded.", top = 4f)
            ChoiceGroup(
                SpokenSpeeds.sorted().map { ChoiceOption(it, speedLabel(it)) },
                chosen = SpokenSpeeds.firstOrNull { abs(it - app.prefs.spokenSpeed) < 0.01f },
                context = "listening speed",
            ) { speed ->
                app.prefs.chooseSpokenSpeed(speed)
                playback.setSpokenSpeed(speed)
            }
        }
    }
}

/** The timer's own value for the choice rows: off, a number of minutes, or the end of what plays. */
private sealed interface SleepRow {
    data object Off : SleepRow
    data class Minutes(val minutes: Int) : SleepRow
    data object AtEnd : SleepRow
}

@Composable
private fun SleepTimerSection(app: GemApp, current: Playable?, playing: Boolean) {
    val timer = app.sleepTimer
    val state by timer.state.collectAsState()
    // What is left, looked at again each second while it counts so the line keeps up.
    var left by remember { mutableLongStateOf(0L) }
    LaunchedEffect(state) {
        while (true) {
            left = timer.leftMs() ?: return@LaunchedEffect
            delay(1_000L)
        }
    }
    Heading("sleep timer")
    val what = itemWord(current)
    Explain(
        when (val s = state) {
            SleepState.Off -> "pauses what plays after a while, fading out over the last half minute. minutes count only while something plays."
            is SleepState.Counting -> if (s.since != null) {
                "pauses in ${sleepLeftWords(left)}."
            } else {
                "${sleepLeftWords(left)} left. counting starts again when something plays."
            }
            SleepState.AtEnd -> "pauses at the end of this $what."
        },
        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        top = 4f,
    )
    val rows = listOf(ChoiceOption<SleepRow>(SleepRow.Off, "off")) +
        SleepMinutes.map { ChoiceOption<SleepRow>(SleepRow.Minutes(it), sleepMinutesWords(it)) } +
        ChoiceOption<SleepRow>(
            SleepRow.AtEnd,
            "end of this $what",
            blocked = if (current == null) "nothing is playing." else null,
        )
    val chosen = when (val s = state) {
        SleepState.Off -> SleepRow.Off
        is SleepState.Counting -> SleepRow.Minutes(s.choseMinutes)
        SleepState.AtEnd -> SleepRow.AtEnd
    }
    ChoiceGroup(rows, chosen, context = "sleep timer") { row ->
        when (row) {
            SleepRow.Off -> timer.cancel()
            is SleepRow.Minutes -> timer.set(SleepChoice.Minutes(row.minutes), playing)
            SleepRow.AtEnd -> timer.set(SleepChoice.EndOfItem, playing)
        }
    }
}

/** What the item playing is called: song, episode, book or video. */
internal fun itemWord(item: Playable?): String = when (item?.id?.kind) {
    MediaId.Kind.Episode -> "episode"
    MediaId.Kind.Book -> "book"
    MediaId.Kind.Video -> "video"
    else -> if (item?.spoken == true) "episode" else "song"
}

/**
 * The small mark now playing's corner control carries while a sleep timer is set: the minutes
 * left, rounded up, or "end" while it waits for the end of what plays; null with no timer.
 */
internal fun sleepBadge(state: SleepState, leftMs: Long?): String? = when (state) {
    SleepState.Off -> null
    SleepState.AtEnd -> "end"
    is SleepState.Counting -> ((leftMs ?: state.leftMs) + 59_999L).div(60_000L).toString()
}

/** [sleepBadge] kept current: looked at each second while minutes count. */
@Composable
internal fun rememberSleepBadge(timer: SleepTimer, state: SleepState): String? {
    var badge by remember { mutableStateOf(sleepBadge(state, timer.leftMs())) }
    LaunchedEffect(state) {
        while (true) {
            badge = sleepBadge(state, timer.leftMs())
            if (state !is SleepState.Counting) return@LaunchedEffect
            delay(1_000L)
        }
    }
    return badge
}

/** The sleep timer's state for a screen reader. */
internal fun sleepStateWords(state: SleepState, leftMs: Long?): String = when (state) {
    SleepState.Off -> "sleep timer off"
    SleepState.AtEnd -> "sleep timer pauses at the end of this one"
    is SleepState.Counting -> "sleep timer, ${sleepLeftWords(leftMs ?: state.leftMs)} left"
}
