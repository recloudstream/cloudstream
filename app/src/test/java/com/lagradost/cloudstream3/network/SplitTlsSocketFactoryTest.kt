package com.lagradost.cloudstream3.network

import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.nio.ByteBuffer
import java.security.KeyStore
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import kotlin.concurrent.thread
import kotlin.random.Random

/**
 * Compares [SplitTlsSocketFactory] with a normal [SocketFactory]: what the split sends must
 * always mean the same to the server, and everything around it must behave like a plain socket.
 */
class SplitTlsSocketFactoryTest {

    @get:Rule
    val timeout: Timeout = Timeout.seconds(30)

    @Test
    fun `client hello is cut inside the site name`() {
        val name = siteName(SITE)
        val grease = 0x0a0a to ByteArray(0)
        val empty = 0x0017 to ByteArray(0)
        val groups = 0x000a to byteArrayOf(0, 4, 0, 0x1d, 0, 0x17)
        val padding = 0x0015 to ByteArray(300)
        // The JVM always puts the name first. BoringSSL, which Conscrypt uses, puts others before it.
        val layouts = listOf(
            listOf(name, groups),
            listOf(grease, empty, groups, name),
            listOf(groups, padding, name, grease),
        )
        val hellos = listOf(clientHello()) + listOf(0, 32).flatMap { id -> layouts.map { buildHello(id, it) } }

        for (hello in hellos) {
            val packets = send(hello)

            assertEquals(2, packets.size)
            assertArrayEquals(hello, unsplit(packets.join()))
            // Each packet is one whole record with the type and version of the original.
            for (packet in packets) {
                assertEquals(packet.size, recordLength(packet) + 5)
                assertArrayEquals(hello.copyOfRange(0, 3), packet.copyOfRange(0, 3))
            }
            assertCutInsideName(hello, packets[0].size)
        }
    }

    @Test
    fun `client hello written in pieces goes out unchanged`() {
        val hello = clientHello()
        val random = Random(1)

        repeat(200) {
            assertArrayEquals(hello, send(hello, chunks = chunks(hello.size, random, max = hello.size - 1)).join())
        }
        val recorder = Recorder()
        val stream = SplitTlsOutputStream(recorder)
        hello.forEach { stream.write(it.toInt()) }
        assertArrayEquals(hello, recorder.written())
    }

    @Test
    fun `a flush or an empty write before the client hello does not stop the split`() {
        val hello = clientHello()
        val recorder = Recorder()
        val stream = SplitTlsOutputStream(recorder)
        stream.flush()
        stream.write(hello, 0, 0)
        stream.write(hello)
        stream.flush()

        assertEquals(send(hello).map { it.toList() }, recorder.packets().map { it.toList() })
    }

    @Test
    fun `data after the client hello in the same write is unchanged`() {
        val hello = clientHello()
        val extra = Random(2).nextBytes(3000)

        assertArrayEquals(hello + extra, unsplit(send(hello + extra).join()))
    }

    @Test
    fun `client hello in the middle of an array is cut the same way`() {
        val hello = clientHello()
        val extra = Random(7).nextBytes(20)
        val array = Random(8).nextBytes(13) + hello + extra
        val recorder = Recorder()
        val stream = SplitTlsOutputStream(recorder)
        stream.write(array, 13, hello.size + 5)
        stream.flush()

        val expected = send(hello + extra.copyOfRange(0, 5))
        assertEquals(expected.map { it.toList() }, recorder.packets().map { it.toList() })
    }

    @Test
    fun `writes after the first record are passed on unchanged`() {
        val hello = clientHello()
        val later = listOf(Random(3).nextBytes(10), clientHello(), Random(4).nextBytes(70000))
        val recorder = Recorder()
        val stream = SplitTlsOutputStream(recorder)
        stream.write(hello)
        stream.flush()
        later.forEach { stream.write(it); stream.flush() }

        val packets = recorder.packets()
        assertEquals(2 + later.size, packets.size)
        later.forEachIndexed { i, bytes -> assertArrayEquals(bytes, packets[2 + i]) }
    }

    @Test
    fun `data that is not TLS is passed on unchanged`() {
        val request = "GET / HTTP/1.1\r\nHost: $SITE\r\n\r\n".toByteArray()

        assertEquals(listOf(request.toList()), send(request).map { it.toList() })
    }

