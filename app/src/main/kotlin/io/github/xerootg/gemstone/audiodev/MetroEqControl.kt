package io.github.xerootg.gemstone.audiodev

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import io.github.xerootg.gemstone.ui.GemText
import io.github.xerootg.gemstone.ui.GemType
import io.github.xerootg.gemstone.ui.LocalPalette
import io.github.xerootg.gemstone.ui.gemUnits
import uniffi.audiodev_uniffi.FfiEqBand
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Simple Metro multi-band equalizer: vertical sliders arrayed side-by-side on a horizontal plane.
 * Flat typographic layout matching the launcher's palette: faint track, accent fill from zero,
 * crisp bar handle, and band labels below. Handles 3-band (Bose), 5-band (Sennheiser/Surface),
 * and 10-band (Bluetooth DAC) devices with the same minimal layout.
 */
@Composable
fun MetroEqPlane(
    bands: List<FfiEqBand>,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onBandChange: (bandId: String, valueDb: Float) -> Unit,
) {
    if (bands.isEmpty()) return
    val useScroll = bands.size > 5
    val rowModifier = modifier
        .fillMaxWidth()
        .padding(horizontal = gemUnits(8f), vertical = gemUnits(6f))
        .then(if (useScroll) Modifier.horizontalScroll(rememberScrollState()) else Modifier)

    Row(
        modifier = rowModifier,
        horizontalArrangement = if (useScroll) Arrangement.spacedBy(gemUnits(6f)) else Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (band in bands) {
            EqBandSlider(
                band = band,
                enabled = enabled,
                modifier = if (useScroll) Modifier.width(gemUnits(44f)) else Modifier.weight(1f),
                onCommit = { onBandChange(band.id, it) },
            )
        }
    }
}

