package io.github.xerootg.zunelauncher.sources.fdroid

import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import io.github.xerootg.zunelauncher.sources.plainText
import java.io.Reader
import java.util.Locale

/**
 * Reads F-Droid's index (format version 2) as a stream, one app at a time, never holding the
 * whole index: each app is handed to [found] as soon as it has been read and is then let go.
 * Only what the pages show is kept, in the owner's language where the index has it, and of each
 * app's versions only the newest that suits [device] and is not a beta. Where an app names the key
 * it is preferably signed with, the newest such version is kept even if one signed otherwise is
 * newer, so an update offered is one the copies installed from this catalogue can take.
 *
 * Gives back the head, made of the repository's own part, which the index may put before or after
 * the apps. Anything malformed throws, and the copy being made is then thrown away whole.
 */
class IndexParser(val device: Device) {
    fun parse(input: Reader, found: (CatalogueApp) -> Unit): CatalogueHead {
        var head = CatalogueHead(0)
        JsonReader(input).use { json ->
            json.obj { name ->
                when (name) {
                    "repo" -> head = repo(json)
                    "packages" -> json.obj { id -> found(app(json, id)) }
                    else -> json.skipValue()
                }
            }
        }
        return head
    }

    private fun repo(json: JsonReader): CatalogueHead {
        var timestamp = 0L
        val categories = LinkedHashMap<String, String>()
        val warnings = LinkedHashMap<String, WarningName>()
        json.obj { name ->
            when (name) {
                "timestamp" -> timestamp = json.nextLong()
                "categories" -> json.obj { id ->
                    var title = id
                    json.obj { field -> if (field == "name") title = pick(localized(json)) ?: id else json.skipValue() }
                    categories[id] = title
                }
                "antiFeatures" -> json.obj { id ->
                    var title = id
                    var description = ""
                    json.obj { field ->
                        when (field) {
                            "name" -> title = pick(localized(json)) ?: id
                            "description" -> description = pick(localized(json)).orEmpty()
                            else -> json.skipValue()
                        }
                    }
                    warnings[id] = WarningName(title, description)
                }
                else -> json.skipValue()
            }
        }
        return CatalogueHead(timestamp, categories, warnings)
    }

    private fun app(json: JsonReader, id: String): CatalogueApp {
        var app = CatalogueApp(id, id)
        var preferred: String? = null
        // The suitable versions of this one app, held only until it is read, since the preferred
        // key may come after them.
        val candidates = ArrayList<Signed>()
        json.obj { name ->
            when (name) {
                "metadata" -> app = metadata(json, id) { preferred = it }
                "versions" -> json.obj { _ -> version(json)?.let(candidates::add) }
                else -> json.skipValue()
            }
        }
        val signedAsPreferred = candidates.filter { candidate -> candidate.signers.any { it.equals(preferred, ignoreCase = true) } }
        val version = signedAsPreferred.ifEmpty { candidates }.maxByOrNull { it.version.code }?.version
        return app.copy(version = version)
    }

    private fun metadata(json: JsonReader, id: String, preferredSigner: (String) -> Unit): CatalogueApp {
        var app = CatalogueApp(id, id)
        json.obj { name ->
            app = when (name) {
                "preferredSigner" -> app.also { json.stringOrNull()?.let(preferredSigner) }
                "name" -> app.copy(name = pick(localized(json))?.trim()?.ifEmpty { null } ?: id)
                "summary" -> app.copy(summary = pick(localized(json))?.trim().orEmpty())
                "description" -> app.copy(description = pick(localized(json))?.let { plainText(it).take(DESCRIPTION_LIMIT) }.orEmpty())
                "icon" -> app.copy(icon = pick(localizedFiles(json)))
                "added" -> app.copy(added = json.nextLong())
                "lastUpdated" -> app.copy(updated = json.nextLong())
                "categories" -> app.copy(categories = strings(json))
                "license" -> app.copy(license = json.stringOrNull())
                "authorName" -> app.copy(author = json.stringOrNull())
                "screenshots" -> app.copy(screenshots = phoneScreenshots(json))
                "sourceCode" -> app.copy(sourceCode = json.stringOrNull()?.trim()?.ifEmpty { null })
                else -> app.also { json.skipValue() }
            }
        }
        return app
    }

    // One version, or null when it does not suit this phone, is a beta, or lacks its file.
    private fun version(json: JsonReader): Signed? {
        var file: Triple<String, String, Long>? = null
        var versionName = ""
        var code = -1L
        var minSdk = 1
        var maxSdk = Int.MAX_VALUE
        var targetSdk: Int? = null
        var native = emptyList<String>()
        val permissions = ArrayList<String>()
        val warnings = ArrayList<Warning>()
        var beta = false
        var signers = emptyList<String>()
        json.obj { name ->
            when (name) {
                "file" -> file = fileOf(json)
                "manifest" -> json.obj { field ->
                    when (field) {
                        "versionName" -> versionName = json.stringOrNull().orEmpty()
                        "versionCode" -> code = json.nextLong()
                        "usesSdk" -> json.obj { sdk ->
                            when (sdk) {
                                "minSdkVersion" -> minSdk = json.nextInt()
                                "targetSdkVersion" -> targetSdk = json.nextInt()
                                else -> json.skipValue()
                            }
                        }
                        "maxSdkVersion" -> maxSdk = json.nextInt()
                        "nativecode" -> native = strings(json)
                        "usesPermission", "usesPermissionSdk23" -> permissions += permissions(json)
                        "signer" -> json.obj { field -> if (field == "sha256") signers = strings(json) else json.skipValue() }
                        else -> json.skipValue()
                    }
                }
                "antiFeatures" -> json.obj { id -> warnings += Warning(id, pick(localized(json))?.trim()?.ifEmpty { null }) }
                "releaseChannels" -> beta = strings(json).isNotEmpty()
                else -> json.skipValue()
            }
        }
        val (path, sha256, size) = file ?: return null
        val suits = device.sdk in minSdk..maxSdk && (native.isEmpty() || native.any { it in device.abis }) &&
            targetSdk?.let(::refusedAsTooOld) != true
        if (!suits || beta || code < 0) return null
        val prints = signers.map { it.lowercase(Locale.ROOT) }
        return Signed(CatalogueVersion(versionName, code, path, sha256, size, permissions.distinct(), warnings, prints), prints)
    }

