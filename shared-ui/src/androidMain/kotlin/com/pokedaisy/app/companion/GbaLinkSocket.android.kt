package com.pokedaisy.app.companion

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.SSLSocketFactory

/**
 * Pure JDK RFC 6455 binary WebSocket client with TCP_NODELAY=true for low-latency
 * 24-byte MPK1 GBA Link Cable packets. Zero extra Gradle dependencies.
 */
actual fun openGbaLinkSocket(wsUrl: String, listener: GbaLinkSocket.Listener): GbaLinkSocket {
    val closed = AtomicBoolean(false)
    val txQueue = LinkedBlockingQueue<ByteArray>(256)
    val rng = SecureRandom()
    val sockRef = AtomicReference<Socket?>(null)

    fun finish(code: Int, reason: String) {
        if (closed.compareAndSet(false, true)) {
            runCatching { sockRef.getAndSet(null)?.close() }
            txQueue.clear()
            listener.onClosed(code, reason)
        }
    }

    fun writeFrame(out: OutputStream, opcode: Int, payload: ByteArray) {
        val n = payload.size
        val mask = ByteArray(4)
        rng.nextBytes(mask)
        val hdr = ByteArrayOutputStream(14)
        hdr.write(0x80 or (opcode and 0x0F))
        when {
            n < 126 -> hdr.write(0x80 or n)
            n < 65536 -> {
                hdr.write(0x80 or 126)
                hdr.write((n ushr 8) and 0xFF)
                hdr.write(n and 0xFF)
            }
            else -> {
                hdr.write(0x80 or 127)
                for (shift in 56 downTo 0 step 8) hdr.write(((n.toLong() ushr shift) and 0xFFL).toInt())
            }
        }
        hdr.write(mask)
        val masked = ByteArray(n)
        for (i in 0 until n) masked[i] = (payload[i].toInt() xor mask[i and 3].toInt()).toByte()
        synchronized(out) {
            out.write(hdr.toByteArray())
            if (n > 0) out.write(masked)
            out.flush()
        }
    }

    fun readExact(inp: InputStream, n: Int): ByteArray {
        val buf = ByteArray(n)
        var off = 0
        while (off < n) {
            val r = inp.read(buf, off, n - off)
            if (r < 0) throw EOFException("socket closed")
            off += r
        }
        return buf
    }

    val ioThread = Thread({
        try {
            val uri = URI(wsUrl)
            val secure = uri.scheme.equals("wss", ignoreCase = true)
            val host = uri.host ?: throw IllegalArgumentException("Missing host")
            val port = if (uri.port > 0) uri.port else if (secure) 443 else 80
            val path = buildString {
                append(uri.rawPath?.takeIf { it.isNotEmpty() } ?: "/")
                if (!uri.rawQuery.isNullOrEmpty()) append('?').append(uri.rawQuery)
            }

            val s = if (secure) {
                SSLSocketFactory.getDefault().createSocket()
            } else {
                Socket()
            }
            s.tcpNoDelay = true
            s.connect(InetSocketAddress(host, port), 8_000)
            s.soTimeout = 0
            sockRef.set(s)

            val keyBytes = ByteArray(16)
            rng.nextBytes(keyBytes)
            val wsKey = Base64.getEncoder().encodeToString(keyBytes)
            val out = s.getOutputStream()
            val inp = BufferedInputStream(s.getInputStream(), 8192)

            val hostHdr = if ((secure && port == 443) || (!secure && port == 80)) host else "$host:$port"
            val handshake = buildString {
                append("GET ").append(path).append(" HTTP/1.1\r\n")
                append("Host: ").append(hostHdr).append("\r\n")
                append("Upgrade: websocket\r\n")
                append("Connection: Upgrade\r\n")
                append("Sec-WebSocket-Key: ").append(wsKey).append("\r\n")
                append("Sec-WebSocket-Version: 13\r\n\r\n")
            }
            out.write(handshake.toByteArray(Charsets.US_ASCII))
            out.flush()

            // Read HTTP 101 response headers
            val headerBuf = ByteArrayOutputStream()
            var endSeq = 0
            while (endSeq < 4) {
                val b = inp.read()
                if (b < 0) throw EOFException("handshake EOF")
                headerBuf.write(b)
                endSeq = when {
                    endSeq == 0 && b == '\r'.code -> 1
                    endSeq == 1 && b == '\n'.code -> 2
                    endSeq == 2 && b == '\r'.code -> 3
                    endSeq == 3 && b == '\n'.code -> 4
                    b == '\r'.code -> 1
                    else -> 0
                }
                if (headerBuf.size() > 8192) throw IllegalStateException("Response headers too large")
            }
            val statusLine = headerBuf.toString(Charsets.US_ASCII.name()).lineSequence().firstOrNull().orEmpty()
            if (!statusLine.contains(" 101 ")) {
                finish(1006, statusLine.ifBlank { "HTTP upgrade rejected" })
                return@Thread
            }

            // Dedicated writer thread so reads never block writes
            val writerThread = Thread({
                try {
                    while (!closed.get()) {
                        val pkt = txQueue.take()
                        if (closed.get()) break
                        writeFrame(out, 0x2, pkt)
                    }
                } catch (_: Throwable) {
                    finish(1006, "write error")
                }
            }, "gba-link-ws-tx").apply { isDaemon = true; start() }

            listener.onOpen()

            // Reader loop
            while (!closed.get()) {
                val b0 = inp.read()
                if (b0 < 0) break
                val b1 = inp.read()
                if (b1 < 0) break
                val opcode = b0 and 0x0F
                val masked = (b1 and 0x80) != 0
                var len = (b1 and 0x7F).toLong()
                if (len == 126L) {
                    val ext = readExact(inp, 2)
                    len = (((ext[0].toInt() and 0xFF) shl 8) or (ext[1].toInt() and 0xFF)).toLong()
                } else if (len == 127L) {
                    val ext = readExact(inp, 8)
                    len = 0L
                    for (i in 0 until 8) len = (len shl 8) or (ext[i].toLong() and 0xFFL)
                }
                if (len < 0 || len > 65536) break
                val maskKey = if (masked) readExact(inp, 4) else null
                val payload = if (len > 0) readExact(inp, len.toInt()) else ByteArray(0)
                if (maskKey != null) {
                    for (i in payload.indices) payload[i] = (payload[i].toInt() xor maskKey[i and 3].toInt()).toByte()
                }
                when (opcode) {
                    0x2 -> listener.onMessage(payload)
                    0x8 -> {
                        finish(1000, "closed")
                        break
                    }
                    0x9 -> runCatching { writeFrame(out, 0xA, payload) } // Pong
                }
            }
            writerThread.interrupt()
            finish(1000, "closed")
        } catch (t: Throwable) {
            finish(1006, t.message ?: "connection failed")
        }
    }, "gba-link-ws-rx").apply { isDaemon = true; start() }

    return object : GbaLinkSocket {
        override fun send(bytes: ByteArray): Boolean {
            if (closed.get()) return false
            if (!txQueue.offer(bytes.copyOf())) {
                txQueue.poll()
                return txQueue.offer(bytes.copyOf())
            }
            return true
        }

        override fun close() {
            finish(1000, "user disconnect")
            ioThread.interrupt()
        }
    }
}
