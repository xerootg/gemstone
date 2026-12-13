package io.github.xerootg.gemstone.audiodev

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothSocket
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import io.github.xerootg.gemstone.earbuds.AapChannel
import io.github.xerootg.gemstone.earbuds.aapChannel
import io.github.xerootg.gemstone.earbuds.ensureBluetoothHiddenApiExempt
import uniffi.audiodev_uniffi.FfiChannelSpec
import uniffi.audiodev_uniffi.FfiProtocolId
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Blocking byte transport for an `audiodev` session (Bluetooth RFCOMM, L2CAP, BLE GATT, or
 * scripted test channel). Never logs Bluetooth addresses or raw payloads.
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
private val BoseRwnSecureUuid = UUID.fromString("C65B8F2F-AEE2-4C89-B758-BC4892D6F2D8")
private val BoseRwnUnsecureUuid = UUID.fromString("D417C028-9818-4354-99D1-2AC09D074591")
private val CccdUuid = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

/**
 * Returns the ordered list of Android Bluetooth transport routes to try for [spec] on [device].
 *
 * Android's RFCOMM socket creation usually succeeds even when SDP lookup or security negotiation
 * will later fail inside [BluetoothSocket.connect], so callers must iterate through these
 * candidates and advance on connect [IOException] rather than only on socket creation failure.
 *
 * For Bose BMAP devices, both BLE GATT (used when the headset is connected over LE Audio) and
 * Classic SPP RFCOMM are offered, ordered by whether the headset is currently on LE Audio.
 */
