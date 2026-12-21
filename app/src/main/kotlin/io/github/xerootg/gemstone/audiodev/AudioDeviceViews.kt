package io.github.xerootg.gemstone.audiodev

import android.os.Build
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.em
import androidx.lifecycle.compose.LifecycleStartEffect
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.earbuds.Earbuds
import io.github.xerootg.gemstone.earbuds.noiseSetConnected
import io.github.xerootg.gemstone.settings.NoiseMark
import io.github.xerootg.gemstone.settings.NoiseModeChoices
import io.github.xerootg.gemstone.ui.AllLines
import io.github.xerootg.gemstone.ui.ChoiceGroup
import io.github.xerootg.gemstone.ui.ChoiceOption
import io.github.xerootg.gemstone.ui.Explain
import io.github.xerootg.gemstone.ui.GroupGap
import io.github.xerootg.gemstone.ui.Heading
import io.github.xerootg.gemstone.ui.waiting
import io.github.xerootg.gemstone.earbuds.EarbudsMark
import io.github.xerootg.gemstone.earbuds.EarbudsNoiseToggle
import io.github.xerootg.gemstone.earbuds.EarbudsQuickRow
import io.github.xerootg.gemstone.earbuds.LinkUser
import io.github.xerootg.gemstone.earbuds.NoiseToggle
import io.github.xerootg.gemstone.earbuds.modeLabel
import io.github.xerootg.gemstone.earbuds.rememberNoiseSetConnected
import io.github.xerootg.gemstone.ui.GemIcon
import io.github.xerootg.gemstone.ui.GemRow
import io.github.xerootg.gemstone.ui.GemType
import io.github.xerootg.gemstone.ui.LocalPalette
import io.github.xerootg.gemstone.ui.RoundButton
import io.github.xerootg.gemstone.ui.RoundSpec
import io.github.xerootg.gemstone.ui.baselineAt
import io.github.xerootg.gemstone.ui.onCanvas
import uniffi.audiodev_uniffi.FfiDeviceState
import uniffi.audiodev_uniffi.FfiListeningModeItem
import uniffi.audiodev_uniffi.FfiModeIconKind
import uniffi.audiodev_uniffi.FfiProtocolId

private val NoiseProtocols = setOf(
    FfiProtocolId.BOSE_BMAP,
    FfiProtocolId.QUALCOMM_GAIA,
    FfiProtocolId.SENNHEISER_NAUTILUS,
    FfiProtocolId.MICROSOFT_SURFACE,
)

private fun usesAppleControls(selected: ConnectedAudioDevice?, applePresent: Boolean): Boolean =
    selected?.match?.protocol == FfiProtocolId.APPLE_AAP || (selected == null && applePresent)

/**
 * Home quick-list row for connected audio devices: uses the Apple proximity/case battery row
 * when AirPods are the active device, and shows Bose, Sennheiser, Surface, Bluetooth DAC, or
 * USB DAC state (name, battery, active mode or codec) for everything else.
 */
@Composable
fun AudioDevicesQuickRow(
    audioDevices: AudioDevices,
    earbuds: Earbuds,
    onClick: () -> Unit,
) {
    val appleConnected by earbuds.connected.collectAsState()
    val devices by audioDevices.devices.collectAsState()
    val selectedId by audioDevices.selectedId.collectAsState()
    val linkState by audioDevices.linkState.collectAsState()

    val selected = devices.firstOrNull { it.id == selectedId } ?: devices.firstOrNull()
    if (usesAppleControls(selected, appleConnected)) {
        if (appleConnected) {
            EarbudsQuickRow(earbuds, onClick)
            return
        }
    }
    selected ?: return

    val liveState = (linkState as? DeviceLinkState.Open)
        ?.takeIf { it.deviceId == selected.id }
        ?.state
    val detail = quickRowDetail(selected, liveState)
    val countSuffix = if (devices.size > 1) " (+${devices.size - 1})" else ""
    val title = "${selected.name}$countSuffix"
    GemRow(
        title = title,
        modifier = Modifier.semantics {
            contentDescription = if (detail != null) "$title, $detail" else title
        },
        detail = detail,
        onClick = onClick,
    )
}

