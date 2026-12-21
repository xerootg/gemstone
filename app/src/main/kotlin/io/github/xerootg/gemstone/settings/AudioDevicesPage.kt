package io.github.xerootg.gemstone.settings

import android.os.Build
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.audiodev.AudioDevices
import io.github.xerootg.gemstone.audiodev.ConnectedAudioDevice
import io.github.xerootg.gemstone.audiodev.DeviceLinkState
import io.github.xerootg.gemstone.audiodev.MetroEqPlane
import io.github.xerootg.gemstone.audiodev.MetroRangeSlider
import io.github.xerootg.gemstone.audiodev.vendorModeIcon
import io.github.xerootg.gemstone.earbuds.EarbudsAccess
import io.github.xerootg.gemstone.earbuds.LinkUser
import io.github.xerootg.gemstone.ui.AllLines
import io.github.xerootg.gemstone.ui.ChoiceGroup
import io.github.xerootg.gemstone.ui.ChoiceOption
import io.github.xerootg.gemstone.ui.EntryKind
import io.github.xerootg.gemstone.ui.Explain
import io.github.xerootg.gemstone.ui.GemList
import io.github.xerootg.gemstone.ui.GemScreen
import io.github.xerootg.gemstone.ui.GemText
import io.github.xerootg.gemstone.ui.GemTextBox
import io.github.xerootg.gemstone.ui.GemType
import io.github.xerootg.gemstone.ui.GroupGap
import io.github.xerootg.gemstone.ui.Heading
import io.github.xerootg.gemstone.ui.LocalPalette
import io.github.xerootg.gemstone.ui.SettingRow
import io.github.xerootg.gemstone.ui.SettingsTop
import io.github.xerootg.gemstone.ui.gemUnits
import io.github.xerootg.gemstone.ui.onOffLine
import io.github.xerootg.gemstone.ui.waiting
import uniffi.audiodev_uniffi.FfiDeviceState
import uniffi.audiodev_uniffi.FfiProtocolId
import uniffi.audiodev_uniffi.FfiSetting
import uniffi.audiodev_uniffi.FfiSettingKind
import uniffi.audiodev_uniffi.FfiSettingValue

/**
 * Unified Metro audio-devices page.
 *
 * Supports Bose (BMAP: modes, ANC 0..10, spatial, wind block, sidetone, multipoint, auto-pause,
 * 3-band EQ), AirPods/Beats (full AAP + existing proximity keys & ear-pause), Sennheiser/GAIA v3,
 * Qudelix & FiiO Bluetooth DACs (codec bitmasks, 10-band EQ, gain, filters), Surface Headphones,
 * and generic connected Bluetooth or USB DACs.
 */
@Composable
internal fun AudioDevicesPage(app: GemApp, requestAccess: () -> Unit) {
    GemScreen(SettingPage.Earbuds.title, contentTop = SettingsTop) {
        GemList(form = true) {
            item {
                Column {
                    AudioDevicesPageBody(app, requestAccess)
                }
            }
        }
    }
}

