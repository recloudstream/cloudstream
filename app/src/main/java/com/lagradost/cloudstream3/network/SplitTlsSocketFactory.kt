package com.lagradost.cloudstream3.network

import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketAddress
import javax.net.SocketFactory

class SplitTlsSocketFactory : SocketFactory() {
    override fun createSocket(): Socket = SplitTlsSocket()

    override fun createSocket(host: String, port: Int): Socket =
        createSocket().apply { connect(InetSocketAddress(host, port)) }

    override fun createSocket(
        host: String,
        port: Int,
        localHost: InetAddress,
        localPort: Int
    ): Socket = createSocket().apply {
        bind(InetSocketAddress(localHost, localPort))
        connect(InetSocketAddress(host, port))
    }

    override fun createSocket(host: InetAddress, port: Int): Socket =
        createSocket().apply { connect(InetSocketAddress(host, port)) }

    override fun createSocket(
        address: InetAddress,
        port: Int,
        localAddress: InetAddress,
        localPort: Int
    ): Socket = createSocket().apply {
        bind(InetSocketAddress(localAddress, localPort))
        connect(InetSocketAddress(address, port))
    }
}

private class SplitTlsSocket : Socket() {
    private val output by lazy { SplitTlsOutputStream(super.getOutputStream()) }

    override fun connect(endpoint: SocketAddress?, timeout: Int) {
        super.connect(endpoint, timeout)
        tcpNoDelay = true
    }

    override fun getOutputStream(): OutputStream = output
}

private class SplitTlsOutputStream(private val out: OutputStream) : OutputStream() {
    private var first = true

    override fun write(b: Int) {
        first = false
        out.write(b)
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        if (!first) return out.write(b, off, len)
        first = false
        val cut = splitPoint(b, off, len)
        if (cut <= 0) return out.write(b, off, len)
        val recordEnd = 5 + (((b[off + 3].toInt() and 0xff) shl 8) or (b[off + 4].toInt() and 0xff))
        if (cut <= 5 || cut >= recordEnd || recordEnd > len) {
            out.write(b, off, cut)
            out.flush()
            out.write(b, off + cut, len - cut)
            return
        }
        out.write(record(b, off, off + 5, off + cut))
        out.flush()
        out.write(record(b, off, off + cut, off + recordEnd))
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
        var p = 43
        p += u8(p) + 1
        if (p + 2 > len) return 1
        p += u16(p) + 2
        if (p + 1 > len) return 1
        p += u8(p) + 1
        if (p + 2 > len) return 1
        val end = minOf(p + 2 + u16(p), len)
        p += 2
        while (p + 9 <= end) {
            if (u16(p) == 0) return (p + 9 + u16(p + 7) / 2).coerceIn(1, len - 1)
            p += 4 + u16(p + 2)
        }
        return 1
    }
}
