package com.example.vpn

import com.example.data.local.ExitNodeEntity
import com.example.data.model.ExitNodeType
import com.example.data.model.LogLevel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import android.util.Base64

/**
 * Real local dual-protocol SOCKS5 (RFC 1928) + HTTP CONNECT proxy server on 127.0.0.1:10808.
 * Supports VpnService socket protection (no routing loops) and strict fail-closed Exit Node chaining.
 */
class LocalProxyServer(
    private val bindHost: String = "127.0.0.1",
    private val bindPort: Int = 10808,
    private val exitNode: ExitNodeEntity? = null,
    private val socketProtector: (Socket) -> Boolean = { true }
) {
    private var serverSocket: ServerSocket? = null
    private var scope: CoroutineScope? = null
    private var acceptJob: Job? = null

    val isRunning: Boolean
        get() = serverSocket?.isClosed == false

    fun start(): Result<String> {
        return try {
            val server = ServerSocket()
            server.reuseAddress = true
            server.bind(InetSocketAddress(InetAddress.getByName(bindHost), bindPort), 128)
            serverSocket = server

            val proxyScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            scope = proxyScope
            acceptJob = proxyScope.launch {
                VortexStateBus.log(
                    LogLevel.SUCCESS,
                    "PROXY",
                    "Listening on $bindHost:$bindPort (SOCKS5 + HTTP CONNECT)" +
                        if (exitNode != null) " -> Chained via ${exitNode.label} (${exitNode.addressDisplay})" else ""
                )
                while (isActive && !server.isClosed) {
                    try {
                        val client = server.accept()
                        launch { handleClient(client) }
                    } catch (e: IOException) {
                        if (isActive && !server.isClosed) {
                            VortexStateBus.log(LogLevel.WARN, "PROXY", "Accept error: ${e.message}")
                        }
                    }
                }
            }
            Result.success("$bindHost:$bindPort")
        } catch (e: Exception) {
            Result.failure(
                IOException("Failed to bind local proxy on $bindHost:$bindPort: ${e.message}", e)
            )
        }
    }

    fun stop() {
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        serverSocket = null
        acceptJob?.cancel()
        acceptJob = null
        scope?.cancel()
        scope = null
    }

    private suspend fun handleClient(client: Socket) {
        VortexStateBus.incrementProxyConnections()
        try {
            client.soTimeout = 30_000
            val input = BufferedInputStream(client.getInputStream())
            val output = BufferedOutputStream(client.getOutputStream())
            input.mark(4)
            val firstByte = input.read()
            if (firstByte == -1) return
            input.reset()

            if (firstByte == 0x05) {
                handleSocks5(client, input, output)
            } else {
                handleHttpProxy(client, input, output)
            }
        } catch (_: Exception) {
            // Normal client disconnect or upstream error
        } finally {
            VortexStateBus.decrementProxyConnections()
            try {
                client.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun handleSocks5(client: Socket, input: BufferedInputStream, output: BufferedOutputStream) {
        val dis = DataInputStream(input)
        val version = dis.readUnsignedByte()
        if (version != 0x05) return
        val nMethods = dis.readUnsignedByte()
        val methods = ByteArray(nMethods)
        dis.readFully(methods)

        // Reply: no authentication required (0x00)
        output.write(byteArrayOf(0x05, 0x00))
        output.flush()

        val reqVer = dis.readUnsignedByte()
        val cmd = dis.readUnsignedByte()
        dis.readUnsignedByte() // RSV
        val atyp = dis.readUnsignedByte()
        if (reqVer != 0x05 || cmd != 0x01) {
            // Only CONNECT supported
            output.write(byteArrayOf(0x05, 0x07, 0x00, 0x01, 0, 0, 0, 0, 0, 0))
            output.flush()
            return
        }

        val targetHost = when (atyp) {
            0x01 -> {
                val addr = ByteArray(4)
                dis.readFully(addr)
                InetAddress.getByAddress(addr).hostAddress ?: return
            }
            0x03 -> {
                val len = dis.readUnsignedByte()
                val domain = ByteArray(len)
                dis.readFully(domain)
                String(domain, Charsets.UTF_8)
            }
            0x04 -> {
                val addr = ByteArray(16)
                dis.readFully(addr)
                InetAddress.getByAddress(addr).hostAddress ?: return
            }
            else -> return
        }
        val targetPort = dis.readUnsignedShort()

        val upstream = try {
            openUpstreamSocket(targetHost, targetPort)
        } catch (e: Exception) {
            output.write(byteArrayOf(0x05, 0x05, 0x00, 0x01, 0, 0, 0, 0, 0, 0))
            output.flush()
            VortexStateBus.log(LogLevel.WARN, "PROXY", "Upstream connect failed ($targetHost:$targetPort): ${e.message}")
            return
        }

        upstream.use { remote ->
            output.write(byteArrayOf(0x05, 0x00, 0x00, 0x01, 0, 0, 0, 0, 0, 0))
            output.flush()
            relayBidirectional(client, remote, input, output)
        }
    }

    private fun handleHttpProxy(client: Socket, input: BufferedInputStream, output: BufferedOutputStream) {
        val headerBytes = readHttpHeaderBlock(input)
        if (headerBytes.isEmpty()) return
        val headerText = String(headerBytes, Charsets.ISO_8859_1)
        val firstLine = headerText.lineSequence().firstOrNull()?.trim() ?: return
        val parts = firstLine.split(" ")
        if (parts.size < 2) return
        val method = parts[0].uppercase()
        val target = parts[1]

        if (method == "CONNECT") {
            val hostPort = target.split(":")
            val host = hostPort[0]
            val port = hostPort.getOrNull(1)?.toIntOrNull() ?: 443
            val upstream = try {
                openUpstreamSocket(host, port)
            } catch (e: Exception) {
                output.write("HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\n\r\n".toByteArray())
                output.flush()
                VortexStateBus.log(LogLevel.WARN, "PROXY", "CONNECT failed ($host:$port): ${e.message}")
                return
            }
            upstream.use { remote ->
                output.write("HTTP/1.1 200 Connection Established\r\n\r\n".toByteArray())
                output.flush()
                relayBidirectional(client, remote, input, output)
            }
        } else {
            // Plain HTTP proxy forwarding
            val hostHeader = headerText.lineSequence()
                .firstOrNull { it.startsWith("Host:", ignoreCase = true) }
                ?.substringAfter(":")?.trim()
                ?: return
            val hostParts = hostHeader.split(":")
            val host = hostParts[0]
            val port = hostParts.getOrNull(1)?.toIntOrNull() ?: 80

            val upstream = try {
                openUpstreamSocket(host, port)
            } catch (e: Exception) {
                output.write("HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\n\r\n".toByteArray())
                output.flush()
                return
            }
            upstream.use { remote ->
                val remoteOut = remote.getOutputStream()
                remoteOut.write(headerBytes)
                remoteOut.flush()
                VortexStateBus.addTxBytes(headerBytes.size.toLong())
                relayBidirectional(client, remote, input, output)
            }
        }
    }

    /**
     * Opens a protected outbound TCP socket. If ExitNode is configured, chains strictly through it
     * with NO silent fallback to direct connection.
     */
    private fun openUpstreamSocket(targetHost: String, targetPort: Int): Socket {
        if (exitNode != null) {
            return openChainedSocket(exitNode, targetHost, targetPort)
        }
        val socket = Socket()
        socketProtector(socket)
        socket.connect(InetSocketAddress(targetHost, targetPort), 10_000)
        socket.soTimeout = 30_000
        return socket
    }

    private fun openChainedSocket(node: ExitNodeEntity, targetHost: String, targetPort: Int): Socket {
        val socket = Socket()
        socketProtector(socket)
        socket.connect(InetSocketAddress(node.host, node.port), 10_000)
        socket.soTimeout = 15_000

        when (node.type) {
            ExitNodeType.SOCKS5_RELAY -> {
                val out = socket.getOutputStream()
                val inp = DataInputStream(socket.getInputStream())
                val hasAuth = node.username.isNotBlank()
                if (hasAuth) {
                    out.write(byteArrayOf(0x05, 0x02, 0x00, 0x02))
                } else {
                    out.write(byteArrayOf(0x05, 0x01, 0x00))
                }
                out.flush()

                val ver = inp.readUnsignedByte()
                val chosenMethod = inp.readUnsignedByte()
                if (ver != 0x05 || chosenMethod == 0xFF) {
                    socket.close()
                    throw IOException("Exit node ${node.label} rejected SOCKS5 authentication method.")
                }
                if (chosenMethod == 0x02) {
                    val uBytes = node.username.toByteArray(Charsets.UTF_8)
                    val pBytes = node.password.toByteArray(Charsets.UTF_8)
                    val authFrame = ByteArray(3 + uBytes.size + pBytes.size)
                    authFrame[0] = 0x01
                    authFrame[1] = uBytes.size.toByte()
                    uBytes.copyInto(authFrame, 2)
                    authFrame[2 + uBytes.size] = pBytes.size.toByte()
                    pBytes.copyInto(authFrame, 3 + uBytes.size)
                    out.write(authFrame)
                    out.flush()
                    inp.readUnsignedByte() // auth ver
                    val authStatus = inp.readUnsignedByte()
                    if (authStatus != 0x00) {
                        socket.close()
                        throw IOException("Exit node ${node.label} SOCKS5 auth failed (code=$authStatus).")
                    }
                }

                val hostBytes = targetHost.toByteArray(Charsets.UTF_8)
                val req = ByteArray(7 + hostBytes.size)
                req[0] = 0x05
                req[1] = 0x01
                req[2] = 0x00
                req[3] = 0x03
                req[4] = hostBytes.size.toByte()
                hostBytes.copyInto(req, 5)
                req[5 + hostBytes.size] = ((targetPort ushr 8) and 0xFF).toByte()
                req[6 + hostBytes.size] = (targetPort and 0xFF).toByte()
                out.write(req)
                out.flush()

                val repVer = inp.readUnsignedByte()
                val repCode = inp.readUnsignedByte()
                inp.readUnsignedByte() // RSV
                val repAtyp = inp.readUnsignedByte()
                if (repVer != 0x05 || repCode != 0x00) {
                    socket.close()
                    throw IOException("Exit node ${node.label} SOCKS5 CONNECT failed (reply=0x${repCode.toString(16)}).")
                }
                val skipBytes = when (repAtyp) {
                    0x01 -> 4 + 2
                    0x04 -> 16 + 2
                    0x03 -> inp.readUnsignedByte() + 2
                    else -> 6
                }
                val trash = ByteArray(skipBytes)
                inp.readFully(trash)
                return socket
            }
            ExitNodeType.HTTP_CONNECT_RELAY -> {
                val out = socket.getOutputStream()
                val inp = BufferedInputStream(socket.getInputStream())
                val authHeader = if (node.username.isNotBlank()) {
                    val token = Base64.encodeToString(
                        "${node.username}:${node.password}".toByteArray(Charsets.UTF_8),
                        Base64.NO_WRAP
                    )
                    "Proxy-Authorization: Basic $token\r\n"
                } else ""
                val req = "CONNECT $targetHost:$targetPort HTTP/1.1\r\nHost: $targetHost:$targetPort\r\n$authHeader\r\n"
                out.write(req.toByteArray(Charsets.ISO_8859_1))
                out.flush()

                val resp = String(readHttpHeaderBlock(inp), Charsets.ISO_8859_1)
                if (!resp.startsWith("HTTP/1.1 200") && !resp.startsWith("HTTP/1.0 200")) {
                    socket.close()
                    val statusLine = resp.lineSequence().firstOrNull() ?: "empty response"
                    throw IOException("Exit node ${node.label} HTTP CONNECT rejected: $statusLine")
                }
                return socket
            }
            else -> {
                socket.close()
                throw IOException("Exit node ${node.label} (${node.type.displayName}) requires UDP WireGuard/AWG hop, cannot chain raw TCP proxy directly.")
            }
        }
    }

    private fun readHttpHeaderBlock(input: InputStream): ByteArray {
        val buf = java.io.ByteArrayOutputStream()
        var prev1 = 0
        var prev2 = 0
        var prev3 = 0
        while (buf.size() < 16384) {
            val b = input.read()
            if (b == -1) break
            buf.write(b)
            if (prev3 == '\r'.code && prev2 == '\n'.code && prev1 == '\r'.code && b == '\n'.code) {
                break
            }
            prev3 = prev2
            prev2 = prev1
            prev1 = b
        }
        return buf.toByteArray()
    }

    private fun relayBidirectional(
        client: Socket,
        remote: Socket,
        clientIn: InputStream,
        clientOut: OutputStream
    ) {
        val remoteIn = remote.getInputStream()
        val remoteOut = remote.getOutputStream()

        val upstreamThread = Thread {
            pipeStream(clientIn, remoteOut, isTx = true)
            try { remote.shutdownOutput() } catch (_: Exception) {}
        }
        upstreamThread.isDaemon = true
        upstreamThread.start()

        pipeStream(remoteIn, clientOut, isTx = false)
        try { client.shutdownOutput() } catch (_: Exception) {}
        try { upstreamThread.join(2000) } catch (_: Exception) {}
    }

    private fun pipeStream(src: InputStream, dst: OutputStream, isTx: Boolean) {
        val buffer = ByteArray(16 * 1024)
        try {
            while (true) {
                val read = src.read(buffer)
                if (read <= 0) break
                dst.write(buffer, 0, read)
                dst.flush()
                if (isTx) VortexStateBus.addTxBytes(read.toLong())
                else VortexStateBus.addRxBytes(read.toLong())
            }
        } catch (_: Exception) {
        }
    }
}