@Composable
private fun EqBandSlider(
    band: FfiEqBand,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onCommit: (Float) -> Unit,
) {
    val palette = LocalPalette.current
    val latestOnCommit by rememberUpdatedState(onCommit)
    val latestBandValue by rememberUpdatedState(band.valueDb)
    var liveValue by remember(band.id, band.valueDb) { mutableFloatStateOf(band.valueDb) }
    val shown = liveValue.coerceIn(band.minDb, band.maxDb)
    val valueText = formatDb(shown)
    val zeroTickStroke = gemUnits(0.75f)
    val barHeight = gemUnits(2f)

    Column(
        modifier = modifier.semantics(mergeDescendants = true) {
            contentDescription = "${band.label} equalizer band"
            stateDescription = "$valueText decibels"
            progressBarRangeInfo = ProgressBarRangeInfo(shown, band.minDb..band.maxDb)
            if (!enabled) disabled()
        },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        GemText(
            valueText,
            GemType.UpNext,
            color = when {
                !enabled -> palette.faint
                abs(shown) < 0.05f -> palette.dim
                else -> palette.text
            },
        )
        Spacer(Modifier.height(gemUnits(4f)))
        Box(
            modifier = Modifier
                .width(gemUnits(32f))
                .height(gemUnits(110f))
                .then(
                    if (enabled) {
                        Modifier
                            .pointerInput(band.id, band.minDb, band.maxDb, band.stepDb) {
                                detectTapGestures { offset ->
                                    val snapped = yToBandValue(offset.y, size.height.toFloat(), band)
                                    liveValue = snapped
                                    latestOnCommit(snapped)
                                }
                            }
                            .pointerInput(band.id, band.minDb, band.maxDb, band.stepDb) {
                                detectVerticalDragGestures(
                                    onVerticalDrag = { change, _ ->
                                        change.consume()
                                        liveValue = yToBandValue(change.position.y, size.height.toFloat(), band)
                                    },
                                    onDragEnd = { latestOnCommit(liveValue) },
                                    onDragCancel = { liveValue = latestBandValue },
                                )
                            }
                    } else {
                        Modifier
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(
                modifier = Modifier
                    .width(gemUnits(24f))
                    .height(gemUnits(104f)),
            ) {
                val trackW = size.width * 0.22f
                val trackX = (size.width - trackW) / 2f
                val h = size.height
                val span = (band.maxDb - band.minDb).coerceAtLeast(1f)
                val zeroFrac = ((0f - band.minDb) / span).coerceIn(0f, 1f)
                val valFrac = ((shown - band.minDb) / span).coerceIn(0f, 1f)
                val zeroY = h * (1f - zeroFrac)
                val valY = h * (1f - valFrac)

                // Flat background track.
                drawRect(
                    color = palette.faint,
                    topLeft = Offset(trackX, 0f),
                    size = Size(trackW, h),
                )
                // Center 0 dB hairline tick.
                drawLine(
                    color = if (enabled) palette.dim else palette.faint,
                    start = Offset(size.width * 0.12f, zeroY),
                    end = Offset(size.width * 0.88f, zeroY),
                    strokeWidth = zeroTickStroke.toPx(),
                )
                // Active gain fill from zero line to current value.
                val fillTop = minOf(zeroY, valY)
                val fillBottom = maxOf(zeroY, valY)
                if (fillBottom - fillTop > 1f) {
                    drawRect(
                        color = if (enabled) palette.accent else palette.faint,
                        topLeft = Offset(trackX, fillTop),
                        size = Size(trackW, fillBottom - fillTop),
                    )
                }
                // Flat Metro thumb bar.
                val barH = barHeight.toPx()
                drawRect(
                    color = if (enabled) palette.text else palette.faint,
                    topLeft = Offset(size.width * 0.14f, (valY - barH / 2f).coerceIn(0f, h - barH)),
                    size = Size(size.width * 0.72f, barH),
                )
            }
        }
        Spacer(Modifier.height(gemUnits(4f)))
        GemText(
            band.label.lowercase(),
            GemType.UpNext,
            color = if (enabled) palette.dim else palette.faint,
        )
    }
}

/**
 * Simple flat Metro horizontal range slider for stepped values (ANC 0..10, adaptive strength,
 * chime volume, Surface 0..13 dial).
 */
@Composable
fun MetroRangeSlider(
    value: Long,
    min: Long,
    max: Long,
    step: Long,
    enabled: Boolean,
    label: String,
    unit: String? = null,
    minLabel: String? = null,
    maxLabel: String? = null,
    modifier: Modifier = Modifier,
    onCommit: (Long) -> Unit,
) {
    val palette = LocalPalette.current
    val latestOnCommit by rememberUpdatedState(onCommit)
    val latestValue by rememberUpdatedState(value)
    var live by remember(value, min, max) { mutableFloatStateOf(value.toFloat()) }
    val shown = live.roundToLong().coerceIn(min, max)
    val display = if (unit != null) "$shown$unit" else "$shown"
    val thumbWidth = gemUnits(3f)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = gemUnits(8f), vertical = gemUnits(6f))
            .semantics(mergeDescendants = true) {
                contentDescription = label
                stateDescription = display
                progressBarRangeInfo = ProgressBarRangeInfo(shown.toFloat(), min.toFloat()..max.toFloat())
                if (!enabled) disabled()
            },
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            GemText(
                minLabel?.lowercase() ?: "$min",
                GemType.UpNext,
                color = if (enabled) palette.dim else palette.faint,
            )
            GemText(display, GemType.SettingLine, color = if (enabled) palette.text else palette.faint)
            GemText(
                maxLabel?.lowercase() ?: "$max",
                GemType.UpNext,
                color = if (enabled) palette.dim else palette.faint,
            )
        }
        Spacer(Modifier.height(gemUnits(6f)))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(gemUnits(32f))
                .then(
                    if (enabled) {
                        Modifier
                            .pointerInput(min, max, step) {
                                detectTapGestures { offset ->
                                    val v = xToRangeValue(offset.x, size.width.toFloat(), min, max, step)
                                    live = v.toFloat()
                                    latestOnCommit(v)
                                }
                            }
                            .pointerInput(min, max, step) {
                                detectHorizontalDragGestures(
                                    onHorizontalDrag = { change, _ ->
                                        change.consume()
                                        live = xToRangeValue(change.position.x, size.width.toFloat(), min, max, step).toFloat()
                                    },
                                    onDragEnd = { latestOnCommit(live.roundToLong().coerceIn(min, max)) },
                                    onDragCancel = { live = latestValue.toFloat() },
                                )
                            }
                    } else {
                        Modifier
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxWidth().height(gemUnits(20f))) {
                val trackH = size.height * 0.28f
                val trackY = (size.height - trackH) / 2f
                val span = (max - min).coerceAtLeast(1L).toFloat()
                val frac = ((shown - min) / span).coerceIn(0f, 1f)
                val fillW = size.width * frac

                drawRect(
                    color = palette.faint,
                    topLeft = Offset(0f, trackY),
                    size = Size(size.width, trackH),
                )
                if (fillW > 0f) {
                    drawRect(
                        color = if (enabled) palette.accent else palette.faint,
                        topLeft = Offset(0f, trackY),
                        size = Size(fillW, trackH),
                    )
                }
                val thumbW = thumbWidth.toPx()
                drawRect(
                    color = if (enabled) palette.text else palette.faint,
                    topLeft = Offset((fillW - thumbW / 2f).coerceIn(0f, size.width - thumbW), 0f),
                    size = Size(thumbW, size.height),
                )
            }
        }
    }
}

internal fun yToBandValue(y: Float, height: Float, band: FfiEqBand): Float {
    val h = height.coerceAtLeast(1f)
    val frac = (1f - (y / h)).coerceIn(0f, 1f)
    val raw = band.minDb + frac * (band.maxDb - band.minDb)
    val step = band.stepDb.coerceAtLeast(0.5f)
    val snapped = (raw / step).roundToInt() * step
    return snapped.coerceIn(band.minDb, band.maxDb)
}

internal fun xToRangeValue(x: Float, width: Float, min: Long, max: Long, step: Long): Long {
    val w = width.coerceAtLeast(1f)
    val frac = (x / w).coerceIn(0f, 1f)
    val raw = min + frac * (max - min)
    val s = step.coerceAtLeast(1L)
    val offset = ((raw - min) / s).roundToLong() * s
    return (min + offset).coerceIn(min, max)
}

internal fun formatDb(v: Float): String {
    val rounded = (v * 2f).roundToInt() / 2f
    val isInt = abs(rounded - rounded.roundToInt()) < 0.05f
    return when {
        abs(rounded) < 0.05f -> "0"
        isInt -> "%+d".format(java.util.Locale.ROOT, rounded.roundToInt())
        else -> "%+.1f".format(java.util.Locale.ROOT, rounded)
    }
}
