package io.github.xerootg.gemstone.automation.homeassistant

import io.github.xerootg.gemstone.sources.feeds.Blobs
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/** The scenes and locks one server last reported, and when (wall clock, milliseconds). */
@Serializable
internal class HaKept(val server: String, val at: Long, val entities: List<HaEntity>)

/**
 * The last scenes and locks read from the signed-in server, kept on the phone so the automation
 * page shows its rows at once, before any network answers, and with no network at all. Only
 * what a row needs is kept: each entity's id, state, name and whether it wants a code. Nothing
 * here is a secret, and the file sits outside backups, as it only repeats what the server says.
 * A file kept for another server is never shown.
 */
internal class HaCache(private val blobs: Blobs, private val server: String) {
    // Set once this server's provider is replaced or signed out, so a read of it that ends late
    // cannot write over what the next server keeps, or bring back what signing out forgot.
    private var retired = false

    /** Stops every later [save]; for when the provider this cache belongs to is no longer in use. */
    fun retire() = synchronized(LOCK) { retired = true }

    /** What was kept for this server, or null when nothing was, or it cannot be read. */
    fun load(): HaKept? = try {
        blobs.read(FILE)?.let { HaClient.json.decodeFromString(HaKept.serializer(), it) }?.takeIf { it.server == server }
    } catch (e: Exception) {
        null
    }

    /** Keeps [entities] as read at [at]. A write that fails leaves the last one, which is only older. */
    fun save(entities: List<HaEntity>, at: Long) {
        val kept = HaKept(server, at, entities.map { it.copy(attributes = JsonObject(it.attributes.filterKeys { key -> key in KEPT_ATTRIBUTES })) })
        synchronized(LOCK) {
            if (retired) return
            try {
                blobs.write(FILE, HaClient.json.encodeToString(HaKept.serializer(), kept))
            } catch (e: Exception) {
                // Only a copy for showing early; the next read writes it again.
            }
        }
    }

    companion object {
        const val FILE = "homeassistant.json"

        // One file for every server: a write, a retirement and forgetting never overlap.
        private val LOCK = Any()
        private val KEPT_ATTRIBUTES = setOf("friendly_name", "code_format")

        /** Forgets whatever is kept, as when the server is signed out. */
        fun forget(blobs: Blobs) = synchronized(LOCK) {
            try {
                blobs.write(FILE, null)
            } catch (e: Exception) {
                // Nothing to show from it anyway once no server is signed in.
            }
        }
    }
}