    @Test
    fun `client hello without a site name is split after its first byte and otherwise unchanged`() {
        val hello = clientHello(host = null)
        val packets = send(hello)

        assertEquals(listOf(1, hello.size - 1), packets.map { it.size })
        assertArrayEquals(hello, packets.join())
    }

    @Test
    fun `broken client hellos never throw and never change what the server receives`() {
        val hello = clientHello()
        val random = Random(5)

        repeat(20_000) {
            val input = when (random.nextInt(3)) {
                0 -> hello.copyOf(random.nextInt(hello.size))
                1 -> hello.copyOf().also { b ->
                    repeat(1 + random.nextInt(8)) { b[random.nextInt(b.size)] = random.nextInt().toByte() }
                }

                else -> random.nextBytes(random.nextInt(600)).also { if (it.isNotEmpty()) it[0] = 0x16 }
            }
            val out = send(input, chunks = chunks(input.size, random)).join()
            assertTrue(out.contentEquals(input) || unsplit(out).contentEquals(input))
        }
    }

    @Test
    fun `a write from another thread waits until the current write is done`() {
        val inWrite = CountDownLatch(1)
        val release = CountDownLatch(1)
        val recorder = Recorder()
        // Holds the first write inside the stream, so the second thread writes at the same time.
        val slow = object : OutputStream() {
            var first = true
            override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
            override fun write(b: ByteArray, off: Int, len: Int) {
                if (first) {
                    first = false
                    inWrite.countDown()
                    release.await()
                }
                recorder.write(b, off, len)
            }
        }
        val stream = SplitTlsOutputStream(slow)
        val request = "GET / HTTP/1.1\r\n\r\n".toByteArray()
        val hello = clientHello()

        val writer = thread(isDaemon = true) { stream.write(request) }
        inWrite.await()
        val other = thread(isDaemon = true) { stream.write(hello) }
        try {
            other.join(200)
            assertTrue(other.isAlive)
        } finally {
            release.countDown()
        }
        writer.join()
        other.join()

        assertArrayEquals(request + hello, recorder.written())
    }

    @Test
    fun `every createSocket method connects like a normal socket factory`() {
        val port = Servers.plain.localPort
        val opened = listOf<(SocketFactory) -> Socket>(
            { it.createSocket().apply { connect(InetSocketAddress(loopback, port), 5000) } },
            { it.createSocket(loopback.hostAddress, port) },
            { it.createSocket(loopback.hostAddress, port, loopback, 0) },
            { it.createSocket(loopback, port) },
            { it.createSocket(loopback, port, loopback, 0) },
        )
        for (open in opened) {
            val normal = open(SocketFactory.getDefault())
            val split = open(SplitTlsSocketFactory())
            for (socket in listOf(normal, split)) {
                assertTrue(socket.isConnected)
                assertEquals(port, socket.port)
                assertEquals(loopback, socket.localAddress)
            }
            // The split needs both: its own stream, and Nagle off so the parts leave as two packets.
            assertTrue(split.getOutputStream() is SplitTlsOutputStream)
            assertTrue(split.tcpNoDelay)
            normal.close()
            split.close()
        }
    }

    @Test
    fun `output stream of a closed or unconnected socket throws like a normal socket`() {
        for (factory in listOf(SocketFactory.getDefault(), SplitTlsSocketFactory())) {
            factory.createSocket().use { unconnected ->
                assertThrows(SocketException::class.java) { unconnected.getOutputStream() }
            }

            val socket = factory.createSocket(loopback, Servers.plain.localPort)
            socket.getOutputStream()
            socket.close()
            assertThrows(SocketException::class.java) { socket.getOutputStream() }

            val shutDown = factory.createSocket(loopback, Servers.plain.localPort)
            shutDown.shutdownOutput()
            assertThrows(SocketException::class.java) { shutDown.getOutputStream() }
            shutDown.close()
        }
    }

    @Test
    fun `closing the output stream closes the socket like a normal socket`() {
        for (factory in listOf(SocketFactory.getDefault(), SplitTlsSocketFactory())) {
            val socket = factory.createSocket(loopback, Servers.plain.localPort)
            socket.getOutputStream().close()
            assertTrue(socket.isClosed)
        }
    }

