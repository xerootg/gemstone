package io.github.xerootg.zunelauncher.earbuds

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.ParcelUuid
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.snapshotFlow
import androidx.core.content.ContextCompat
import io.github.xerootg.zunelauncher.data.Prefs
import io.github.xerootg.zunelauncher.earbuds.capod.Broadcast
import io.github.xerootg.zunelauncher.earbuds.capod.BudSetting
import io.github.xerootg.zunelauncher.earbuds.capod.EarbudModel
import io.github.xerootg.zunelauncher.earbuds.capod.ListeningMode
import io.github.xerootg.zunelauncher.earbuds.capod.Proximity
import io.github.xerootg.zunelauncher.earbuds.capod.ProximityKeys
import io.github.xerootg.zunelauncher.media.PlayState
import io.github.xerootg.zunelauncher.media.Playback
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * AirPods and Beats, while a supported set is the connected audio device (or was within the
 * last minute, while its case closes). It then listens, in the low-power mode and only for these
 * broadcasts, while the launcher is in front or pause-when-out has the launcher's own playback to
 * watch, and stops otherwise; with no such set connected nothing listens and nothing is shown.
 * What it hears stays in memory: the model's name is kept in plain, and the keys a set hands over
 * and the choices sent to it that it never reports only sealed in [keyStore]. It logs at debug
 * level only why it listens or not and what became of the keys, under [ScanTag] and [KeysTag]:
 * never an address, a key or the bytes of anything heard.
 */
