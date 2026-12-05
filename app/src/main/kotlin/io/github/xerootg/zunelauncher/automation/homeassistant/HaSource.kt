package io.github.xerootg.zunelauncher.automation.homeassistant

import io.github.xerootg.zunelauncher.automation.ActionSource
import io.github.xerootg.zunelauncher.automation.AutomationAction
import io.github.xerootg.zunelauncher.automation.Pinned
import io.github.xerootg.zunelauncher.automation.Risk
import io.github.xerootg.zunelauncher.automation.Section
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/**
 * Home Assistant on the automation page: its scenes and its locks, each a section, while a
 * server is signed in ([current] not null); otherwise one section that leads to signing in.
 * A pinned scene fires from home without asking the server first, since firing reads it anyway;
 * a pinned lock only ever opens the page.
 */
class HaSource(private val current: StateFlow<HomeAssistantActions?>) : ActionSource {
    override val id = HA_PROVIDER

    override val provider: HomeAssistantActions? get() = current.value

    override fun sections(): List<Section> =
        if (current.value != null) listOf(Section(id, SCENES), Section(id, LOCKS)) else listOf(Section(id, SIGN_IN, setUp = false))

    override fun sectionOf(key: String): String = if (key.startsWith("${HaDomain.LOCK}.")) LOCKS else SCENES

    override fun pinned(key: String, name: String): Pinned {
        val ha = current.value ?: return Pinned.Unavailable(name, "home assistant is signed out")
        val known = ha.view.value.entities?.firstOrNull { it.entityId == key }?.name ?: name
        return if (key.startsWith("${HaDomain.SCENE}.")) {
            Pinned.Known(AutomationAction(haActionId(key), known, "scene", Risk.Plain, HaVerb.ACTIVATE))
        } else {
            Pinned.Opens(known, "lock: opens the automation page")
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override val updates: Flow<Any?> = current.flatMapLatest { ha -> ha?.view?.map { ha to it } ?: flowOf(null) }

    companion object {
        const val SCENES = "scenes"
        const val LOCKS = "locks"
        const val SIGN_IN = "home assistant"
    }
}
