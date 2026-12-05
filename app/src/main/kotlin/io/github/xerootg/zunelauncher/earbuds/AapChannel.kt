package io.github.xerootg.zunelauncher.earbuds

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.bluetooth.BluetoothSocketSettings
import android.os.Build
import androidx.annotation.RequiresApi
import io.github.xerootg.zunelauncher.earbuds.capod.Aap
import java.io.IOException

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
 * The channel to [device], or null when this phone will not make one. Android 17 lets apps open
 * it; before it there is no public way, and the hidden one is not used, so the controls say the
 * phone cannot.
 */
@SuppressLint("MissingPermission")
fun aapChannel(device: BluetoothDevice): AapChannel? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) return null
    return try {
        SocketChannel(createL2cap(device))
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: IOException) {
        null
    } catch (_: SecurityException) {
        null
    }
}

// The range the SDK marks on the channel number is that of Low Energy channels. The classic
// channel the sets use lies above it; Android 16 refuses it (caught above as the phone cannot)
// and Android 17 takes it.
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

private class SocketChannel(private val socket: BluetoothSocket) : AapChannel {
    @SuppressLint("MissingPermission")
    override fun connect() = try {
        socket.connect()
    } catch (e: SecurityException) {
        // The permission was taken back meanwhile; to the link that is a connection that failed.
        throw IOException(e)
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