internal fun quickRowDetail(device: ConnectedAudioDevice, state: FfiDeviceState?): String? {
    val parts = mutableListOf<String>()
    val battery = state?.battery ?: device.descriptor.standardBattery
    if (battery != null) parts += "${battery.toInt()}%"
    val summary = state?.summary?.takeIf { it.isNotBlank() }
    if (summary != null) {
        parts += summary.lowercase()
    } else {
        device.descriptor.activeCodec?.let { parts += it.lowercase() }
    }
    if (parts.isEmpty()) {
        parts += protocolShortLabel(device.match.protocol)
    }
    return parts.joinToString(" · ").takeIf { it.isNotBlank() }
}

internal fun protocolShortLabel(protocol: FfiProtocolId): String = when (protocol) {
    FfiProtocolId.BOSE_BMAP -> "bose"
    FfiProtocolId.APPLE_AAP -> "airpods"
    FfiProtocolId.QUALCOMM_GAIA -> "gaia"
    FfiProtocolId.SENNHEISER_NAUTILUS -> "sennheiser"
    FfiProtocolId.QUDELIX_QX -> "qudelix dac"
    FfiProtocolId.FIIO_CONTROL -> "fiio dac"
    FfiProtocolId.MICROSOFT_SURFACE -> "surface"
    FfiProtocolId.GENERIC_AUDIO -> "audio device"
}

/**
 * Now Playing top-strip battery mark for the currently active audio device (AirPods lower bud,
 * Bose headphones, Bluetooth DAC, etc.).
 */
@Composable
fun AudioDeviceMark(
    audioDevices: AudioDevices,
    earbuds: Earbuds,
    modifier: Modifier,
) {
    val applePresent by earbuds.present.collectAsState()
    val devices by audioDevices.devices.collectAsState()
    val selectedId by audioDevices.selectedId.collectAsState()
    val linkState by audioDevices.linkState.collectAsState()
    val selected = devices.firstOrNull { it.id == selectedId } ?: devices.firstOrNull()
    if (usesAppleControls(selected, applePresent)) {
        EarbudsMark(earbuds, modifier)
        return
    }
    selected ?: return
    val liveBattery = (linkState as? DeviceLinkState.Open)
        ?.takeIf { it.deviceId == selected.id }
        ?.state
        ?.battery
    val level = (liveBattery ?: selected.descriptor.standardBattery)?.toInt() ?: return
    BasicText(
        "$level%",
        modifier.clearAndSetSemantics { contentDescription = "${selected.name} at $level percent" }.baselineAt(11f),
        style = GemType.UpNext.copy(
            color = LocalPalette.current.text,
            textAlign = TextAlign.End,
            lineHeight = 1.em,
        ).onCanvas(),
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Clip,
        autoSize = TextAutoSize.StepBased(
            minFontSize = GemType.Tiny.fontSize.onCanvas(),
            maxFontSize = GemType.UpNext.fontSize.onCanvas(),
        ),
    )
}

/** Whether Now Playing should reserve space for a noise-mode toggle button (AirPods OR Bose/GAIA/Surface). */
@Composable
fun rememberAudioNoiseConnected(audioDevices: AudioDevices, earbuds: Earbuds): Boolean {
    val applePresent by earbuds.present.collectAsState()
    val appleNoiseSet = rememberNoiseSetConnected(earbuds)
    val devices by audioDevices.devices.collectAsState()
    val selectedId by audioDevices.selectedId.collectAsState()
    val selected = devices.firstOrNull { it.id == selectedId } ?: devices.firstOrNull()
    if (usesAppleControls(selected, applePresent)) return appleNoiseSet
    return selected?.match?.protocol in NoiseProtocols
}

/** Reason line explaining why the Now Playing noise-mode button is greyed, if it is. */
@Composable
fun rememberAudioNoiseBlocked(
    audioDevices: AudioDevices,
    earbuds: Earbuds,
    appleNoise: NoiseToggle?,
): String? {
    val applePresent by earbuds.present.collectAsState()
    val devices by audioDevices.devices.collectAsState()
    val selectedId by audioDevices.selectedId.collectAsState()
    val linkState by audioDevices.linkState.collectAsState()
    val selected = devices.firstOrNull { it.id == selectedId } ?: devices.firstOrNull()
    if (usesAppleControls(selected, applePresent)) return appleNoise?.blocked
    if (selected == null || selected.match.protocol !in NoiseProtocols) return null
    return when (val link = linkState) {
        is DeviceLinkState.Connecting -> if (link.deviceId == selected.id) {
            "connecting to ${selected.name.lowercase()}…"
        } else {
            null
        }
        is DeviceLinkState.Failed -> if (link.deviceId == selected.id) link.reason else null
        is DeviceLinkState.Open, DeviceLinkState.Idle -> null
    }
}

