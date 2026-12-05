package io.github.xerootg.zunelauncher.automation.homeassistant

import io.github.xerootg.zunelauncher.automation.AutomationAction
import io.github.xerootg.zunelauncher.automation.Risk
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
 * nothing and the row says why. [stale], the line for a read that failed or one too old to show,
 * means the state last read may no longer be true: the action then carries no state and cannot
 * be used, even while an action on it is under way.
 */
internal fun lockAction(entity: HaEntity, pending: String? = null, stale: String? = null): AutomationAction {
    if (stale != null) {
        return AutomationAction(haActionId(entity.entityId), entity.name, "lock", Risk.Plain, HaVerb.LOCK, blocked = "state not known: $stale", needsCode = entity.needsCode)
    }
    val state = pending ?: entity.state
    val base = AutomationAction(haActionId(entity.entityId), entity.name, "lock", Risk.Plain, HaVerb.LOCK, lockWords(state), needsCode = entity.needsCode)
    return when (state) {
        "locked" -> base.copy(risk = Risk.Guarded, verb = HaVerb.UNLOCK)
        "unlocked", "open", "jammed" -> base
        "locking", "unlocking", "opening" -> base.copy(blocked = "$state: wait for it to finish")
        "unavailable" -> base.copy(blocked = "the server reports it unavailable")
        else -> base.copy(blocked = "the server does not know its state")
    }
}

/** The settled state an action on a lock is meant to reach. */
internal fun lockTarget(verb: String) = if (verb == HaVerb.UNLOCK) "unlocked" else "locked"

/** The state shown while an action on a lock is under way. */
internal fun lockMoving(verb: String) = if (verb == HaVerb.UNLOCK) "unlocking" else "locking"
