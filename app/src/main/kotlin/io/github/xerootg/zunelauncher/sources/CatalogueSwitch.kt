package io.github.xerootg.zunelauncher.sources

import io.github.xerootg.zunelauncher.media.MarketProvider
import io.github.xerootg.zunelauncher.media.MediaSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * A catalogue switched on in settings rather than signed in to: its marketplace [provider], and
 * the [source] that plays what it lists, known to the library under [label]. [close] stops it for
 * good as it is switched off, cutting short whatever it is still asking.
 */
class SwitchedCatalogue(val source: MediaSource, val label: String, val provider: MarketProvider, val close: () -> Unit = {})

/**
 * One switched catalogue while [on] says so, and nothing while it does not: the catalogue is made
 * by [make] as it is switched on and dropped as it is switched off, so while off it does not exist
 * and can ask nothing of anyone. Making one must not ask anything either.
 */
class CatalogueSwitch(on: StateFlow<Boolean>, scope: CoroutineScope, private val make: () -> SwitchedCatalogue) {
    private val _catalogues = MutableStateFlow(build(on.value))

    /** The catalogue while switched on, else nothing; what [Sources] adds to the library and the marketplace. */
    val catalogues: StateFlow<List<SwitchedCatalogue>> = _catalogues

    init {
        scope.launch {
            on.collect { wanted ->
                if (wanted == _catalogues.value.isNotEmpty()) return@collect
                // Closed before it is dropped, so nothing it still holds asks anything afterwards.
                if (!wanted) _catalogues.value.forEach { it.close() }
                _catalogues.value = build(wanted)
            }
        }
    }

    private fun build(wanted: Boolean) = if (wanted) listOf(make()) else emptyList()
}
