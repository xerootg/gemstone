package io.github.xerootg.zunelauncher.sources.fdroid

/**
 * F-Droid's official repository: where its catalogue and apps are read from, and the one
 * certificate its catalogue must be signed with. The catalogue is believed only once its signed
 * entry checks out against [FINGERPRINT], which is pinned here rather than learnt from the
 * repository, so a server or network in the middle cannot hand over a catalogue of its own.
 */
object FdroidRepo {
    const val ADDRESS = "https://f-droid.org/repo"

    /** The signed entry: names the current index and its SHA-256. */
    const val ENTRY = "$ADDRESS/entry.jar"

    /** The file inside [ENTRY] that its signature covers. */
    const val ENTRY_FILE = "entry.json"

    /** SHA-256 of the repository's signing certificate, lower-case hex. */
    const val FINGERPRINT = "43238d512c1e5eb2d6569f4a3afbf5523418b82e0a3ed1552770abb9a9c9ccab"

    /** The full address of a file the index names by its path from the repository's root. */
    fun address(path: String): String = ADDRESS + if (path.startsWith("/")) path else "/$path"
}
