package io.github.xerootg.gemstone.audiodev

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothLeAudio
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import io.github.xerootg.gemstone.earbuds.EarbudsAccess
import io.github.xerootg.gemstone.earbuds.LinkUser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import uniffi.audiodev_uniffi.AudioDevException
import uniffi.audiodev_uniffi.AudioDeviceSession
import uniffi.audiodev_uniffi.FfiChannelSpec
import uniffi.audiodev_uniffi.FfiDeviceCommand
import uniffi.audiodev_uniffi.FfiDeviceDescriptor
import uniffi.audiodev_uniffi.FfiDeviceState
import uniffi.audiodev_uniffi.FfiProtocolId
import uniffi.audiodev_uniffi.FfiProtocolMatch
import uniffi.audiodev_uniffi.FfiTransportKind
import uniffi.audiodev_uniffi.detectDevice
import java.io.IOException

/** One connected Bluetooth or USB audio device discovered on this phone. */
data class ConnectedAudioDevice(
    val id: String,
    val name: String,
    val descriptor: FfiDeviceDescriptor,
    val match: FfiProtocolMatch,
    val bluetoothDevice: BluetoothDevice? = null,
    val usbDevice: UsbDevice? = null,
    val preferBle: Boolean = false,
) {
    val hasVendorChannel: Boolean get() = match.channel !is FfiChannelSpec.None
}

/** Live state of the control session for the currently selected [ConnectedAudioDevice]. */
sealed class DeviceLinkState {
    data object Idle : DeviceLinkState()
    data class Connecting(val deviceId: String, val initialState: FfiDeviceState) : DeviceLinkState()
    data class Open(val deviceId: String, val state: FfiDeviceState) : DeviceLinkState()
    data class Failed(val deviceId: String, val reason: String, val fallbackState: FfiDeviceState) : DeviceLinkState()
}

