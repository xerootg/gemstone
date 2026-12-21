package io.github.xerootg.gemstone.calculator

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import io.github.xerootg.gemstone.motion.gemPress
import io.github.xerootg.gemstone.ui.GemCanvas
import io.github.xerootg.gemstone.ui.GemScreen
import io.github.xerootg.gemstone.ui.GemType
import io.github.xerootg.gemstone.ui.LocalPalette
import io.github.xerootg.gemstone.ui.Status
import io.github.xerootg.gemstone.ui.TypeText
import io.github.xerootg.gemstone.ui.gemUnits
import kotlinx.coroutines.delay
import java.math.BigDecimal

/** The page's sides, in units: the sum and the keys line up with a list's text. */
private const val Side = 18f

/** The least height the page needs, in units: the giant word, the sum, the answer and the keys. */
private const val CanvasHeight = 560f

/** One key row's height, in units. */
private const val KeyRow = 62f

/** The answer's largest size, and the widest it may be, in units. */
private const val AnswerSize = 76f
private const val AnswerWidth = 272f - 2 * Side

/** The room under the answer for "copied", in units. */
private const val CopiedRoom = 24f

/** How long "copied" stands under the answer, in millis. */
private const val CopiedFor = 1500L

/** A key: what it shows, what a screen reader says, what it presses, and whether it is an operator. */
private class Face(val label: String, val said: String, val key: Key, val strong: Boolean = false)

private fun digit(d: Int) = Face("$d", "$d", Key.Digit(d))

private fun op(op: Op, said: String) = Face(op.sign, said, Key.Operator(op), strong = true)

/** The keys, top row first, as a phone's calculator lays them out. */
private val Keys = listOf(
    listOf(Face("c", "clear", Key.Clear), Face("del", "delete", Key.Back), Face("%", "percent", Key.Percent), op(Op.Divide, "divide")),
    listOf(digit(7), digit(8), digit(9), op(Op.Multiply, "times")),
    listOf(digit(4), digit(5), digit(6), op(Op.Subtract, "minus")),
    listOf(digit(1), digit(2), digit(3), op(Op.Add, "plus")),
    listOf(Face("±", "change sign", Key.Sign), digit(0), Face(".", "point", Key.Point), Face("=", "equals", Key.Equals, strong = true)),
)

/**
 * The calculator: the sum as typed under the giant word, what it comes to in large light
 * figures, and the keys below. Holding the answer copies it; before Android 13, which says so
 * itself, "copied" stands under it for a moment.
 */
@Composable
fun CalculatorScreen() {
    var sum by rememberSaveable(stateSaver = SumSaver) { mutableStateOf(Sum()) }
    var copied by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(CopiedFor)
            copied = false
        }
    }
    val context = LocalContext.current
    // A fixed canvas, so a turned or short phone shrinks the page to fit rather than cutting the keys off.
    GemCanvas(CanvasHeight, alignment = Alignment.Center, fillHeight = true) {
    GemScreen("calculator") {
        Column(Modifier.fillMaxSize()) {
            Spacer(Modifier.weight(1f))
            SumLine(sum)
            Answer(sum, copied) { text ->
                copy(context, text)
                // From Android 13 the system shows what was copied itself.
                copied = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
            }
            Spacer(Modifier.height(gemUnits(12f)))
            Keypad { key ->
                copied = false
                sum = sum.press(key)
            }
        }
    }
    }
}

/** The sum as typed, dim, right-aligned; empty, it keeps its line so the answer does not jump. */
@Composable
private fun SumLine(sum: Sum) {
    val palette = LocalPalette.current
    val text = if (sum.answered) "" else sum.parts.joinToString(" ") { it.shown() }
    TypeText(
        text,
        GemType.Big.copy(color = palette.dim, textAlign = TextAlign.End),
        Modifier.fillMaxWidth().padding(horizontal = gemUnits(Side)),
    )
}

/**
 * The answer: what the sum comes to after equals, or as it is being typed, or why it cannot be
 * worked out. Shrinks to fit the width so a long number is never cut.
 */
