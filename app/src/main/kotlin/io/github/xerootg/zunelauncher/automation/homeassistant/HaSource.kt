package io.github.xerootg.zunelauncher.automation.homeassistant

import io.github.xerootg.zunelauncher.automation.ActionSource
import io.github.xerootg.zunelauncher.automation.AutomationAction
import io.github.xerootg.zunelauncher.automation.ChoiceStore
import io.github.xerootg.zunelauncher.automation.Pinned
import io.github.xerootg.zunelauncher.automation.Risk
import io.github.xerootg.zunelauncher.automation.Section
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/**
 * Home Assistant on the automation page: its scenes and its locks, each a section once the owner
 * has chosen some in [choices], while a server is signed in ([current] not null); nothing while
 * none is, since signing in is done in settings. A pinned scene fires from home without asking
 * the server first, since firing reads it anyway; a pinned lock only ever opens the page.
 */
class HaSource(private val current: StateFlow<HomeAssistantActions?>, private val choices: ChoiceStore) : ActionSource {
    override val id = HA_PROVIDER

    override val provider: HomeAssistantActions? get() = current.value

    override fun sections(visiting: String?): List<Section> {
        val ha = current.value ?: return emptyList()
        return listOf(HaDomain.SCENE to SCENES, HaDomain.LOCK to LOCKS)
            .filter { (domain, _) -> !choices.chosen(ha.server, domain).isNullOrEmpty() || visiting?.startsWith("$domain.") == true }
            .map { (_, title) -> Section(id, title) }
    }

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
    override val updates: Flow<Any?> = combine(current.flatMapLatest { ha -> ha?.view?.map { ha to it } ?: flowOf(null) }, choices.lists) { view, lists -> view to lists }

    companion object {
        const val SCENES = "scenes"
        const val LOCKS = "locks"
    }
}
