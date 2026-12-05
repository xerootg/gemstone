package io.github.xerootg.zunelauncher.media

import android.content.Context
import android.database.ContentObserver
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The phone's media volume: the one the volume keys change while music plays, and the one the
 * player's sound goes out at. Changing it here shows no system volume panel, because the screen
 * asking shows the level itself. [level] also follows changes made elsewhere, such as the keys,
 * while [watch] runs.
 */
class MediaVolume(context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val resolver = context.contentResolver

    /** Some phones and outputs set their own level; then asking for another does nothing. */
    val fixed: Boolean = audio.isVolumeFixed

    private val _level = MutableStateFlow(read())
    val level: StateFlow<Int> = _level

    fun raise() = adjust(AudioManager.ADJUST_RAISE)

    fun lower() = adjust(AudioManager.ADJUST_LOWER)

    private fun adjust(direction: Int) {
        audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, 0)
        _level.value = read()
    }

    private fun read(): Int = audio.getStreamVolume(AudioManager.STREAM_MUSIC)

    /**
     * Follows changes made anywhere until the returned function is called. The system writes
     * each stream's level to its settings when it changes, so a settings observer hears the
     * keys and other apps without any private broadcast.
     */
    fun watch(): () -> Unit {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                _level.value = read()
            }
        }
        resolver.registerContentObserver(Settings.System.CONTENT_URI, true, observer)
        _level.value = read()
        return { resolver.unregisterContentObserver(observer) }
    }
}
