package com.lagradost.cloudstream3.network

import androidx.annotation.VisibleForTesting
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketAddress
import javax.net.SocketFactory

class SplitTlsSocketFactory : SocketFactory() {
    override fun createSocket(): Socket = SplitTlsSocket()

    override fun createSocket(host: String, port: Int): Socket =
        open(InetSocketAddress(host, port))

    override fun createSocket(
        host: String,
        port: Int,
        localHost: InetAddress,
        localPort: Int
    ): Socket = open(InetSocketAddress(host, port), InetSocketAddress(localHost, localPort))

    override fun createSocket(host: InetAddress, port: Int): Socket =
        open(InetSocketAddress(host, port))

    override fun createSocket(
        address: InetAddress,
        port: Int,
        localAddress: InetAddress,
        localPort: Int
    ): Socket = open(InetSocketAddress(address, port), InetSocketAddress(localAddress, localPort))

    // Like the JDK's own sockets, it is closed again if it cannot bind or connect.
    private fun open(remote: SocketAddress, local: SocketAddress? = null): Socket {
        val socket = createSocket()
        runCatching {
            if (local != null) socket.bind(local)
            socket.connect(remote)
        }.onFailure { socket.close() }.getOrThrow()
        return socket
    }
}

private class SplitTlsSocket : Socket() {
    private val output by lazy { SplitTlsOutputStream(super.getOutputStream()) }

    override fun connect(endpoint: SocketAddress?, timeout: Int) {
        super.connect(endpoint, timeout)
        tcpNoDelay = true
    }

    override fun getOutputStream(): OutputStream {
        // Keeps the checks of a normal socket, which throws when closed, unconnected or shut down.
        super.getOutputStream()
        return output
    }
}

@VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
internal class SplitTlsOutputStream(private val out: OutputStream) : OutputStream() {
    private var firstWrite = true

    @Synchronized
    override fun write(b: Int) {
        firstWrite = false
        out.write(b)
    }

    // Only the first write is split. Conscrypt writes the whole ClientHello in one call; if a TLS
    // library wrote it in pieces, the cut could miss the site name, but the bytes stay unchanged.
    @Synchronized
    override fun write(b: ByteArray, off: Int, len: Int) {
        // An empty write must not use up the one chance to split.
        if (!firstWrite || len == 0) return out.write(b, off, len)
        firstWrite = false
        val splitAt = splitPoint(b, off, len)
        if (splitAt <= 0) return out.write(b, off, len)
        // Only the ClientHello record may be re-framed; anything after it belongs to other records.
        val recordEnd = 5 + (((b[off + 3].toInt() and 0xff) shl 8) or (b[off + 4].toInt() and 0xff))
        // Re-framing needs the whole record and a cut inside it. Otherwise fall back to a plain
        // packet split, which never changes the bytes the server receives.
        if (splitAt <= 5 || splitAt >= recordEnd || recordEnd > len) {
            out.write(b, off, splitAt)
            out.flush()
            out.write(b, off + splitAt, len - splitAt)
            return
        }
        out.write(record(b, off, off + 5, off + splitAt))
        out.flush()
        out.write(record(b, off, off + splitAt, off + recordEnd))
        // The server must receive any following records exactly as TLS produced them.
        if (recordEnd < len) out.write(b, off + recordEnd, len - recordEnd)
    }

    private fun record(b: ByteArray, header: Int, from: Int, to: Int): ByteArray {
        val size = to - from
        return ByteArray(size + 5).also {
            b.copyInto(it, 0, header, header + 3)
            it[3] = (size shr 8).toByte()
            it[4] = size.toByte()
            b.copyInto(it, 5, from, to)
        }
    }

    override fun flush() = out.flush()

    override fun close() = out.close()

    private fun splitPoint(b: ByteArray, off: Int, len: Int): Int {
        if (len < 44 || b[off].toInt() != 0x16 || b[off + 5].toInt() != 1) return 0
        fun u8(i: Int) = b[off + i].toInt() and 0xff
        fun u16(i: Int) = (u8(i) shl 8) or u8(i + 1)
        // Everything before the session ID has a fixed size, so parsing can start there.
        var pos = 43
        pos += u8(pos) + 1
        if (pos + 2 > len) return 1
        pos += u16(pos) + 2
        if (pos + 1 > len) return 1
        pos += u8(pos) + 1
        if (pos + 2 > len) return 1
        // Capped at len so a wrong length can't make us read past what TLS actually wrote.
        val extensionsEnd = minOf(pos + 2 + u16(pos), len)
        pos += 2
        // The site name is TLS extension type 0, and its position differs between TLS libraries,
        // so the extension list has to be walked instead of read at a fixed offset.
        while (pos + 9 <= extensionsEnd) {
            if (u16(pos) == 0) return (pos + 9 + u16(pos + 7) / 2).coerceIn(1, len - 1)
            pos += 4 + u16(pos + 2)
        }
        return 1
    }
}
