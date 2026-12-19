package com.noswebcam.camera.encoder

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build
import android.os.Bundle
import android.view.Surface
import com.noswebcam.camera.diagnostics.DebugLogStore
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class H264EncoderServer(
    private val port: Int = 28482,
    private val onFrameEncoded: () -> Unit = {}
) {
    private val running = AtomicBoolean(false)
    private val clientQueues = CopyOnWriteArrayList<ArrayBlockingQueue<ByteArray>>()
    private val executor = Executors.newCachedThreadPool()

    private var serverSocket: ServerSocket? = null
    private var codec: MediaCodec? = null
    @Volatile private var spsPps: ByteArray? = null

    var inputSurface: Surface? = null
        private set
    var activeEncoderName: String = "none"
        private set

    val clientCount: Int get() = clientQueues.size

    fun start(width: Int, height: Int, fps: Int, bitrateBps: Int): Surface {
        stop()
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrateBps)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                setInteger(MediaFormat.KEY_LATENCY, 0)
            }
        }

        val preferredName = findBestAvcEncoderName()
        val mc = try {
            if (preferredName != null) MediaCodec.createByCodecName(preferredName)
            else MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        } catch (e: Exception) {
            DebugLogStore.log("WARN", "Preferred encoder $preferredName failed (${e.message}), trying default")
            MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        }

        try {
            mc.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        } catch (_: Exception) {
            // Some chips reject explicit AVCProfileBaseline without level; retry without profile key
            val minimalFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, bitrateBps)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }
            mc.configure(minimalFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        }

        val surface = mc.createInputSurface()
        mc.start()

        codec = mc
        inputSurface = surface
        activeEncoderName = mc.name
        spsPps = null
        running.set(true)
        DebugLogStore.log("INFO", "H.264 encoder started: ${mc.name} (${width}x${height}@${fps}, ${bitrateBps / 1_000_000}Mbps)")

        executor.execute { drainEncoder(mc) }
        executor.execute { acceptLoop() }
        return surface
    }

    fun updateBitrate(bitrateBps: Int) {
        val mc = codec ?: return
        runCatching {
            mc.setParameters(Bundle().apply {
                putInt(MediaCodec.PARAMETER_KEY_VIDEO_BITRATE, bitrateBps)
            })
        }
    }

    fun requestKeyFrame() {
        val mc = codec ?: return
        runCatching {
            mc.setParameters(Bundle().apply {
                putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0)
            })
        }
    }

    fun stop() {
        running.set(false)
        runCatching { serverSocket?.close() }
        serverSocket = null
        clientQueues.clear()
        runCatching { codec?.stop() }
        runCatching { codec?.release() }
        codec = null
        runCatching { inputSurface?.release() }
        inputSurface = null
        spsPps = null
        activeEncoderName = "none"
    }

    private fun acceptLoop() {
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

    private fun handleClient(socket: Socket) {
        val queue = ArrayBlockingQueue<ByteArray>(30)
        clientQueues.add(queue)
        spsPps?.let { queue.offer(it) }
        requestKeyFrame()
        try {
            socket.use { s ->
                s.tcpNoDelay = true
                val out = s.getOutputStream()
                while (running.get() && !s.isClosed) {
                    val data = queue.poll(500, TimeUnit.MILLISECONDS) ?: continue
                    out.write(data)
                    out.flush()
                }
            }
        } catch (_: Exception) {
            // Client disconnected
        } finally {
            clientQueues.remove(queue)
        }
    }

    private fun drainEncoder(mc: MediaCodec) {
        val info = MediaCodec.BufferInfo()
        while (running.get()) {
            val index = try {
                mc.dequeueOutputBuffer(info, 20_000)
            } catch (_: Exception) {
                break
            }
            if (index < 0) continue

            val buf = mc.getOutputBuffer(index)
            if (buf != null && info.size > 0) {
                buf.position(info.offset)
                buf.limit(info.offset + info.size)
                val bytes = ByteArray(info.size)
                buf.get(bytes)

                val isConfig = (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                val isKeyFrame = (info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0
                if (isConfig) {
                    spsPps = bytes
                } else {
                    onFrameEncoded()
                }

                // Prepend cached SPS/PPS before periodic IDR keyframes so reconnecting clients lock on fast
                val sps = if (isKeyFrame) spsPps else null
                for (q in clientQueues) {
                    if (isConfig) q.clear()
                    if (sps != null) q.offer(sps)
                    q.offer(bytes)
                }
            }
            runCatching { mc.releaseOutputBuffer(index, false) }
        }
    }

    companion object {
        fun findBestAvcEncoderName(): String? {
            return runCatching {
                val list = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
                val encoders = list.filter { info ->
                    info.isEncoder && info.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_VIDEO_AVC, ignoreCase = true) }
                }
                val hw = encoders.firstOrNull { info ->
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        info.isHardwareAccelerated
                    } else {
                        val n = info.name.lowercase()
                        !n.startsWith("omx.google.") && !n.startsWith("c2.android.")
                    }
                }
                (hw ?: encoders.firstOrNull())?.name
            }.getOrNull()
        }
    }
}
