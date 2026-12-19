package com.noswebcam.camera.camera

import android.content.Context

enum class VideoCodec(val wire: String) {
    MJPEG("mjpeg"),
    H264("h264");

    companion object {
        fun fromWire(value: String?): VideoCodec? = when (value?.lowercase()) {
            "mjpeg" -> MJPEG
            "h264", "avc" -> H264
            else -> null
        }
    }
}

data class StreamConfig(
    val codec: VideoCodec = VideoCodec.MJPEG,
    val cameraId: String = "0",
    val width: Int = 1280,
    val height: Int = 720,
    val fps: Int = 30,
    val bitrateBps: Int = 4_000_000,
    val jpegQuality: Int = 80
) {
    fun sanitized(): StreamConfig = copy(
        width = width.coerceIn(176, 3840),
        height = height.coerceIn(144, 2160),
        fps = fps.coerceIn(10, 60),
        bitrateBps = bitrateBps.coerceIn(2_000_000, 8_000_000),
        jpegQuality = jpegQuality.coerceIn(70, 90)
    )
}

data class CameraControlState(
    val exposureEv: Int = 0,
    val afLock: Boolean = false,
    val aeLock: Boolean = false,
    val torch: Boolean = false,
    val eis: Boolean = false,
    val zoomRatio: Float = 1.0f
)

data class WebcamStatus(
    val running: Boolean = false,
    val ip: String = "0.0.0.0",
    val connectionType: String = "idle",
    val encoderName: String = "YuvImage-JPEG",
    val config: StreamConfig = StreamConfig(),
    val control: CameraControlState = CameraControlState(),
    val fpsActual: Float = 0f,
    val blackout: Boolean = false,
    val clientsMjpeg: Int = 0,
    val clientsH264: Int = 0,
    val batteryPercent: Int = -1,
    val batteryTempC: Float = 0f,
    val fallbackWarning: String = "",
    val nsdRegistered: Boolean = false
) {
    val overheatWarning: Boolean get() = batteryTempC > 42.0f
}

object WebcamPrefs {
    private const val PREF_NAME = "noswebcam_prefs"

    fun loadConfig(context: Context): StreamConfig {
        val p = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val codec = VideoCodec.fromWire(p.getString("codec", "mjpeg")) ?: VideoCodec.MJPEG
        return StreamConfig(
            codec = codec,
            cameraId = p.getString("camera_id", "0") ?: "0",
            width = p.getInt("width", 1280),
            height = p.getInt("height", 720),
            fps = p.getInt("fps", 30),
            bitrateBps = p.getInt("bitrate_bps", 4_000_000),
            jpegQuality = p.getInt("jpeg_quality", 80)
        ).sanitized()
    }

    fun saveConfig(context: Context, cfg: StreamConfig) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putString("codec", cfg.codec.wire)
            .putString("camera_id", cfg.cameraId)
            .putInt("width", cfg.width)
            .putInt("height", cfg.height)
            .putInt("fps", cfg.fps)
            .putInt("bitrate_bps", cfg.bitrateBps)
            .putInt("jpeg_quality", cfg.jpegQuality)
            .apply()
    }

    fun loadControl(context: Context): CameraControlState {
        val p = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        return CameraControlState(
            exposureEv = p.getInt("exposure_ev", 0),
            afLock = p.getBoolean("af_lock", false),
            aeLock = p.getBoolean("ae_lock", false),
            torch = p.getBoolean("torch", false),
            eis = p.getBoolean("eis", false),
            zoomRatio = p.getFloat("zoom_ratio", 1.0f)
        )
    }

    fun saveControl(context: Context, ctrl: CameraControlState) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putInt("exposure_ev", ctrl.exposureEv)
            .putBoolean("af_lock", ctrl.afLock)
            .putBoolean("ae_lock", ctrl.aeLock)
            .putBoolean("torch", ctrl.torch)
            .putBoolean("eis", ctrl.eis)
            .putFloat("zoom_ratio", ctrl.zoomRatio)
            .apply()
    }

    fun loadBlackout(context: Context): Boolean =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).getBoolean("blackout", false)

    fun saveBlackout(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean("blackout", enabled)
            .apply()
    }

    fun loadPreviewEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).getBoolean("preview_enabled", true)

    fun savePreviewEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean("preview_enabled", enabled)
            .apply()
    }

    fun loadLang(context: Context): String =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).getString("lang", "en") ?: "en"

    fun saveLang(context: Context, lang: String) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putString("lang", lang)
            .apply()
    }
}
