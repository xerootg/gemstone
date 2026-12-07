package io.github.xerootg.gemstone.keep

import kotlinx.coroutines.runBlocking
import okhttp3.internal.tls.OkHostnameVerifier
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.ByteBuffer
import java.security.Provider
import java.security.cert.X509Certificate
import java.util.Collections
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager
import kotlin.concurrent.thread

class NoAlpnHttpsTest {
    private val localhost = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
    private val trusting = HandshakeCertificates.Builder().addTrustedCertificate(localhost.certificate).build()
    private val closers = ArrayList<() -> Unit>()

    @After
    fun close() = closers.forEach { it() }

    private fun server(certificate: HeldCertificate = localhost, answer: ByteArray = plain("Auth=ya29.access-1\nExpiry=1\n")) =
        TlsServer(certificate, answer).also { closers += it::close }

    private fun client(verifier: HostnameVerifier = OkHostnameVerifier) = NoAlpnHttps(trusting.sslSocketFactory(), verifier)

    // The client as the phone makes it: its TLS comes from Conscrypt, as Android's does. The JDK's
    // trust manager cannot read a Conscrypt session's server names, so it is handed over plain.
    private fun phoneClient(trust: HandshakeCertificates = trusting) = NoAlpnHttps(phoneTls(trust).socketFactory, OkHostnameVerifier)