@Composable
private fun AudioDevicesPageBody(app: GemApp, requestAccess: () -> Unit) {
    val audioDevices = app.audioDevices
    val access by audioDevices.access.collectAsState()
    val devices by audioDevices.devices.collectAsState()
    val selectedId by audioDevices.selectedId.collectAsState()
    val linkState by audioDevices.linkState.collectAsState()
    val lastError by audioDevices.lastError.collectAsState()
    val applePresent by app.earbuds.present.collectAsState()

    LifecycleResumeEffect(Unit) {
        audioDevices.refresh()
        app.earbuds.refresh()
        onPauseOrDispose {}
    }

    val selected = devices.firstOrNull { it.id == selectedId } ?: devices.firstOrNull()
    val selectedIsApple = selected?.match?.protocol == FfiProtocolId.APPLE_AAP ||
        (selected == null && applePresent)

    // Hold the shared audiodev RFCOMM link for non-Apple devices (AirPods keep their own link
    // inside EarbudsPage so the two never fight over the single L2CAP PSM 0x1001 slot).
    LifecycleStartEffect(selected?.id, selectedIsApple, access) {
        val held = selected != null && !selectedIsApple && (access == EarbudsAccess.Granted || selected.usbDevice != null)
        if (held) audioDevices.openLink(LinkUser.Page)
        onStopOrDispose { if (held) audioDevices.closeLink(LinkUser.Page) }
    }

    if (devices.size > 1) {
        Heading("connected devices")
        ChoiceGroup(
            options = devices.map { dev ->
                ChoiceOption(
                    value = dev.id,
                    name = dev.name.lowercase(),
                    detail = dev.descriptor.standardBattery?.let { "${it.toInt()}%" } ?: dev.descriptor.activeCodec?.lowercase(),
                )
            },
            chosen = selected?.id,
            context = "connected audio device",
        ) { audioDevices.selectDevice(it) }
    }

    // AirPods / Beats retain their full CAPod proximity, sealed keys, and ear-pause experience.
    if (selectedIsApple) {
        EarbudsPage(app, requestAccess)
        return
    }

    val nearby = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    if (access != EarbudsAccess.Granted) {
        Explain(
            when (access) {
                EarbudsAccess.NotGranted -> if (nearby) {
                    "with nearby devices allowed, the launcher shows and controls your bluetooth headphones, earbuds and dacs while connected."
                } else {
                    "with location allowed, the launcher shows and controls your bluetooth audio devices while connected."
                }
                EarbudsAccess.BluetoothOff -> "bluetooth is off. turn it on to see bluetooth headphones and dacs, or connect a usb dac."
                EarbudsAccess.NoBluetooth -> "this phone has no bluetooth; connected usb audio dacs still show here."
                EarbudsAccess.Granted -> ""
            },
        )
        SettingRow(
            if (nearby) "allow nearby devices" else "allow location",
            blocked = when (access) {
                EarbudsAccess.NotGranted -> null
                EarbudsAccess.NoBluetooth -> "this phone has no bluetooth."
                EarbudsAccess.Granted, EarbudsAccess.BluetoothOff -> "already allowed."
            },
            onClick = requestAccess,
        )
    }

    if (selected == null) {
        Explain(
            "connect bose, airpods, sennheiser, surface headphones, or a bluetooth or usb dac to see its controls here.",
            top = GroupGap,
        )
        return
    }

    VendorDeviceContent(
        audioDevices = audioDevices,
        device = selected,
        linkState = linkState,
        lastError = lastError,
    )
}

