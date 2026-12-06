package io.github.xerootg.zunelauncher.sources.fdroid

/** Whether an app on the phone can be updated from the catalogue. */
enum class UpdateCheck {
    /** The catalogue has nothing newer, or the app is not on the phone. */
    None,
    Available,

    /** The catalogue has a newer version, but signed with a key the copy on the phone is not, so the system would refuse it. */
    Elsewhere,
}

/**
 * The update rule: the catalogue's version must be newer than the one on the phone, by version
 * code, and where the catalogue names the keys it is signed with ([offered]'s signers), the copy
 * on the phone must be signed with one of them ([installedSigners], SHA-256 fingerprints in any
 * case). A copy signed otherwise came from elsewhere, and only its own source can update it.
 */
fun updateCheck(offered: OfferedVersion?, installed: InstalledVersion?, installedSigners: List<String>): UpdateCheck {
    if (!isNewer(offered?.code, installed?.code)) return UpdateCheck.None
    val signers = offered!!.signers
    if (signers.isEmpty()) return UpdateCheck.Available
    return if (installedSigners.any { mine -> signers.any { it.equals(mine, ignoreCase = true) } }) UpdateCheck.Available else UpdateCheck.Elsewhere
}

/** One app on the phone with a newer version in the catalogue; [elsewhere] when the copy on the phone cannot take it. */
data class CatalogueUpdate(val entry: CatalogueEntry, val installed: InstalledVersion, val elsewhere: Boolean)

/**
 * Every app among [packages] (package names on the phone) that the catalogue [entries] have a
 * newer version of, by name, asking [installed] about each only when the catalogue knows it.
 */
fun findUpdates(entries: Map<String, CatalogueEntry>, packages: Collection<String>, installed: InstalledApps): List<CatalogueUpdate> =
    packages.distinct().mapNotNull { name ->
        val entry = entries[name] ?: return@mapNotNull null
        val onPhone = installed.version(name) ?: return@mapNotNull null
        // The signers are asked for only once there is something newer to weigh them against.
        if (!isNewer(entry.update?.code, onPhone.code)) return@mapNotNull null
        when (updateCheck(entry.update, onPhone, installed.signers(name))) {
            UpdateCheck.None -> null
            UpdateCheck.Available -> CatalogueUpdate(entry, onPhone, elsewhere = false)
            UpdateCheck.Elsewhere -> CatalogueUpdate(entry, onPhone, elsewhere = true)
        }
    }.sortedBy { it.entry.name.lowercase(java.util.Locale.ROOT) }