class Earbuds(private val context: Context, private val playback: Playback, private val prefs: Prefs, private val keyStore: EarbudsKeys) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val main = Handler(Looper.getMainLooper())
    private val adapter: BluetoothAdapter? = context.getSystemService(BluetoothManager::class.java)?.adapter
    private val audio = context.getSystemService(AudioManager::class.java)
    private val power = context.getSystemService(PowerManager::class.java)

    /**
     * What has to be granted. From Android 12 the nearby devices permissions, the scan declared
     * as never used for location; before it, finding broadcasts needs location access.
     */
    val permissions: List<String> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    } else {
        listOf(Manifest.permission.ACCESS_FINE_LOCATION)
    }

    private val _access = MutableStateFlow(readAccess())
    val access: StateFlow<EarbudsAccess> = _access

    private val _connected = MutableStateFlow(false)

    /** Whether a supported set counts as connected; see [counted]. */
    val connected: StateFlow<Boolean> = _connected

    private val _present = MutableStateFlow(false)

    /** Whether a supported set is connected right now, not just within the last minute; noise control needs it. */
    val present: StateFlow<Boolean> = _present

    private val _broadcast = MutableStateFlow<Broadcast?>(null)

    /** What the connected set last said of itself, or null before it has been heard or while none is connected. */
    val broadcast: StateFlow<Broadcast?> = _broadcast

    private val _model = MutableStateFlow(prefs.earbudsModel?.let { name -> EarbudModel.entries.firstOrNull { it.name == name } })

    /** The set's model as last known, kept across starts; null until one has been heard. */
    val model: StateFlow<EarbudModel?> = _model

    /** The direct connection for the set's settings, opened by the earbuds page and by now playing. */
    val link = AapLink(scope, log = { Log.d(KeysTag, it) })

    private val _keysKept = MutableStateFlow(KeptKeys.None)

    /**
     * Which of the connected set's keys are kept: the identity key tells it from others nearby, and
     * with it the other reads each battery to the percent.
     */
    val keysKept: StateFlow<KeptKeys> = _keysKept

    private val _choicesKept = MutableStateFlow(false)

    /** Whether choices sent to the connected set for the settings it never reports are kept for it. */
    val choicesKept: StateFlow<Boolean> = _choicesKept

    private val _unrecognised = MutableStateFlow(false)

    /**
     * Whether, with the set's identity key kept, broadcasts have been heard close by for a while and
     * none of them was the set's own, so nothing about it can be shown from them.
     */
    val unrecognised: StateFlow<Boolean> = _unrecognised
    // When the strong broadcasts not the set's own started, since the last of its own; null while none.
    private var unmatchedSinceMs: Long? = null

    // Every read and write of the store, one at a time and in the order asked for, so a forgetting
    // asked for after a save always runs after it.
    private val storeWork = Dispatchers.IO.limitedParallelism(1)

    // The connected set's keys, opened from the store while it is connected and dropped after.
    @Volatile private var keys: SetKeys? = null
    // Moved on by each forgetting, on the main thread: a key answer or a store read begun before it
    // finds it moved and is dropped, so forgotten keys do not come back until the next connection.
    private var keysEpoch = 0
    // The store read for the set just connected, while it runs. Until it has said whether keys are
    // kept, nothing heard is picked, so a stranger cannot pass for the set in the meantime.
    private var loading: Any? = null

    // The connected set itself, held only in memory, for the direct connection.
    private var device: BluetoothDevice? = null
    // The values sent from this phone for the settings sets never report, by set address, so the
    // earbuds page opened again shows what was last chosen; kept sealed in the store as well, and
    // read back from it when a set connects.
    private val sent = mutableMapOf<String, Map<BudSetting, Int>>()
    private val gate = ScanGate()
    private var deadlineJob: Job? = null
    private var broadcastAtMs = 0L
    private var scanning = false
    private var failedAtMs = Long.MIN_VALUE / 2
    // The sender taken for the set, kept while it is heard; and whether the set named its model
    // over the direct connection, which no broadcast then overrides. Both in memory only.
    private var chosen: String? = null
    private var modelFromLink = false
    private val heard = ArrayDeque<Heard>()
    private val earPause = EarPause()
    private var a2dp: BluetoothProfile? = null
    private var headset: BluetoothProfile? = null
    // The last listen decision logged, so the log has a line only when an input changes; and
    // whether a broadcast has been heard since the scanner last started.
    private var scanLogged: String? = null
    private var heardSinceStart = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) gate.screenOff()
            evaluate()
        }
    }

    private var players = 0

    private val audioCallback = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>) {
            // A new media player while the launcher's own is not playing is another app's audio:
            // putting the bud back must not take over from it. A notification or touch sound is
            // not, so it leaves a pending resume be.
            val now = mediaPlayers(configs)
            val takenOver = now > players && !ownPlaying()
            players = now
            if (takenOver) {
                earPause.letGo()
                // Nothing waits for the bud any more, so listening may stop.
                evaluate()
            }
        }
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) = heardResult(result)
        override fun onBatchScanResults(results: MutableList<ScanResult>) = results.forEach(::heardResult)

        // A start refused (too many in a short time, or no room to register) leaves nothing
        // listening; it is tried again once the refusal has had time to pass. "Already started"
        // means this callback's scan is in fact running, so it is stopped rather than left
        // registered with nothing to stop it.
        override fun onScanFailed(errorCode: Int) {
            main.post {
                Log.d(ScanTag, "scan refused by bluetooth: error $errorCode, tried again in ${RetryMs / 1000} s")
                if (errorCode == SCAN_FAILED_ALREADY_STARTED) stopScan() else scanning = false
                failedAtMs = SystemClock.elapsedRealtime()
                main.postDelayed(::evaluate, RetryMs)
            }
        }
    }

    /** Starts following connections, Bluetooth and audio; cheap, and nothing is scanned until a set connects. */
    fun start() {
        val filter = IntentFilter().apply {
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
            addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
            // A set just paired may connect before its services are known; they arrive here.
            addAction(BluetoothDevice.ACTION_UUID)
            // The screen going off ends the short hold after leaving the front.
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        // Exported: the connection changes are sent by the Bluetooth app, not the system, and a
        // receiver not exported never hears them. All five are protected broadcasts, which
        // only the system and Bluetooth may send.
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        audio?.registerAudioPlaybackCallback(audioCallback, main)
        players = safely { audio?.activePlaybackConfigurations?.let(::mediaPlayers) } ?: 0
        requestProxies()
        scope.launch {
            playback.state.collect { state ->
                earPause.onPlaying(state == PlayState.Playing || state == PlayState.Buffering)
                evaluate()
            }
        }
        // Turning pause-when-out on or off changes whether there is playback to watch; turned
        // off, a pause waiting for the bud is let go, so it neither keeps a scan nor comes back.
        scope.launch {
            snapshotFlow { prefs.earbudsPause }.collect { on ->
                if (!on) earPause.forget()
                evaluate()
            }
        }
        // Another item made current while paused (a swipe to the next song) is not what the
        // rule paused, so putting the bud back must not start it.
        scope.launch {
            playback.current.map { it?.id }.distinctUntilChanged().drop(1).collect {
                earPause.letGo()
                evaluate()
            }
        }
        evaluate()
    }

    /**
     * Hears whether the launcher is in front; listening runs while it is, and for [HoldMs] after
     * when the screen stays on, so a quick trip to another app does not stop and start the scan
     * (Android refuses a few starts in a short time). With the screen off there is no hold: the
     * scan then ends at once unless the launcher's own playback or a pending resume needs it.
     */
    fun setInFront(front: Boolean) {
        gate.setInFront(front, interactive = power?.isInteractive != false, nowMs = SystemClock.elapsedRealtime())
        evaluate()
    }

    /**
     * Reads everything again, as after the permissions were asked for. A phone may have refused
     * the audio profiles at start, before the permission was granted, so they are asked for again.
     */
    fun refresh() {
        if (a2dp == null && headset == null) requestProxies()
        evaluate()
    }

    private val proxyListener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
            if (profile == BluetoothProfile.A2DP) a2dp = proxy else headset = proxy
            evaluate()
        }

        override fun onServiceDisconnected(profile: Int) {
            if (profile == BluetoothProfile.A2DP) a2dp = null else headset = null
            evaluate()
        }
    }

    private fun requestProxies() {
        safely {
            adapter?.getProfileProxy(context, proxyListener, BluetoothProfile.A2DP)
            adapter?.getProfileProxy(context, proxyListener, BluetoothProfile.HEADSET)
        }
    }

    // How many holds each screen has on the direct connection now, on the main thread; a set
    // connecting in its place while any is held then gets one of its own. Counted rather than
    // flagged, so a copy of a screen leaving while another copy arrives lets go of its own hold only.
    private val linkUsers = mutableMapOf<LinkUser, Int>()

    /** Opens the direct connection to the connected set, if any, while [user] is up. */
    fun openLink(user: LinkUser) {
        linkUsers[user] = (linkUsers[user] ?: 0) + 1
        openLinkNow()
    }

    /** Lets go of one hold [user] has on the direct connection; it closes once none is left. */
    fun closeLink(user: LinkUser) {
        val left = (linkUsers[user] ?: 0) - 1
        if (left > 0) linkUsers[user] = left else linkUsers -= user
        if (linkUsers.isEmpty()) link.close()
    }

    private fun openLinkNow() {
        val set = device ?: return
        val address = safely { set.address }
        val epoch = keysEpoch
        link.open({ aapChannel(set) }, sent = address?.let { sent[it] }.orEmpty(), listener = object : LinkListener {
            override fun onModelNumber(number: String) {
                scope.launch {
                    EarbudModel.forModelNumber(number)?.let { model ->
                        if (device != set) return@let
                        modelFromLink = true
                        remember(model)
                    }
                }
            }

            override fun onKeys(identity: ByteArray?, encryption: ByteArray?) {
                if (identity == null && encryption == null) {
                    Log.d(KeysTag, "keys not stored: the reply held no usable key")
                    return
                }
                val address = safely { set.address } ?: return
                // Sealed and written away from the main thread; used at once while the set is still
                // the one connected and nothing was forgotten since this connection opened. A store
                // that cannot seal them leaves things as they were.
                scope.launch {
                    if (device != set || keysEpoch != epoch) {
                        Log.d(KeysTag, "keys not stored: another set connected, or the keys were forgotten, meanwhile")
                        return@launch
                    }
                    val kept = withContext(storeWork) {
                        runCatching {
                            keyStore.save(address, identity, encryption)
                            keyStore.keys(address)
                        }.getOrNull()
                    }
                    if (kept == null) {
                        Log.d(KeysTag, "keys not stored: the sealed store could not be written")
                        return@launch
                    }
                    if (device == set && keysEpoch == epoch) {
                        useKeys(kept)
                        Log.d(KeysTag, "keys stored, sealed: ${keptKeys(kept)}")
                    }
                }
            }
        })
    }

    fun setMode(mode: ListeningMode) = link.setMode(mode)

    /**
     * Asks the set to change one of its settings for a tap on the choice with [value]; what is sent
     * is worked out from the link's state now (see [changes]), so quick taps build on each other.
     */
    fun set(setting: BudSetting, value: Int) {
        val model = _model.value ?: return
        val open = link.state.value as? LinkState.Open ?: return
        val changes = changes(model, setting, value, open.settings)
        if (changes.isEmpty() || !link.set(changes)) return
        val address = device?.let { set -> safely { set.address } } ?: return
        val unreported = changes.filterNot { it.first.echoed }
        if (unreported.isEmpty()) return
        val now = sent[address].orEmpty() + unreported
        sent[address] = now
        _choicesKept.value = true
        // Queued now, so a forgetting asked for after this tap runs after it.
        scope.launch { withContext(storeWork) { runCatching { keyStore.remember(address, now) } } }
    }

    /**
     * Deletes the connected set's keys, and what was last sent to it for the settings it never
     * reports. Its broadcasts are then read as any set's again, until the earbuds page next connects
     * and the set hands them over anew.
     */
    fun forgetKeys() {
        val set = device ?: return
        val address = safely { set.address } ?: return
        keysEpoch++
        // Shown as forgotten only once they are gone from the store; a store that cannot be
        // written leaves them kept, and the row can be tapped again. A save already asked for runs
        // first on the same queue, so it cannot write them back afterwards. The choices go from the
        // open connection too, without anything being sent, so the next tap does not build on them.
        scope.launch {
            val gone = withContext(storeWork) { runCatching { keyStore.forget(address) }.isSuccess }
            if (!gone) return@launch
            sent.remove(address)
            if (device != set) return@launch
            _choicesKept.value = false
            link.forgetUnreported()
            useKeys(null)
        }
    }

    // Takes [kept] as the connected set's keys. When they differ from those in use, nothing heard
    // so far is trusted any longer: readings taken with the old keys, or picked without them,
    // describe the set no better than a stranger's.
    private fun useKeys(kept: SetKeys?) {
        val before = keys
        keys = kept
        _keysKept.value = keptKeys(kept)
        val same = before?.identity.contentEquals(kept?.identity) && before?.encryption.contentEquals(kept?.encryption)
        if (!same) {
            heard.clear()
            chosen = null
            _broadcast.value = null
            unmatchedSinceMs = null
            _unrecognised.value = false
            // Whether a bud was in, and a resume waiting on it, may have come from another set.
            earPause.forget()
        }
    }

    // Opens the newly connected set's keys and kept choices away from the main thread, unless
    // another set has taken its place or they were forgotten meanwhile. A store that cannot be
    // opened reads as nothing kept. Choices made on this phone since it connected stand over those
    // read back, and a connection already open takes the rest.
    private fun loadKeys(set: BluetoothDevice) {
        val address = safely { set.address } ?: return
        val epoch = keysEpoch
        val mine = Any()
        loading = mine
        scope.launch {
            val stored = withContext(storeWork) { runCatching { keyStore.keys(address) to keyStore.sent(address) }.getOrNull() }
            if (loading === mine) loading = null
            if (device != set || keysEpoch != epoch) return@launch
            useKeys(stored?.first)
            Log.d(KeysTag, "kept for the connected set: ${keptKeys(stored?.first)}")
            val recalled = stored?.second.orEmpty()
            if (recalled.isEmpty()) return@launch
            sent[address] = recalled + sent[address].orEmpty()
            _choicesKept.value = true
            link.recall(recalled)
        }
    }

    private fun evaluate() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post(::evaluate)
            return
        }
        val access = readAccess()
        _access.value = access
        val audioDevices = if (access == EarbudsAccess.Granted) audioDevices() else emptyList()
        val set = appleSet(audioDevices)
        val now = SystemClock.elapsedRealtime()
        if (set == null && device != null) {
            // A resume waiting for the bud dies with the connection.
            earPause.forget()
        }
        val changed = set != device
        if (changed) link.close()
        if (changed && set != null && device != null) {
            // One set straight in place of another: nothing heard of the old one describes it.
            _broadcast.value = null
            heard.clear()
            chosen = null
        }
        if (changed) {
            modelFromLink = false
            _choicesKept.value = set?.let { safely { it.address } }?.let { sent[it]?.isNotEmpty() } == true
            // A pause waiting for one set's bud is not the next set's to resume.
            earPause.forget()
            // A set gone keeps its keys while it still counts, so its closing case is read as its
            // own; they go once it stops counting (below), or here when a set connects.
            if (set != null) useKeys(null)
        }
        device = set
        if (changed && set != null) loadKeys(set)
        if (changed && set != null && linkUsers.isNotEmpty()) openLinkNow()
        _present.value = set != null
        val watching = prefs.earbudsPause && earPauseBlocked(_model.value) == null && ownPlaying()
        val decision = gate.decide(
            granted = access == EarbudsAccess.Granted,
            bluetoothOn = access != EarbudsAccess.BluetoothOff,
            connected = set != null,
            watching = watching,
            resumeUntilMs = earPause.resumeUntilMs(),
            nowMs = now,
        )
        val counts = decision.counted
        _connected.value = counts
        logDecision(
            scanLine(
                listen = decision.listen,
                granted = access == EarbudsAccess.Granted,
                bluetoothOn = access != EarbudsAccess.BluetoothOff,
                audioProfiles = listOfNotNull(a2dp, headset).size,
                audioDevices = audioDevices.size,
                connected = set != null,
                counted = counts,
                front = decision.front,
                watching = watching,
                resumePending = decision.pending,
            ),
        )
        if (!counts) {
            _broadcast.value = null
            heard.clear()
            chosen = null
            earPause.forget()
            unmatchedSinceMs = null
            _unrecognised.value = false
            useKeys(null)
        }
        // The timer is the usual way back here; it stops while the phone sleeps, which the
        // check on each broadcast heard covers.
        deadlineJob?.cancel()
        deadlineJob = decision.nextMs?.let { at ->
            scope.launch {
                delay(at - now)
                evaluate()
            }
        }
        val want = decision.listen
        if (want && !scanning && now - broadcastAtMs > StaleMs) {
            // A reading from long ago, as after hours in another app, is not shown as now; and
            // with no resume waiting, what was worn then is no baseline for the next readings.
            _broadcast.value = null
            heard.clear()
            chosen = null
            if (!decision.pending) earPause.forget()
        }
        // After a refused start the retry waits; the delayed evaluate posted then comes back.
        val refused = now - failedAtMs < RetryMs
        if (want && !scanning && !refused) startScan() else if (!want && scanning) stopScan()
    }

    private fun readAccess(): EarbudsAccess = when {
        adapter == null -> EarbudsAccess.NoBluetooth
        permissions.any { ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED } -> EarbudsAccess.NotGranted
        safely { adapter.isEnabled } != true -> EarbudsAccess.BluetoothOff
        else -> EarbudsAccess.Granted
    }

    private fun logDecision(line: String) {
        if (line == scanLogged) return
        scanLogged = line
        Log.d(ScanTag, line)
    }

    // The audio devices connected now, each once, as the profiles Android has handed over report them.
    @SuppressLint("MissingPermission")
    private fun audioDevices(): List<BluetoothDevice> = safely { listOfNotNull(a2dp, headset).flatMap { it.connectedDevices }.distinct() }.orEmpty()

    // A connected audio device that offers Apple's accessory services is AirPods or Beats.
    @SuppressLint("MissingPermission")
    private fun appleSet(devices: List<BluetoothDevice>): BluetoothDevice? = safely {
        devices.firstOrNull { set -> set.uuids?.any { it in AppleServices } == true }
    }

    @SuppressLint("MissingPermission")
    private fun startScan() {
        val scanner = safely { adapter?.bluetoothLeScanner }
        if (scanner == null) {
            Log.d(ScanTag, "scanner not started: bluetooth gave no scanner")
            return
        }
        val filter = ScanFilter.Builder().setManufacturerData(Proximity.APPLE_COMPANY_ID, StatusPattern, StatusMask).build()
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_POWER).build()
        val refusal = try {
            scanner.startScan(listOf(filter), settings, scanCallback)
            null
        } catch (e: SecurityException) {
            e
        } catch (e: IllegalStateException) {
            e
        } catch (e: IllegalArgumentException) {
            e
        }
        scanning = refusal == null
        if (refusal != null) {
            Log.d(ScanTag, "scanner not started: ${refusal.javaClass.simpleName}: ${refusal.message}")
        } else {
            heardSinceStart = false
            Log.d(ScanTag, "scanner started")
        }
    }

    @SuppressLint("MissingPermission")
    private fun stopScan() {
        scanning = false
        safely { adapter?.bluetoothLeScanner?.stopScan(scanCallback) }
        Log.d(ScanTag, "scanner stopped")
    }

    // The first broadcast of the status kind since the scanner started: which model it named,
    // whether any battery was read from it, and whether it was opened as the set's own.
    private fun logFirstHeard(decoded: Broadcast?, own: Boolean, opened: Boolean) {
        if (heardSinceStart) return
        heardSinceStart = true
        if (decoded == null) {
            Log.d(ScanTag, "first broadcast heard: not read as a status message")
            return
        }
        val battery = listOfNotNull(decoded.left, decoded.right, decoded.case, decoded.headset).isNotEmpty()
        Log.d(ScanTag, "first broadcast heard: model=${decoded.model?.name ?: "not known"} battery=${if (battery) "parsed" else "none"} ownByIdentityKey=$own encryptionKeyUsed=$opened")
    }

    private fun heardResult(result: ScanResult) {
        // A broadcast may be what wakes the phone after a limit passed in its sleep, with the
        // timer still waiting: decided again, a scan no longer wanted ends here.
        if (gate.overdue(SystemClock.elapsedRealtime())) {
            evaluate()
            if (!scanning) return
        }
        if (!_connected.value || loading != null) return
        val bytes = result.scanRecord?.getManufacturerSpecificData(Proximity.APPLE_COMPANY_ID) ?: return
        val sender = safely { result.device?.address } ?: return
        // With the set's keys, a sender whose address its identity key made is the set itself,
        // and only its broadcasts are opened with the other key.
        val kept = keys
        val own = kept?.identity?.let { ProximityKeys.resolves(sender, it) } == true
        val decoded = Proximity.decode(bytes, kept?.encryption?.takeIf { own })
        logFirstHeard(decoded, own, opened = own && kept?.encryption != null)
        if (decoded == null) return
        val now = SystemClock.elapsedRealtime()
        heard.addLast(Heard(sender, decoded, result.rssi, now, own))
        while (heard.isNotEmpty() && now - heard.first().atMs > FreshMs) heard.removeFirst()
        if (kept?.identity != null) {
            unmatchedSinceMs = unmatchedSince(unmatchedSinceMs, own, result.rssi, now)
            _unrecognised.value = unrecognisedFor(unmatchedSinceMs, now)
        }
        val picked = pick(heard, _model.value, chosen, now, hasIdentity = kept?.identity != null) ?: return
        chosen = picked.source
        val next = keepCase(_broadcast.value, picked.broadcast)
        _broadcast.value = next
        broadcastAtMs = now
        // The model the set gave over the direct connection is surer than any broadcast.
        if (!modelFromLink) next.model?.let(::remember)
        val model = if (modelFromLink) _model.value else next.model ?: _model.value
        val playing = ownPlaying()
        // Only a reading just heard goes to the rule, so one stray loud reading picked again
        // and again cannot pass as two in a row.
        if (picked !== heard.last()) return
        val enabled = prefs.earbudsPause && earPauseBlocked(model) == null
        when (earPause.onWorn(worn(next), playing, enabled, attached = device != null, nowMs = now)) {
            EarAction.Pause -> {
                playback.pause()
                // Keeps listening for the bud, for as long as the pause waits for it.
                evaluate()
            }
            // Never during a call, when playing would cut across it.
            EarAction.Resume -> if (playback.state.value == PlayState.Paused && !inCall()) playback.playPause()
            EarAction.Nothing -> Unit
        }
    }

    private fun inCall() = audio?.mode.let { it == AudioManager.MODE_IN_CALL || it == AudioManager.MODE_IN_COMMUNICATION || it == AudioManager.MODE_RINGTONE }

    private fun ownPlaying() = playback.state.value.let { it == PlayState.Playing || it == PlayState.Buffering }

    // Players of music, video, games and the unlabelled, which are what take over from a paused song.
    private fun mediaPlayers(configs: List<AudioPlaybackConfiguration>) = configs.count { it.audioAttributes.usage in MediaUsages }

    private fun remember(model: EarbudModel) {
        if (_model.value == model) return
        _model.value = model
        prefs.chooseEarbudsModel(model.name)
    }

    // Bluetooth calls throw when it is off, missing, or a permission was taken back; none of it may crash the launcher.
    private inline fun <T> safely(block: () -> T): T? = try {
        block()
    } catch (_: SecurityException) {
        null
    } catch (_: IllegalStateException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    private companion object {
        /** The log tags: why the scan runs or not and what it heard first; and what became of the keys. */
        const val ScanTag = "EarbudsScan"
        const val KeysTag = "EarbudsKeys"

        /** How long after a refused scan start it is tried again. */
        const val RetryMs = 30_000L

        val MediaUsages = setOf(AudioAttributes.USAGE_MEDIA, AudioAttributes.USAGE_GAME, AudioAttributes.USAGE_UNKNOWN)

        /** The services AirPods and Beats offer, which mark a connected device as one of them. */
        val AppleServices = setOf(
            ParcelUuid.fromString("74ec2172-0bad-4d01-8f77-997b2be0722a"),
            ParcelUuid.fromString("2a72e02b-7b99-778f-014d-ad0b7221ec74"),
        )

        // The filter matches the status message's type and length at the start of Apple's data,
        // so the radio passes on nothing else.
        val StatusPattern = ByteArray(2 + Proximity.STATUS_LENGTH).also {
            it[0] = Proximity.STATUS_TYPE.toByte()
            it[1] = Proximity.STATUS_LENGTH.toByte()
        }
        val StatusMask = ByteArray(StatusPattern.size).also {
            it[0] = 0xFF.toByte()
            it[1] = 0xFF.toByte()
        }
    }
}
