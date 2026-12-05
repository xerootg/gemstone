package io.github.xerootg.zunelauncher.automation

/**
 * How an action may be fired. A [Plain] action fires on one tap. A [Guarded] action never does:
 * a tap only opens a confirmation that names it, and it fires once a deliberate hold on that
 * confirmation completes.
 */
enum class Risk { Plain, Guarded }

/**
 * One thing the owner can make happen on another system: a scene, a door lock, a web hook.
 * [id] is "<provider>:<key>" and never changes, so a pin or a chosen list follows it. [kind]
 * is a word for a row ("scene", "lock", "web hook"); the screens show it and decide nothing by
 * it. [verb] is what a tap does now ("activate", "lock", "unlock", "send"), which for a lock
 * depends on its state. [state] is the live state in words, when the provider reports one.
 * [blocked] says why the action cannot be fired right now (a lock still moving, or one the
 * server reports unavailable); the row stays, greyed, with that line. [needsCode] asks the
 * confirmation for a code to send along, which is never kept.
 */
data class AutomationAction(
    val id: String,
    val name: String,
    val kind: String,
    val risk: Risk,
    val verb: String,
    val state: String? = null,
    val blocked: String? = null,
    val needsCode: Boolean = false,
) {
    /** The provider part of [id]. */
    val provider: String get() = id.substringBefore(':')

    /** The provider's own key for it, after the provider part of [id]. */
    val key: String get() = id.substringAfter(':')
}

/**
 * One action to send, with the code typed for it if it asked for one. Its constructor is private
 * and only [Confirmation.Rules] can call it, so the compiler sees to it that nothing reaches a
 * provider without going through the rule that decides how an action is fired. Prints nothing
 * of the code.
 */
class FireRequest private constructor(val action: AutomationAction, val code: String?) {
    override fun toString() = "FireRequest(${action.id})"

    /**
     * A confirmation opened for [action]; a completed hold on it is the only way to a request
     * for a guarded action, or for one that needs a code. Made only by [tap].
     */
    class Confirmation private constructor(val action: AutomationAction) : Tap {
        /**
         * The rules for firing, and the only code that can make a [FireRequest] or a
         * [Confirmation]. Kept here because a class nested in [FireRequest] is the one place
         * that can reach both private constructors.
         */
        companion object Rules {
            /**
             * The one rule for a tap: a blocked action does nothing; a guarded one, or one that
             * needs a code (which can only be typed into the confirmation), opens its
             * confirmation; any other fires. No screen decides this for itself.
             */
            fun tap(action: AutomationAction): Tap = when {
                action.blocked != null -> Tap.Wait(action.blocked)
                action.risk == Risk.Guarded || action.needsCode -> Confirmation(action)
                else -> Tap.Fire(FireRequest(action, null))
            }

            /** The request a confirmation sends once its hold completed, with the [code] typed where one was asked for. */
            fun afterHold(confirm: Confirmation, code: String?): FireRequest =
                FireRequest(confirm.action, code?.takeIf { confirm.action.needsCode })

            /**
             * The rule for pins: only a plain action that can be fired now, with no code to
             * ask for, fires from home. Anything else, and one not known yet ([action] null),
             * opens the automation page.
             */
            fun pinTap(action: AutomationAction?): PinTap =
                if (action != null && action.risk == Risk.Plain && action.blocked == null && !action.needsCode) {
                    PinTap.Fire(FireRequest(action, null))
                } else {
                    PinTap.OpenPage
                }
        }
    }
}

typealias Confirmation = FireRequest.Confirmation

/** What a tap on an action's row does; see [tap]. */
sealed interface Tap {
    /** Send it now. */
    class Fire(val request: FireRequest) : Tap

    /** Nothing can be done right now, for the reason in [line]. */
    class Wait(val line: String) : Tap
}

/** What a tap on [action]'s row does; the rule is [Confirmation.Rules.tap]. */
fun tap(action: AutomationAction): Tap = Confirmation.tap(action)

/** The request [confirm] sends after its hold completed; the rule is [Confirmation.Rules.afterHold]. */
fun afterHold(confirm: Confirmation, code: String?): FireRequest = Confirmation.afterHold(confirm, code)

/** What a tap on a pin of [action] does; the rule is [Confirmation.Rules.pinTap]. */
fun pinTap(action: AutomationAction?): PinTap = Confirmation.pinTap(action)

/** What a tap on an action pinned to home does. */
sealed interface PinTap {
    class Fire(val request: FireRequest) : PinTap

    /** Open the automation page at the action; whatever it needs happens there. */
    data object OpenPage : PinTap
}

/** How firing an action ended, each with the one line a row shows for it. */
sealed interface Fired {
    val line: String

    data class Done(override val line: String = "done") : Fired

    data class Failed(override val line: String) : Fired
}

/** What a provider offers right now: its actions, or one line saying why they cannot be read. */
sealed interface Listing {
    data class Listed(val actions: List<AutomationAction>) : Listing

    data class Failed(val line: String) : Listing
}

/**
 * A system that offers actions. A further kind joins by implementing this, and an [ActionSource]
 * that hands it to the page; the screens and the pins only ever see [AutomationAction]s,
 * [Listing]s and [Fired] results.
 *
 * The rule no provider may weaken: [fire] sends the action exactly once. It never retries or
 * sends it again, whatever happens: a timeout, a dropped connection, a refusal. Whether the
 * action arrived when the answer was lost is said in the line, not tested by sending again.
 * Reads ([actions], [afterFire]) may be retried.
 */
interface ActionProvider {
    /** The provider part of every action id it hands out. */
    val id: String

    /** Everything it offers now, with live states where it has them. */
    suspend fun actions(): Listing

    /** Sends [request] once. Never throws for ordinary trouble: the failure is in the result. */
    suspend fun fire(request: FireRequest): Fired

    /**
     * Called once after [fire] returns, to read back what changed (a lock's new state). It may
     * only read; it never sends the action again.
     */
    suspend fun afterFire(request: FireRequest, result: Fired) {}
}
