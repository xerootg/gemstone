package io.github.xerootg.gemstone.backup

import io.github.xerootg.gemstone.automation.Automation
import io.github.xerootg.gemstone.automation.ChoiceStore
import io.github.xerootg.gemstone.automation.Chosen
import io.github.xerootg.gemstone.automation.webhooks.WebHookStore
import io.github.xerootg.gemstone.data.AppChoices
import io.github.xerootg.gemstone.data.Pin
import io.github.xerootg.gemstone.data.Prefs
import io.github.xerootg.gemstone.data.SettingValues
import io.github.xerootg.gemstone.data.StoredFiles
import io.github.xerootg.gemstone.earbuds.EarbudsKeys
import io.github.xerootg.gemstone.navigation.PlaceStore
import io.github.xerootg.gemstone.offline.OfflineSettings
import io.github.xerootg.gemstone.scrobbling.ScrobbleSettings
import io.github.xerootg.gemstone.sources.Account
import io.github.xerootg.gemstone.sources.AccountStore
import io.github.xerootg.gemstone.sources.ytmusic.MAY_HOLD_DATA
import io.github.xerootg.gemstone.sources.ytmusic.YtMusicAccount
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsBackupTest {
    private val passphrase = "correct horse battery staple".toCharArray()

    private val immich = Account("immich-1", Account.IMMICH, "https://pictures.example", "", "pictures")
    private val jellyfin = Account("jellyfin-1", Account.JELLYFIN, "https://media.example", "owner", "media")
    private val homeAssistant = Account("ha-1", Account.HOME_ASSISTANT, "https://home.example", "", "home")
    private val hooks = """[{"id":"h1","name":"porch","address":"https://hooks.example/porch?key=hooksecret1"}]"""
    private val tasks = """[{"id":"t1","name":"night","task":"Night"},{"id":"t2","name":"day","task":"Day"}]"""
    private val links = """[{"id":"l1","name":"door","address":"app://door?token=linktoken1"}]"""
    private val shortcutActions = """[{"id":"s1","name":"chat","appKey":"org.example/.Chat#0","appName":"chat","shortcutId":"chat-1"}]"""
    private val budAddress = "AA:BB:CC:DD:EE:FF"
    private val identity = ByteArray(16) { 1 }
    private val encryption = ByteArray(16) { 2 }
    private val feeds = """{"subscriptions":[{"url":"https://feeds.example/private?key=f"}],"plays":{"ep1":{"positionMs":1000}}}"""
    private val listens = """{"listens":[{"title":"song"}],"out":0}"""
    private val kept = """{"items":{"jellyfin-1:track:1":{"id":"jellyfin-1:track:1","title":"song","subtitle":"artist"}}}"""

    /** An install with something in every area the export carries. */
    private fun filled(packageName: String) = Install(packageName).apply {
        AccountStore(signIns, box).apply {
            save(immich, "immich-api-key")
            save(jellyfin, "jellyfin-token")
            save(homeAssistant, "ha-token")
        }
        signIns.put(WebHookStore.KEY, box.seal(hooks))
        signIns.put("${Automation.COMMANDS}tasker", box.seal(tasks))
        signIns.put("${Automation.COMMANDS}links", box.seal(links))
        signIns.put("${Automation.COMMANDS}shortcuts", box.seal(shortcutActions))
        ChoiceStore(signIns).toggle(homeAssistant.id, "scenes", Chosen("scene.evening", "evening"), true)
        signIns.put(YtMusicAccount.KEY, box.seal("yt-session"))
        signIns.map[MAY_HOLD_DATA] = true
        ScrobbleSettings(file(StoredFiles.SCROBBLING), signIns, box).apply {
            save(ScrobbleSettings.DEFAULT_ADDRESS, "listener", "lb-token")
            choose(ScrobbleSettings.PODCASTS, true)
        }
        EarbudsKeys(file(StoredFiles.EARBUDS_KEYS), box).save(budAddress, identity, encryption)
        PlaceStore(settings).add("home", "1 main street")
        settings.map.putAll(
            mapOf(
                SettingValues.KEY_THEME to SettingValues.THEME_DARK,
                SettingValues.KEY_ACCENT to 3,
                SettingValues.KEY_TILT to false,
                SettingValues.KEY_YT_MUSIC to true,
                "spokenSpeed" to 1.5f,
                Prefs.KEY_PINS to "app|org.example/.Main#0\nplace|p1\nshortcut|org.example/.Main#0|compose|compose",
                SettingValues.KEY_OWN_FONTS to true,
                AppChoices.KEY_NAMES to "org.example/.Main#0|mail",
                AppChoices.KEY_HIDDEN to "org.example/.Games#0",
                "${Prefs.ASKED}android.permission.READ_CONTACTS" to true,
                "${Prefs.REFUSED}android.permission.READ_CONTACTS" to true,
                "aLong" to 7L,
                "aSet" to setOf("one", "two"),
            ),
        )
        OfflineSettings(file(StoredFiles.OFFLINE)).chooseMobileData(true)
        file(StoredFiles.RATINGS).put("local:track:5", "like")
        setText(FileAreas.PODCASTS, feeds)
        setText(FileAreas.KEPT, kept)
    }

    /** Another install that already has its own setup, some of it in the same places. */
    private fun used(packageName: String) = Install(packageName).apply {
        AccountStore(signIns, box).save(Account("old-1", Account.SUBSONIC, "https://old.example", "me", "old"), "old-password")
        settings.map[SettingValues.KEY_THEME] = SettingValues.THEME_LIGHT
        settings.map["${Prefs.ASKED}android.permission.POST_NOTIFICATIONS"] = true
        settings.map["${Prefs.REFUSED}android.permission.POST_NOTIFICATIONS"] = true
        signIns.map[MAY_HOLD_DATA] = true
        setText(FileAreas.LISTENS, """{"listens":[{"title":"other"}],"out":0}""")
    }

    private fun move(from: Install, to: Install) {
        val file = from.backup.export(passphrase, FastKdf).bytes
        val restore = to.backup.open(file, passphrase) as Restore.Ready
        to.backup.stage(restore.snapshot)
        to.backup.applyStaged()
    }

    @Test
    fun `every area comes across into an install with another application id, secrets sealed by its own key store`() {
        val old = filled("io.github.xerootg.gemstone")
        val new = used("org.example.renamed")
        move(old, new)
        assertEveryAreaArrived(new, old.settings.map)

        // Sealed again on the way in: the old install's key opens none of it.
        assertNull(old.box.open(new.signIns.get(AccountStore.SECRET + immich.id)!!))
    }

    @Test
    fun `an export made before the project was renamed imports in full, every area`() {
        // Made by the export as it stood under the old application id, from the same filled
        // install as above, with this passphrase and the fast key recipe.
        val file = javaClass.getResourceAsStream("/backup/before-rename.bin")!!.use { it.readBytes() }
        val new = used("io.github.xerootg.gemstone")
        val restore = new.backup.open(file, "fixture passphrase".toCharArray()) as Restore.Ready
        assertEquals(SettingAreas.map { it.file }.toSet(), restore.snapshot.settings.keys)
        new.backup.stage(restore.snapshot)
        assertEquals(Applied.Done, new.backup.applyStaged())

        // A place's id is new each time one is added, so the places are compared by name below.
        val reference = filled("reference").settings.map
        assertEveryAreaArrived(new, reference + (PlaceStore.KEY to new.settings.map.getValue(PlaceStore.KEY)))
    }

    /** That [new] holds everything [filled] puts in every area, with [settings] as the old install's plain settings. */
    private fun assertEveryAreaArrived(new: Install, settings: Map<String, Any>) {
        val accounts = AccountStore(new.signIns, new.box)
        assertEquals(listOf(immich, jellyfin, homeAssistant), accounts.accounts.value)
        assertEquals("immich-api-key", accounts.secret(immich.id))
        assertEquals("jellyfin-token", accounts.secret(jellyfin.id))
        assertEquals("ha-token", accounts.secret(homeAssistant.id))
        assertNull("replaced, not merged", accounts.secret("old-1"))
        assertEquals(hooks, new.box.open(new.signIns.get(WebHookStore.KEY)!!))
        assertEquals(tasks, new.box.open(new.signIns.get("${Automation.COMMANDS}tasker")!!))
        assertEquals(links, new.box.open(new.signIns.get("${Automation.COMMANDS}links")!!))
        assertEquals(shortcutActions, new.box.open(new.signIns.get("${Automation.COMMANDS}shortcuts")!!))
        assertEquals(listOf(Chosen("scene.evening", "evening")), ChoiceStore(new.signIns).chosen(homeAssistant.id, "scenes"))
        assertEquals("yt-session", new.box.open(new.signIns.get(YtMusicAccount.KEY)!!))
        val scrobbling = ScrobbleSettings(new.file(StoredFiles.SCROBBLING), new.signIns, new.box)
        assertEquals("lb-token", scrobbling.token())
        assertEquals("listener", scrobbling.signedIn.value?.user)
        assertTrue(scrobbling.isOn(ScrobbleSettings.PODCASTS))
        val buds = EarbudsKeys(new.file(StoredFiles.EARBUDS_KEYS), new.box).keys(budAddress)
        assertArrayEquals(identity, buds?.identity)
        assertArrayEquals(encryption, buds?.encryption)
        assertEquals(listOf("home"), PlaceStore(new.settings).places.value.map { it.name })
        assertTrue(OfflineSettings(new.file(StoredFiles.OFFLINE)).mobileData.value)
        assertEquals("like", new.file(StoredFiles.RATINGS).get("local:track:5"))
        assertEquals(feeds, new.text(FileAreas.PODCASTS))
        assertEquals(kept, new.text(FileAreas.KEPT))
        assertNull("replaced, not merged", new.text(FileAreas.LISTENS))

        // Every plain setting comes across with its type; this install's own marks stay its own.
        val expected = settings.filterKeys { !it.startsWith(Prefs.ASKED) && !it.startsWith(Prefs.REFUSED) } +
            ("${Prefs.ASKED}android.permission.POST_NOTIFICATIONS" to true) +
            ("${Prefs.REFUSED}android.permission.POST_NOTIFICATIONS" to true)
        assertEquals(expected, new.settings.map)
        assertEquals(true, new.signIns.map[MAY_HOLD_DATA])
        assertFalse(new.backup.hasStaged())
    }

    @Test
    fun `nothing in the file names the app, and no secret is readable in it`() {
        val old = filled("io.github.xerootg.gemstone")
        val file = String(old.backup.export(passphrase, FastKdf).bytes, Charsets.ISO_8859_1)
        for (plain in listOf("io.github.xerootg", "gemstone", "immich-api-key", "lb-token", "yt-session", "pictures.example", "feeds.example")) {
            assertFalse(plain, file.contains(plain))
        }
    }

    @Test
    fun `the import waiting holds every secret sealed, never opened`() {
        val old = filled("a")
        val new = Install("b")
        val restore = new.backup.open(old.backup.export(passphrase, FastKdf).bytes, passphrase) as Restore.Ready
        new.backup.stage(restore.snapshot)
        val waiting = new.staged.map.values.single()
        for (plain in listOf("immich-api-key", "jellyfin-token", "ha-token", "lb-token", "yt-session", "hooksecret1", "linktoken1")) {
            assertFalse(plain, waiting.contains(plain))
        }
        assertTrue("nothing applied before the restart", new.signIns.map.isEmpty())
    }

    @Test
    fun `a wrong passphrase changes nothing`() {
        val file = filled("a").backup.export(passphrase, FastKdf).bytes
        val new = used("b")
        val before = new.everything()
        assertEquals(Restore.WrongOrDamaged, new.backup.open(file, "not the passphrase".toCharArray()))
        assertEquals(before, new.everything())
    }

    @Test
    fun `a tampered header or payload is refused and changes nothing`() {
        val file = filled("a").backup.export(passphrase, FastKdf).bytes
        val new = used("b")
        val before = new.everything()
        val text = String(file, Charsets.ISO_8859_1)

        // A header still well formed, asking for one more pass: a different key, so it does not open.
        val passes = text.replace("\"iterations\":1", "\"iterations\":2").toByteArray(Charsets.ISO_8859_1)
        assertEquals(file.size, passes.size)
        assertEquals(Restore.WrongOrDamaged, new.backup.open(passes, passphrase))

        // One character of the nonce changed: the header is bound to the payload, so it does not open.
        val nonceAt = text.indexOf("\"nonce\":\"") + 9
        val nonce = file.copyOf().also { it[nonceAt] = if (it[nonceAt] == 'A'.code.toByte()) 'B'.code.toByte() else 'A'.code.toByte() }
        assertEquals(Restore.WrongOrDamaged, new.backup.open(nonce, passphrase))

        val payload = file.copyOf().also { it[it.size - 20] = (it[it.size - 20].toInt() xor 1).toByte() }
        assertEquals(Restore.WrongOrDamaged, new.backup.open(payload, passphrase))

        val cut = file.copyOf(file.size - 1)
        assertEquals(Restore.WrongOrDamaged, new.backup.open(cut, passphrase))
        assertEquals(before, new.everything())
    }

    @Test
    fun `a file from a newer format is refused, and anything else is not a settings file`() {
        val file = filled("a").backup.export(passphrase, FastKdf).bytes
        val new = Install("b")
        val newer = file.copyOf().also { it[8] = (BackupFile.VERSION + 1).toByte() }
        assertEquals(Restore.Newer, new.backup.open(newer, passphrase))
        assertEquals(Restore.NotSettings, new.backup.open("PK\u0003\u0004 not ours".toByteArray(), passphrase))
        assertEquals(Restore.NotSettings, new.backup.open(ByteArray(0), passphrase))
        assertTrue(new.everything() == Install("c").everything())
    }

    @Test
    fun `a sealed value this phone cannot open is left out and counted`() {
        val old = filled("a")
        old.signIns.put(AccountStore.SECRET + immich.id, InstallBox().seal("from a reset key store"))
        val exported = old.backup.export(passphrase, FastKdf)
        assertEquals(1, exported.leftOut)
        val new = Install("b")
        move(old, new)
        assertNull(AccountStore(new.signIns, new.box).secret(immich.id))
        assertEquals("jellyfin-token", AccountStore(new.signIns, new.box).secret(jellyfin.id))
    }

    @Test
    fun `the summary counts each area and shows no secret or address`() {
        val old = filled("a")
        val restore = Install("b").backup.open(old.backup.export(passphrase, FastKdf).bytes, passphrase) as Restore.Ready
        val lines = BackupSummary.of(restore.snapshot)
        assertEquals("3 servers signed in: immich, jellyfin, home assistant", lines[0])
        assertEquals("automation: 1 web hook, 2 tasker tasks, 1 app shortcut, 1 link, 1 chosen scene or lock", lines[1])
        assertEquals("youtube music: on, signed in", lines[2])
        assertEquals("listenbrainz: signed in, 0 listens waiting", lines[3])
        assertEquals("1 saved place", lines[4])
        assertEquals("3 pins, 1 renamed app, 1 hidden app", lines[5])
        assertEquals("1 podcast, 1 place in an episode", lines[6])
        assertEquals("1 rating of the phone's songs, matching only on the phone they came from", lines[7])
        assertEquals("1 item kept offline, downloaded again", lines[8])
        assertEquals("1 set of earbuds' keys", lines[9])
        assertEquals("google keep: not signed in", lines[10])
        // No Vikunja account was set up, so none is mentioned.
        assertEquals("theme, accent and every other choice", lines[11])
        val all = lines.joinToString("\n")
        for (secret in listOf("immich-api-key", "lb-token", "yt-session", "example", "porch", "night", "mail")) {
            assertFalse(secret, all.contains(secret))
        }
    }

    @Test
    fun `an import waiting that cannot be read is dropped without touching anything`() {
        val new = used("b")
        new.staged.write("restore.json", "{ not json")
        val before = new.everything()
        assertEquals(Applied.Dropped, new.backup.applyStaged())
        assertFalse(new.backup.hasStaged())
        assertNotNull(new.settings.map[SettingValues.KEY_THEME])
        assertEquals((before as List<*>).take(2), (new.everything() as List<*>).take(2))
    }

    @Test
    fun `a payload that opens but holds a kind of value this version does not know is from a newer one`() {
        val new = used("b")
        val before = new.everything()
        val later = BackupFile.seal(
            """{"settings":{"zune":{"theme":{"type":"colour","value":"#fff"}}}}""".toByteArray(),
            passphrase,
            FastKdf,
        )
        assertEquals(Restore.Newer, new.backup.open(later, passphrase))
        assertEquals(before, new.everything())
    }

    @Test
    fun `an import is applied once and says so, then nothing waits`() {
        val new = Install("b")
        val restore = new.backup.open(filled("a").backup.export(passphrase, FastKdf).bytes, passphrase) as Restore.Ready
        new.backup.stage(restore.snapshot)
        assertEquals(Applied.Done, new.backup.applyStaged())
        assertTrue(new.staged.map.isEmpty())
        assertNull(new.backup.applyStaged())
    }

    @Test
    fun `work that follows an import runs with everything written and the import still waiting`() {
        val new = Install("b")
        val restore = new.backup.open(filled("a").backup.export(passphrase, FastKdf).bytes, passphrase) as Restore.Ready
        new.backup.stage(restore.snapshot)
        // A start that ends inside it leaves the import to be written again, and the work run again.
        assertTrue(runCatching { new.backup.applyStaged { error("process ended") } }.isFailure)
        var seen: Pair<Boolean, Any?>? = null
        assertEquals(Applied.Done, new.backup.applyStaged { seen = new.backup.hasStaged() to new.settings.map[Prefs.KEY_PINS] })
        assertEquals(true, seen?.first)
        assertTrue((seen?.second as String).contains("shortcut|org.example/.Main#0"))
        assertFalse(new.backup.hasStaged())
    }

    @Test
    fun `an import that cannot be written is tried at three starts, then dropped`() {
        val old = filled("a")
        val new = Install("b")
        val stuck = object : SettingFile {
            override fun read(): Map<String, *> = emptyMap<String, Any>()
            override fun replace(values: Map<String, Any>) = error("refused")
        }
        val backup = SettingsBackup(new.files + (StoredFiles.SETTINGS to stuck), emptyMap(), new.box, new.staged)
        val restore = backup.open(old.backup.export(passphrase, FastKdf).bytes, passphrase) as Restore.Ready
        backup.stage(restore.snapshot)
        repeat(3) { start ->
            assertTrue("start ${start + 1} throws", runCatching { backup.applyStaged() }.isFailure)
            assertTrue(backup.hasStaged())
        }
        assertEquals(Applied.Dropped, backup.applyStaged())
        assertFalse(backup.hasStaged())
        assertTrue(new.staged.map.isEmpty())
    }

    @Test
    fun `a sign-in carried in plain instead of as a secret is refused, so it never lands unsealed`() {
        val new = Install("b")
        val plain = BackupFile.seal(
            """{"settings":{"${StoredFiles.SIGN_INS}":{"${AccountStore.SECRET}x":{"type":"text","value":"key"}}}}""".toByteArray(),
            passphrase,
            FastKdf,
        )
        assertEquals(Restore.WrongOrDamaged, new.backup.open(plain, passphrase))
    }

    @Test
    fun `the own fonts choice comes across, and the confirm says to pick the files again only when it is on`() {
        val old = filled("a")
        val new = Install("b")
        val restore = new.backup.open(old.backup.export(passphrase, FastKdf).bytes, passphrase) as Restore.Ready
        assertTrue(BackupSummary.ownFonts(restore.snapshot))
        new.backup.stage(restore.snapshot)
        new.backup.applyStaged()
        assertEquals(true, new.settings.map[SettingValues.KEY_OWN_FONTS])

        old.settings.map[SettingValues.KEY_OWN_FONTS] = false
        val off = Install("c").backup.open(old.backup.export(passphrase, FastKdf).bytes, passphrase) as Restore.Ready
        assertFalse(BackupSummary.ownFonts(off.snapshot))
        assertFalse(BackupSummary.ownFonts(Snapshot()))
    }

    @Test
    fun `a pinned way to reach someone comes across with what finds its row again, and no row number`() {
        val pin = Pin.Method("ana-key", "Ana", "vnd.android.cursor.item/vnd.org.thoughtcrime.securesms.contact", "org.thoughtcrime.securesms", "Message +1 555 0100", "Signal")
        val old = Install("a").apply { settings.map[Prefs.KEY_PINS] = "app|org.example/.Main#0\n" + pin.encoded }
        val new = Install("b")
        move(old, new)
        val pins = (new.settings.map[Prefs.KEY_PINS] as String).split('\n').mapNotNull(Pin::decode)
        assertEquals(listOf(Pin.App("org.example/.Main#0"), pin), pins)
    }

    @Test
    fun `places pinned by a chosen way come across beside plain place pins, and those on navigation too`() {
        val transit = Pin.PlaceWay("p1", "transit", "com.google.android.apps.maps", "work", "Maps")
        val bus = Pin.PlaceWay("p1", "open", "org.onebusaway.android", "work", "OneBusAway")
        val old = Install("a").apply {
            settings.map[Prefs.KEY_PINS] = listOf("place|p1", transit.encoded, bus.encoded).joinToString("\n")
            settings.map[PlaceStore.KEY_QUICK_WAYS] = bus.encoded
        }
        val new = Install("b")
        move(old, new)
        val pins = (new.settings.map[Prefs.KEY_PINS] as String).split('\n').mapNotNull(Pin::decode)
        assertEquals(listOf(Pin.Place("p1"), transit, bus), pins)
        assertEquals(listOf(bus), PlaceStore(new.settings).quickWays.value)
    }

    @Test
    fun `an export with only plain place pins imports unchanged`() {
        val old = Install("a").apply { settings.map[Prefs.KEY_PINS] = "app|org.example/.Main#0\nplace|p1\nplace|p2" }
        val new = Install("b")
        move(old, new)
        assertEquals("app|org.example/.Main#0\nplace|p1\nplace|p2", new.settings.map[Prefs.KEY_PINS])
        val pins = (new.settings.map[Prefs.KEY_PINS] as String).split('\n').mapNotNull(Pin::decode)
        assertEquals(listOf(Pin.App("org.example/.Main#0"), Pin.Place("p1"), Pin.Place("p2")), pins)
        assertEquals(emptyList<Pin.PlaceWay>(), PlaceStore(new.settings).quickWays.value)
    }

    @Test
    fun `shortcuts on home and chosen as actions are counted for the line on pinning them again`() {
        val old = filled("a")
        val restore = Install("b").backup.open(old.backup.export(passphrase, FastKdf).bytes, passphrase) as Restore.Ready
        assertEquals(2, BackupSummary.shortcuts(restore.snapshot))
        assertEquals(0, BackupSummary.shortcuts(Snapshot()))
    }

    @Test
    fun `a new import gets every start again, whatever an earlier one used up`() {
        val old = filled("a")
        val new = Install("b")
        var refuse = true
        val flaky = object : SettingFile {
            val map = mutableMapOf<String, Any>()
            override fun read(): Map<String, *> = map.toMap()
            override fun replace(values: Map<String, Any>) {
                if (refuse) error("refused")
                map.clear()
                map.putAll(values)
            }
        }
        val backup = SettingsBackup(new.files + (StoredFiles.SETTINGS to flaky), emptyMap(), new.box, new.staged)
        val restore = backup.open(old.backup.export(passphrase, FastKdf).bytes, passphrase) as Restore.Ready
        backup.stage(restore.snapshot)
        repeat(2) { assertTrue(runCatching { backup.applyStaged() }.isFailure) }
        // Staged again: three starts again, so two more failures still leave it waiting.
        backup.stage(restore.snapshot)
        repeat(2) { assertTrue(runCatching { backup.applyStaged() }.isFailure) }
        assertTrue(backup.hasStaged())
        refuse = false
        assertEquals(Applied.Done, backup.applyStaged())
        assertEquals(SettingValues.THEME_DARK, flaky.map[SettingValues.KEY_THEME])
    }

    @Test
    fun `listens waiting never sit beside an account they were not made for when a start stops part way`() {
        val old = filled("a").apply { setText(FileAreas.LISTENS, listens) }
        val new = used("b")
        val stuck = object : SettingFile {
            override fun read(): Map<String, *> = new.signIns.read()
            override fun replace(values: Map<String, Any>) = error("refused")
        }
        val backup = SettingsBackup(
            new.files + (StoredFiles.SIGN_INS to stuck),
            new.texts,
            new.box,
            new.staged,
        )
        val restore = backup.open(old.backup.export(passphrase, FastKdf).bytes, passphrase) as Restore.Ready
        backup.stage(restore.snapshot)
        assertTrue(runCatching { backup.applyStaged() }.isFailure)
        // The old sign-in is still here, and neither its own listens nor the imported ones wait beside it.
        assertEquals("old-password", AccountStore(new.signIns, new.box).secret("old-1"))
        assertNull(new.text(FileAreas.LISTENS))

        // A start that gets through writes them after the sign-ins.
        val whole = Install("c")
        whole.backup.stage(restore.snapshot)
        whole.backup.applyStaged()
        assertEquals(listens, whole.text(FileAreas.LISTENS))
    }

    @Test
    fun `a listenbrainz account carried in plain with its token in it is refused, one signed out is not`() {
        val new = Install("b")
        fun withAccount(json: String) = BackupFile.seal(
            """{"settings":{"${StoredFiles.SIGN_INS}":{"${ScrobbleSettings.ACCOUNT}":{"type":"text","value":${kotlinx.serialization.json.JsonPrimitive(json)}}}}}""".toByteArray(),
            passphrase,
            FastKdf,
        )
        val token = ScrobbleSettings.TOKEN_FIELD
        assertEquals(Restore.WrongOrDamaged, new.backup.open(withAccount("""{"user":"listener","$token":"plain-token"}"""), passphrase))
        assertEquals(Restore.WrongOrDamaged, new.backup.open(withAccount("not an object"), passphrase))
        assertTrue(new.backup.open(withAccount("""{"user":"listener"}"""), passphrase) is Restore.Ready)
    }

    @Test
    fun `a value carried with some other field opened than the one sealed under its key is refused in every area`() {
        val areas = SettingAreas.flatMap { area -> area.sealedFields.map { (key, field) -> Triple(area.file, key, field) } }
        assertTrue(areas.isNotEmpty())
        for ((file, key, field) in areas) {
            fun carrying(value: Stored) = BackupFile.seal(
                kotlinx.serialization.json.Json.encodeToString(Snapshot.serializer(), Snapshot(mapOf(file to mapOf(key to value)))).toByteArray(),
                passphrase,
                FastKdf,
            )
            val new = used("b")
            val before = new.everything()
            val crafted = listOf(
                // Another field named: staging would seal that one and write the real one in plain.
                Stored.SecretIn("""{"$field":"plain-secret"}""", "unused"),
                Stored.SecretIn("""{"user":"listener","$field":"plain-secret"}""", "user"),
                // The right field, but not as text: it could not be sealed as one.
                Stored.SecretIn("""{"$field":{"inner":"plain-secret"}}""", field),
                Stored.SecretIn("not an object", field),
            )
            for (value in crafted) {
                val restore = new.backup.open(carrying(value), passphrase)
                assertEquals("$file/$key $value", Restore.WrongOrDamaged, restore)
            }
            assertEquals(before, new.everything())
            // The field it should name, as text, still comes through and is sealed on the way in.
            val good = new.backup.open(carrying(Stored.SecretIn("""{"$field":"plain-secret"}""", field)), passphrase)
            assertTrue(good is Restore.Ready)
            new.backup.stage((good as Restore.Ready).snapshot)
            new.backup.applyStaged()
            assertFalse(new.file(file).map[key].toString().contains("plain-secret"))
        }
    }

    @Test
    fun `a secret under a key that is never sealed is refused`() {
        val new = used("b")
        val before = new.everything()
        for (value in listOf(Stored.Secret("ciphertext"), Stored.SecretIn("""{"token":"plain-secret"}""", "token"))) {
            val crafted = BackupFile.seal(
                kotlinx.serialization.json.Json.encodeToString(
                    Snapshot.serializer(),
                    Snapshot(mapOf(StoredFiles.SETTINGS to mapOf(Prefs.KEY_PINS to value))),
                ).toByteArray(),
                passphrase,
                FastKdf,
            )
            assertEquals("$value", Restore.WrongOrDamaged, new.backup.open(crafted, passphrase))
        }
        assertEquals(before, new.everything())
    }

    @Test
    fun `a server whose sign-in stayed out is counted apart`() {
        val old = filled("a")
        old.signIns.put(AccountStore.SECRET + immich.id, InstallBox().seal("from a reset key store"))
        val restore = Install("b").backup.open(old.backup.export(passphrase, FastKdf).bytes, passphrase) as Restore.Ready
        assertEquals("2 servers signed in: jellyfin, home assistant, 1 server without its sign-in", BackupSummary.of(restore.snapshot)[0])
    }
}
