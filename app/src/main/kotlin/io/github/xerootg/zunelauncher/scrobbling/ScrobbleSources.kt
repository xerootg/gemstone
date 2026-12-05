package io.github.xerootg.zunelauncher.scrobbling

/**
 * One place audio comes from, as the scrobbling page lists it: the choice it is kept under, the
 * name shown, and whether it is a server that may already pass on plays by itself.
 */
data class ScrobbleSource(val key: String, val label: String, val server: Boolean = false)

/**
 * Every place that can play audio, in the page's order: the music on the phone (from the source
 * named [local]), each signed-in music server ([servers], source name to the name the owner knows
 * it by), each catalogue switched on ([catalogues], the same), then podcasts and audiobooks,
 * which have one choice each whatever they come from.
 */
fun scrobbleSources(local: String, servers: List<Pair<String, String>>, catalogues: List<Pair<String, String>>): List<ScrobbleSource> =
    listOf(ScrobbleSource(ScrobbleSettings.musicKey(local), "music on this phone")) +
        servers.map { (name, label) -> ScrobbleSource(ScrobbleSettings.musicKey(name), label, server = true) } +
        catalogues.map { (name, label) -> ScrobbleSource(ScrobbleSettings.musicKey(name), label) } +
        ScrobbleSource(ScrobbleSettings.PODCASTS, "podcasts") +
        ScrobbleSource(ScrobbleSettings.AUDIOBOOKS, "audiobooks")
