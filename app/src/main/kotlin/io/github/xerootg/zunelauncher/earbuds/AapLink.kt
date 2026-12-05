package io.github.xerootg.zunelauncher.earbuds

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.bluetooth.BluetoothSocketSettings
import android.os.Build
import androidx.annotation.RequiresApi
import io.github.xerootg.zunelauncher.earbuds.capod.Aap
import io.github.xerootg.zunelauncher.earbuds.capod.AapEvent
import io.github.xerootg.zunelauncher.earbuds.capod.ListeningMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException

/** How long the set has to answer before the connection counts as failed. */
private const val AnswerMs = 10_000L

/** How long a new session waits for the last one to finish closing. */
private const val SettleMs = 2_000L

/**
 * The direct connection to the connected set, open only while the earbuds page is: it reads the
 * set's noise control and changes it. It asks the set for nothing else; the keys a set will
 * hand over on request are never asked for. Nothing it hears is logged or kept beyond its state.
 */
class AapLink(private val scope: CoroutineScope) {
    private val _state = MutableStateFlow<LinkState>(LinkState.Closed)
    val state: StateFlow<LinkState> = _state

    // The current session and its socket, changed together under the lock: a session closed
    // while its socket was being made must find out, close that socket and stop, rather than
    // publish it over a newer session's.
    private val lock = Any()
    private var session: Any? = null
    @Volatile private var socket: BluetoothSocket? = null
    private var job: Job? = null
    // The session last closed, while it may still be letting go of its connection.
    private var closing: Job? = null
    private val writes = Mutex()

    /** Opens the connection to [device] unless it is open or opening; [onModel] hears the model number the set gives. */
    fun open(device: BluetoothDevice, onModel: (String) -> Unit) {
        if (job?.isActive == true) return
        val mine = Any()
        synchronized(lock) {
            session = mine
            _state.value = LinkState.Opening
        }
        val previous = closing
        closing = null
        job = scope.launch(Dispatchers.IO) {
            // After a rotation or a quick leave and return the last session may still be closing,
            // and a set can refuse a second connection while the first is up; wait for it, briefly.
            if (previous != null && previous.isActive) {
                withTimeoutOrNull(SettleMs) { previous.join() }
            }
            val sock = createSocket(device)
            val current = synchronized(lock) {
                (session === mine).also { if (it && sock != null) socket = sock }
            }
            if (!current) {
                sock?.let(::closeQuietly)
                return@launch
            }
            if (sock == null) {
                publish(mine) { LinkState.Failed(LinkFailure.PhoneCannot) }
                return@launch
            }
            // A set that never answers would leave the connect or the first read waiting for
            // ever; closing the socket ends either.
            val watchdog = launch {
                delay(AnswerMs)
                if (_state.value == LinkState.Opening) fail(mine, sock)
            }
            try {
                sock.connect()
                sock.outputStream.write(Aap.open)
                for (frame in Aap.notify) sock.outputStream.write(frame)
                sock.outputStream.write(Aap.initExt)
                val buffer = ByteArray(1024)
                while (isActive) {
                    // Each read is one whole frame, as the channel keeps them apart.
                    val length = sock.inputStream.read(buffer)
                    if (length < 0) break
                    // A frame still arriving on a socket just closed must not move a newer session on.
                    if (socket !== sock) break
                    hear(mine, Aap.read(buffer.copyOf(length)), onModel)
                    if (_state.value is LinkState.Failed) break
                }
            } catch (_: IOException) {
                // Closed here, by the watchdog or by the set; the state says which.
            } catch (_: SecurityException) {
                // The permission was taken back while open.
            } finally {
                watchdog.cancel()
                publish(mine) { if (it is LinkState.Failed) it else LinkState.Failed(LinkFailure.NoAnswer) }
                closeQuietly(sock)
            }
        }
    }

    /** Closes the connection, if open; the state goes back to closed. */
    fun close() {
        job?.let {
            it.cancel()
            closing = it
        }
        job = null
        val sock = synchronized(lock) {
            session = null
            _state.value = LinkState.Closed
            socket.also { socket = null }
        }
        sock?.let(::closeQuietly)
    }

    /** Asks the set to change its noise control; the state follows when the set reports the change. */
    fun setMode(mode: ListeningMode) {
        val sock = socket ?: return
        if (_state.value !is LinkState.Open) return
        scope.launch(Dispatchers.IO) {
            writes.withLock {
                try {
                    sock.outputStream.write(Aap.setMode(mode))
                } catch (_: IOException) {
                    // The read loop sees the connection go and says so.
                }
            }
        }
    }

    private fun hear(mine: Any, event: AapEvent?, onModel: (String) -> Unit) {
        when (event) {
            null -> Unit
            is AapEvent.Opened -> if (!event.accepted) publish(mine) { LinkState.Failed(LinkFailure.NoAnswer) } else opened(mine) { it }
            is AapEvent.Mode -> opened(mine) { it.copy(mode = event.mode) }
            is AapEvent.AllowOff -> opened(mine) { it.copy(allowOff = event.allowed) }
            is AapEvent.Ears -> opened(mine) { it.copy(anyInEar = event.anyInEar) }
            is AapEvent.ModelNumber -> {
                opened(mine) { it }
                onModel(event.number)
            }
        }
    }

    // The first answer of any kind means the session is open.
    private fun opened(mine: Any, change: (LinkState.Open) -> LinkState.Open) = publish(mine) { current ->
        when (current) {
            is LinkState.Open -> change(current)
            LinkState.Opening -> change(LinkState.Open())
            else -> current
        }
    }

    // Changes the state only while [mine] is still the current session, under the lock that
    // close takes: a session closed a moment ago must not leave its last word on a closed link.
    private fun publish(mine: Any, change: (LinkState) -> LinkState) {
        synchronized(lock) { if (session === mine) _state.update(change) }
    }

    private fun fail(mine: Any, sock: BluetoothSocket) {
        publish(mine) { LinkState.Failed(LinkFailure.NoAnswer) }
        closeQuietly(sock)
    }

    // Android 17 lets apps open this channel; before it there is no public way, and the hidden
    // one is not used, so the controls say the phone cannot.
    @SuppressLint("MissingPermission")
    private fun createSocket(device: BluetoothDevice): BluetoothSocket? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) return null
        return try {
            createL2cap(device)
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        }
    }

    // The range the SDK marks on the channel number is that of Low Energy channels. The classic
    // channel the sets use lies above it; Android 16 refuses it (caught above as the phone
    // cannot) and Android 17 takes it.
    @RequiresApi(Build.VERSION_CODES.BAKLAVA)
    @SuppressLint("MissingPermission", "Range")
    private fun createL2cap(device: BluetoothDevice): BluetoothSocket {
        val settings = BluetoothSocketSettings.Builder()
            .setSocketType(BluetoothSocket.TYPE_L2CAP)
            .setL2capPsm(Aap.PSM)
            .setAuthenticationRequired(false)
            .setEncryptionRequired(false)
            .build()
        return device.createUsingSocketSettings(settings)
    }

    private fun closeQuietly(sock: BluetoothSocket) {
        try {
            sock.close()
        } catch (_: IOException) {
        }
    }
}