    private fun phoneTls(trust: HandshakeCertificates = trusting): SSLContext {
        val conscrypt = Class.forName("org.conscrypt.OpenSSLProvider").getDeclaredConstructor().newInstance() as Provider
        val jdk = trust.trustManager
        val plain = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String) = jdk.checkClientTrusted(chain, authType)
            override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String) = jdk.checkServerTrusted(chain, authType)
            override fun getAcceptedIssuers(): Array<X509Certificate> = jdk.acceptedIssuers
        }
        return SSLContext.getInstance("TLS", conscrypt).apply { init(null, arrayOf(plain), null) }
    }

    @Test
    fun `the handshake offers no ALPN, though the phone's TLS offers it when asked, as OkHttp asks it to`() = runBlocking {
        val hellos = HelloRecorder().also { closers += it::close }
        // The recorder answers no handshake, so each call fails once its hello is read.
        runCatching { client().post(hellos.url, listOf("a" to "b")) }
        runCatching { phoneClient().post(hellos.url, listOf("a" to "b")) }
        // What OkHttp does to every socket on a phone, even when held to HTTP/1.1.
        runCatching {
            (phoneTls().socketFactory.createSocket("localhost", hellos.port) as SSLSocket).use { asked ->
                Class.forName("org.conscrypt.Conscrypt")
                    .getMethod("setApplicationProtocols", SSLSocket::class.java, Array<String>::class.java)
                    .invoke(null, asked, arrayOf("http/1.1"))
                asked.startHandshake()
            }
        }
        val (mine, phone, asked) = hellos.seen.toList()
        assertEquals("the hello is for the host asked for", "localhost", mine.serverName)
        assertNull("no ALPN offered", mine.alpn)
        assertEquals("localhost", phone.serverName)
        assertNull("no ALPN offered by the phone's TLS either", phone.alpn)
        assertEquals(listOf("http/1.1"), asked.alpn)
    }

    @Test
    fun `the phone's TLS posts the form and reads the answer`() = runBlocking {
        val server = server()
        assertEquals("Auth=ya29.access-1\nExpiry=1\n", phoneClient().post(server.url, listOf("a" to "b")).body)
        assertEquals("a=b", server.seen.single().body)
    }

    @Test
    fun `the form is posted over HTTP 1_1 and the answer read whatever its status`() = runBlocking {
        val server = server(answer = "HTTP/1.1 403 Forbidden\r\nContent-Length: 23\r\n\r\nError=BadAuthentication".toByteArray())
        val answer = client().post(server.url, listOf("Email" to "", "service" to "oauth2:https://x y", "Token" to "a/b+c="), listOf("User-Agent" to "GoogleAuth/1.4"))
        assertEquals(403, answer.code)
        assertEquals("Error=BadAuthentication", answer.body)
        val seen = server.seen.single()
        assertEquals("POST /auth HTTP/1.1", seen.head.first())
        assertTrue(seen.head.contains("Host: localhost:${server.port}"))
        assertTrue(seen.head.contains("Content-Type: application/x-www-form-urlencoded"))
        assertTrue(seen.head.contains("User-Agent: GoogleAuth/1.4"))
        assertTrue(seen.head.contains("Content-Length: ${seen.body.length}"))
        assertEquals(mapOf("Email" to "", "service" to "oauth2:https://x y", "Token" to "a/b+c="), FakeGoogle.form(seen.body))
    }

    @Test
    fun `a chunked answer is put back together`() = runBlocking {
        val server = server(answer = "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n5\r\nAuth=\r\nb;x=y\r\nya29.token\n\r\n0\r\n\r\n".toByteArray())
        assertEquals("Auth=ya29.token\n", client().post(server.url, emptyList()).body)
    }

    @Test
    fun `an answer that runs to the end of the connection is read whole`() = runBlocking {
        val server = server(answer = "HTTP/1.1 100 Continue\r\n\r\nHTTP/1.1 200 OK\r\n\r\nAuth=ya29.token\n".toByteArray())
        val answer = client().post(server.url, emptyList())
        assertEquals(200, answer.code)
        assertEquals("Auth=ya29.token\n", answer.body)
    }

    @Test
    fun `an answer longer than the limit is refused`() = runBlocking {
        val server = server(answer = "HTTP/1.1 200 OK\r\nContent-Length: ${NoAlpnHttps.MOST + 1}\r\n\r\n".toByteArray())
        refused { client().post(server.url, emptyList()) }
        val endless = server(answer = "HTTP/1.1 200 OK\r\n\r\n".toByteArray() + ByteArray(NoAlpnHttps.MOST + 1) { 'a'.code.toByte() })
        refused { client().post(endless.url, emptyList()) }
    }

    @Test
    fun `a certificate the phone does not trust is refused`() = runBlocking {
        val stranger = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
        val server = server(certificate = stranger)
        refused { client().post(server.url, emptyList()) }
        assertTrue("nothing was sent", server.seen.none { it.head.isNotEmpty() })
    }

    @Test
    fun `a trusted certificate for another host is refused`() = runBlocking {
        val elsewhere = HeldCertificate.Builder().addSubjectAlternativeName("elsewhere.example").build()
        val trustingElsewhere = HandshakeCertificates.Builder().addTrustedCertificate(elsewhere.certificate).build()
        val server = server(certificate = elsewhere)
        refused { NoAlpnHttps(trustingElsewhere.sslSocketFactory(), HostnameVerifier { _, _ -> true }).post(server.url, emptyList()) }
        refused { phoneClient(trustingElsewhere).post(server.url, emptyList()) }
        refused { phoneClient().post(server.url, emptyList()) }
        assertTrue("nothing was sent", server.seen.none { it.head.isNotEmpty() })
    }

    @Test
    fun `the host name is checked again once the handshake is done`() = runBlocking {
        val server = server()
        refused { client(HostnameVerifier { _, _ -> false }).post(server.url, emptyList()) }
        assertTrue("nothing was sent", server.seen.none { it.head.isNotEmpty() })
    }

    @Test
    fun `plain http is refused`() = runBlocking {
        refused { client().post("http://localhost:9/auth", emptyList()) }
    }

    private suspend fun refused(call: suspend () -> Unit) {
        try {
            call()
            fail("refused")
        } catch (expected: IOException) {
        }
    }

    private fun plain(body: String) = "HTTP/1.1 200 OK\r\nContent-Length: ${body.length}\r\n\r\n$body".toByteArray()

    /** What the server saw of one request: its head lines and body, both empty if none came. */
    class Seen(val head: List<String>, val body: String)

    /** What a TLS hello asked for: the server name, and the ALPN protocols offered (null for none). */
    class Hello(val serverName: String?, val alpn: List<String>?)

    /**
     * A plain socket server on this machine that reads each connection's TLS ClientHello, keeps
     * what it asked for, and hangs up. It reads the bytes themselves, so it sees an ALPN
     * extension whatever TLS made the hello.
     */
    class HelloRecorder {
        private val socket = ServerSocket(0, 50, InetAddress.getByName("localhost"))
        val port = socket.localPort
        val url = "https://localhost:$port/auth"
        val seen: MutableList<Hello> = Collections.synchronizedList(ArrayList())

        init {
            thread(isDaemon = true) {
                while (!socket.isClosed) {
                    val client = runCatching { socket.accept() }.getOrNull() ?: break
                    client.use { runCatching { seen += hello(DataInputStream(it.getInputStream())) } }
                }
            }
        }

        private fun hello(input: DataInputStream): Hello {
            // The handshake message, gathered from as many records as it spans.
            val message = ByteArrayOutputStream()
            var wanted = Int.MAX_VALUE
            while (message.size() < wanted) {
                val header = ByteArray(5).also { input.readFully(it) }
                require(header[0].toInt() == 22) { "not a handshake record" }
                val length = ((header[3].toInt() and 0xff) shl 8) or (header[4].toInt() and 0xff)
                message.write(ByteArray(length).also { input.readFully(it) })
                val bytes = message.toByteArray()
                if (bytes.size >= 4) wanted = 4 + (((bytes[1].toInt() and 0xff) shl 16) or ((bytes[2].toInt() and 0xff) shl 8) or (bytes[3].toInt() and 0xff))
            }
            val hello = ByteBuffer.wrap(message.toByteArray())
            require(hello.get().toInt() == 1) { "not a ClientHello" }
            hello.position(4 + 2 + 32)
            hello.skip(hello.get().toInt() and 0xff) // session id
            hello.skip(hello.short.toInt() and 0xffff) // cipher suites
            hello.skip(hello.get().toInt() and 0xff) // compression methods
            var serverName: String? = null
            var alpn: List<String>? = null
            if (hello.hasRemaining()) {
                val end = hello.position() + 2 + (hello.short.toInt() and 0xffff)
                while (hello.position() < end) {
                    val type = hello.short.toInt() and 0xffff
                    val length = hello.short.toInt() and 0xffff
                    val data = ByteBuffer.wrap(ByteArray(length).also { hello.get(it) })
                    when (type) {
                        // server_name: list length, then type 0 (host name), name length, name.
                        0 -> { data.position(3); serverName = String(ByteArray(data.short.toInt() and 0xffff).also { data.get(it) }) }
                        // application_layer_protocol_negotiation: list length, then length-prefixed names.
                        16 -> {
                            data.short
                            alpn = buildList { while (data.hasRemaining()) add(String(ByteArray(data.get().toInt() and 0xff).also { data.get(it) })) }
                        }
                    }
                }
            }
            return Hello(serverName, alpn)
        }

        private fun ByteBuffer.skip(count: Int) {
            position(position() + count)
        }

        fun close() = socket.close()
    }

    /**
     * A TLS server on this machine that records each connection and answers every request with
     * [answer]. Each accepted socket is wrapped in TLS by name, as a TLS server socket from
     * Conscrypt (which the tests may have installed) cannot name its peer on this JVM.
     */
    class TlsServer(certificate: HeldCertificate, private val answer: ByteArray) {
        private val tls = HandshakeCertificates.Builder().heldCertificate(certificate).build().sslSocketFactory()
        private val socket = ServerSocket(0, 50, InetAddress.getByName("localhost"))
        val port = socket.localPort
        val url = "https://localhost:$port/auth"
        val seen: MutableList<Seen> = Collections.synchronizedList(ArrayList())

        init {
            thread(isDaemon = true) {
                while (!socket.isClosed) {
                    val raw = runCatching { socket.accept() }.getOrNull() ?: break
                    runCatching { serve((tls.createSocket(raw, "localhost", port, true) as SSLSocket).apply { useClientMode = false }) }
                }
            }
        }

        private fun serve(client: SSLSocket): Unit = client.use {
            try {
                client.startHandshake()
            } catch (e: IOException) {
                seen += Seen(emptyList(), "")
                return
            }
            val input = client.inputStream.buffered()
            val head = generateSequence { line(input)?.takeIf { it.isNotEmpty() } }.toList()
            val length = head.firstOrNull { it.startsWith("Content-Length:", ignoreCase = true) }?.substringAfter(':')?.trim()?.toInt() ?: 0
            val body = ByteArray(length).also { var at = 0; while (at < length) at += input.read(it, at, length - at) }
            seen += Seen(head, String(body))
            client.outputStream.write(answer)
            client.outputStream.flush()
        }

        private fun line(input: InputStream): String? {
            val out = ByteArrayOutputStream()
            while (true) {
                val b = input.read()
                if (b < 0) return null
                if (b == '\n'.code) return out.toString(Charsets.ISO_8859_1.name()).trimEnd('\r')
                out.write(b)
            }
        }

        fun close() = socket.close()
    }
}
