package io.github.xerootg.gemstone.apps

import android.content.pm.ShortcutInfo
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.contacts.ConversationRow
import io.github.xerootg.gemstone.motion.gemItem
import io.github.xerootg.gemstone.music.EmptyLine
import io.github.xerootg.gemstone.music.LoadingLine
import io.github.xerootg.gemstone.ui.GemScreen
import io.github.xerootg.gemstone.ui.scrollBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The conversations an app offers (see [io.github.xerootg.gemstone.data.Conversations]), the
 * most recent first, each opening straight into it on a tap and pinned to home from a hold. Read
 * off the main thread, again when the app changes its shortcuts and on each return; only the
 * home app can read them, so otherwise it says so.
 */
@Composable
fun ConversationsScreen(app: GemApp, appKey: String) {
    val apps by app.apps.apps.collectAsState()
    val changed by app.shortcuts.changed.collectAsState()
    var resumes by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        resumes++
        onPauseOrDispose { }
    }
    val entry = apps.firstOrNull { it.key == appKey }
    // Null while reading; inside, null when this launcher may not read them.
    val read by produceState<Read?>(null, entry, changed, resumes) {
        value = withContext(Dispatchers.IO) { Read(entry?.takeIf { app.shortcuts.available }?.let(app.shortcuts::conversations)) }
    }
    GemScreen("conversations") {
        if (entry == null) return@GemScreen EmptyLine("this app is no longer on the phone")
        val found = read ?: return@GemScreen LoadingLine()
        val list = found.list ?: return@GemScreen EmptyLine(shortcutBlockedLine(ShortcutState.NotHome, null).orEmpty())
        if (list.isEmpty()) return@GemScreen EmptyLine("${entry.label} offers no conversations just now")
        val state = rememberLazyListState()
        LazyColumn(Modifier.fillMaxSize().scrollBar(state), state, contentPadding = WindowInsets.navigationBars.asPaddingValues()) {
            itemsIndexed(list, key = { _, info -> info.id }) { index, info ->
                ConversationRow(app, entry, info, Modifier.gemItem(index), showApp = false)
            }
        }
    }
}

/** The conversations as read; [list] is null when this launcher may not read them. */
private class Read(val list: List<ShortcutInfo>?)
