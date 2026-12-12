package io.github.xerootg.gemstone.automation.homeassistant

import io.github.xerootg.gemstone.sources.feeds.Blobs
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import java.util.WeakHashMap

/** The scenes and locks one server last reported, and when (wall clock, milliseconds). */
@Serializable
internal class HaKept(val server: String, val at: Long, val entities: List<HaEntity>)

/**
 * The last scenes and locks read from the signed-in server, kept on the phone so the automation
 * page shows its rows at once, before any network answers, and with no network at all. Only
 * what a row needs is kept: each entity's id, state, name and whether it wants a code. Nothing
 * here is a secret, and the file sits outside backups, as it only repeats what the server says.
 * A file kept for another server is never shown.
 *
 * One file has one writer: each cache is made for one provider, the active server's, and the
 * newest one made for a store owns it. Every write checks that it still does, under the same lock
 * the write takes, so a provider replaced or signed out (a read or a lock follow that ends late)
 * never writes over what the active one keeps, or brings back what signing out forgot.
 */
internal class HaCache(private val blobs: Blobs, private val server: String) {
    init {
        synchronized(LOCK) { owners[blobs] = this }
    }

    /** Gives up the file for good; for when the provider this cache belongs to is no longer in use. */
    fun retire() = synchronized(LOCK) {
        if (owners[blobs] === this) owners.remove(blobs)
    }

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
            if (owners[blobs] !== this) return
            try {
                blobs.write(FILE, HaClient.json.encodeToString(HaKept.serializer(), kept))
            } catch (e: Exception) {
                // Only a copy for showing early; the next read writes it again.
            }
        }
    }

    companion object {
        const val FILE = "homeassistant.json"

        // One file for every server: a write, a change of owner and forgetting never overlap.
        private val LOCK = Any()

        // The one cache that may write each store's file, by store.
        private val owners = WeakHashMap<Blobs, HaCache>()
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
