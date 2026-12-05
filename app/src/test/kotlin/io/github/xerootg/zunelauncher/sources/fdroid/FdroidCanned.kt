package io.github.xerootg.zunelauncher.sources.fdroid

import java.io.File
import java.nio.file.Files

/** The canned catalogue: a small index and signed entries made for these tests, never downloaded. */
object FdroidCanned {
    /** SHA-256 of the certificate the canned entries were signed with. */
    const val TEST_PIN = "3a43d4ce060ce69f6bf03e0b27c6bef79d0e7032cd535c62cc36aee84186b86b"

    /** The timestamp the canned signed entry gives. */
    const val ENTRY_TIME = 1710000000001L

    /** A phone on Android 15 with a 64-bit processor, its owner reading German first. */
    val phone = Device(sdk = 35, abis = listOf("arm64-v8a"), locales = listOf("de-AT", "en-GB"))

    fun bytes(name: String): ByteArray = FdroidCanned::class.java.getResourceAsStream("/fdroid/$name")!!.use { it.readBytes() }

    fun text(name: String): String = bytes(name).toString(Charsets.UTF_8)

    /** The resource [name] as a file of its own in a fresh folder. */
    fun file(name: String): File = File(Files.createTempDirectory("fdroid").toFile(), name).apply { writeBytes(bytes(name)) }

    fun parse(device: Device = phone): Pair<CatalogueHead, List<CatalogueApp>> {
        val apps = ArrayList<CatalogueApp>()
        val head = IndexParser(device).parse(text("index-v2.json").reader()) { apps += it }
        return head to apps
    }
}