@Composable
private fun VendorDeviceContent(
    audioDevices: AudioDevices,
    device: ConnectedAudioDevice,
    linkState: DeviceLinkState,
    lastError: String?,
) {
    val palette = LocalPalette.current
    val facts = Modifier.padding(horizontal = gemUnits(8f))
    val state: FfiDeviceState? = when (linkState) {
        is DeviceLinkState.Open -> linkState.takeIf { it.deviceId == device.id }?.state
        is DeviceLinkState.Connecting -> linkState.takeIf { it.deviceId == device.id }?.initialState
        is DeviceLinkState.Failed -> linkState.takeIf { it.deviceId == device.id }?.fallbackState
        else -> null
    }
    val connecting = linkState is DeviceLinkState.Connecting && linkState.deviceId == device.id
    val failedReason = (linkState as? DeviceLinkState.Failed)
        ?.takeIf { it.deviceId == device.id }
        ?.reason

    val title = (state?.product?.takeIf { it.isNotBlank() } ?: device.name).lowercase()
    GemText(title, GemType.InfoMain, facts, maxLines = AllLines)

    val subtitleParts = buildList {
        state?.vendor?.takeIf { it.isNotBlank() }?.let { add(it.lowercase()) }
        state?.firmware?.takeIf { it.isNotBlank() }?.let { add("firmware $it") }
        (state?.activeCodec ?: device.descriptor.activeCodec)?.let { add(it.lowercase()) }
    }
    if (subtitleParts.isNotEmpty()) {
        GemText(
            subtitleParts.joinToString(" · "),
            GemType.SettingLine,
            facts,
            color = palette.dim,
            maxLines = AllLines,
        )
    }

    val parts = state?.batteryParts.orEmpty()
    if (parts.isNotEmpty()) {
        for (p in parts) {
            val line = "${p.name.lowercase()} ${p.level.toInt()}%" + if (p.charging) ", charging" else ""
            GemText(line, GemType.SettingLine, facts, color = palette.text, maxLines = AllLines)
        }
    } else {
        val battery = state?.battery ?: device.descriptor.standardBattery
        if (battery != null) {
            GemText("battery ${battery.toInt()}%", GemType.SettingLine, facts, color = palette.text, maxLines = AllLines)
        }
    }

    if (connecting) {
        Explain(waiting("connecting to ${device.name.lowercase()}…"))
    }
    if (failedReason != null) {
        Explain(failedReason)
    }
    device.match.note?.let { Explain(it.lowercase()) }
    lastError?.let { Explain(it.lowercase()) }

    val activeState = state ?: return
    val controlsEnabled = linkState is DeviceLinkState.Open && linkState.deviceId == device.id
    val linkBlockedReason = if (controlsEnabled) {
        null
    } else {
        failedReason ?: "connecting to ${device.name.lowercase()}…"
    }

    // Listening modes (Bose Quiet / Aware / Immersion / Cinema / custom slots, GAIA, Surface, etc.)
    if (activeState.modes.isNotEmpty()) {
        Heading("listening modes", gap = GroupGap)
        if (activeState.modeCustom) {
            Explain("using custom audio settings outside a saved mode.", top = 4f)
        }
        ChoiceGroup(
            options = activeState.modes.map { mode ->
                ChoiceOption(
                    value = mode.id,
                    name = mode.name.lowercase(),
                    blocked = linkBlockedReason,
                    showReason = false,
                    leading = { NoiseMark(vendorModeIcon(mode.iconKind)) },
                )
            },
            chosen = if (activeState.modeCustom) null else activeState.activeModeId,
            context = "listening mode",
            nameLines = AllLines,
        ) { modeId ->
            audioDevices.setMode(modeId)
        }
        if (linkBlockedReason != null) Explain(linkBlockedReason)
    }

    // Multi-band Equalizer: simple vertical sliders on a horizontal plane.
    activeState.eq?.takeIf { it.bands.isNotEmpty() }?.let { eq ->
        val eqEnabled = controlsEnabled && eq.writable
        Heading("equalizer", gap = GroupGap)
        MetroEqPlane(
            bands = eq.bands,
            enabled = eqEnabled,
        ) { bandId, valueDb ->
            audioDevices.setEqBand(bandId, valueDb)
        }
        if (!eqEnabled) {
            Explain(linkBlockedReason ?: "equalizer is read-only on this device.")
        }
    }

    // All self-describing settings from the Rust library, grouped cleanly.
    val groups = activeState.settings.map { it.group }.distinct()
    for (group in groups) {
        Heading(group.lowercase(), gap = GroupGap)
        val groupSettings = activeState.settings.filter { it.group == group }
        for ((index, setting) in groupSettings.withIndex()) {
            if (index > 0) Spacer(Modifier.height(gemUnits(8f)))
            val settingEnabled = controlsEnabled && setting.writable
            val reason = when {
                settingEnabled -> null
                setting.blockedReason != null -> setting.blockedReason?.lowercase()
                linkBlockedReason != null -> linkBlockedReason
                else -> "this setting is read-only on this device."
            }
            MetroSettingControl(
                setting = setting,
                enabled = settingEnabled,
                blockedReason = reason,
            ) { value ->
                audioDevices.setSetting(setting.key, value)
            }
        }
    }
}

