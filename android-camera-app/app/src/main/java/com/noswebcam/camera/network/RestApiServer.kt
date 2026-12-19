package com.noswebcam.camera.network

import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

data class HttpRequest(
    val method: String,
    val path: String,
    val body: String
)

data class HttpResponse(
    val statusCode: Int,
    val statusText: String,
    val body: String
)

internal fun parseHttpRequest(input: InputStream, maxBodyBytes: Int = 65_536): HttpRequest? {
    val bis = if (input is BufferedInputStream) input else BufferedInputStream(input)
    val headerBuf = ByteArrayOutputStream()
    var prev3 = 0
    var prev2 = 0
    var prev1 = 0
    while (true) {
        val b = bis.read()
        if (b == -1) return null
        headerBuf.write(b)
        if (headerBuf.size() > 16_384) return null
        if (prev3 == '\r'.code && prev2 == '\n'.code && prev1 == '\r'.code && b == '\n'.code) break
        prev3 = prev2
        prev2 = prev1
        prev1 = b
    }

    val headerLines = headerBuf.toString(StandardCharsets.UTF_8.name()).split("\r\n")
    val requestLine = headerLines.firstOrNull()?.trim() ?: return null
    val parts = requestLine.split(" ")
    if (parts.size < 2) return null

    val method = parts[0].uppercase()
    val path = parts[1].substringBefore("?")
    var contentLength = 0
    var isChunked = false
    for (i in 1 until headerLines.size) {
        val line = headerLines[i]
        val sep = line.indexOf(':')
        if (sep <= 0) continue
        val name = line.substring(0, sep).trim()
        val value = line.substring(sep + 1).trim()
        if (name.equals("Content-Length", ignoreCase = true)) {
            contentLength = value.toIntOrNull()?.coerceIn(0, maxBodyBytes) ?: 0
        } else if (name.equals("Transfer-Encoding", ignoreCase = true) && value.contains("chunked", ignoreCase = true)) {
            isChunked = true
        }
    }

    val bodyStr = if (isChunked) {
        readChunkedBody(bis, maxBodyBytes)
    } else {
        val bodyBytes = ByteArray(contentLength)
        var offset = 0
        while (offset < contentLength) {
            val n = bis.read(bodyBytes, offset, contentLength - offset)
            if (n <= 0) break
            offset += n
        }
        String(bodyBytes, 0, offset, StandardCharsets.UTF_8)
    }
    return HttpRequest(method, path, bodyStr)
}

private fun readChunkedBody(bis: BufferedInputStream, maxBytes: Int): String {
    val out = ByteArrayOutputStream()
    while (out.size() < maxBytes) {
        val sizeLine = readCrLfLine(bis) ?: break
        val chunkSize = sizeLine.substringBefore(';').trim().toIntOrNull(16) ?: break
        if (chunkSize <= 0) break
        val toRead = minOf(chunkSize, maxBytes - out.size())
        val buf = ByteArray(toRead)
        var off = 0
        while (off < toRead) {
            val n = bis.read(buf, off, toRead - off)
            if (n <= 0) break
            off += n
        }
        out.write(buf, 0, off)
        readCrLfLine(bis)
    }
    return out.toString(StandardCharsets.UTF_8.name())
}

private fun readCrLfLine(bis: BufferedInputStream): String? {
    val line = ByteArrayOutputStream()
    var prev = 0
    while (true) {
        val b = bis.read()
        if (b == -1) return if (line.size() == 0) null else line.toString(StandardCharsets.UTF_8.name())
        if (prev == '\r'.code && b == '\n'.code) {
            val bytes = line.toByteArray()
            return String(bytes, 0, maxOf(0, bytes.size - 1), StandardCharsets.UTF_8)
        }
        line.write(b)
        prev = b
    }
}

class RestApiServer(
    private val port: Int = 28481,
    private val handler: (HttpRequest) -> HttpResponse
) {
    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private val executor = Executors.newCachedThreadPool()

    fun start() {
        if (!running.compareAndSet(false, true)) return
        executor.execute {
            try {
                val ss = ServerSocket(port).apply { reuseAddress = true }
                serverSocket = ss
                while (running.get()) {
                    val socket = ss.accept()
                    executor.execute { handleClient(socket) }
                }
            } catch (_: Exception) {
                // Closed on stop()
            }
        }
    }

    fun stop() {
        running.set(false)
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    private fun handleClient(socket: Socket) {
        socket.use { s ->
            s.soTimeout = 5000
            val req = runCatching { parseHttpRequest(s.getInputStream()) }.getOrNull() ?: return
            val res = try {
                handler(req)
            } catch (e: Exception) {
                jsonError(500, "Internal Server Error", e.message ?: "unexpected error")
            }
            val payload = res.body.toByteArray(StandardCharsets.UTF_8)
            val header = "HTTP/1.1 ${res.statusCode} ${res.statusText}\r\n" +
                "Content-Type: application/json; charset=utf-8\r\n" +
                "Content-Length: ${payload.size}\r\n" +
                "Connection: close\r\n\r\n"
            val out = s.getOutputStream()
            out.write(header.toByteArray(StandardCharsets.UTF_8))
            out.write(payload)
            out.flush()
        }
    }

    companion object {
        fun jsonOk(data: JSONObject): HttpResponse =
            HttpResponse(200, "OK", JSONObject().put("ok", true).put("data", data).toString())

        fun jsonError(code: Int, statusText: String, message: String): HttpResponse =
            HttpResponse(code, statusText, JSONObject().put("ok", false).put("error", message).toString())
    }
}
