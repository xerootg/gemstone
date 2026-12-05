package io.github.xerootg.zunelauncher.sources.fdroid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IndexParserTest {
    private val parsed = FdroidCanned.parse()
    private val head = parsed.first
    private val apps = parsed.second.associateBy { it.id }
    private val notes = apps.getValue("org.example.notes")

    @Test
    fun everyAppIsReadAndTheRepositoryPartTooWhereverItComes() {
        assertEquals(setOf("org.example.notes", "org.example.armonly", "org.example.calculator"), apps.keys)
        assertEquals(1710000000001L, head.timestamp)
        assertEquals("Schreiben", head.categories["Writing"])
        assertEquals("Tracking", head.warnings.getValue("Tracking").name)
    }

    @Test
    fun textsComeInTheOwnersLanguageWhereThereIsOne() {
        assertEquals("Beispiel-Notizen", notes.name)
        assertEquals("Dinge aufschreiben", notes.summary)
        // No German description: English stands in.
        assertEquals("Notes that stay on the phone.\n\nNo account & no cloud.", notes.description)
    }

    @Test
    fun englishStandsInForALanguageNotThere() {
        val (_, others) = FdroidCanned.parse(FdroidCanned.phone.copy(locales = listOf("fr-FR")))
        assertEquals("Example Notes", others.first { it.id == "org.example.notes" }.name)
    }

    @Test
    fun metadataIsKept() {
        assertEquals("/org.example.notes/en-US/icon.png", notes.icon)
        assertEquals(listOf("Writing", "System"), notes.categories)
        assertEquals("GPL-3.0-or-later", notes.license)
        assertEquals("Example Notes Team", notes.author)
        assertEquals(1600000000000L, notes.added)
        assertEquals(1700000000000L, notes.updated)
        // Phone screenshots only.
        assertEquals(listOf("/org.example.notes/en-US/phoneScreenshots/1.png", "/org.example.notes/en-US/phoneScreenshots/2.png"), notes.screenshots)
    }

    @Test
    fun theVersionKeptIsTheNewestThatSuitsThePhoneAndIsNotABeta() {
        // 40 is a beta and 31 needs a newer Android than the phone's; 30 is newer than 20.
        val version = notes.version!!
        assertEquals(30L, version.code)
        assertEquals("3.0", version.name)
        assertEquals("/org.example.notes_30.apk", version.file)
        assertEquals("3030", version.sha256)
        assertEquals(3000L, version.size)
    }

    @Test
    fun permissionsForOlderAndroidVersionsAreLeftOut() {
        assertEquals(listOf("android.permission.INTERNET", "android.permission.CAMERA"), notes.version!!.permissions)
        val older = FdroidCanned.parse(FdroidCanned.phone.copy(sdk = 30)).second.first { it.id == "org.example.notes" }
        assertEquals(listOf("android.permission.INTERNET", "android.permission.WRITE_EXTERNAL_STORAGE", "android.permission.CAMERA"), older.version!!.permissions)
    }

    @Test
    fun warningsAreKeptWithTheAppsOwnReason() {
        assertEquals(listOf(Warning("Tracking", "Sends crash reports"), Warning("NonFreeNet", null)), notes.version!!.warnings)
    }

    @Test
    fun anAppForAnotherProcessorHasNoVersionForThisPhone() {
        assertNull(apps.getValue("org.example.armonly").version)
        val arm32 = FdroidCanned.parse(FdroidCanned.phone.copy(abis = listOf("armeabi-v7a"))).second.first { it.id == "org.example.armonly" }
        assertEquals(1L, arm32.version!!.code)
    }

    @Test
    fun anAppWithoutANameIsNamedByItsPackage() {
        val apps = ArrayList<CatalogueApp>()
        IndexParser(FdroidCanned.phone).parse("""{"packages":{"a.b":{"metadata":{"added":1},"versions":{}}}}""".reader()) { apps += it }
        assertEquals(listOf(CatalogueApp("a.b", "a.b", added = 1)), apps)
    }

    @Test
    fun localesFallBackByLanguageThenEnglishThenAnything() {
        val texts = mapOf("de-DE" to "de", "en-US" to "en", "fr" to "fr")
        assertEquals("de", pickLocale(texts, listOf("de-AT")))
        assertEquals("en", pickLocale(texts, listOf("ja")))
        assertEquals("fr", pickLocale(mapOf("fr" to "fr"), listOf("ja")))
        assertNull(pickLocale(emptyMap<String, String>(), listOf("ja")))
    }

    @Test
    fun theNewestVersionFromThePreferredSignerIsKeptEvenWhereAnotherIsNewer() {
        fun version(code: Int, signer: String) =
            """"$signer$code": {"file": {"name": "/a_${code}_$signer.apk", "sha256": "$signer$code", "size": 1},
              "manifest": {"versionCode": $code, "versionName": "$code", "signer": {"sha256": ["$signer"]}}}"""
        fun parse(metadata: String, versions: List<String>): CatalogueVersion? {
            val index = """{"packages": {"a": {"metadata": {$metadata}, "versions": {${versions.joinToString()}}}}}"""
            var found: CatalogueApp? = null
            IndexParser(FdroidCanned.phone).parse(index.reader()) { found = it }
            return found!!.version
        }
        val versions = listOf(version(3, "bb"), version(2, "aa"), version(2, "bb"))
        assertEquals("/a_2_aa.apk", parse(""""preferredSigner": "aa"""", versions)!!.file)
        // On a tie, too, the preferred one wins whichever comes first.
        assertEquals("/a_3_bb.apk", parse(""""preferredSigner": "bb"""", versions)!!.file)
        assertEquals("/a_2_aa.apk", parse(""""preferredSigner": "aa"""", listOf(version(2, "bb"), version(2, "aa")))!!.file)
        // Without a preferred signer, or with none of its versions suiting, the newest of all.
        assertEquals("/a_3_bb.apk", parse("", versions)!!.file)
        assertEquals("/a_3_bb.apk", parse(""""preferredSigner": "cc"""", versions)!!.file)
    }

    @Test
    fun anAppMadeForAndroidOlderThanSixIsNotOfferedFromAndroidFourteen() {
        val index = """{"packages": {"old": {"versions": {"1": {"file": {"name": "/old_1.apk", "sha256": "11", "size": 1},
            "manifest": {"versionCode": 1, "usesSdk": {"minSdkVersion": 9, "targetSdkVersion": 22}}}}}}}"""
        fun versionOn(sdk: Int): CatalogueVersion? {
            var found: CatalogueApp? = null
            IndexParser(FdroidCanned.phone.copy(sdk = sdk)).parse(index.reader()) { found = it }
            return found!!.version
        }
        assertNull(versionOn(34))
        assertEquals(1L, versionOn(33)!!.code)
    }

    @Test
    fun anAppMadeForAndroidSixIsNotOfferedFromAndroidFifteen() {
        val index = """{"packages": {"six": {"versions": {"1": {"file": {"name": "/six_1.apk", "sha256": "11", "size": 1},
            "manifest": {"versionCode": 1, "usesSdk": {"minSdkVersion": 9, "targetSdkVersion": 23}}}}}}}"""
        fun versionOn(sdk: Int): CatalogueVersion? {
            var found: CatalogueApp? = null
            IndexParser(FdroidCanned.phone.copy(sdk = sdk)).parse(index.reader()) { found = it }
            return found!!.version
        }
        assertNull(versionOn(35))
        assertEquals(1L, versionOn(34)!!.code)
    }
}
