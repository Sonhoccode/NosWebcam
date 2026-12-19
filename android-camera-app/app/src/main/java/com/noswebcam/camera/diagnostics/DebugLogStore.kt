package com.noswebcam.camera.diagnostics

import android.content.Context
import android.os.Build
import com.noswebcam.camera.camera.CameraCapabilityScanner
import com.noswebcam.camera.camera.WebcamStatus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentLinkedDeque

object DebugLogStore {
    private const val MAX_ENTRIES = 100
    private val entries = ConcurrentLinkedDeque<String>()

    fun log(level: String, message: String) {
        val ts = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        entries.addLast("[$ts] [$level] $message")
        while (entries.size > MAX_ENTRIES) {
            entries.pollFirst()
        }
    }

    fun buildReport(context: Context, status: WebcamStatus): String {
        val caps = runCatching { CameraCapabilityScanner.scan(context).toString(2) }
            .getOrElse { "{ \"error\": \"${it.message}\" }" }

        return buildString {
            appendLine("=== NosWebcam Diagnostic Report ===")
            appendLine("Manufacturer : ${Build.MANUFACTURER}")
            appendLine("Model        : ${Build.MODEL}")
            appendLine("Device       : ${Build.DEVICE}")
            appendLine("Hardware/SoC : ${Build.HARDWARE} / ${Build.BOARD}")
            appendLine("ABIs         : ${Build.SUPPORTED_ABIS.joinToString(", ")}")
            appendLine("Android      : ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
            appendLine("Service      : running=${status.running}, ip=${status.ip}, nsd=${status.nsdRegistered}")
            appendLine("Stream       : codec=${status.config.codec.wire}, encoder=${status.encoderName}, cam=${status.config.cameraId}, ${status.config.width}x${status.config.height}@${status.config.fps}fps (actual=${status.fpsActual})")
            appendLine("Power        : ${status.batteryPercent}% | ${status.batteryTempC} C | overheat=${status.overheatWarning}")
            if (status.fallbackWarning.isNotBlank()) {
                appendLine("LastFallback : ${status.fallbackWarning}")
            }
            appendLine()
            appendLine("=== Recent Events & Fallback Log ===")
            if (entries.isEmpty()) {
                appendLine("(empty)")
            } else {
                entries.forEach { appendLine(it) }
            }
            appendLine()
            appendLine("=== CameraCharacteristics Scan ===")
            appendLine(caps)
        }
    }
}