    // A version with the fingerprints of the keys its APK is signed with.
    private class Signed(val version: CatalogueVersion, val signers: List<String>)

    // Android 14 refuses to install an app made for a version older than Android 6, and Android
    // 15 and later one made for a version older than Android 7. A version whose target the index
    // leaves out is offered, and the installer has the last word.
    private fun refusedAsTooOld(targetSdk: Int) = when {
        device.sdk >= ANDROID_15 -> targetSdk < ANDROID_7
        device.sdk >= ANDROID_14 -> targetSdk < ANDROID_6
        else -> false
    }

    private fun fileOf(json: JsonReader): Triple<String, String, Long>? {
        var path: String? = null
        var sha256: String? = null
        var size = -1L
        json.obj { name ->
            when (name) {
                "name" -> path = json.stringOrNull()
                "sha256" -> sha256 = json.stringOrNull()
                "size" -> size = json.nextLong()
                else -> json.skipValue()
            }
        }
        return if (path != null && sha256 != null && size >= 0) Triple(path!!, sha256!!, size) else null
    }

    // The permissions that apply on this phone: one limited to older versions of Android than it runs does not.
    private fun permissions(json: JsonReader): List<String> {
        val names = ArrayList<String>()
        json.array {
            var name: String? = null
            var max = Int.MAX_VALUE
            json.obj { field ->
                when (field) {
                    "name" -> name = json.stringOrNull()
                    "maxSdkVersion" -> max = json.nextInt()
                    else -> json.skipValue()
                }
            }
            name?.takeIf { device.sdk <= max }?.let(names::add)
        }
        return names
    }

    private fun phoneScreenshots(json: JsonReader): List<String> {
        var shots = emptyList<String>()
        json.obj { kind ->
            if (kind != "phone") return@obj json.skipValue()
            val byLocale = LinkedHashMap<String, List<String>>()
            json.obj { locale ->
                val paths = ArrayList<String>()
                json.array { fileOf(json)?.let { paths += it.first } }
                byLocale[locale] = paths
            }
            shots = pick(byLocale).orEmpty()
        }
        return shots
    }

    private fun localized(json: JsonReader): Map<String, String> {
        val texts = LinkedHashMap<String, String>()
        json.obj { locale -> json.stringOrNull()?.let { texts[locale] = it } }
        return texts
    }

    private fun localizedFiles(json: JsonReader): Map<String, String> {
        val files = LinkedHashMap<String, String>()
        json.obj { locale -> fileOf(json)?.let { files[locale] = it.first } }
        return files
    }

    private fun strings(json: JsonReader): List<String> {
        val list = ArrayList<String>()
        json.array { json.stringOrNull()?.let(list::add) }
        return list
    }

    private fun <T> pick(byLocale: Map<String, T>): T? = pickLocale(byLocale, device.locales)

    companion object {
        /** The most of a description kept, in characters; more is cut, so one cannot swell the copy. */
        const val DESCRIPTION_LIMIT = 8000

        private const val ANDROID_15 = 35
        private const val ANDROID_14 = 34
        private const val ANDROID_7 = 24
        private const val ANDROID_6 = 23
    }
}

/**
 * The text for the first of [wanted] (language tags such as "de-AT", best first) that [byLocale]
 * has: the exact tag, else the same language in any region, then English, then whatever there is.
 */
fun <T> pickLocale(byLocale: Map<String, T>, wanted: List<String>): T? {
    if (byLocale.isEmpty()) return null
    for (tag in wanted + FALLBACK) {
        byLocale[tag]?.let { return it }
        val language = tag.substringBefore('-')
        byLocale.entries.firstOrNull { it.key.substringBefore('-').equals(language, ignoreCase = true) }?.let { return it.value }
    }
    return byLocale.values.first()
}

private val FALLBACK = listOf("en-US", "en")

private inline fun JsonReader.obj(each: (String) -> Unit) {
    if (peek() == JsonToken.NULL) return nextNull()
    beginObject()
    while (hasNext()) each(nextName())
    endObject()
}

private inline fun JsonReader.array(each: () -> Unit) {
    if (peek() == JsonToken.NULL) return nextNull()
    beginArray()
    while (hasNext()) each()
    endArray()
}

private fun JsonReader.stringOrNull(): String? = if (peek() == JsonToken.NULL) null.also { nextNull() } else nextString()
