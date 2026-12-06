package io.github.xerootg.zunelauncher.sources.fdroid

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** How the catalogue's own files are read and written: fields the app does not know are passed over. */
internal val catalogueJson = Json { ignoreUnknownKeys = true }

/**
 * The signed entry: when the index was made and which file it is, with that file's SHA-256 and
 * size, which the downloaded index must match before any of it is believed.
 */
@Serializable
data class IndexEntry(val timestamp: Long, val version: Long = 0, val index: IndexFile)

@Serializable
data class IndexFile(val name: String, val sha256: String, val size: Long)

/**
 * One app as the phone keeps it: what its pages show, in the owner's language where the index
 * has it, and the one version of it that suits this phone ([version], null when none does).
 * [icon] and [screenshots] are paths from the repository's root. [description] is plain text.
 * [sourceCode] is the web address of its source as the catalogue gives it, when it gives one.
 */
@Serializable
data class CatalogueApp(
    val id: String,
    val name: String,
    val summary: String = "",
    val description: String = "",
    val icon: String? = null,
    val added: Long = 0,
    val updated: Long = 0,
    val categories: List<String> = emptyList(),
    val license: String? = null,
    val author: String? = null,
    val screenshots: List<String> = emptyList(),
    val sourceCode: String? = null,
    val version: CatalogueVersion? = null,
)

/**
 * The version of an app that would be installed: its name and number, its file's path, SHA-256
 * and size, the permissions it asks for on this phone, and what the catalogue warns of it.
 * [signers] are the SHA-256 fingerprints of the certificates its file is signed with, lower-case
 * hex, where the catalogue names them; an update is offered only to a copy signed the same way.
 */
@Serializable
data class CatalogueVersion(
    val name: String,
    val code: Long,
    val file: String,
    val sha256: String,
    val size: Long,
    val permissions: List<String> = emptyList(),
    val warnings: List<Warning> = emptyList(),
    val signers: List<String> = emptyList(),
)

/** One thing the catalogue warns of an app, by its id, with the app's own reason when it gives one. */
@Serializable
data class Warning(val id: String, val reason: String? = null)

/** What a warning's id means, in the owner's language. */
@Serializable
data class WarningName(val name: String, val description: String = "")

/**
 * What the whole catalogue says once: when it was made, and the names of its categories and
 * warnings by id. [madeFor] is the [Device.key] the copy was sorted for, as the versions and
 * languages kept depend on it.
 */
@Serializable
data class CatalogueHead(
    val timestamp: Long,
    val categories: Map<String, String> = emptyMap(),
    val warnings: Map<String, WarningName> = emptyMap(),
    val madeFor: String = "",
)

/** One line of the kept copy: an app, or the head. */
@Serializable
data class CatalogueLine(val app: CatalogueApp? = null, val head: CatalogueHead? = null)

/** The phone an app has to suit: its Android version, the processor kinds it runs, and the owner's languages, best first. */
data class Device(val sdk: Int, val abis: List<String>, val locales: List<String>) {
    /**
     * Everything that decides what a copy keeps, in one string a kept copy can be compared by,
     * led by the copy's format, so a copy made before the app kept more of each app is made anew.
     */
    val key: String get() = "$COPY_FORMAT;$sdk;${abis.joinToString(",")};${locales.joinToString(",")}"
}

/** Counted up whenever the kept copy holds more of each app than before; see [Device.key]. */
private const val COPY_FORMAT = 2
