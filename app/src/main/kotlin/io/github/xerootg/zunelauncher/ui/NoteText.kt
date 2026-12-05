package io.github.xerootg.zunelauncher.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink

/** How bright a held link is, against the text around it. */
private const val PressedLink = 0.47f

/**
 * A description in [style], every line of it, with its web addresses in the text colour,
 * underlined, opening in the browser on a tap and dimming while pressed. Long addresses are
 * given the break places [breakable] adds, so they break there before anywhere else; a part
 * longer than a line may still break inside, after a hyphen say. With no browser to open them
 * the tap does nothing.
 */
@Composable
fun NoteText(text: String, style: TextStyle, modifier: Modifier = Modifier, color: Color = LocalPalette.current.text) {
    val context = LocalContext.current
    val shown = remember(text, color, context) {
        val links = TextLinkStyles(
            style = SpanStyle(textDecoration = TextDecoration.Underline),
            pressedStyle = SpanStyle(color = color.copy(alpha = color.alpha * PressedLink), textDecoration = TextDecoration.Underline),
        )
        buildAnnotatedString {
            for (piece in splitLinks(text)) {
                when (piece) {
                    is NotePiece.Words -> append(piece.text)
                    is NotePiece.Link -> withLink(LinkAnnotation.Url(piece.target, links) { openPage(context, piece.target) }) {
                        append(breakable(piece.shown))
                    }
                }
            }
        }
    }
    TypeText(shown, style.copy(color = color), modifier, maxLines = AllLines)
}

// The scheme is lowered first: matching it is case sensitive, so "HTTPS://" would find no browser.
private fun openPage(context: android.content.Context, address: String) {
    val view = Intent(Intent.ACTION_VIEW, Uri.parse(address).normalizeScheme()).addCategory(Intent.CATEGORY_BROWSABLE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(view)
    } catch (_: ActivityNotFoundException) {
        // No browser: the address stays readable on the page.
    }
}
