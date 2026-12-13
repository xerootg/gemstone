package io.github.xerootg.gemstone.audiodev

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.audiodev_uniffi.AudioDeviceSession
import uniffi.audiodev_uniffi.FfiChannelSpec
import uniffi.audiodev_uniffi.FfiDeviceCommand
import uniffi.audiodev_uniffi.FfiDeviceDescriptor
import uniffi.audiodev_uniffi.FfiEqBand
import uniffi.audiodev_uniffi.FfiProtocolId
import uniffi.audiodev_uniffi.FfiSettingValue
import uniffi.audiodev_uniffi.FfiTransportKind
import uniffi.audiodev_uniffi.allProtocolsMarkdown
import uniffi.audiodev_uniffi.detectDevice

/**
 * End-to-end JVM tests through the real compiled Rust `libaudiodev_uniffi.so` library via UniFFI,
 * verifying Bose BMAP, Apple AAP, Qualcomm GAIA v3, Qudelix/FiiO Bluetooth DACs, Surface, generic
 * USB DAC fallback, Markdown doc generation, and the Metro horizontal-plane EQ slider math.
 */
class AudioDevLibraryTest {
    private fun bmapPacket(fblock: Int, func: Int, op: Int, payload: ByteArray): ByteArray =
        byteArrayOf(fblock.toByte(), func.toByte(), (op and 0x0f).toByte(), payload.size.toByte()) + payload

    @Test
    fun boseBmapFullControlsAndThreeBandEqRoundTripThroughRust() {
        val desc = FfiDeviceDescriptor(
            name = "Bose QC Ultra",
            address = "AA:BB:CC:DD:EE:FF",
            transports = listOf(FfiTransportKind.BLUETOOTH_CLASSIC),
            vendorId = 0x009eu.toUShort(),
            productId = 0x4082u.toUShort(),
            serviceUuids = listOf("00000000-deca-fade-deca-deafdecacaff"),
            standardBattery = null,
            activeCodec = "aptX Adaptive",
            sampleRateHz = null,
            bitDepth = null,
        )
        val match = detectDevice(desc)
        assertEquals(FfiProtocolId.BOSE_BMAP, match.protocol)
        assertTrue(match.verified)
        val boseChan = match.channel as FfiChannelSpec.Rfcomm
        assertEquals("00001101-0000-1000-8000-00805f9b34fb", boseChan.uuid)

        val session = AudioDeviceSession(match.protocol, desc)
        try {
            assertEquals(1, session.initialPackets().size)
            val batOutcome = session.feedBytes(bmapPacket(2, 2, 3, byteArrayOf(84, 0x03, 0x20, 0)))
            assertEquals(1, batOutcome.outgoing.size)
            val wire = bmapPacket(0, 5, 3, "10.12.1".toByteArray()) +
                bmapPacket(1, 2, 3, byteArrayOf(0) + "QC Ultra 2".toByteArray()) +
                bmapPacket(31, 3, 3, byteArrayOf(0)) +
                bmapPacket(1, 5, 3, byteArrayOf(11, 2, 3)) +
                bmapPacket(31, 10, 3, byteArrayOf(2, 1, 2, 1, 1)) +
                bmapPacket(1, 11, 3, byteArrayOf(1, 2, 0x0f)) +
                bmapPacket(1, 10, 3, byteArrayOf(1)) +
                bmapPacket(1, 24, 3, byteArrayOf(1)) +
                bmapPacket(1, 7, 3, byteArrayOf((-10).toByte(), 10, 3, 0, (-10).toByte(), 10, 0, 1, (-10).toByte(), 10, (-2).toByte(), 2))

            val outcome = session.feedBytes(wire)
            assertTrue(outcome.stateChanged)

            val st = session.state()
            assertEquals("QC Ultra 2", st.product)
            assertEquals("10.12.1", st.firmware)
            assertEquals(84.toUByte(), st.battery)
            assertEquals(8.toUByte(), st.ancStrength)
            assertTrue(st.modes.size >= 4)
            assertNotNull(st.eq)
            assertEquals(3, st.eq!!.bands.size)
            assertEquals(3.0f, st.eq!!.bands[0].valueDb, 0.01f)
            assertEquals(-2.0f, st.eq!!.bands[2].valueDb, 0.01f)

            val eqPkts = session.buildCommand(FfiDeviceCommand.SetEqBand("bass", 6.0f))
            assertEquals(1, eqPkts.size)
            assertEquals(6.0f, session.state().eq!!.bands[0].valueDb, 0.01f)

            val md = session.describeMarkdown()
            assertTrue(md.contains("QC Ultra 2"))
            assertTrue(md.contains("## Equalizer"))
        } finally {
            session.close()
        }
    }

