package com.vpnhotspot.share.proxy

import android.net.Network
import android.util.Log
import java.io.BufferedInputStream
import java.io.Closeable
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketAddress
import java.net.SocketException
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * HTTP + SOCKS5 proxy on ONE port, listening only on the hotspot interface.
 *
 * Leak protection: every outgoing socket is created by [Network.getSocketFactory] of the
 * VPN network, and every hostname is resolved with [Network.getAllByName] on the VPN
 * network. If the VPN disappears, these calls fail – traffic is never sent over the
 * normal mobile/Wi-Fi connection. [stop] closes every open connection immediately.
 *
 * Protocol is detected from the first byte: 0x05 = SOCKS5, anything else = HTTP.
 */
class ProxyServer(
    private val bindAddress: InetAddress,
    val port: Int,
    vpnNetwork: Network,
    private val listener: Listener,
) {
    interface Listener {
        fun onClientSeen(ip: String)
        fun onConnectionsChanged(active: Int)
    }

    /** Public IP of the VPN, shown on the built-in status page. */
    @Volatile var exitIp: String? = null

    @Volatile private var network: Network? = vpnNetwork
    @Volatile private var running = false
    private var serverSocket: ServerSocket? = null
    private val pool: ExecutorService = Executors.newCachedThreadPool { r ->
        Thread(r, "proxy-worker").apply { isDaemon = true }
    }
    private val sockets: MutableSet<Socket> = Collections.newSetFromMap(ConcurrentHashMap())
    private val udpSockets: MutableSet<Closeable> = Collections.newSetFromMap(ConcurrentHashMap())
    private val active = AtomicInteger(0)

    @Throws(IOException::class)
    fun start() {
        val ss = ServerSocket()
        ss.reuseAddress = true
        ss.bind(InetSocketAddress(bindAddress, port), 128)
        serverSocket = ss
        running = true
        Thread({ acceptLoop(ss) }, "proxy-accept").apply { isDaemon = true }.start()
        Log.i(TAG, "Proxy listening on ${bindAddress.hostAddress}:$port")
    }

    /** Kill switch: stops accepting and drops every live connection instantly. */
    fun stop() {
        running = false
        network = null
        runCatching { serverSocket?.close() }
        for (s in sockets.toList()) runCatching { s.close() }
        sockets.clear()
        for (u in udpSockets.toList()) runCatching { u.close() }
        udpSockets.clear()
        pool.shutdownNow()
        active.set(0)
        listener.onConnectionsChanged(0)
    }

    private fun acceptLoop(ss: ServerSocket) {
        while (running) {
            val client = try {
                ss.accept()
            } catch (e: IOException) {
                if (running) Log.w(TAG, "accept failed", e)
                break
            }
            if (active.get() >= MAX_CONNECTIONS) {
                runCatching { client.close() }
                continue
            }
            try {
                pool.execute { serve(client) }
            } catch (e: Exception) {
                runCatching { client.close() }
            }
        }
    }

    private fun track(s: Socket) { sockets.add(s) }
    private fun untrack(s: Socket) { sockets.remove(s); runCatching { s.close() } }

    private fun serve(client: Socket) {
        track(client)
        listener.onConnectionsChanged(active.incrementAndGet())
        var upstream: Socket? = null
        try {
            client.inetAddress?.hostAddress?.let { listener.onClientSeen(it) }
            client.soTimeout = HANDSHAKE_TIMEOUT_MS
            client.tcpNoDelay = true
            val input = BufferedInputStream(client.getInputStream(), BUFFER)
            val out = client.getOutputStream()
            input.mark(1)
            val first = input.read()
            if (first < 0) return
            input.reset()
            upstream = if (first == 0x05) socks5(client, input, out) else http(input, out)
            if (upstream != null) {
                client.soTimeout = 0
                relay(client, input, upstream)
            }
        } catch (_: SocketException) {
        } catch (e: IOException) {
            Log.d(TAG, "connection error: ${e.message}")
        } catch (e: Exception) {
            Log.w(TAG, "unexpected", e)
        } finally {
            upstream?.let { untrack(it) }
            untrack(client)
            listener.onConnectionsChanged(active.decrementAndGet().coerceAtLeast(0))
        }
    }

    // ───────────────────────── upstream (VPN-bound) ─────────────────────────

    private class VpnUnavailable : IOException("VPN not available")
    private class Blocked(msg: String) : IOException(msg)

    private fun openUpstream(host: String, port: Int): Socket {
        val net = network ?: throw VpnUnavailable()
        if (port !in 1..65535) throw Blocked("bad port")
        // DNS is resolved through the VPN → no DNS leak.
        val addresses = net.getAllByName(host)
        var last: IOException? = null
        for (addr in addresses.sortedBy { if (it is Inet4Address) 0 else 1 }) {
            if (isBlocked(addr)) {
                last = Blocked("destination not allowed")
                continue
            }
            val s = (network ?: throw VpnUnavailable()).socketFactory.createSocket()
            try {
                s.connect(InetSocketAddress(addr, port), CONNECT_TIMEOUT_MS)
                s.tcpNoDelay = true
                s.keepAlive = true
                track(s)
                return s
            } catch (e: IOException) {
                runCatching { s.close() }
                last = e
            }
        }
        throw last ?: IOException("no address for $host")
    }

    private fun isBlocked(addr: InetAddress): Boolean =
        addr.isLoopbackAddress || addr.isAnyLocalAddress || addr.isLinkLocalAddress ||
            addr.isMulticastAddress || addr == bindAddress

    /**
     * SOCKS5 UDP relay (RFC 1928). The outgoing UDP socket is bound to the VPN network,
     * so UDP (DNS, QUIC, games, calls) also leaves only through the VPN.
     */
    private fun udpAssociate(client: Socket, input: InputStream, out: OutputStream) {
        val net = network ?: run { socksReply(out, 1); return }
        val relay = DatagramSocket(InetSocketAddress(bindAddress, 0))
        val upstream = DatagramSocket()
        udpSockets.add(relay)
        udpSockets.add(upstream)
        try {
            try {
                net.bindSocket(upstream)
            } catch (e: IOException) {
                socksReply(out, 1); return
            }
            val port = relay.localPort
            out.write(
                byteArrayOf(5, 0, 0, 1) + bindAddress.address +
                    byteArrayOf((port shr 8).toByte(), port.toByte())
            )
            out.flush()

            val clientIp = client.inetAddress
            val clientUdp = AtomicReference<SocketAddress?>(null)
            val dnsCache = ConcurrentHashMap<String, InetAddress>()

            pool.execute { // device -> internet (through VPN)
                val buf = ByteArray(UDP_BUFFER)
                val pkt = DatagramPacket(buf, buf.size)
                while (!relay.isClosed) {
                    pkt.length = buf.size
                    try { relay.receive(pkt) } catch (_: IOException) { break }
                    if (pkt.address != clientIp) continue
                    clientUdp.set(pkt.socketAddress)
                    val len = pkt.length
                    if (len < 10 || buf[2].toInt() != 0) continue // no fragmentation support
                    var off = 0
                    val dest: InetAddress = try {
                        when (buf[3].toInt()) {
                            1 -> { off = 8; InetAddress.getByAddress(buf.copyOfRange(4, 8)) }
                            4 -> { off = 20; InetAddress.getByAddress(buf.copyOfRange(4, 20)) }
                            3 -> {
                                val l = buf[4].toInt() and 0xFF
                                off = 5 + l
                                val host = String(buf, 5, l, Charsets.US_ASCII)
                                dnsCache[host] ?: (network ?: break).getAllByName(host)
                                    .sortedBy { if (it is Inet4Address) 0 else 1 }.first()
                                    .also { if (dnsCache.size < 4096) dnsCache[host] = it }
                            }
                            else -> continue
                        }
                    } catch (_: IOException) { continue }
                    if (off + 2 > len || isBlocked(dest)) continue
                    val dport = ((buf[off].toInt() and 0xFF) shl 8) or (buf[off + 1].toInt() and 0xFF)
                    off += 2
                    try {
                        upstream.send(DatagramPacket(buf, off, len - off, dest, dport))
                    } catch (_: IOException) {
                        if (upstream.isClosed) break
                    }
                }
            }
            pool.execute { // internet -> device
                val buf = ByteArray(UDP_BUFFER)
                val pkt = DatagramPacket(buf, buf.size)
                while (!upstream.isClosed) {
                    pkt.length = buf.size
                    try { upstream.receive(pkt) } catch (_: IOException) { break }
                    val dst = clientUdp.get() ?: continue
                    val src = pkt.address
                    val addr = src.address
                    val header = byteArrayOf(0, 0, 0, (if (addr.size == 4) 1 else 4).toByte()) + addr +
                        byteArrayOf((pkt.port shr 8).toByte(), pkt.port.toByte())
                    val data = header + buf.copyOfRange(0, pkt.length)
                    try {
                        relay.send(DatagramPacket(data, data.size, dst))
                    } catch (_: IOException) {
                        if (relay.isClosed) break
                    }
                }
            }
            // The association lives as long as the TCP control connection.
            client.soTimeout = 0
            while (input.read() >= 0) { /* discard */ }
        } catch (_: IOException) {
        } finally {
            runCatching { relay.close() }
            runCatching { upstream.close() }
            udpSockets.remove(relay)
            udpSockets.remove(upstream)
        }
    }

    private fun relay(client: Socket, clientIn: InputStream, upstream: Socket) {
        client.keepAlive = true
        val down = pool.submit {
            val clean = pipe(upstream.getInputStream(), client.getOutputStream())
            if (clean) runCatching { client.shutdownOutput() } else closeBoth(client, upstream)
        }
        val clean = pipe(clientIn, upstream.getOutputStream())
        if (clean) runCatching { upstream.shutdownOutput() } else closeBoth(client, upstream)
        runCatching { down.get() }
    }

    private fun closeBoth(a: Socket, b: Socket) {
        runCatching { a.close() }
        runCatching { b.close() }
    }

    /** Copies until EOF. Returns true on clean EOF, false on error. */
    private fun pipe(input: InputStream, output: OutputStream): Boolean {
        val buf = ByteArray(BUFFER)
        while (true) {
            val n = try { input.read(buf) } catch (_: IOException) { return false }
            if (n < 0) return true
            try {
                output.write(buf, 0, n)
                output.flush()
            } catch (_: IOException) {
                return false
            }
        }
    }

    // ───────────────────────────── SOCKS5 ─────────────────────────────

    private fun socks5(client: Socket, input: InputStream, out: OutputStream): Socket? {
        // Greeting: VER NMETHODS METHODS...
        val ver = readByte(input)
        if (ver != 5) return null
        val nMethods = readByte(input)
        val methods = readBytes(input, nMethods)
        if (!methods.contains(0.toByte())) {
            out.write(byteArrayOf(5, 0xFF.toByte())); out.flush(); return null
        }
        out.write(byteArrayOf(5, 0)); out.flush()

        // Request: VER CMD RSV ATYP DST.ADDR DST.PORT
        readByte(input)
        val cmd = readByte(input)
        readByte(input)
        val host: String = when (readByte(input)) {
            1 -> InetAddress.getByAddress(readBytes(input, 4)).hostAddress!!
            3 -> String(readBytes(input, readByte(input)), Charsets.US_ASCII)
            4 -> InetAddress.getByAddress(readBytes(input, 16)).hostAddress!!
            else -> { socksReply(out, 8); return null }
        }
        val port = (readByte(input) shl 8) or readByte(input)
        if (cmd == 3) { // UDP ASSOCIATE: runs until the control connection closes
            udpAssociate(client, input, out)
            return null
        }
        if (cmd != 1) { // CONNECT (TCP) and UDP ASSOCIATE are supported
            socksReply(out, 7); return null
        }
        return try {
            val up = openUpstream(host, port)
            socksReply(out, 0)
            up
        } catch (e: VpnUnavailable) {
            socksReply(out, 1); null
        } catch (e: Blocked) {
            socksReply(out, 2); null
        } catch (e: IOException) {
            socksReply(out, 4); null
        }
    }

    private fun socksReply(out: OutputStream, code: Int) {
        out.write(byteArrayOf(5, code.toByte(), 0, 1, 0, 0, 0, 0, 0, 0))
        out.flush()
    }

    private fun readByte(input: InputStream): Int {
        val b = input.read()
        if (b < 0) throw IOException("EOF")
        return b
    }

    private fun readBytes(input: InputStream, n: Int): ByteArray {
        val buf = ByteArray(n)
        var off = 0
        while (off < n) {
            val r = input.read(buf, off, n - off)
            if (r < 0) throw IOException("EOF")
            off += r
        }
        return buf
    }

    // ────────────────────────────── HTTP ──────────────────────────────

    private fun http(input: InputStream, out: OutputStream): Socket? {
        val head = readHead(input) ?: return null
        val lines = head.split("\r\n")
        val requestLine = lines.first().split(' ')
        if (requestLine.size < 3) { respond(out, 400, "Bad Request"); return null }
        val (method, target, version) = requestLine
        val headers = lines.drop(1).filter { it.isNotEmpty() }

        if (method.equals("CONNECT", ignoreCase = true)) {
            val (host, port) = splitHostPort(target, 443) ?: run {
                respond(out, 400, "Bad Request"); return null
            }
            val up = connectOrError(host, port, out) ?: return null
            out.write("HTTP/1.1 200 Connection Established\r\nProxy-Agent: VPNHotspot\r\n\r\n".toByteArray())
            out.flush()
            return up
        }

        // Origin-form ("/path") = a request addressed to us directly: built-in pages.
        if (target.startsWith("/")) { serveLocal(target, out); return null }

        if (!target.startsWith("http://", ignoreCase = true)) {
            respond(out, 400, "Only http:// URLs or CONNECT are supported"); return null
        }
        val rest = target.substring(7)
        val slash = rest.indexOf('/').let { if (it < 0) rest.length else it }
        val authority = rest.substring(0, slash)
        val path = if (slash < rest.length) rest.substring(slash) else "/"
        val (host, port) = splitHostPort(authority, 80) ?: run {
            respond(out, 400, "Bad Request"); return null
        }
        // A browser using the proxy and opening our own status page.
        if (isSelf(host, port)) { serveLocal(path, out); return null }

        val up = connectOrError(host, port, out) ?: return null
        val sb = StringBuilder()
        sb.append(method).append(' ').append(path).append(' ').append(version).append("\r\n")
        var hasHost = false
        for (h in headers) {
            val name = h.substringBefore(':').trim().lowercase()
            if (name in HOP_HEADERS) continue
            if (name == "host") hasHost = true
            sb.append(h).append("\r\n")
        }
        if (!hasHost) sb.append("Host: ").append(authority).append("\r\n")
        sb.append("Connection: close\r\n\r\n")
        up.getOutputStream().apply { write(sb.toString().toByteArray(Charsets.ISO_8859_1)); flush() }
        return up // request body (if any) is still in the client stream and gets relayed
    }

    private fun connectOrError(host: String, port: Int, out: OutputStream): Socket? = try {
        openUpstream(host, port)
    } catch (e: VpnUnavailable) {
        respond(out, 503, "VPN is not connected – sharing paused to protect you"); null
    } catch (e: Blocked) {
        respond(out, 403, "Destination not allowed"); null
    } catch (e: IOException) {
        respond(out, 502, "Could not reach $host through the VPN"); null
    }

    private fun isSelf(host: String, port: Int): Boolean =
        port == this.port && (host == bindAddress.hostAddress)

    private fun splitHostPort(s: String, defaultPort: Int): Pair<String, Int>? {
        if (s.isEmpty()) return null
        if (s.startsWith("[")) { // [IPv6]:port
            val end = s.indexOf(']')
            if (end < 0) return null
            val host = s.substring(1, end)
            val port = s.substring(end + 1).removePrefix(":").toIntOrNull() ?: defaultPort
            return host to port
        }
        val colon = s.lastIndexOf(':')
        if (colon > 0 && s.indexOf(':') == colon) {
            val port = s.substring(colon + 1).toIntOrNull() ?: return null
            return s.substring(0, colon) to port
        }
        return s to defaultPort
    }

    /** Reads up to the blank line that ends HTTP headers. */
    private fun readHead(input: InputStream): String? {
        val buf = ByteArrayOutputStream(1024)
        var state = 0
        while (buf.size() < MAX_HEADER) {
            val b = input.read()
            if (b < 0) return null
            buf.write(b)
            state = when {
                b == '\r'.code && (state == 0 || state == 2) -> state + 1
                b == '\n'.code && (state == 1 || state == 3) -> state + 1
                b == '\r'.code -> 1
                else -> 0
            }
            if (state == 4) {
                val s = buf.toString(Charsets.ISO_8859_1.name())
                return s.substring(0, s.length - 4)
            }
        }
        return null
    }

    private fun respond(out: OutputStream, code: Int, message: String) {
        val body = "$code $message\n".toByteArray()
        val head = "HTTP/1.1 $code $message\r\nContent-Type: text/plain; charset=utf-8\r\n" +
            "Content-Length: ${body.size}\r\nConnection: close\r\n\r\n"
        runCatching {
            out.write(head.toByteArray(Charsets.UTF_8)); out.write(body); out.flush()
        }
    }

    private fun serveLocal(path: String, out: OutputStream) {
        val p = path.substringBefore('?')
        val host = bindAddress.hostAddress
        val (type, body) = when (p) {
            "/proxy.pac", "/wpad.dat" -> "application/x-ns-proxy-autoconfig" to pac(host)
            "/", "/status", "/index.html" -> "text/html; charset=utf-8" to statusPage(host)
            else -> { respond(out, 404, "Not Found"); return }
        }
        val bytes = body.toByteArray(Charsets.UTF_8)
        val head = "HTTP/1.1 200 OK\r\nContent-Type: $type\r\nContent-Length: ${bytes.size}\r\n" +
            "Cache-Control: no-store\r\nConnection: close\r\n\r\n"
        out.write(head.toByteArray()); out.write(bytes); out.flush()
    }

    // No "DIRECT" fallback: if the proxy is unreachable, the client gets no internet (no leak).
    private fun pac(host: String?) = """
        function FindProxyForURL(url, host) {
          if (isPlainHostName(host) || shExpMatch(host, "192.168.49.*")) return "DIRECT";
          return "PROXY $host:$port; SOCKS5 $host:$port";
        }
    """.trimIndent()

    private fun statusPage(host: String?): String {
        val ip = exitIp ?: "checking…"
        val vpnOk = network != null
        return """
            <!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1">
            <title>VPN Hotspot</title><style>
            body{background:#05070D;color:#E5E7EB;font-family:system-ui,sans-serif;padding:24px;max-width:560px;margin:auto}
            .card{background:#0F1A30;border-radius:16px;padding:18px;margin:12px 0}
            .ok{color:#22C55E}.bad{color:#EF4444}code{color:#60A5FA}
            </style></head><body>
            <h2>VPN Hotspot</h2>
            <div class="card">VPN: <b class="${if (vpnOk) "ok" else "bad"}">${if (vpnOk) "Connected" else "Not connected"}</b><br>
            Shared VPN public IP: <b>$ip</b></div>
            <div class="card">Proxy: <code>$host:$port</code> (HTTP &amp; SOCKS5)<br>
            Auto-config URL: <code>http://$host:$port/proxy.pac</code></div>
            <div class="card">To confirm, open <code>api.ipify.org</code> in your browser – it should show the IP above.</div>
            </body></html>
        """.trimIndent()
    }

    companion object {
        private const val TAG = "ProxyServer"
        private const val BUFFER = 16 * 1024
        private const val UDP_BUFFER = 65_535
        private const val MAX_HEADER = 64 * 1024
        private const val MAX_CONNECTIONS = 512
        private const val HANDSHAKE_TIMEOUT_MS = 30_000
        private const val CONNECT_TIMEOUT_MS = 15_000
        private val HOP_HEADERS = setOf(
            "proxy-connection", "proxy-authorization", "connection", "keep-alive", "te", "trailer", "upgrade",
        )
    }
}