/**
 * Now Playing's round noise-mode button: delegates to AirPods' existing toggle when AirPods are
 * the active device, and drives Bose / GAIA / Surface mode cycling through the shared `audiodev`
 * session when one of those headsets is active. While connecting or failed, stays visible and
 * greyed with its reason surfaced in Now Playing's reason line.
 */
@Composable
fun AudioNoiseToggle(
    audioDevices: AudioDevices,
    earbuds: Earbuds,
    appleNoise: NoiseToggle?,
    modifier: Modifier,
    badge: String? = null,
    onHold: (() -> Unit)? = null,
    orElse: @Composable () -> Unit = {},
) {
    val applePresent by earbuds.present.collectAsState()
    val devices by audioDevices.devices.collectAsState()
    val selectedId by audioDevices.selectedId.collectAsState()
    val linkState by audioDevices.linkState.collectAsState()
    val selected = devices.firstOrNull { it.id == selectedId } ?: devices.firstOrNull()
    if (usesAppleControls(selected, applePresent)) {
        EarbudsNoiseToggle(earbuds, appleNoise, modifier, badge, onHold, orElse)
        return
    }
    val wantsLink = selected != null && selected.match.protocol in NoiseProtocols
    LifecycleStartEffect(wantsLink, selected?.id) {
        if (wantsLink) audioDevices.openLink(LinkUser.NowPlaying)
        onStopOrDispose { if (wantsLink) audioDevices.closeLink(LinkUser.NowPlaying) }
    }
    if (!wantsLink) return orElse()

    when (val link = linkState) {
        is DeviceLinkState.Open -> {
            if (link.deviceId != selected.id) return orElse()
            val modes = link.state.modes
            if (modes.size < 2) return orElse()
            val current = modes.firstOrNull { it.id == link.state.activeModeId } ?: modes.first()
            val next = nextVendorMode(current, modes) ?: return orElse()
            RoundButton(
                vendorModeIcon(current.iconKind),
                RoundSpec.Control,
                modifier.semantics { stateDescription = current.name.lowercase() },
                enabled = true,
                ringAlpha = 0.6f,
                badge = badge,
                description = "noise control; tap for ${next.name.lowercase()}",
                onHold = onHold,
                holdLabel = PlaybackHoldLabel,
            ) {
                audioDevices.setMode(next.id)
            }
        }
        is DeviceLinkState.Connecting -> {
            if (link.deviceId != selected.id) return orElse()
            RoundButton(
                GemIcon.NoiseCancelling,
                RoundSpec.Control,
                modifier.semantics { stateDescription = "connecting" },
                enabled = false,
                ringAlpha = 0.6f,
                badge = badge,
                description = "noise control, connecting",
                onHold = onHold,
                holdLabel = PlaybackHoldLabel,
            ) {}
        }
        is DeviceLinkState.Failed -> {
            if (link.deviceId != selected.id) return orElse()
            RoundButton(
                GemIcon.NoiseCancelling,
                RoundSpec.Control,
                modifier.semantics { stateDescription = link.reason },
                enabled = false,
                ringAlpha = 0.6f,
                badge = badge,
                description = "noise control, ${link.reason}",
                onHold = onHold,
                holdLabel = PlaybackHoldLabel,
            ) {}
        }
        DeviceLinkState.Idle -> orElse()
    }
}

/** What holding now playing's corner control offers, for a screen reader. */
const val PlaybackHoldLabel = "playback settings"

/**
 * The name of the noise control mode the active set reports, lowercase, or null while no set
 * offers noise control or it has not said: for now playing to say a change in words.
 */
