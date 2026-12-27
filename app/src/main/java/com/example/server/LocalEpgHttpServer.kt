package com.example.server

import com.example.data.model.LocalServerStatus
import com.example.engine.XmltvDateParser
import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class LocalEpgHttpServer(
    private val gzipFileProvider: () -> File,
    private val xmlFileProvider: () -> File,
    private val onDemandRefresh: suspend (force: Boolean) -> Unit,
    private val isAutoRefreshEnabled: suspend () -> Boolean,
    private val statsJsonProvider: suspend () -> String,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    private val requestCounter = AtomicInteger(0)

    private val _status = MutableStateFlow(LocalServerStatus())
    val status: StateFlow<LocalServerStatus> = _status.asStateFlow()

    @Synchronized
    fun start(port: Int = 8787) {
        if (acceptJob?.isActive == true && serverSocket?.localPort == port) {
            refreshNetworkAddresses(port)
            return
        }
        stop()

        try {
            val socket = ServerSocket(port, 32, InetAddress.getByName("0.0.0.0"))
            socket.reuseAddress = true
            serverSocket = socket

            val lanIp = detectLanIpv4()
            _status.value = LocalServerStatus(
                isRunning = true,
                port = port,
                localUrl = "http://127.0.0.1:$port/epg.xml.gz",
                lanUrl = lanIp?.let { "http://$it:$port/epg.xml.gz" },
                requestsServed = requestCounter.get(),
                errorMessage = null,
            )

            acceptJob = scope.launch {
                while (isActive && !socket.isClosed) {
                    try {
                        val client = socket.accept()
                        launch { handleClient(client) }
                    } catch (_: Exception) {
                        if (socket.isClosed) break
                    }
                }
            }
        } catch (e: Exception) {
            _status.value = LocalServerStatus(
                isRunning = false,
                port = port,
                localUrl = "http://127.0.0.1:$port/epg.xml.gz",
                lanUrl = detectLanIpv4()?.let { "http://$it:$port/epg.xml.gz" },
                requestsServed = requestCounter.get(),
                errorMessage = e.localizedMessage ?: "Nije moguće pokrenuti lokalni HTTP server na portu $port",
            )
        }
    }

    @Synchronized
    fun stop() {
        acceptJob?.cancel()
        acceptJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        _status.update { it.copy(isRunning = false) }
    }

    fun refreshNetworkAddresses(port: Int = _status.value.port) {
        val lanIp = detectLanIpv4()
        _status.update {
            it.copy(
                port = port,
                localUrl = "http://127.0.0.1:$port/epg.xml.gz",
                lanUrl = lanIp?.let { ip -> "http://$ip:$port/epg.xml.gz" },
            )
        }
    }

    private suspend fun handleClient(socket: Socket) {
        socket.use { client ->
            client.soTimeout = 15_000
            val reader = BufferedReader(InputStreamReader(client.getInputStream(), StandardCharsets.US_ASCII))
            val requestLine = reader.readLine() ?: return
            // Drain HTTP headers
            while (true) {
                val line = reader.readLine()
                if (line.isNullOrEmpty()) break
            }

            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val fullTarget = parts[1]
            val path = fullTarget.substringBefore("?")
            val query = fullTarget.substringAfter("?", "")
            val forceRefresh = query.contains("refresh=1") || query.contains("refresh=true")

            val out = client.getOutputStream()

            if (method != "GET" && method != "HEAD") {
                writeTextResponse(out, 405, "Method Not Allowed", "text/plain; charset=utf-8", "Method Not Allowed", headOnly = false)
                return
            }

            val count = requestCounter.incrementAndGet()
            _status.update { it.copy(requestsServed = count) }

            when (path) {
                "/epg.xml.gz" -> {
                    ensureFreshEpgIfNeeded(forceRefresh)
                    serveFile(out, gzipFileProvider(), "application/gzip", "epg.xml.gz", headOnly = method == "HEAD")
                }

                "/epg.xml" -> {
                    ensureFreshEpgIfNeeded(forceRefresh)
                    serveFile(out, xmlFileProvider(), "application/xml; charset=utf-8", "epg.xml", headOnly = method == "HEAD")
                }

                "/status" -> {
                    val json = statsJsonProvider()
                    writeTextResponse(out, 200, "OK", "application/json; charset=utf-8", json, headOnly = method == "HEAD")
                }

                "/" -> {
                    val gz = gzipFileProvider()
                    val sizeText = if (gz.exists()) XmltvDateParser.formatFileSize(gz.length()) else "Nije još generirano"
                    val html = """<!doctype html>
<html><head><meta charset="utf-8"><title>EPG Cloud</title>
<style>body{font-family:sans-serif;background:#0B1018;color:#E2E8F0;padding:32px;max-width:640px;margin:auto}
a{color:#22D3EE}code{background:#131B26;padding:4px 8px;border-radius:6px}</style></head>
<body><h1>EPG Cloud Server</h1>
<p>Aktivni objedinjeni Ex-YU EPG poslužitelj.</p>
<ul>
<li><a href="/epg.xml.gz"><code>/epg.xml.gz</code></a> ($sizeText)</li>
<li><a href="/epg.xml"><code>/epg.xml</code></a> (nekomprimirani XMLTV)</li>
<li><a href="/epg.xml.gz?refresh=1"><code>/epg.xml.gz?refresh=1</code></a> (osvježi odmah na zahtjev)</li>
<li><a href="/status"><code>/status</code></a> (JSON status)</li>
</ul></body></html>"""
                    writeTextResponse(out, 200, "OK", "text/html; charset=utf-8", html, headOnly = method == "HEAD")
                }

                else -> {
                    writeTextResponse(out, 404, "Not Found", "text/plain; charset=utf-8", "Not Found", headOnly = method == "HEAD")
                }
            }
        }
    }

    private suspend fun ensureFreshEpgIfNeeded(forceRefresh: Boolean) {
        val file = gzipFileProvider()
        val staleThresholdMs = TimeUnit.HOURS.toMillis(20)
        val isStale = !file.exists() || file.length() == 0L ||
            (System.currentTimeMillis() - file.lastModified() > staleThresholdMs)

        if (forceRefresh || (!file.exists()) || (isStale && isAutoRefreshEnabled())) {
            runCatching { onDemandRefresh(forceRefresh) }
        }
    }

    private fun serveFile(
        out: OutputStream,
        file: File,
        contentType: String,
        downloadName: String,
        headOnly: Boolean,
    ) {
        if (!file.exists() || file.length() == 0L) {
            writeTextResponse(
                out,
                503,
                "Service Unavailable",
                "text/plain; charset=utf-8",
                "EPG datoteka još nije generirana. Otvorite EPG Cloud aplikaciju i pokrenite ažuriranje.",
                headOnly = headOnly,
            )
            return
        }

        val length = file.length()
        val headers = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: $length\r\n")
            append("Content-Disposition: inline; filename=\"$downloadName\"\r\n")
            append("Cache-Control: no-cache, no-store, must-revalidate\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(headers.toByteArray(StandardCharsets.US_ASCII))
        if (!headOnly) {
            BufferedInputStream(FileInputStream(file), 32 * 1024).use { input ->
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    out.write(buffer, 0, read)
                }
            }
        }
        out.flush()
    }

    private fun writeTextResponse(
        out: OutputStream,
        code: Int,
        reason: String,
        contentType: String,
        body: String,
        headOnly: Boolean,
    ) {
        val bytes = body.toByteArray(StandardCharsets.UTF_8)
        val headers = buildString {
            append("HTTP/1.1 $code $reason\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: ${bytes.size}\r\n")
            append("Cache-Control: no-cache\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(headers.toByteArray(StandardCharsets.US_ASCII))
        if (!headOnly) {
            out.write(bytes)
        }
        out.flush()
    }

    private fun detectLanIpv4(): String? {
        return try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
            for (iface in interfaces) {
                if (!iface.isUp || iface.isLoopback || iface.isVirtual) continue
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                        return addr.hostAddress
                    }
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }
}