    @Test
    fun `OkHttp gets the same response as with a normal socket factory, with the site name cut`() {
        val normal = callThroughRelay(SocketFactory.getDefault())
        val split = callThroughRelay(SplitTlsSocketFactory())

        // A normal socket sends the whole site name in its first record; the split cuts it.
        assertTrue(recordLength(normal) + 5 >= nameAt(normal) + SITE.length)
        assertCutInsideName(unsplit(split), recordLength(split) + 5)
    }

    private class Recorder : OutputStream() {
        private val packets = mutableListOf(ByteArrayOutputStream())

        override fun write(b: Int) = packets.last().write(b)
        override fun write(b: ByteArray, off: Int, len: Int) = packets.last().write(b, off, len)
        override fun flush() {
            if (packets.last().size() > 0) packets += ByteArrayOutputStream()
        }

        fun packets() = packets.map { it.toByteArray() }.filter { it.isNotEmpty() }
        fun written() = packets().fold(ByteArray(0)) { all, b -> all + b }
    }

    private fun send(data: ByteArray, chunks: List<Int> = listOf(data.size)): List<ByteArray> {
        val recorder = Recorder()
        val stream = SplitTlsOutputStream(recorder)
        var at = 0
        for (size in chunks) {
            stream.write(data, at, size)
            at += size
        }
        stream.flush()
        return recorder.packets()
    }

    private fun chunks(total: Int, random: Random, max: Int = 300): List<Int> {
        val sizes = mutableListOf<Int>()
        var left = total
        while (left > 0) {
            val size = 1 + random.nextInt(minOf(left, max))
            sizes += size
            left -= size
        }
        return sizes
    }

    private fun List<ByteArray>.join() = fold(ByteArray(0)) { all, b -> all + b }

    private fun u16(n: Int) = byteArrayOf((n shr 8).toByte(), n.toByte())

    private fun recordLength(b: ByteArray) = ((b[3].toInt() and 0xff) shl 8) or (b[4].toInt() and 0xff)

    /** Undoes the record split, so the result can be compared with what TLS wrote. */
    private fun unsplit(out: ByteArray): ByteArray {
        if (out.size < 10) return out
        val second = 5 + recordLength(out)
        if (out.size < second + 5) return out
        val size = recordLength(out) + recordLength(out.copyOfRange(second, second + 5))
        return out.copyOfRange(0, 3) + u16(size) + out.copyOfRange(5, second) + out.copyOfRange(second + 5, out.size)
    }

    private fun nameAt(hello: ByteArray): Int {
        val name = SITE.toByteArray()
        return (0..hello.size - name.size).first { i -> name.indices.all { hello[i + it] == name[it] } }
    }

    /** [cut] is where the original ClientHello was split, which must be inside the site name. */
    private fun assertCutInsideName(hello: ByteArray, cut: Int) =
        assertTrue(cut in nameAt(hello) + 1 until nameAt(hello) + SITE.length)

    private fun buildHello(sessionIdSize: Int, extensions: List<Pair<Int, ByteArray>>): ByteArray {
        val ext = extensions.fold(ByteArray(0)) { all, (type, data) -> all + u16(type) + u16(data.size) + data }
        val suites = byteArrayOf(0x13, 0x01, 0x13, 0x02, 0xc0.toByte(), 0x2b)
        val body = byteArrayOf(3, 3) + ByteArray(32) + sessionIdSize.toByte() + ByteArray(sessionIdSize) +
                u16(suites.size) + suites + byteArrayOf(1, 0) + u16(ext.size) + ext
        val handshake = byteArrayOf(1, 0) + u16(body.size) + body
        return byteArrayOf(0x16, 3, 1) + u16(handshake.size) + handshake
    }

    private fun siteName(host: String): Pair<Int, ByteArray> {
        val name = host.toByteArray()
        val entry = byteArrayOf(0) + u16(name.size) + name
        return 0 to u16(entry.size) + entry
    }

