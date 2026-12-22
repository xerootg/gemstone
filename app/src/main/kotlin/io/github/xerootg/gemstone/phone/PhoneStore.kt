package io.github.xerootg.gemstone.phone

import io.github.xerootg.gemstone.sources.KeyValues
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** One of the nine on speed dial, kept with the launcher's other settings. */
@Serializable
data class SavedSlot(val name: String, val label: String, val number: String) {
    fun slot() = SpeedSlot(name, label, number)
}

/**
 * What the phone keeps: speed dial alone, beside the launcher's other settings so it goes with
 * them in the phone's backup and an export. The history itself is Android's call log and is read
 * from there every time, so nothing of it is kept.
 */
class PhoneStore(private val settings: KeyValues) {
    private val json = Json { ignoreUnknownKeys = true }

    private val _speedDial = MutableStateFlow(read())
    val speedDial: StateFlow<List<SpeedSlot>> = _speedDial

    /** Keeps [slots] in place of those saved. */
    fun keep(slots: List<SpeedSlot>) {
        settings.put(KEY_SPEED_DIAL, json.encodeToString(ListSerializer(SavedSlot.serializer()), slots.map { SavedSlot(it.name, it.label, it.number) }))
        _speedDial.value = slots
    }

    private fun read(): List<SpeedSlot> = settings.get(KEY_SPEED_DIAL)?.let { saved ->
        try {
            json.decodeFromString(ListSerializer(SavedSlot.serializer()), saved).map { it.slot() }
        } catch (e: Exception) {
            emptyList()
        }
    }.orEmpty()

    companion object {
        const val KEY_SPEED_DIAL = "speed_dial"
    }
}
