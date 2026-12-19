package com.noswebcam.camera.encoder

import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class MjpegServer(private val port: Int = 28480) {

    private class Frame(val seq: Long, val bytes: ByteArray)

    private val running = AtomicBoolean(false)
    private val clients = AtomicInteger(0)
    private val frameLock = Object()
    private var latestFrame: Frame? = null
    private var seqCounter = 0L

    private var serverSocket: ServerSocket? = null
    private val executor = Executors.newCachedThreadPool()

    val clientCount: Int get() = clients.get()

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
                // Socket closed on stop()
            }
        }
    }

    fun offerFrame(jpeg: ByteArray) {
        synchronized(frameLock) {
            seqCounter++
            latestFrame = Frame(seqCounter, jpeg)
            frameLock.notifyAll()
        }
    }

    fun stop() {
        running.set(false)
        synchronized(frameLock) { frameLock.notifyAll() }
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    private fun handleClient(socket: Socket) {
        socket.use { s ->
            s.tcpNoDelay = true
            s.soTimeout = 5000
            val reader = BufferedReader(InputStreamReader(s.getInputStream()))
            val requestLine = reader.readLine() ?: return
            val path = requestLine.split(" ").getOrNull(1)?.substringBefore("?") ?: "/"
            while (true) {
                val line = reader.readLine()
                if (line.isNullOrEmpty()) break
            }

            val out = s.getOutputStream()
            when (path) {
                "/snapshot" -> {
                    val f = synchronized(frameLock) { latestFrame }
                    if (f == null) {
                        out.write("HTTP/1.1 503 Service Unavailable\r\nContent-Length: 0\r\n\r\n".toByteArray())
                    } else {
                        val header = "HTTP/1.1 200 OK\r\nContent-Type: image/jpeg\r\nContent-Length: ${f.bytes.size}\r\n\r\n"
                        out.write(header.toByteArray())
                        out.write(f.bytes)
                    }
                    out.flush()
                }
                "/mjpeg", "/video" -> {
                    clients.incrementAndGet()
                    try {
                        val header = "HTTP/1.1 200 OK\r\n" +
                            "Content-Type: multipart/x-mixed-replace; boundary=frame\r\n" +
                            "Cache-Control: no-store, no-cache, must-revalidate\r\n" +
                            "Connection: keep-alive\r\n\r\n"
                        out.write(header.toByteArray())
                        out.flush()

                        var lastSeq = 0L
                        while (running.get() && !s.isClosed) {
                            val frame = synchronized(frameLock) {
                                while (running.get() && (latestFrame == null || latestFrame!!.seq == lastSeq)) {
                                    frameLock.wait(500)
                                }
                                latestFrame
                            } ?: continue
                            if (frame.seq == lastSeq) continue
                            lastSeq = frame.seq

                            val partHeader = "--frame\r\nContent-Type: image/jpeg\r\nContent-Length: ${frame.bytes.size}\r\n\r\n"
                            out.write(partHeader.toByteArray())
                            out.write(frame.bytes)
                            out.write("\r\n".toByteArray())
                            out.flush()
                        }
                    } catch (_: Exception) {
                        // Client disconnected
                    } finally {
                        clients.decrementAndGet()
                    }
                }
                else -> {
                    out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\n\r\n".toByteArray())
                    out.flush()
                }
            }
        }
    }
}
