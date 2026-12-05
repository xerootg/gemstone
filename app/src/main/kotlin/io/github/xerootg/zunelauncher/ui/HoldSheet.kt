package io.github.xerootg.zunelauncher.ui

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import io.github.xerootg.zunelauncher.motion.Settle
import io.github.xerootg.zunelauncher.motion.ZuneMotion
import io.github.xerootg.zunelauncher.motion.rememberArrival
import kotlinx.coroutines.launch

/**
 * A confirmation for something that must not happen by accident: a light panel rises from the
 * bottom over a clear area that cancels when tapped, a thin accent line along its top and a soft
 * shadow above that. On it: [title] (which names the thing, as "unlock front door?"), a [note],
 * a box for a code when [askCode], and at its foot a control labelled [holdLabel] that fills
 * from the left while it is pressed, then cancel. Only a hold that lasts [HOLD_MILLIS] of real
 * time, with the finger down throughout, calls [onConfirmed], once, with the code typed; letting
 * go earlier, or sliding off, drains it back and nothing happens. The clear area, cancel and
 * back all call [onCancel]. The panel scrolls when the keyboard leaves it too little room. The
 * code lives only in this sheet's memory and goes with it.
 */
@Composable
fun ZuneHoldSheet(
    title: String,
    holdLabel: String,
    note: String,
    askCode: Boolean,
    onConfirmed: (code: String?) -> Unit,
    onCancel: () -> Unit,
) {
    BackHandler(onBack = onCancel)
    val outer = LocalPalette.current
    val arrival = rememberArrival(ZuneMotion.frames(30))
    val rise = zuneUnits(320f)
    val shadow = zuneUnits(24f)
    var code by remember { mutableStateOf("") }
    val ready = !askCode || code.isNotEmpty()
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .semantics { contentDescription = "cancel" }
                .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onCancel),
        )
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .graphicsLayer {
                    val e = Settle.Standard.transform(arrival())
                    translationY = rise.toPx() * (1f - e)
                    alpha = e
                }
                .drawBehind {
                    // The soft shadow above the edge, darkest next to the panel.
                    val tall = shadow.toPx()
                    drawRect(
                        Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.47f)), startY = -tall, endY = 0f),
                        topLeft = Offset(0f, -tall),
                        size = size.copy(height = tall),
                    )
                }
                .background(outer.text.copy(alpha = 0.9f))
                .drawBehind {
                    // The accent line along the top edge, feathered at both ends.
                    drawRect(
                        Brush.horizontalGradient(listOf(Color.Transparent, outer.accentOnText, outer.accentOnText, Color.Transparent)),
                        size = size.copy(height = 3f * size.width / 272f),
                    )
                }
                // Swallows taps on the panel, so they do not reach the clear area and cancel.
                .clickable(remember { MutableInteractionSource() }, indication = null) {}
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState()),
        ) {
            // On the panel the palette turns over: dark type on light, or light on dark.
            CompositionLocalProvider(LocalPalette provides zunePalette(!outer.isDark, outer.accentOnText, outer.accent)) {
                val palette = LocalPalette.current
                // The panel stands 321 units tall, its two controls at its foot, and grows when it must.
                Column(Modifier.fillMaxWidth().heightIn(min = zuneUnits(321f)), verticalArrangement = Arrangement.SpaceBetween) {
                    Column(Modifier.padding(top = zuneUnits(6f))) {
                        ZuneText(title, ZuneType.Item, Modifier.padding(horizontal = zuneUnits(8f)), maxLines = 2)
                        ZuneText(
                            if (ready) note else "type the code first",
                            ZuneType.Detail,
                            Modifier.padding(horizontal = zuneUnits(8f), vertical = zuneUnits(4f)),
                            color = palette.dim,
                            maxLines = 3,
                        )
                        if (askCode) {
                            Spacer(Modifier.height(zuneUnits(4f)))
                            ZuneTextBox(code, { code = it }, "code", kind = EntryKind.Secret)
                            Spacer(Modifier.height(zuneUnits(8f)))
                        }
                    }
                    Column {
                        HoldControl(holdLabel, ready) { onConfirmed(code.takeIf { askCode }) }
                        SheetButton("cancel", onCancel)
                    }
                }
            }
        }
    }
}

/**
 * A full-width button on the sheet, 64 units tall, its label 8 in near its foot. At the touch
 * the whole button dips to 0.2 and recovers over seven frames.
 */
@Composable
private fun SheetButton(label: String, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val dip = remember { Animatable(0f) }
    LaunchedEffect(pressed) {
        if (pressed) dip.snapTo(1f) else dip.animateTo(0f, tween(ZuneMotion.frames(7), easing = LinearEasing))
    }
    Box(
        Modifier
            .fillMaxWidth()
            .height(zuneUnits(64f))
            .graphicsLayer { alpha = 1f - 0.8f * dip.value }
            .clickable(source, indication = null, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.BottomStart,
    ) {
        ZuneText(label, ZuneType.Second, Modifier.padding(start = zuneUnits(8f), bottom = zuneUnits(12f)))
    }
}

/**
 * The control a hold confirms with: 64 units tall, its label on a faint track that fills with
 * the accent from the left while it is pressed. The fill follows the real time since the touch
 * ([holdFill]), and [onFilled] is called once, only when [holdComplete] says the hold has lasted
 * with the finger still down: animation speed settings change nothing here. Not [enabled], it
 * stands at 0.4 and takes no touch. A screen reader names it as a button to press and hold;
 * there is deliberately no single action that completes it.
 */
@Composable
private fun HoldControl(label: String, enabled: Boolean, onFilled: () -> Unit) {
    val palette = LocalPalette.current
    val fill = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val filled by rememberUpdatedState(onFilled)
    var fired by remember { mutableStateOf(false) }
    Box(
        Modifier
            .fillMaxWidth()
            .height(zuneUnits(64f))
            .padding(horizontal = zuneUnits(8f), vertical = zuneUnits(6f))
            .drawBehind {
                drawRect(palette.text.copy(alpha = 0.12f))
                drawRect(palette.accent, size = size.copy(width = size.width * fill.value))
            }
            .semantics {
                role = Role.Button
                contentDescription = label
                stateDescription = if (enabled) "press and hold for a second" else "type the code first"
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val holding = scope.launch {
                        while (!fired) {
                            // Once a frame, measured against the clock, never against an animation.
                            withFrameNanos { }
                            val elapsed = SystemClock.uptimeMillis() - down.uptimeMillis
                            fill.snapTo(holdFill(elapsed))
                            if (holdComplete(elapsed)) {
                                fired = true
                                filled()
                            }
                        }
                    }
                    try {
                        waitForUpOrCancellation()
                    } finally {
                        // Also when the gesture itself is cancelled (the control turned off
                        // mid-hold): the clock stops, so it can never fire after.
                        if (!fired) {
                            holding.cancel()
                            scope.launch { fill.animateTo(0f, tween(ZuneMotion.frames(8), easing = LinearEasing)) }
                        }
                    }
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        ZuneText(label, ZuneType.Second, Modifier.padding(horizontal = zuneUnits(8f)), color = palette.text.copy(alpha = if (enabled) 1f else 0.4f))
    }
}