/**
 * Multi-vendor audio device manager backed by the shared Rust `audiodev` library (via UniFFI).
 *
 * Discovers every connected Bluetooth A2DP/HFP/LE Audio device and USB Audio Class DAC, matches
 * each against the Rust protocol registry (Bose BMAP, Apple AAP, Qualcomm GAIA v3 / Sennheiser,
 * Qudelix QX, FiiO Control, Microsoft Surface Headphones, or generic audio), and drives the
 * sans-IO protocol state machine over Android RFCOMM or BLE GATT channels while a screen holds a
 * link.
 *
 * Apple AAP devices are discovered here for unified device listing, while their L2CAP PSM 0x1001
 * socket remains exclusively owned by `Earbuds` so the two never contend for Apple's single slot.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AudioDevices(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val writeDispatcher = Dispatchers.IO.limitedParallelism(1)
    private val main = Handler(Looper.getMainLooper())
    private val adapter: BluetoothAdapter? = context.getSystemService(BluetoothManager::class.java)?.adapter
    private val usbManager: UsbManager? = context.getSystemService(UsbManager::class.java)

    val permissions: List<String> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    } else {
        listOf(Manifest.permission.ACCESS_FINE_LOCATION)
    }

    private val _access = MutableStateFlow(readAccess())
    val access: StateFlow<EarbudsAccess> = _access

    private val _devices = MutableStateFlow<List<ConnectedAudioDevice>>(emptyList())
    val devices: StateFlow<List<ConnectedAudioDevice>> = _devices

    private val _selectedId = MutableStateFlow<String?>(null)
    val selectedId: StateFlow<String?> = _selectedId

    private val _linkState = MutableStateFlow<DeviceLinkState>(DeviceLinkState.Idle)
    val linkState: StateFlow<DeviceLinkState> = _linkState

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError

    private var a2dp: BluetoothProfile? = null
    private var headset: BluetoothProfile? = null
    private var leAudio: BluetoothProfile? = null
    private var proxiesRequested = false
    private var userPinnedId: String? = null
    private val linkUsers = mutableMapOf<LinkUser, Int>()

    private var sessionCounter = 0L
    @Volatile private var currentToken = 0L
    private var sessionJob: Job? = null
    private var activeHasIo = false
    @Volatile private var activeSession: ManagedSession? = null
    @Volatile private var activeDeviceId: String? = null
    private val channelLock = Any()
    private var pendingChannel: ByteChannel? = null
    private var activeChannel: ByteChannel? = null
    private val ioLock = Any()

    private class ManagedSession(
        val token: Long,
        val deviceId: String,
        private val inner: AudioDeviceSession,
    ) {
        private val lock = Any()
        private var closed = false

        inline fun <T> use(block: (AudioDeviceSession) -> T): T? = synchronized(lock) {
            if (closed) return null
            block(inner)
        }

        fun close() {
            synchronized(lock) {
                if (closed) return
                closed = true
                inner.close()
            }
        }
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            refresh()
        }
    }

    private val proxyListener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
            when {
                profile == BluetoothProfile.A2DP -> a2dp = proxy
                profile == BluetoothProfile.HEADSET -> headset = proxy
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && profile == BluetoothProfile.LE_AUDIO ->
                    leAudio = proxy
            }
            refresh()
        }

        override fun onServiceDisconnected(profile: Int) {
            when {
                profile == BluetoothProfile.A2DP -> a2dp = null
                profile == BluetoothProfile.HEADSET -> headset = null
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && profile == BluetoothProfile.LE_AUDIO ->
                    leAudio = null
            }
            refresh()
        }
    }

    fun start() {
        val filter = IntentFilter().apply {
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
            addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                addAction(BluetoothLeAudio.ACTION_LE_AUDIO_CONNECTION_STATE_CHANGED)
            }
            addAction(BluetoothDevice.ACTION_UUID)
            addAction(ActionBatteryLevelChanged)
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        requestProxies()
        refresh()
    }

    fun refresh() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post(::refresh)
            return
        }
        val currentAccess = readAccess()
        _access.value = currentAccess
        if (currentAccess != EarbudsAccess.Granted) {
            proxiesRequested = false
        } else if (!proxiesRequested && a2dp == null && headset == null && leAudio == null) {
            requestProxies()
        }
        val found = discoverAll(currentAccess)
        _devices.value = found

        if (userPinnedId != null && found.none { it.id == userPinnedId }) {
            userPinnedId = null
        }
        val currentSel = _selectedId.value
        val nextSel = when {
            userPinnedId != null -> userPinnedId
            currentSel != null && found.any { it.id == currentSel && it.hasVendorChannel } -> currentSel
            // Prefer a device with a vendor control protocol (Bose, AirPods, DAC, etc.) first.
            else -> found.firstOrNull { it.hasVendorChannel }?.id
                ?: currentSel?.takeIf { sel -> found.any { it.id == sel } }
                ?: found.firstOrNull()?.id
        }
        _selectedId.value = nextSel
        reconcileSession()
    }

    fun selectDevice(id: String) {
        if (_devices.value.none { it.id == id }) return
        userPinnedId = id
        if (_selectedId.value == id) return
        _selectedId.value = id
        _lastError.value = null
        reconcileSession()
    }

    fun selectedDevice(): ConnectedAudioDevice? {
        val id = _selectedId.value ?: return null
        return _devices.value.firstOrNull { it.id == id }
    }

    fun openLink(user: LinkUser) {
        linkUsers[user] = (linkUsers[user] ?: 0) + 1
        reconcileSession()
    }

    fun closeLink(user: LinkUser) {
        val left = (linkUsers[user] ?: 0) - 1
        if (left > 0) linkUsers[user] = left else linkUsers -= user
        if (linkUsers.isEmpty()) stopSession()
    }

    /** Send a high-level command through the shared Rust protocol session. */
    fun sendCommand(cmd: FfiDeviceCommand): Boolean {
        val token = currentToken
        val managed = activeSession ?: return false
        val deviceId = activeDeviceId ?: return false
        val link = _linkState.value
        if (link !is DeviceLinkState.Open || link.deviceId != deviceId) return false

        val channel = synchronized(channelLock) { activeChannel }
        if (activeHasIo && channel == null) return false

        val result = try {
            managed.use { session ->
                val packets = session.buildCommand(cmd)
                packets to session.state()
            }
        } catch (e: AudioDevException) {
            Log.d(Tag, "command rejected: ${e.message}")
            _lastError.value = e.message ?: "command rejected"
            return false
        } catch (e: Exception) {
            Log.d(Tag, "command failed: ${e.message}")
            _lastError.value = e.message ?: "command failed"
            return false
        } ?: return false

        val (packets, updatedState) = result
        _lastError.value = null
        // Immediately reflect optimistic local state updates (e.g. non-echoed settings or EQ drag).
        if (currentToken == token) {
            _linkState.value = DeviceLinkState.Open(deviceId, updatedState)
        }
        if (channel == null || packets.isEmpty()) return true
        scope.launch(writeDispatcher) {
            if (currentToken != token) return@launch
            try {
                synchronized(ioLock) {
                    if (currentToken != token) return@synchronized
                    for (pkt in packets) {
                        if (currentToken != token) break
                        channel.write(pkt.bytes)
                        if (pkt.settleMs > 0u) {
                            Thread.sleep(pkt.settleMs.toLong().coerceAtMost(250L))
                        }
                    }
                }
            } catch (e: IOException) {
                if (currentToken == token) {
                    Log.d(Tag, "command write failed: ${e.message}")
                    _lastError.value = "could not send change to the device."
                }
            }
        }
        return true
    }

    fun setMode(modeId: UByte): Boolean = sendCommand(FfiDeviceCommand.SetMode(modeId))

    fun setEqBand(bandId: String, valueDb: Float): Boolean =
        sendCommand(FfiDeviceCommand.SetEqBand(bandId, valueDb))

    fun setSetting(key: String, value: String): Boolean =
        sendCommand(FfiDeviceCommand.SetSetting(key, value))

    private fun reconcileSession() {
        val target = selectedDevice()
        if (linkUsers.isEmpty() || target == null) {
            stopSession()
            return
        }
        // Apple AAP keeps its dedicated L2CAP link inside Earbuds; never open a second socket here.
        if (target.match.protocol == FfiProtocolId.APPLE_AAP) {
            stopSession()
            return
        }
        val alive = activeDeviceId == target.id &&
            activeSession != null &&
            (!activeHasIo || sessionJob?.isActive == true)
        if (alive) return
        startSession(target)
    }

    private fun stopSession() {
        currentToken = ++sessionCounter
        sessionJob?.cancel()
        sessionJob = null
        activeDeviceId = null
        activeHasIo = false
        val toClose = synchronized(channelLock) {
            val list = listOfNotNull(pendingChannel, activeChannel).distinct()
            pendingChannel = null
            activeChannel = null
            list
        }
        toClose.forEach { it.close() }
        activeSession?.close()
        activeSession = null
        _lastError.value = null
        _linkState.value = DeviceLinkState.Idle
    }

    private fun startSession(target: ConnectedAudioDevice) {
        stopSession()
        val token = ++sessionCounter
        currentToken = token
        activeDeviceId = target.id

        val rawSession = try {
            AudioDeviceSession(target.match.protocol, target.descriptor)
        } catch (e: Throwable) {
            Log.w(Tag, "audiodev native library unavailable: ${e.javaClass.simpleName}: ${e.message}")
            _linkState.value = DeviceLinkState.Idle
            return
        }
        val managed = ManagedSession(token, target.id, rawSession)
        activeSession = managed
        val initialState = managed.use { it.state() } ?: return

        // Generic Bluetooth/USB audio needs no vendor control channel: expose read-only info now.
        if (!target.hasVendorChannel) {
            activeHasIo = false
            _linkState.value = DeviceLinkState.Open(target.id, initialState)
            return
        }

        val btDevice = target.bluetoothDevice
        val candidates = if (btDevice != null) {
            bluetoothChannelCandidates(
                context = context,
                device = btDevice,
                spec = target.match.channel,
                protocol = target.match.protocol,
                preferBle = target.preferBle,
            )
        } else {
            emptyList()
        }
        if (candidates.isEmpty()) {
            activeHasIo = false
            val reason = when (target.match.channel) {
                is FfiChannelSpec.UsbHid -> "usb hid control is not connected yet; showing device info only."
                is FfiChannelSpec.Gatt -> "bluetooth le gatt control is not connected yet; showing device info only."
                else -> "control channel is not available for this connection."
            }
            _linkState.value = DeviceLinkState.Failed(target.id, reason, initialState)
            return
        }

        activeHasIo = true
        _linkState.value = DeviceLinkState.Connecting(target.id, initialState)
        Log.d(Tag, "opening session protocol=${target.match.protocol} candidates=${candidates.map { it.label }}")
        sessionJob = scope.launch(Dispatchers.IO) {
            var connectedChan: ByteChannel? = null
            try {
                // Retry briefly: Bose headsets refuse a fresh RFCOMM connect for ~1 s right after close.
                val maxAttempts = if (target.match.protocol == FfiProtocolId.BOSE_BMAP) 3 else 1
                var lastErr: String? = null
                var permissionDenied = false
                attemptLoop@ for (attempt in 0 until maxAttempts) {
                    if (!isActive || currentToken != token) return@launch
                    if (attempt > 0) delay(700L)
                    for (candidateSpec in candidates) {
                        if (!isActive || currentToken != token) return@launch
                        val candidate = try {
                            candidateSpec.open()
                        } catch (e: SecurityException) {
                            Log.d(Tag, "${candidateSpec.label} permission denied: ${e.message}")
                            lastErr = "bluetooth permission is required to control this device."
                            permissionDenied = true
                            break@attemptLoop
                        } ?: continue

                        val accepted = synchronized(channelLock) {
                            if (currentToken != token || !isActive) {
                                false
                            } else {
                                pendingChannel = candidate
                                true
                            }
                        }
                        if (!accepted) {
                            candidate.close()
                            return@launch
                        }

                        // Interrupt a stalled BluetoothSocket.connect() so fallback candidates get a turn.
                        val timedOut = java.util.concurrent.atomic.AtomicBoolean(false)
                        val connectTimer = launch {
                            delay(ConnectTimeoutMs)
                            val stalled = synchronized(channelLock) {
                                if (pendingChannel === candidate) {
                                    pendingChannel = null
                                    true
                                } else {
                                    false
                                }
                            }
                            if (stalled) {
                                timedOut.set(true)
                                Log.d(Tag, "${candidateSpec.label} connect timed out")
                                candidate.close()
                            }
                        }
                        try {
                            candidate.connect()
                            val promotion = synchronized(channelLock) {
                                when {
                                    currentToken != token || !isActive -> {
                                        if (pendingChannel === candidate) pendingChannel = null
                                        0
                                    }
                                    pendingChannel !== candidate -> 1
                                    else -> {
                                        pendingChannel = null
                                        activeChannel = candidate
                                        2
                                    }
                                }
                            }
                            when (promotion) {
                                0 -> {
                                    candidate.close()
                                    return@launch
                                }
                                1 -> {
                                    candidate.close()
                                    lastErr = "timed out connecting to the control channel."
                                    continue
                                }
                                else -> {
                                    connectedChan = candidate
                                    Log.d(Tag, "connected protocol=${target.match.protocol} via ${candidateSpec.label}")
                                    break@attemptLoop
                                }
                            }
                        } catch (e: IOException) {
                            synchronized(channelLock) {
                                if (pendingChannel === candidate) pendingChannel = null
                            }
                            candidate.close()
                            Log.d(Tag, "${candidateSpec.label} connect failed: ${e.message}")
                            lastErr = if (timedOut.get()) {
                                "timed out connecting to the control channel."
                            } else {
                                "the device refused the control channel."
                            }
                        } finally {
                            connectTimer.cancel()
                        }
                    }
                }

                val openChan = connectedChan
                if (openChan == null) {
                    if (isActive && currentToken == token) {
                        val fallback = managed.use { it.state() } ?: initialState
                        _linkState.value = DeviceLinkState.Failed(
                            target.id,
                            lastErr ?: if (permissionDenied) {
                                "bluetooth permission is required to control this device."
                            } else {
                                "could not connect to the device."
                            },
                            fallback,
                        )
                    }
                    return@launch
                }

                managed.use { it.state() }?.let { state ->
                    if (isActive && currentToken == token) {
                        _linkState.value = DeviceLinkState.Open(target.id, state)
                    }
                }

                val initPackets = managed.use { it.initialPackets() }.orEmpty()
                synchronized(ioLock) {
                    for (pkt in initPackets) {
                        if (!isActive || currentToken != token) break
                        openChan.write(pkt.bytes)
                        if (pkt.settleMs > 0u) {
                            Thread.sleep(pkt.settleMs.toLong().coerceAtMost(200L))
                        }
                    }
                }

                val buf = ByteArray(4096)
                while (isActive && currentToken == token) {
                    val n = openChan.read(buf)
                    if (n <= 0) break
                    val outcome = managed.use { it.feedBytes(buf.copyOf(n)) } ?: break
                    if (outcome.outgoing.isNotEmpty()) {
                        synchronized(ioLock) {
                            for (reply in outcome.outgoing) {
                                if (!isActive || currentToken != token) break
                                openChan.write(reply.bytes)
                            }
                        }
                    }
                    outcome.error?.let { err ->
                        if (isActive && currentToken == token) {
                            Log.d(Tag, "device error: $err")
                            _lastError.value = err
                        }
                    }
                    if (outcome.stateChanged && isActive && currentToken == token) {
                        managed.use { it.state() }?.let { state ->
                            if (isActive && currentToken == token) {
                                _linkState.value = DeviceLinkState.Open(target.id, state)
                            }
                        }
                    }
                }
                if (isActive && currentToken == token) {
                    val fallback = managed.use { it.state() } ?: initialState
                    _linkState.value = DeviceLinkState.Failed(
                        target.id,
                        "the device closed the control channel.",
                        fallback,
                    )
                }
            } catch (_: CancellationException) {
                // Normal shutdown when leaving the screen or switching devices.
            } catch (e: IOException) {
                if (isActive && currentToken == token) {
                    Log.d(Tag, "session read ended: ${e.message}")
                    val fallback = managed.use { it.state() } ?: initialState
                    _linkState.value = DeviceLinkState.Failed(
                        target.id,
                        "the control connection dropped.",
                        fallback,
                    )
                }
            } finally {
                synchronized(channelLock) {
                    if (pendingChannel === connectedChan) pendingChannel = null
                    if (activeChannel === connectedChan) activeChannel = null
                }
                connectedChan?.close()
                if (currentToken != token) {
                    managed.close()
                }
            }
        }
    }

    private fun readAccess(): EarbudsAccess = when {
        adapter == null -> EarbudsAccess.NoBluetooth
        permissions.any { ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED } -> EarbudsAccess.NotGranted
        safely { adapter.isEnabled } != true -> EarbudsAccess.BluetoothOff
        else -> EarbudsAccess.Granted
    }

    private fun requestProxies() {
        proxiesRequested = true
        safely {
            adapter?.getProfileProxy(context, proxyListener, BluetoothProfile.A2DP)
            adapter?.getProfileProxy(context, proxyListener, BluetoothProfile.HEADSET)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                adapter?.getProfileProxy(context, proxyListener, BluetoothProfile.LE_AUDIO)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun discoverAll(currentAccess: EarbudsAccess): List<ConnectedAudioDevice> {
        val list = mutableListOf<ConnectedAudioDevice>()
        if (currentAccess == EarbudsAccess.Granted) {
            val classicDevices = safely {
                listOfNotNull(a2dp, headset).flatMap { it.connectedDevices }
            }.orEmpty()
            val leDevices = safely {
                leAudio?.connectedDevices.orEmpty()
            }.orEmpty()
            val classicAddrs = classicDevices.mapNotNull { safely { it.address } }.toSet()
            val leAddrs = leDevices.mapNotNull { safely { it.address } }.toSet()
            val btDevices = (leDevices + classicDevices).distinctBy { safely { it.address } ?: it.hashCode().toString() }
            for (dev in btDevices) {
                val devAddr = safely { dev.address }
                val onClassic = devAddr != null && devAddr in classicAddrs
                val onLeAudio = devAddr != null && devAddr in leAddrs
                val desc = describeBluetooth(dev, onClassic = onClassic, onLeAudio = onLeAudio)
                val match = safeDetect(desc) ?: continue
                val addr = desc.address ?: "bt-${list.size}"
                list += ConnectedAudioDevice(
                    id = "bt:$addr",
                    name = desc.name,
                    descriptor = desc,
                    match = match,
                    bluetoothDevice = dev,
                    preferBle = onLeAudio && !onClassic,
                )
            }
        }
        val usbDevices = safely { usbManager?.deviceList?.values?.toList() }.orEmpty()
        for (usb in usbDevices) {
            if (!isUsbAudio(usb)) continue
            val desc = describeUsb(usb)
            val match = safeDetect(desc) ?: continue
            list += ConnectedAudioDevice(
                id = "usb:${usb.deviceId}",
                name = desc.name,
                descriptor = desc,
                match = match,
                usbDevice = usb,
            )
        }
        return list
    }

    @SuppressLint("MissingPermission")
    private fun describeBluetooth(
        dev: BluetoothDevice,
        onClassic: Boolean = true,
        onLeAudio: Boolean = false,
    ): FfiDeviceDescriptor {
        val name = safely { dev.name }?.takeIf { it.isNotBlank() } ?: "Bluetooth audio"
        val uuids = safely { dev.uuids }?.map { it.uuid.toString().lowercase() }.orEmpty()
        val battery = readStandardBattery(dev)
        val codec = readActiveCodec(dev) ?: if (onLeAudio) "LC3" else null
        val transports = buildList {
            if (onLeAudio) add(FfiTransportKind.BLUETOOTH_LE)
            if (onClassic || !onLeAudio) add(FfiTransportKind.BLUETOOTH_CLASSIC)
        }
        return FfiDeviceDescriptor(
            name = name,
            address = safely { dev.address },
            transports = transports,
            vendorId = null,
            productId = null,
            serviceUuids = uuids,
            standardBattery = battery?.toUByte(),
            activeCodec = codec,
            sampleRateHz = null,
            bitDepth = null,
        )
    }

    private fun describeUsb(usb: UsbDevice): FfiDeviceDescriptor {
        val name = usb.productName?.takeIf { it.isNotBlank() }
            ?: usb.manufacturerName?.takeIf { it.isNotBlank() }
            ?: "USB Audio DAC"
        return FfiDeviceDescriptor(
            name = name,
            address = usb.deviceName,
            transports = listOf(FfiTransportKind.USB_AUDIO),
            vendorId = usb.vendorId.toUShort(),
            productId = usb.productId.toUShort(),
            serviceUuids = emptyList(),
            standardBattery = null,
            activeCodec = null,
            sampleRateHz = null,
            bitDepth = null,
        )
    }

    private fun isUsbAudio(usb: UsbDevice): Boolean {
        if (usb.deviceClass == UsbConstants.USB_CLASS_AUDIO) return true
        for (i in 0 until usb.interfaceCount) {
            if (usb.getInterface(i).interfaceClass == UsbConstants.USB_CLASS_AUDIO) return true
        }
        return false
    }

    private fun readStandardBattery(dev: BluetoothDevice): Int? = try {
        val m = BluetoothDevice::class.java.getMethod("getBatteryLevel")
        (m.invoke(dev) as? Int)?.takeIf { it in 0..100 }
    } catch (_: Exception) {
        null
    }

    @SuppressLint("MissingPermission")
    private fun readActiveCodec(dev: BluetoothDevice): String? = try {
        val proxy = a2dp as? BluetoothA2dp ?: return null
        val m = BluetoothA2dp::class.java.getMethod("getCodecStatus", BluetoothDevice::class.java)
        val status = m.invoke(proxy, dev) ?: return null
        val cfg = status.javaClass.getMethod("getCodecConfig").invoke(status) ?: return null
        val type = cfg.javaClass.getMethod("getCodecType").invoke(cfg) as? Int ?: return null
        codecTypeName(type)
    } catch (_: Exception) {
        null
    }

    private fun codecTypeName(type: Int): String? = when (type) {
        0 -> "SBC"
        1 -> "AAC"
        2 -> "aptX"
        3 -> "aptX HD"
        4 -> "LDAC"
        5 -> "LC3"
        6 -> "Opus"
        else -> null
    }

    private fun safeDetect(desc: FfiDeviceDescriptor): FfiProtocolMatch? = try {
        detectDevice(desc)
    } catch (e: Throwable) {
        Log.w(Tag, "audiodev detect failed: ${e.javaClass.simpleName}: ${e.message}")
        null
    }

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
        const val Tag = "AudioDevices"
        const val ActionBatteryLevelChanged = "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED"
        const val ConnectTimeoutMs = 6000L
    }
}
