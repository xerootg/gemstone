package io.github.xerootg.zunelauncher.apps

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.xerootg.zunelauncher.data.AppEntry
import io.github.xerootg.zunelauncher.data.AppsRepo

@Composable
fun AppIcon(repo: AppsRepo, entry: AppEntry, size: Dp = 44.dp) {
    val icon by produceState(repo.cachedIcon(entry.key), entry.key) {
        if (value == null) value = repo.icon(entry)
    }
    Box(Modifier.size(size)) {
        icon?.let { Image(it, contentDescription = null, modifier = Modifier.size(size)) }
    }
}