@SuppressLint("MissingPermission")
internal fun bluetoothChannelCandidates(
    context: Context,
    device: BluetoothDevice,
    spec: FfiChannelSpec,
    protocol: FfiProtocolId,
    preferBle: Boolean = false,
): List<ChannelCandidate> = when (spec) {
    is FfiChannelSpec.L2cap -> listOf(
        ChannelCandidate("l2cap") { aapChannel(device)?.let(::AapByteChannel) },
    )
    is FfiChannelSpec.Rfcomm -> {
        val rfcomm = rfcommCandidates(device, spec.uuid, spec.channels)
        if (protocol == FfiProtocolId.BOSE_BMAP) {
            val gatt = ChannelCandidate("ble-gatt-bmap") { BoseBleGattByteChannel(context, device) }
            if (preferBle) listOf(gatt) + rfcomm else rfcomm + gatt
        } else {
            rfcomm
        }
    }
    is FfiChannelSpec.Gatt -> if (protocol == FfiProtocolId.BOSE_BMAP) {
        listOf(ChannelCandidate("ble-gatt-bmap") { BoseBleGattByteChannel(context, device) })
    } else {
        emptyList()
    }
    is FfiChannelSpec.UsbHid, FfiChannelSpec.None -> emptyList()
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

/**
 * Encodes a raw BMAP packet into Bose BLE GATT segments with a 1-byte header
 * `((totalSegments - 1) << 4) | segmentIndex`.
 */
internal fun encodeBoseBleSegments(rawBmap: ByteArray, maxPayloadPerSegment: Int): List<ByteArray> {
    if (rawBmap.isEmpty()) return emptyList()
    val chunkSize = maxPayloadPerSegment.coerceAtLeast(1)
    val total = (rawBmap.size - 1) / chunkSize + 1
    if (total > 16) throw IOException("BMAP packet too large for BLE segmentation")
    val maxIdx = total - 1
    return List(total) { idx ->
        val start = idx * chunkSize
        val end = minOf(start + chunkSize, rawBmap.size)
        val out = ByteArray(1 + (end - start))
        out[0] = ((maxIdx shl 4) or idx).toByte()
        System.arraycopy(rawBmap, start, out, 1, end - start)
        out
    }
}

/** Reassembles Bose BLE GATT notifications (1-byte segmentation header) back into raw BMAP bytes. */
internal class BoseBleReassembler {
    private val buf = ByteArrayOutputStream()
    private var expectedMax = -1
    private var nextSeg = 0

    fun feed(notification: ByteArray): ByteArray? {
        if (notification.size < 2) return null
        val hdr = notification[0].toInt() and 0xFF
        val maxIdx = (hdr ushr 4) and 0x0F
        val segIdx = hdr and 0x0F
        if (segIdx > maxIdx) {
            reset()
            return null
        }
        val payloadLen = notification.size - 1
        if (maxIdx == 0) {
            reset()
            return notification.copyOfRange(1, notification.size)
        }
        if (segIdx == 0) {
            buf.reset()
            if (payloadLen > MaxReassemblyBytes) {
                reset()
                return null
            }
            expectedMax = maxIdx
            nextSeg = 1
            buf.write(notification, 1, payloadLen)
            return null
        }
        if (maxIdx != expectedMax || segIdx != nextSeg || buf.size() + payloadLen > MaxReassemblyBytes) {
            reset()
            return null
        }
        buf.write(notification, 1, payloadLen)
        if (segIdx == maxIdx) {
            val complete = buf.toByteArray()
            reset()
            return complete
        }
        nextSeg++
        return null
    }

    private fun reset() {
        buf.reset()
        expectedMax = -1
        nextSeg = 0
    }

    private companion object {
        const val MaxReassemblyBytes = 8192
    }
}

/**
 * Blocking [ByteChannel] speaking Bose BMAP over BLE GATT (service `0xFEBE`, secure/unsecure RWN
 * characteristic with 1-byte segmentation framing) so headsets connected over LE Audio work
 * without opening a separate BR/EDR link.
 */
@SuppressLint("MissingPermission")
private class BoseBleGattByteChannel(
    private val context: Context,
    private val device: BluetoothDevice,
) : ByteChannel {
    private class PendingWrite {
        val latch = CountDownLatch(1)
        @Volatile var status = BluetoothGatt.GATT_FAILURE
    }

    private val lock = Any()
    private val writeLock = Any()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var gatt: BluetoothGatt? = null
    @Volatile private var rwnChar: BluetoothGattCharacteristic? = null
    @Volatile private var mtu = 23
    @Volatile private var closed = false
    @Volatile private var disconnected = false
    private val servicesRequested = AtomicBoolean(false)
    private val servicesHandled = AtomicBoolean(false)
    private val readyLatch = CountDownLatch(1)
    private val readyError = AtomicReference<String?>(null)
    private var activeWrite: PendingWrite? = null
    private var mtuFallbackRunnable: Runnable? = null
    private val rxQueue = ArrayBlockingQueue<ByteArray>(RxQueueCapacity)
    private val reassembler = BoseBleReassembler()
    private var leftover: ByteArray? = null
    private var leftoverOff = 0

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (closed) return
            when {
                status == BluetoothGatt.GATT_SUCCESS && newState == BluetoothProfile.STATE_CONNECTED -> {
                    Log.d(TransportTag, "ble-gatt connected, requesting mtu")
                    if (g.requestMtu(512)) {
                        // Some BLE stacks omit onMtuChanged when MTU is already negotiated on the ACL.
                        val fallback = Runnable {
                            if (!closed && !disconnected) requestDiscoveryOnce(g)
                        }
                        synchronized(lock) { mtuFallbackRunnable = fallback }
                        mainHandler.postDelayed(fallback, MtuFallbackMs)
                    } else {
                        requestDiscoveryOnce(g)
                    }
                }
                newState == BluetoothProfile.STATE_CONNECTING && status == BluetoothGatt.GATT_SUCCESS -> Unit
                else -> {
                    Log.d(TransportTag, "ble-gatt state=$newState status=$status")
                    failOrDisconnect("gatt disconnected (status=$status)")
                }
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, newMtu: Int, status: Int) {
            if (closed) return
            cancelMtuFallback()
            if (status == BluetoothGatt.GATT_SUCCESS && newMtu >= 23) {
                mtu = newMtu
            }
            requestDiscoveryOnce(g)
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            if (closed || !servicesHandled.compareAndSet(false, true)) return
            if (status != BluetoothGatt.GATT_SUCCESS) {
                failReady("gatt service discovery failed ($status)")
                return
            }
            val found = findCharacteristic(g, BoseRwnSecureUuid)
                ?: findCharacteristic(g, BoseRwnUnsecureUuid)
            if (found == null) {
                failReady("bose bmap gatt characteristic not found")
                return
            }
            rwnChar = found
            if (!g.setCharacteristicNotification(found, true)) {
                failReady("failed to enable bose gatt notifications")
                return
            }
            val cccd = found.getDescriptor(CccdUuid)
            if (cccd == null) {
                readyLatch.countDown()
                return
            }
            val ok = writeDescriptorCompat(g, cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
            if (!ok) {
                failReady("failed to write bose gatt cccd")
            }
        }

        override fun onDescriptorWrite(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            if (closed) return
            if (descriptor.uuid == CccdUuid && descriptor.characteristic?.uuid == rwnChar?.uuid) {
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    failReady("bose gatt cccd write failed ($status)")
                } else {
                    Log.d(TransportTag, "ble-gatt ready mtu=$mtu")
                    readyLatch.countDown()
                }
            }
        }

        override fun onCharacteristicChanged(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
        ) {
            handleIncoming(characteristic.uuid, value)
        }

        @Deprecated("Deprecated in API 33")
        @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
        override fun onCharacteristicChanged(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
        ) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                characteristic.value?.let { handleIncoming(characteristic.uuid, it) }
            }
        }

        override fun onCharacteristicWrite(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int,
        ) {
            val pw = synchronized(lock) { activeWrite } ?: return
            pw.status = status
            pw.latch.countDown()
        }
    }

    private fun cancelMtuFallback() {
        val r = synchronized(lock) {
            val cur = mtuFallbackRunnable
            mtuFallbackRunnable = null
            cur
        }
        if (r != null) mainHandler.removeCallbacks(r)
    }

    private fun requestDiscoveryOnce(g: BluetoothGatt) {
        cancelMtuFallback()
        if (!servicesRequested.compareAndSet(false, true)) return
        if (!g.discoverServices()) {
            failReady("gatt discoverServices failed")
        }
    }

    private fun findCharacteristic(g: BluetoothGatt, uuid: UUID): BluetoothGattCharacteristic? {
        for (svc in g.services) {
            val ch = svc.getCharacteristic(uuid)
            if (ch != null) return ch
        }
        return null
    }

    private fun handleIncoming(uuid: UUID, value: ByteArray) {
        if (closed || disconnected || uuid != rwnChar?.uuid) return
        val frame = synchronized(reassembler) { reassembler.feed(value) } ?: return
        if (frame.isNotEmpty()) {
            while (!rxQueue.offer(frame)) {
                rxQueue.poll()
            }
        }
    }

    private fun failReady(reason: String) {
        readyError.compareAndSet(null, reason)
        readyLatch.countDown()
    }

    private fun failOrDisconnect(reason: String) {
        cancelMtuFallback()
        val pw = synchronized(lock) {
            disconnected = true
            val cur = activeWrite
            activeWrite = null
            cur
        }
        failReady(reason)
        if (pw != null) {
            pw.status = BluetoothGatt.GATT_FAILURE
            pw.latch.countDown()
        }
        while (!rxQueue.offer(ByteArray(0))) {
            rxQueue.poll()
        }
    }

    override fun connect() {
        if (closed) throw IOException("channel closed")
        val g = try {
            device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
        } catch (e: SecurityException) {
            throw IOException(e)
        } ?: throw IOException("connectGatt returned null")
        synchronized(lock) {
            if (closed) {
                g.close()
                throw IOException("channel closed")
            }
            gatt = g
        }
        val completed = try {
            readyLatch.await(5500L, TimeUnit.MILLISECONDS)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            close()
            throw IOException("gatt connect interrupted", e)
        }
        val err = readyError.get()
        if (!completed || closed || disconnected || err != null || rwnChar == null) {
            close()
            throw IOException(err ?: "ble gatt connect timed out")
        }
    }

    override fun write(bytes: ByteArray) = synchronized(writeLock) {
        val g = synchronized(lock) {
            if (closed || disconnected) throw IOException("gatt channel closed")
            gatt
        } ?: throw IOException("gatt not connected")
        val ch = rwnChar ?: throw IOException("gatt characteristic unavailable")
        val writeType = if ((ch.properties and BluetoothGattCharacteristic.PROPERTY_WRITE) != 0) {
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        } else {
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        }
        val segments = encodeBoseBleSegments(bytes, (mtu - 4).coerceAtLeast(19))
        for (seg in segments) {
            val pw = PendingWrite()
            synchronized(lock) {
                if (closed || disconnected) throw IOException("gatt channel closed")
                activeWrite = pw
            }
            try {
                val started = writeCharacteristicCompat(g, ch, seg, writeType)
                if (!started) throw IOException("gatt characteristic write rejected")
                val ok = try {
                    pw.latch.await(2500L, TimeUnit.MILLISECONDS)
                } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw IOException("gatt write interrupted", e)
                }
                if (!ok || closed || disconnected || pw.status != BluetoothGatt.GATT_SUCCESS) {
                    throw IOException("gatt write failed (status=${pw.status})")
                }
            } finally {
                synchronized(lock) {
                    if (activeWrite === pw) activeWrite = null
                }
            }
        }
    }

    override fun read(buffer: ByteArray): Int {
        if (buffer.isEmpty()) return 0
        val pending = leftover
        if (pending != null) {
            val avail = pending.size - leftoverOff
            val count = minOf(avail, buffer.size)
            System.arraycopy(pending, leftoverOff, buffer, 0, count)
            leftoverOff += count
            if (leftoverOff >= pending.size) {
                leftover = null
                leftoverOff = 0
            }
            return count
        }
        if ((closed || disconnected) && rxQueue.isEmpty()) return -1
        val next = try {
            rxQueue.take()
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return -1
        }
        if (next.isEmpty()) return -1
        val count = minOf(next.size, buffer.size)
        System.arraycopy(next, 0, buffer, 0, count)
        if (count < next.size) {
            leftover = next
            leftoverOff = count
        }
        return count
    }

    override fun close() {
        val g = synchronized(lock) {
            if (closed) return
            closed = true
            val cur = gatt
            gatt = null
            cur
        }
        failOrDisconnect("closed")
        if (g != null) {
            try {
                g.disconnect()
            } catch (_: Exception) {
            }
            try {
                g.close()
            } catch (_: Exception) {
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun writeDescriptorCompat(
        g: BluetoothGatt,
        descriptor: BluetoothGattDescriptor,
        value: ByteArray,
    ): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        g.writeDescriptor(descriptor, value) == BluetoothStatusCodes.SUCCESS
    } else {
        descriptor.value = value
        g.writeDescriptor(descriptor)
    }

    @Suppress("DEPRECATION")
    private fun writeCharacteristicCompat(
        g: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        value: ByteArray,
        writeType: Int,
    ): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        g.writeCharacteristic(characteristic, value, writeType) == BluetoothStatusCodes.SUCCESS
    } else {
        characteristic.writeType = writeType
        characteristic.value = value
        g.writeCharacteristic(characteristic)
    }

    private companion object {
        const val RxQueueCapacity = 256
        const val MtuFallbackMs = 1000L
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