@Composable
private fun MetroSettingControl(
    setting: FfiSetting,
    enabled: Boolean,
    blockedReason: String?,
    onSet: (String) -> Unit,
) {
    val palette = LocalPalette.current
    val facts = Modifier.padding(horizontal = gemUnits(8f))
    val title = setting.label.lowercase()
    val effectiveBlocked = if (enabled) null else blockedReason ?: "unavailable."

    when (val kind = setting.kind) {
        is FfiSettingKind.Info -> {
            GemText(
                "$title · ${setting.display.lowercase()}",
                GemType.SettingLine,
                facts,
                color = palette.dim,
                maxLines = AllLines,
            )
            setting.description?.let { Explain(it.lowercase(), top = 2f) }
        }

        is FfiSettingKind.Toggle -> {
            val current = (setting.value as? FfiSettingValue.Bool)?.value
            GemText(title, GemType.SettingLine, facts, color = palette.text, maxLines = AllLines)
            setting.description?.let { Explain(it.lowercase(), top = 2f) }
            ChoiceGroup(
                options = listOf(
                    ChoiceOption("on", "on", blocked = effectiveBlocked, showReason = false),
                    ChoiceOption("off", "off", blocked = effectiveBlocked, showReason = false),
                ),
                chosen = current?.let { if (it) "on" else "off" },
                context = title,
            ) { onSet(it) }
            if (effectiveBlocked != null) Explain(effectiveBlocked)
        }

        is FfiSettingKind.Choice -> {
            val current = (setting.value as? FfiSettingValue.Text)?.value
            GemText(title, GemType.SettingLine, facts, color = palette.text, maxLines = AllLines)
            setting.description?.let { Explain(it.lowercase(), top = 2f) }
            ChoiceGroup(
                options = kind.options.map { opt ->
                    ChoiceOption(
                        value = opt.value,
                        name = opt.label.lowercase(),
                        blocked = effectiveBlocked,
                        showReason = false,
                    )
                },
                chosen = current,
                context = title,
                nameLines = AllLines,
            ) { onSet(it) }
            if (effectiveBlocked != null) Explain(effectiveBlocked)
        }

        is FfiSettingKind.Range -> {
            val current = (setting.value as? FfiSettingValue.Int)?.value ?: kind.min
            GemText(title, GemType.SettingLine, facts, color = palette.text, maxLines = AllLines)
            setting.description?.let { Explain(it.lowercase(), top = 2f) }
            MetroRangeSlider(
                value = current,
                min = kind.min,
                max = kind.max,
                step = kind.step,
                enabled = enabled,
                label = title,
                unit = kind.unit,
                minLabel = kind.minLabel,
                maxLabel = kind.maxLabel,
            ) { next ->
                onSet(next.toString())
            }
            if (effectiveBlocked != null) Explain(effectiveBlocked)
        }

        is FfiSettingKind.Flags -> {
            val active = (setting.value as? FfiSettingValue.StringList)?.values.orEmpty()
            GemText(title, GemType.SettingLine, facts, color = palette.text, maxLines = AllLines)
            setting.description?.let { Explain(it.lowercase(), top = 2f) }
            for (opt in kind.options) {
                val isOn = opt.value in active
                val blocked = when {
                    effectiveBlocked != null -> effectiveBlocked
                    isOn && active.size.toUInt() <= kind.minSelected -> "keep at least ${kind.minSelected} selected."
                    else -> null
                }
                SettingRow(
                    opt.label.lowercase(),
                    checked = isOn,
                    blocked = blocked,
                    nameLines = AllLines,
                    context = title,
                    detail = onOffLine(isOn),
                ) {
                    val next = if (isOn) active.filterNot { it == opt.value } else active + opt.value
                    onSet(next.joinToString(","))
                }
            }
        }

        is FfiSettingKind.Text -> {
            val current = (setting.value as? FfiSettingValue.Text)?.value.orEmpty()
            var draft by remember(setting.key, current) { mutableStateOf(current) }
            GemText(title, GemType.SettingLine, facts, color = palette.text, maxLines = AllLines)
            setting.description?.let { Explain(it.lowercase(), top = 2f) }
            GemTextBox(
                value = draft,
                onValueChange = { next ->
                    val maxLen = kind.maxLen?.toInt()
                    draft = if (maxLen != null) next.take(maxLen) else next
                },
                prompt = title,
                kind = EntryKind.Label,
                enabled = enabled,
                onDone = {
                    val trimmed = draft.trim()
                    if (trimmed.isNotEmpty() && trimmed != current) onSet(trimmed)
                },
            )
            SettingRow(
                "save $title",
                blocked = when {
                    effectiveBlocked != null -> effectiveBlocked
                    draft.isBlank() -> "enter a value first."
                    draft.trim() == current -> "unchanged."
                    else -> null
                },
            ) { onSet(draft.trim()) }
        }
    }
}