    /** Makes one OkHttp call through a relay and returns what really went over the network. */
    private fun callThroughRelay(factory: SocketFactory): ByteArray {
        val wire = ByteArrayOutputStream()
        ServerSocket(0, 1, loopback).use { relay ->
            val relaying = thread(isDaemon = true) {
                relay.accept().use { client ->
                    Socket(loopback, Servers.https.localPort).use { server ->
                        val up = thread(isDaemon = true) {
                            pump(client.getInputStream(), server.getOutputStream(), wire)
                        }
                        pump(server.getInputStream(), client.getOutputStream(), null)
                        up.join()
                    }
                }
            }
            val client = OkHttpClient.Builder()
                .socketFactory(factory)
                .sslSocketFactory(Servers.clientContext.socketFactory, Servers.trustManager)
                .hostnameVerifier { _, _ -> true }
                .dns { listOf(loopback) }
                .callTimeout(10, TimeUnit.SECONDS)
                .build()
            // The JVM only sends a site name that contains a dot, so "localhost" would not be cut.
            val request = Request.Builder().url("https://$SITE:${relay.localPort}/").build()
            // The response only arrives if the server accepted what was sent.
            client.newCall(request).execute().use {
                assertEquals(200, it.code)
                assertEquals("hello", it.body.string())
            }
            // Closing the connection ends the relay, so wire then holds everything that was sent.
            client.connectionPool.evictAll()
            relaying.join()
        }
        return wire.toByteArray()
    }

    private fun pump(input: InputStream, out: OutputStream, copy: OutputStream?) {
        val buffer = ByteArray(8192)
        runCatching {
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                copy?.write(buffer, 0, read)
                out.write(buffer, 0, read)
                out.flush()
            }
        }
    }

    companion object {
        private const val SITE = "splittest.example.com"
        private val loopback: InetAddress = InetAddress.getLoopbackAddress()

        /** A real ClientHello from the JVM's TLS library, optionally with a site name. */
        private fun clientHello(host: String? = SITE): ByteArray {
            val context = SSLContext.getInstance("TLS").apply { init(null, null, null) }
            val engine = if (host == null) context.createSSLEngine() else context.createSSLEngine(host, 443)
            engine.useClientMode = true
            val out = ByteBuffer.allocate(engine.session.packetBufferSize)
            engine.wrap(ByteBuffer.allocate(0), out)
            return out.array().copyOf(out.position())
        }
    }

    /** Local servers, started on first use and shared by all tests. They end with the test JVM. */
    private object Servers {
        val plain = ServerSocket(0, 50, loopback)
        val https: SSLServerSocket
        val clientContext: SSLContext
        val trustManager: X509TrustManager

        init {
            // A throwaway certificate, made with the JDK's keytool so no key is kept in the repo.
            val password = UUID.randomUUID().toString().toCharArray()
            // keytool refuses to write into an existing empty file.
            val file = File.createTempFile("split-tls", ".p12").apply { delete(); deleteOnExit() }
            val exe = if (System.getProperty("os.name").orEmpty().startsWith("Windows")) ".exe" else ""
            val keytool = File(System.getProperty("java.home"), "bin/keytool$exe").path
            val process = ProcessBuilder(
                keytool, "-genkeypair", "-alias", "test", "-keyalg", "EC", "-groupname", "secp256r1",
                "-dname", "CN=localhost", "-ext", "san=dns:localhost,ip:127.0.0.1", "-validity", "1",
                "-storetype", "PKCS12", "-keystore", file.path,
                "-storepass", String(password), "-keypass", String(password),
            ).redirectErrorStream(true).start()
            // Bounded, so a stuck keytool fails the tests instead of leaving them waiting.
            if (!process.waitFor(30, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                error("keytool did not finish")
            }
            check(process.exitValue() == 0) { process.inputStream.readBytes().decodeToString() }

            val keyStore = KeyStore.getInstance("PKCS12").apply { file.inputStream().use { load(it, password) } }
            val keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
                .apply { init(keyStore, password) }
            val trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
                .apply { init(keyStore) }
            trustManager = trust.trustManagers.filterIsInstance<X509TrustManager>().first()
            clientContext = SSLContext.getInstance("TLS").apply { init(null, trust.trustManagers, null) }
            https = SSLContext.getInstance("TLS").apply { init(keys.keyManagers, null, null) }
                .serverSocketFactory.createServerSocket(0, 50, loopback) as SSLServerSocket

            serve(plain) { it.getInputStream().copyTo(it.getOutputStream()) }
            serve(https) { socket ->
                val reader = socket.getInputStream().bufferedReader()
                val out = socket.getOutputStream()
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isNotEmpty()) continue
                    out.write("HTTP/1.1 200 OK\r\nContent-Length: 5\r\n\r\nhello".toByteArray())
                    out.flush()
                }
            }
        }

        private fun serve(server: ServerSocket, handle: (Socket) -> Unit) = thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                thread(isDaemon = true) { socket.use { runCatching { handle(it) } } }
            }
        }
    }
}
