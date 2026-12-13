package io.github.xerootg.gemstone.earbuds

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.bluetooth.BluetoothSocketSettings
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import io.github.xerootg.gemstone.earbuds.capod.Aap
import io.github.xerootg.gemstone.earbuds.capod.HiddenApiBypass
import java.io.IOException
import java.lang.reflect.InvocationTargetException

/**
 * One connection to a set, as [AapLink] uses it: the Bluetooth channel on the phone, a scripted
 * set in tests. Every call may block, and throws [IOException] once the connection is gone.
 */
interface AapChannel {
    fun connect()

    fun write(frame: ByteArray)

    /** Reads one whole frame into [buffer]: its length, or -1 once the set has closed the connection. */
    fun read(buffer: ByteArray): Int

    /** Ends the connection, and with it any connect or read still waiting; never throws. */
    fun close()
}

/**
 * The channel to [device], or null when this phone will not make one by either route: the public
 * socket settings, then the hidden classic channel call (see [openSocket]). Why a route failed goes
 * to the log under [LogTag], so a phone that refuses can be read from logcat.
 */
@SuppressLint("MissingPermission")
fun aapChannel(device: BluetoothDevice): AapChannel? {
    val public = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
        { publicL2cap(device) }
    } else {
        null
    }
    val log: (String) -> Unit = { Log.d(LogTag, it) }
    return openSocket(public, { hiddenL2cap(device, log) }, log)?.let { SocketChannel(it, log) }
}

private const val LogTag = "EarbudsChannel"

/**
 * Opens a socket by [public], when this Android has it, and falls back to [hidden] when it refuses;
 * null when both fail. A refused permission ends it at once, as the hidden route needs the same
 * one. Each failure is [log]ged by its class and message only, never the set's address or a frame,
 * and so is the route that opened the socket, so a later failure can be told apart from a refusal.
 */
internal fun <S : Any> openSocket(public: (() -> S)?, hidden: () -> S, log: (String) -> Unit): S? {
    if (public != null) {
        try {
            return public().also { log("opened by public route") }
        } catch (e: SecurityException) {
            log("public route: ${e.describe()}")
            return null
        } catch (e: IllegalArgumentException) {
            log("public route refused: ${e.describe()}")
        } catch (e: IOException) {
            log("public route failed: ${e.describe()}")
        } catch (e: RuntimeException) {
            // Any other refusal from the builder or the platform still leaves the hidden route.
            log("public route failed: ${e.describe()}")
        }
    }
    return try {
        hidden().also { log("opened by hidden route") }
    } catch (e: InvocationTargetException) {
        log("hidden route failed: ${(e.cause ?: e).describe()}")
        null
    } catch (e: Exception) {
        // Anything else: the method is gone, the exemption did not take, the socket was refused.
        log("hidden route failed: ${e.describe()}")
        null
    }
}

private fun Throwable.describe(): String = "${javaClass.simpleName}: $message"

// The public builder takes only channel numbers in the Low Energy range, whatever the socket
// type, so it refuses the classic channel the sets use; it is still tried first, in case a later
// Android accepts it.
@RequiresApi(Build.VERSION_CODES.BAKLAVA)
@SuppressLint("MissingPermission", "Range")
private fun publicL2cap(device: BluetoothDevice): BluetoothSocket {
    val settings = BluetoothSocketSettings.Builder()
        .setSocketType(BluetoothSocket.TYPE_L2CAP)
        .setL2capPsm(Aap.PSM)
        .setAuthenticationRequired(false)
        .setEncryptionRequired(false)
        .build()
    return device.createUsingSocketSettings(settings)
}

// The platform's own classic channel call, hidden from apps. Only the Bluetooth classes are
// exempted from the hidden-interface check, once per process; a failed try is made again next time.
// The exemption replaces the process's whole list, so this must stay its only caller.
private val bluetoothExempt = lazy { HiddenApiBypass.setExemptions("Landroid/bluetooth/") }

internal fun ensureBluetoothHiddenApiExempt(log: (String) -> Unit = {}) {
    try {
        bluetoothExempt.value
    } catch (e: Exception) {
        log("exemption failed: ${e.describe()}")
    }
}

// Lint warns this lookup throws for apps; the exemption above is what lets it through. When the
// exemption cannot be set the call is still tried, as some older versions allow it without one.
@SuppressLint("MissingPermission", "SoonBlockedPrivateApi")
private fun hiddenL2cap(device: BluetoothDevice, log: (String) -> Unit): BluetoothSocket {
    ensureBluetoothHiddenApiExempt(log)
    val create = BluetoothDevice::class.java.getDeclaredMethod("createInsecureL2capSocket", Int::class.javaPrimitiveType)
    return create.invoke(device, Aap.PSM) as BluetoothSocket
}

private class SocketChannel(private val socket: BluetoothSocket, private val log: (String) -> Unit) : AapChannel {
    @SuppressLint("MissingPermission")
    override fun connect() {
        try {
            socket.connect()
        } catch (e: SecurityException) {
            // The permission was taken back meanwhile; to the link that is a connection that failed.
            log("connect failed: ${e.describe()}")
            throw IOException(e)
        } catch (e: IOException) {
            log("connect failed: ${e.describe()}")
            throw e
        }
        log("connected")
    }

    override fun write(frame: ByteArray) = socket.outputStream.write(frame)

    // The channel keeps frames apart, so each read is one whole frame.
    override fun read(buffer: ByteArray): Int = socket.inputStream.read(buffer)

    override fun close() {
        try {
            socket.close()
        } catch (_: IOException) {
        }
    }
}
