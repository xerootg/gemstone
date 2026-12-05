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
import io.github.xerootg.zunelauncher.ui.RowPicture
import io.github.xerootg.zunelauncher.ui.zuneUnits

/**
 * An app's icon, from the larger copy when it is drawn bigger than a list icon so it stays sharp.
 * Which copy is a question of pixels, so that choice is made in dp.
 */
@Composable
fun AppIcon(repo: AppsRepo, entry: AppEntry, size: Dp = zuneUnits(RowPicture)) {
    val large = size > 48.dp
    val icon by produceState(repo.cachedIcon(entry.key, large), entry.key, large) {
        if (value == null) value = repo.icon(entry, large)
    }
    Box(Modifier.size(size)) {
        icon?.let { Image(it, contentDescription = null, modifier = Modifier.size(size)) }
    }
}