@Composable
private fun Answer(sum: Sum, copied: Boolean, onCopy: (String) -> Unit) {
    val palette = LocalPalette.current
    val reason = sum.error?.let(::reasonFor)
    val value: BigDecimal? = when (val preview = if (sum.answered) null else sum.preview) {
        is Outcome.Value -> preview.value
        else -> null
    }
    val text = when {
        reason != null -> reason
        sum.answered -> sum.parts.single().shown()
        value != null -> shown(value)
        else -> sum.parts.lastOrNull()?.shown() ?: "0"
    }
    // Copied written out in full, never in scientific form, so another app can read it.
    val shownValue = when {
        sum.answered -> (sum.parts.single() as? Part.Number)?.let(::parse)
        value != null -> value
        else -> (sum.parts.lastOrNull() as? Part.Number)?.let(::parse)
    }
    val copyText = shownValue?.let(::typedFrom) ?: text.replace('−', '-')
    val size = if (reason != null) GemType.Big.fontSize.value else answerSize(text)
    Column(Modifier.fillMaxWidth().padding(horizontal = gemUnits(Side))) {
        TypeText(
            text,
            GemType.Huge.copy(
                fontSize = size.sp,
                lineHeight = AnswerSize.sp,
                textAlign = TextAlign.End,
                color = if (reason != null || sum.answered || value == null) palette.text else palette.dim,
            ),
            Modifier
                .fillMaxWidth()
                .semantics { liveRegion = LiveRegionMode.Polite }
                .gemPress(
                    enabled = reason == null,
                    onLongClick = { onCopy(copyText) },
                    onLongClickLabel = "copy",
                    onClick = {},
                ),
        )
        // Kept in place while empty, so the keys do not move when it comes and goes.
        Box(Modifier.fillMaxWidth().height(gemUnits(CopiedRoom)), contentAlignment = Alignment.CenterEnd) {
            if (copied) Status("copied")
        }
    }
}

/** The answer's size: the full size, or smaller so [text] fits; a light figure is about half its size wide. */
internal fun answerSize(text: String): Float = minOf(AnswerSize, AnswerWidth / (text.length * 0.5f).coerceAtLeast(1f))

private fun reasonFor(outcome: Outcome): String? = when (outcome) {
    Outcome.DivideByZero -> "can't divide by zero"
    Outcome.TooLarge -> "too large to work out"
    is Outcome.Value -> null
}

/** The keys: digits in the text colour, the rest dimmed, the operators and equals in the heaviest weight. */
@Composable
private fun Keypad(press: (Key) -> Unit) {
    val palette = LocalPalette.current
    Column(Modifier.fillMaxWidth().padding(horizontal = gemUnits(Side - 8f))) {
        Keys.forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                row.forEach { face ->
                    val tone: Color = if (face.key is Key.Digit) palette.text else palette.dim
                    Box(
                        Modifier
                            .weight(1f)
                            .height(gemUnits(KeyRow))
                            .semantics { contentDescription = face.said }
                            .gemPress(highlight = palette.text, role = Role.Button) { press(face.key) },
                        contentAlignment = Alignment.Center,
                    ) {
                        TypeText(
                            face.label,
                            GemType.Big.copy(
                                color = tone,
                                fontWeight = if (face.strong) FontWeight.Normal else FontWeight.Light,
                                textAlign = TextAlign.Center,
                            ),
                        )
                    }
                }
            }
        }
    }
}

private fun copy(context: Context, text: String) {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText("answer", text))
}

/** Keeps the sum across a turn of the phone: each part as a line, a number with its exact value after a tab. */
private val SumSaver = Saver<Sum, ArrayList<String>>(
    save = { sum ->
        ArrayList(
            listOf(if (sum.answered) "answered" else "typing") + sum.parts.map { part ->
                when (part) {
                    is Part.Operator -> "op\t${part.op.name}"
                    is Part.Number -> "n\t${part.text}\t${part.exact?.toString() ?: ""}"
                }
            },
        )
    },
    restore = { saved ->
        val parts = saved.drop(1).map { line ->
            val bits = line.split('\t')
            if (bits[0] == "op") {
                Part.Operator(Op.valueOf(bits[1]))
            } else {
                Part.Number(bits[1], bits.getOrNull(2)?.takeIf { it.isNotEmpty() }?.toBigDecimal())
            }
        }
        Sum(parts, answered = saved.firstOrNull() == "answered")
    },
)