@Composable
fun rememberAudioNoiseModeName(audioDevices: AudioDevices, earbuds: Earbuds, appleNoise: NoiseToggle?): String? {
    val applePresent by earbuds.present.collectAsState()
    val devices by audioDevices.devices.collectAsState()
    val selectedId by audioDevices.selectedId.collectAsState()
    val linkState by audioDevices.linkState.collectAsState()
    val selected = devices.firstOrNull { it.id == selectedId } ?: devices.firstOrNull()
    if (usesAppleControls(selected, applePresent)) return appleNoise?.mode?.let(::modeLabel)
    val link = linkState as? DeviceLinkState.Open ?: return null
    if (selected == null || link.deviceId != selected.id || selected.match.protocol !in NoiseProtocols) return null
    if (link.state.modeCustom) return null
    return link.state.modes.firstOrNull { it.id == link.state.activeModeId }?.name?.lowercase()
}

internal fun nextVendorMode(current: FfiListeningModeItem, modes: List<FfiListeningModeItem>): FfiListeningModeItem? {
    if (modes.size < 2) return null
    val idx = modes.indexOfFirst { it.id == current.id }
    return if (idx < 0) modes.first() else modes[(idx + 1) % modes.size]
}

internal fun vendorModeIcon(kind: FfiModeIconKind): GemIcon = when (kind) {
    FfiModeIconKind.OFF -> GemIcon.NoiseOff
    FfiModeIconKind.NOISE_CANCELLING -> GemIcon.NoiseCancelling
    FfiModeIconKind.TRANSPARENCY -> GemIcon.NoiseTransparency
    FfiModeIconKind.ADAPTIVE, FfiModeIconKind.IMMERSION, FfiModeIconKind.CUSTOM -> GemIcon.NoiseAdaptive
}

/**
 * The playback page's noise control: the active set's modes as rows with their icons, for AirPods
 * and Beats through their own connection and for Bose, GAIA, Sennheiser and Surface sets through
 * the shared `audiodev` session; nothing at all while no set with noise control is connected.
 * The set's connection is held open while the page is up, as now playing's control does.
 */
@Composable
fun PlaybackNoiseSection(app: GemApp) {
    val earbuds = app.earbuds
    val audioDevices = app.audioDevices
    val applePresent by earbuds.present.collectAsState()
    val devices by audioDevices.devices.collectAsState()
    val selectedId by audioDevices.selectedId.collectAsState()
    val selected = devices.firstOrNull { it.id == selectedId } ?: devices.firstOrNull()
    if (usesAppleControls(selected, applePresent)) {
        val access by earbuds.access.collectAsState()
        val model by earbuds.model.collectAsState()
        val link by earbuds.link.state.collectAsState()
        val connected = noiseSetConnected(applePresent, access, model)
        LifecycleStartEffect(connected) {
            if (connected) earbuds.openLink(LinkUser.Playback)
            onStopOrDispose { if (connected) earbuds.closeLink(LinkUser.Playback) }
        }
        if (!connected) return
        Heading("noise control", gap = GroupGap)
        NoiseModeChoices(earbuds, model, access, applePresent, link, Build.VERSION.SDK_INT)
        return
    }
    val wantsLink = selected != null && selected.match.protocol in NoiseProtocols
    LifecycleStartEffect(wantsLink, selected?.id) {
        if (wantsLink) audioDevices.openLink(LinkUser.Playback)
        onStopOrDispose { if (wantsLink) audioDevices.closeLink(LinkUser.Playback) }
    }
    if (!wantsLink) return
    val linkState by audioDevices.linkState.collectAsState()
    Heading("noise control", gap = GroupGap)
    when (val link = linkState) {
        is DeviceLinkState.Open -> if (link.deviceId == selected.id && link.state.modes.isNotEmpty()) {
            ChoiceGroup(
                link.state.modes.map { mode -> ChoiceOption(mode.id, mode.name.lowercase(), leading = { NoiseMark(vendorModeIcon(mode.iconKind)) }) },
                chosen = if (link.state.modeCustom) null else link.state.activeModeId,
                context = "noise control",
                nameLines = AllLines,
            ) { audioDevices.setMode(it) }
        } else {
            Explain("${selected.name.lowercase()} offers no listening modes.", top = 4f)
        }
        is DeviceLinkState.Connecting -> Explain(waiting("connecting to ${selected.name.lowercase()}…"), top = 4f)
        is DeviceLinkState.Failed -> Explain(link.reason, top = 4f)
        DeviceLinkState.Idle -> Explain(waiting("connecting to ${selected.name.lowercase()}…"), top = 4f)
    }
}
