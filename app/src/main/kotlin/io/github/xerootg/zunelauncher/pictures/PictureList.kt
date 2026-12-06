package io.github.xerootg.zunelauncher.pictures

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.xerootg.zunelauncher.media.SourceTrouble
import io.github.xerootg.zunelauncher.sources.ServerException
import io.github.xerootg.zunelauncher.sources.immich.Picture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * The pictures of one folder, read a month at a time as the grid or the viewer nears the end of
 * what is in: first the months the folder spans ([months]), then each month's pictures ([read]),
 * newest first, as many months at a read as make at least [PAGE] pictures. A huge library is never
 * read whole, and a month is never split, so nothing is read twice or left out.
 *
 * A read that fails keeps what was in and says why in [trouble]; [retry] reads on from there. One
 * read at a time; asking for more while one is under way does nothing.
 */
@Stable
class PictureList(
    private val scope: CoroutineScope,
    private val months: suspend () -> List<String>,
    private val read: suspend (String) -> List<Picture>,
) {
    /** What has been read so far; null until the first read lands. */
    var items by mutableStateOf<List<Picture>?>(null)
        private set

    /** Whether every month has been read. */
    var done by mutableStateOf(false)
        private set

    /** Why the last read failed, until a read works. */
    var trouble by mutableStateOf<SourceTrouble?>(null)
        private set

    private var spans: List<String>? = null
    private var next = 0
    private var job: Job? = null

    /** Reads the next months, unless everything is in, a read is under way, or the last one failed. */
    fun more() {
        if (done || trouble != null || job?.isActive == true) return
        job = scope.launch { readOn() }
    }

    /** Reads on after a failure: the owner tapped the line saying why. */
    fun retry() {
        trouble = null
        more()
    }

    private suspend fun readOn() {
        try {
            val all = spans ?: months().also { spans = it }
            var have = items.orEmpty()
            var added = 0
            while (next < all.size && added < PAGE) {
                val page = read(all[next])
                have = have + page
                added += page.size
                next++
                // Each month shows as it lands, so a slow server fills the grid as it goes.
                items = have
            }
            items = have
            done = next >= all.size
        } catch (e: ServerException) {
            trouble = e.trouble
        }
    }

    companion object {
        const val PAGE = 120
    }
}
