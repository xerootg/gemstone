package io.github.xerootg.gemstone.audiodev

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.util.Log
import io.github.xerootg.gemstone.earbuds.AapChannel
import io.github.xerootg.gemstone.earbuds.aapChannel
import io.github.xerootg.gemstone.earbuds.ensureBluetoothHiddenApiExempt
import uniffi.audiodev_uniffi.FfiChannelSpec
import java.io.IOException
import java.util.UUID

/**
 * Blocking byte transport for an `audiodev` session (Bluetooth RFCOMM, L2CAP, or scripted test
 * channel). Never logs Bluetooth addresses or raw payloads.
 */
interface ByteChannel {
    fun connect()
    fun write(bytes: ByteArray)
    fun read(buffer: ByteArray): Int
    fun close()
}

/** One candidate transport route to try connecting in order. */
internal class ChannelCandidate(
    val label: String,
    val open: () -> ByteChannel?,
)

private const val TransportTag = "AudioDevChannel"

/**
 * Returns the ordered list of Android Bluetooth transport routes to try for [spec] on [device].
 *
 * Android's RFCOMM socket creation usually succeeds even when SDP lookup or security negotiation
 * will later fail inside [BluetoothSocket.connect], so callers must iterate through these
 * candidates and advance on connect [IOException] rather than only on socket creation failure.
 */
@SuppressLint("MissingPermission")
internal fun bluetoothChannelCandidates(device: BluetoothDevice, spec: FfiChannelSpec): List<ChannelCandidate> =
    when (spec) {
        is FfiChannelSpec.L2cap -> listOf(
            ChannelCandidate("l2cap") { aapChannel(device)?.let(::AapByteChannel) },
        )
        is FfiChannelSpec.Rfcomm -> rfcommCandidates(device, spec.uuid, spec.channels)
        is FfiChannelSpec.Gatt, is FfiChannelSpec.UsbHid, FfiChannelSpec.None -> emptyList()
    }

@SuppressLint("MissingPermission")
private fun rfcommCandidates(
    device: BluetoothDevice,
    uuidStr: String,
    channels: ByteArray,
): List<ChannelCandidate> = buildList {
    val uuid = runCatching { UUID.fromString(uuidStr) }.getOrNull()
    if (uuid != null) {
        add(
            ChannelCandidate("rfcomm-secure") {
                try {
                    RfcommByteChannel(device.createRfcommSocketToServiceRecord(uuid))
                } catch (e: IOException) {
                    Log.d(TransportTag, "rfcomm secure socket creation failed: ${e.message}")
                    null
                }
            },
        )
        add(
            ChannelCandidate("rfcomm-insecure") {
                try {
                    RfcommByteChannel(device.createInsecureRfcommSocketToServiceRecord(uuid))
                } catch (e: IOException) {
                    Log.d(TransportTag, "rfcomm insecure socket creation failed: ${e.message}")
                    null
                }
            },
        )
    }
    // Fallback by RFCOMM channel number when SDP lookup misses on some headsets.
    for (raw in channels) {
        val channelNum = raw.toInt() and 0xFF
        if (channelNum <= 0) continue
        add(
            ChannelCandidate("rfcomm-ch$channelNum") {
                try {
                    ensureBluetoothHiddenApiExempt { Log.d(TransportTag, it) }
                    val m = BluetoothDevice::class.java.getMethod(
                        "createRfcommSocket",
                        Int::class.javaPrimitiveType,
                    )
                    (m.invoke(device, channelNum) as? BluetoothSocket)?.let(::RfcommByteChannel)
                } catch (e: SecurityException) {
                    throw e
                } catch (e: Exception) {
                    Log.d(TransportTag, "rfcomm channel $channelNum fallback failed: ${e.javaClass.simpleName}")
                    null
                }
            },
        )
    }
}

private class AapByteChannel(private val inner: AapChannel) : ByteChannel {
    override fun connect() = inner.connect()
    override fun write(bytes: ByteArray) = inner.write(bytes)
    override fun read(buffer: ByteArray): Int = inner.read(buffer)
    override fun close() = inner.close()
}

private class RfcommByteChannel(private val socket: BluetoothSocket) : ByteChannel {
    @SuppressLint("MissingPermission")
    override fun connect() {
        try {
            socket.connect()
        } catch (e: SecurityException) {
            throw IOException(e)
        }
    }

    override fun write(bytes: ByteArray) {
        socket.outputStream.write(bytes)
        socket.outputStream.flush()
    }

    override fun read(buffer: ByteArray): Int = socket.inputStream.read(buffer)

    override fun close() {
        try {
            socket.close()
        } catch (_: IOException) {
        }
    }
}
