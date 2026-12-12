package io.github.xerootg.gemstone.automation.homeassistant

import io.github.xerootg.gemstone.automation.AutomationAction
import io.github.xerootg.gemstone.automation.Risk
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** What `GET /api/` answers when the API is running. */
@Serializable
internal class ApiStatus(val message: String = "")

/** The part of `GET /api/config` used: the name the home was given. */
@Serializable
internal class HaConfig(@SerialName("location_name") val locationName: String? = null)

/**
 * One entity as the server reports it. A lock that wants a code sent with its calls says so with
 * a `code_format` attribute.
 */
@Serializable
data class HaEntity(
    @SerialName("entity_id") val entityId: String,
    val state: String = "",
    val attributes: JsonObject = JsonObject(emptyMap()),
) {
    val domain: String get() = entityId.substringBefore('.')

    /** Its friendly name, or its id where it has none. */
    val name: String get() = (attributes["friendly_name"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: entityId

    val needsCode: Boolean get() = attributes["code_format"].let { it != null && it !is JsonNull }
}

/** The two kinds of entity offered, by their Home Assistant domain. */
object HaDomain {
    const val SCENE = "scene"
    const val LOCK = "lock"
}

/** The verbs a Home Assistant action can carry, which are also the service names called. */
object HaVerb {
    const val ACTIVATE = "activate"
    const val LOCK = "lock"
    const val UNLOCK = "unlock"
}

/** The provider part of every Home Assistant action id. */
const val HA_PROVIDER = "ha"

/** The action id for [entityId]. */
fun haActionId(entityId: String) = "$HA_PROVIDER:$entityId"

/** A lock state as a row says it: the words the server's states stand for. */
fun lockWords(state: String): String = when (state) {
    "locked", "unlocked", "locking", "unlocking", "jammed", "open", "opening", "unavailable" -> state
    else -> "state unknown"
}

/** A scene as an action: activating it is plain. */
internal fun sceneAction(entity: HaEntity) =
    AutomationAction(haActionId(entity.entityId), entity.name, "scene", Risk.Plain, HaVerb.ACTIVATE)

/**
 * A lock as an action, by the state the server reported, or [pending] while an action just
 * sent is still under way. A locked lock's tap unlocks it, which is guarded. Any other settled
 * state's tap locks it, which is plain: an unlocked or open door, and a jammed one, where
 * locking is the safe way to try. While it moves, or while the server cannot say, a tap does
 * nothing and the row says why.
 *
 * [lastKnown], the mark for a state that may no longer be true (a read that failed, or one too
 * old to be the state now), is shown after the state, and the tap is decided on that state all
 * the same, except that a lock last seen moving or not known is offered locking, the safe way:
 * the action reads the lock before it is sent and goes only if the lock still stands as shown.
 */
internal fun lockAction(entity: HaEntity, pending: String? = null, lastKnown: String? = null): AutomationAction {
    val state = pending ?: entity.state
    val words = lockWords(state) + (lastKnown?.let { " · $it" } ?: "")
    val base = AutomationAction(haActionId(entity.entityId), entity.name, "lock", Risk.Plain, HaVerb.LOCK, words, needsCode = entity.needsCode)
    return when {
        state == "locked" -> base.copy(risk = Risk.Guarded, verb = HaVerb.UNLOCK)
        state == "unlocked" || state == "open" || state == "jammed" -> base
        lastKnown != null && pending == null -> base
        state == "locking" || state == "unlocking" || state == "opening" -> base.copy(blocked = "$state: wait for it to finish")
        state == "unavailable" -> base.copy(blocked = "the server reports it unavailable")
        else -> base.copy(blocked = "the server does not know its state")
    }
}

/** The settled state an action on a lock is meant to reach. */
internal fun lockTarget(verb: String) = if (verb == HaVerb.UNLOCK) "unlocked" else "locked"

/** The state shown while an action on a lock is under way. */
internal fun lockMoving(verb: String) = if (verb == HaVerb.UNLOCK) "unlocking" else "locking"