    @Test
    fun bluetoothDacCodecFlagsAndTenBandEqWorkUniformly() {
        val desc = FfiDeviceDescriptor(
            name = "Qudelix-5K",
            address = "11:22:33:44:55:66",
            transports = listOf(FfiTransportKind.BLUETOOTH_CLASSIC),
            vendorId = null,
            productId = null,
            serviceUuids = listOf("00001101-0000-1000-8000-00805f9b34fb"),
            standardBattery = 78u.toUByte(),
            activeCodec = "LDAC",
            sampleRateHz = null,
            bitDepth = null,
        )
        val match = detectDevice(desc)
        assertEquals(FfiProtocolId.QUDELIX_QX, match.protocol)

        val session = AudioDeviceSession(match.protocol, desc)
        try {
            val pkts = session.buildCommand(FfiDeviceCommand.SetSetting("bt-codecs", "ldac,aptx-adaptive,aac"))
            assertEquals(1, pkts.size)
            val st = session.state()
            val codecs = st.settings.first { it.key == "bt-codecs" }.value as FfiSettingValue.StringList
            assertEquals(listOf("ldac", "aptx-adaptive", "aac"), codecs.values)
            assertEquals(10, st.eq!!.bands.size)
        } finally {
            session.close()
        }
    }

    @Test
    fun sennheiserSurfaceAndGenericUsbDacAllResolveAndRenderDocs() {
        val m3 = FfiDeviceDescriptor(
            name = "MOMENTUM 3",
            address = "44:55:66:77:88:99",
            transports = listOf(FfiTransportKind.BLUETOOTH_CLASSIC),
            vendorId = null,
            productId = null,
            serviceUuids = listOf(
                "00000000-deca-fade-deca-deafdecacaff",
                "1ddce62a-ecb1-4455-8153-0743c87aec9f",
                "931c7e8a-540f-4686-b798-e8df0a2ad9f7",
            ),
            standardBattery = 80u.toUByte(),
            activeCodec = "aptX",
            sampleRateHz = null,
            bitDepth = null,
        )
        val m3Match = detectDevice(m3)
        assertEquals(FfiProtocolId.SENNHEISER_NAUTILUS, m3Match.protocol)
        val m3Chan = m3Match.channel as FfiChannelSpec.Rfcomm
        assertEquals("1ddce62a-ecb1-4455-8153-0743c87aec9f", m3Chan.uuid)
        AudioDeviceSession(m3Match.protocol, m3).use { sess ->
            assertEquals(1, sess.initialPackets().size)
            assertEquals(FfiProtocolId.SENNHEISER_NAUTILUS, sess.state().protocol)
            assertEquals(3, sess.state().eq!!.bands.size)
        }

        val gaia = FfiDeviceDescriptor(
            name = "MOMENTUM 4",
            address = "22:33:44:55:66:77",
            transports = listOf(FfiTransportKind.BLUETOOTH_CLASSIC),
            vendorId = 0x0495u.toUShort(),
            productId = null,
            serviceUuids = listOf("a2129ff3-081b-4c45-8afe-469d9c4842ec"),
            standardBattery = 95u.toUByte(),
            activeCodec = "aptX Adaptive",
            sampleRateHz = null,
            bitDepth = null,
        )
        assertEquals(FfiProtocolId.QUALCOMM_GAIA, detectDevice(gaia).protocol)

        val surface = FfiDeviceDescriptor(
            name = "Surface Headphones",
            address = "33:44:55:66:77:88",
            transports = listOf(FfiTransportKind.BLUETOOTH_CLASSIC),
            vendorId = null,
            productId = null,
            serviceUuids = listOf("00001107-d102-11e1-9b23-00025b00a5a5"),
            standardBattery = 60u.toUByte(),
            activeCodec = "SBC",
            sampleRateHz = null,
            bitDepth = null,
        )
        val surfaceMatch = detectDevice(surface)
        assertEquals(FfiProtocolId.MICROSOFT_SURFACE, surfaceMatch.protocol)
        val surfaceChan = surfaceMatch.channel as FfiChannelSpec.Rfcomm
        assertEquals("00001107-d102-11e1-9b23-00025b00a5a5", surfaceChan.uuid)
        AudioDeviceSession(surfaceMatch.protocol, surface).use { sess ->
            assertEquals(2, sess.initialPackets().size)
            assertEquals(FfiProtocolId.MICROSOFT_SURFACE, sess.state().protocol)
            assertEquals(5, sess.state().eq!!.bands.size)
        }

        val usb = FfiDeviceDescriptor(
            name = "Apple USB-C Audio",
            address = "/dev/bus/usb/001/002",
            transports = listOf(FfiTransportKind.USB_AUDIO),
            vendorId = 0x05acu.toUShort(),
            productId = 0x110au.toUShort(),
            serviceUuids = emptyList(),
            standardBattery = null,
            activeCodec = null,
            sampleRateHz = 48000u,
            bitDepth = 24u.toUByte(),
        )
        val usbMatch = detectDevice(usb)
        assertEquals(FfiProtocolId.GENERIC_AUDIO, usbMatch.protocol)

        val catalog = allProtocolsMarkdown()
        assertTrue(catalog.contains("Bose BMAP"))
        assertTrue(catalog.contains("Apple AAP"))
        assertTrue(catalog.contains("Qualcomm GAIA"))
        assertTrue(catalog.contains("Sennheiser Nautilus"))
        assertTrue(catalog.contains("Qudelix QX"))
        assertTrue(catalog.contains("FiiO Control"))
        assertTrue(catalog.contains("Microsoft Surface"))
    }

