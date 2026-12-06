package io.github.xerootg.zunelauncher.offline

import io.github.xerootg.zunelauncher.sources.KeyValues
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The owner's two choices about offline listening: how much the automatic cache may hold, and
 * whether keeping items may use mobile data (off by default: kept items wait for a network that
 * is not metered).
 */
class OfflineSettings(private val values: KeyValues) {
    private val _cacheBytes = MutableStateFlow(values.get(CACHE)?.toLongOrNull()?.takeIf { it in OfflineRules.CacheSizes } ?: OfflineRules.DEFAULT_CACHE)

    /** The most the automatic cache holds, in bytes; kept items are not counted. */
    val cacheBytes: StateFlow<Long> = _cacheBytes

    private val _mobileData = MutableStateFlow(values.get(MOBILE) == "true")

    /** Whether kept items may download over mobile data. */
    val mobileData: StateFlow<Boolean> = _mobileData

    fun chooseCacheBytes(bytes: Long) {
        _cacheBytes.value = bytes
        values.put(CACHE, bytes.toString())
    }

    fun chooseMobileData(allowed: Boolean) {
        _mobileData.value = allowed
        values.put(MOBILE, allowed.toString())
    }

    private companion object {
        const val CACHE = "cacheBytes"
        const val MOBILE = "mobileData"
    }
}