    @Test
    fun metroEqSliderMathSnapsAndFormatsCleanly() {
        val band = FfiEqBand("bass", "bass", 100u, -10f, 10f, 1f, 0f)
        assertEquals(10f, yToBandValue(0f, 100f, band), 0.01f)
        assertEquals(0f, yToBandValue(50f, 100f, band), 0.01f)
        assertEquals(-10f, yToBandValue(100f, 100f, band), 0.01f)
        assertEquals("+3", formatDb(3f))
        assertEquals("0", formatDb(0f))
        assertEquals("-2.5", formatDb(-2.5f))
        assertEquals(5L, xToRangeValue(50f, 100f, 0L, 10L, 1L))
    }

    @Test
    fun boseBleSegmentationEncodesAndReassemblesFrames() {
        assertTrue(encodeBoseBleSegments(ByteArray(0), 19).isEmpty())

        val shortPkt = byteArrayOf(2, 2, 1, 0)
        val singleSeg = encodeBoseBleSegments(shortPkt, 19)
        assertEquals(1, singleSeg.size)
        assertEquals(0x00.toByte(), singleSeg[0][0])

        val reassembler = BoseBleReassembler()
        assertTrue(shortPkt.contentEquals(reassembler.feed(singleSeg[0])))

        // Exact chunk-size multiple (38 bytes / 19 = 2 segments).
        val exactMulti = ByteArray(38) { it.toByte() }
        val exactSegs = encodeBoseBleSegments(exactMulti, 19)
        assertEquals(2, exactSegs.size)
        assertEquals(null, reassembler.feed(exactSegs[0]))
        assertTrue(exactMulti.contentEquals(reassembler.feed(exactSegs[1])))

        // 48-byte MODE_CONFIG frame split across 3 segments of 19 bytes.
        val longPkt = ByteArray(48) { (it + 1).toByte() }
        val segs = encodeBoseBleSegments(longPkt, 19)
        assertEquals(3, segs.size)
        assertEquals(0x20.toByte(), segs[0][0])
        assertEquals(0x21.toByte(), segs[1][0])
        assertEquals(0x22.toByte(), segs[2][0])
        assertEquals(null, reassembler.feed(segs[0]))
        assertEquals(null, reassembler.feed(segs[1]))
        val assembled = reassembler.feed(segs[2])
        assertNotNull(assembled)
        assertTrue(longPkt.contentEquals(assembled!!))

        // Max 16 segments succeeds; 17 segments throws IOException.
        assertEquals(16, encodeBoseBleSegments(ByteArray(16 * 19), 19).size)
        var threw = false
        try {
            encodeBoseBleSegments(ByteArray(16 * 19 + 1), 19)
        } catch (_: java.io.IOException) {
            threw = true
        }
        assertTrue(threw)

        // Malformed inputs: < 2 bytes, segIdx > maxIdx (0x01), mismatched maxIdx, out-of-order.
        assertEquals(null, reassembler.feed(byteArrayOf(0x00)))
        assertEquals(null, reassembler.feed(byteArrayOf(0x01, 1, 2, 3)))
        assertEquals(null, reassembler.feed(segs[0]))
        assertEquals(null, reassembler.feed(byteArrayOf(0x31, 9, 9))) // mismatched maxIdx resets
        assertEquals(null, reassembler.feed(segs[2])) // out-of-order after reset dropped
        // Recovery: single-segment frame interrupting an incomplete multi-segment frame succeeds.
        assertEquals(null, reassembler.feed(segs[0]))
        assertTrue(shortPkt.contentEquals(reassembler.feed(singleSeg[0])))
    }
}
