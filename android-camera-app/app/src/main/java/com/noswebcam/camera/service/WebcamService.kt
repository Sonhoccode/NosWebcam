package com.noswebcam.camera.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.content.IntentFilter
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
import android.hardware.camera2.CaptureRequest
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.util.Range
import android.util.Size
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.UseCase
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import com.noswebcam.camera.camera.CameraCapabilityScanner
import com.noswebcam.camera.camera.CameraControlState
import com.noswebcam.camera.camera.StreamConfig
import com.noswebcam.camera.camera.VideoCodec
import com.noswebcam.camera.camera.WebcamPrefs
import com.noswebcam.camera.camera.WebcamStatus
import com.noswebcam.camera.diagnostics.DebugLogStore
import com.noswebcam.camera.encoder.H264EncoderServer
import com.noswebcam.camera.encoder.MjpegServer
import com.noswebcam.camera.network.HttpRequest
import com.noswebcam.camera.network.HttpResponse
import com.noswebcam.camera.network.NsdAdvertiser
import com.noswebcam.camera.network.RestApiServer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCamera2Interop::class)
class WebcamService : LifecycleService() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val cameraExecutor = Executors.newSingleThreadExecutor()
    private val frameCounter = AtomicInteger(0)

    private val mjpegServer = MjpegServer(28480)
    private lateinit var h264Server: H264EncoderServer
    private lateinit var apiServer: RestApiServer
    private lateinit var nsdAdvertiser: NsdAdvertiser

    private var cameraProvider: ProcessCameraProvider? = null
    private var activeCamera: Camera? = null
    private var previewSurfaceProvider: Preview.SurfaceProvider? = null

    @Volatile private var config = StreamConfig()
    @Volatile private var control = CameraControlState()
    @Volatile private var blackout = false
    @Volatile private var fallbackWarning = ""
    @Volatile private var nsdRegistered = false
    @Volatile private var cachedCapabilities: JSONObject? = null

    private val metricsRunnable = object : Runnable {
        override fun run() {
            val fps = frameCounter.getAndSet(0).toFloat()
            val (pct, tempC, pluggedUsb) = readBattery()
            val ip = getLanIp()
            val connType = when {
                pluggedUsb && ip != "0.0.0.0" -> "USB / Wi-Fi"
                pluggedUsb -> "USB"
                ip != "0.0.0.0" -> "Wi-Fi"
                else -> "Offline"
            }
            val encName = if (config.codec == VideoCodec.H264) h264Server.activeEncoderName else "YuvImage-JPEG"

            _statusFlow.value = WebcamStatus(
                running = true,
                ip = ip,
                connectionType = connType,
                encoderName = encName,
                config = config,
                control = control,
                fpsActual = fps,
                blackout = blackout,
                clientsMjpeg = mjpegServer.clientCount,
                clientsH264 = h264Server.clientCount,
                batteryPercent = pct,
                batteryTempC = tempC,
                fallbackWarning = fallbackWarning,
                nsdRegistered = nsdRegistered
            )
            mainHandler.postDelayed(this, 1000L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        config = WebcamPrefs.loadConfig(this)
        control = WebcamPrefs.loadControl(this)
        blackout = WebcamPrefs.loadBlackout(this)
        cachedCapabilities = CameraCapabilityScanner.scan(this)
        DebugLogStore.log("INFO", "WebcamService starting (codec=${config.codec.wire}, cam=${config.cameraId}, ${config.width}x${config.height})")

        h264Server = H264EncoderServer(28482) { frameCounter.incrementAndGet() }
        apiServer = RestApiServer(28481, ::handleApiRequest)
        nsdAdvertiser = NsdAdvertiser(this) { registered -> nsdRegistered = registered }

        startForeground(NOTIF_ID, buildNotification())
        mjpegServer.start()
        apiServer.start()
        nsdAdvertiser.register(28481)

        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            runCatching {
                cameraProvider = future.get()
                bindCameraSafe()
            }.onFailure { err ->
                fallbackWarning = "CameraProvider init failed: ${err.message}"
                DebugLogStore.log("ERROR", fallbackWarning)
            }
        }, ContextCompat.getMainExecutor(this))

        mainHandler.post(metricsRunnable)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        return START_STICKY
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(metricsRunnable)
        nsdAdvertiser.unregister()
        h264Server.stop()
        mjpegServer.stop()
        apiServer.stop()
        runCatching { cameraProvider?.unbindAll() }
        cameraExecutor.shutdown()
        instance = null
        _statusFlow.value = _statusFlow.value.copy(
            running = false,
            fpsActual = 0f,
            clientsMjpeg = 0,
            clientsH264 = 0,
            nsdRegistered = false
        )
        DebugLogStore.log("INFO", "WebcamService stopped")
        super.onDestroy()
    }

    fun attachPreview(provider: Preview.SurfaceProvider?) {
        val changed = previewSurfaceProvider !== provider
        previewSurfaceProvider = provider
        if (changed && config.codec == VideoCodec.MJPEG) {
            mainHandler.post { bindCameraSafe() }
        }
    }

    fun applyConfig(newConfig: StreamConfig) {
        val clean = newConfig.sanitized()
        val bitrateOnly = clean.codec == VideoCodec.H264 &&
            config.codec == VideoCodec.H264 &&
            clean.cameraId == config.cameraId &&
            clean.width == config.width &&
            clean.height == config.height &&
            clean.fps == config.fps &&
            clean.bitrateBps != config.bitrateBps
        val jpegQualityOnly = clean.codec == VideoCodec.MJPEG &&
            config.codec == VideoCodec.MJPEG &&
            clean.cameraId == config.cameraId &&
            clean.width == config.width &&
            clean.height == config.height &&
            clean.fps == config.fps

        config = clean
        fallbackWarning = ""
        WebcamPrefs.saveConfig(this, clean)
        if (bitrateOnly) {
            h264Server.updateBitrate(clean.bitrateBps)
        } else if (!jpegQualityOnly) {
            mainHandler.post { bindCameraSafe() }
        }
    }

    fun applyControl(newControl: CameraControlState) {
        val eisChanged = newControl.eis != control.eis
        control = newControl
        WebcamPrefs.saveControl(this, newControl)
        if (eisChanged) {
            mainHandler.post { bindCameraSafe() }
        } else {
            mainHandler.post { pushCameraControls() }
        }
    }

    fun setBlackout(enabled: Boolean) {
        blackout = enabled
        WebcamPrefs.saveBlackout(this, enabled)
        _statusFlow.value = _statusFlow.value.copy(blackout = enabled)
    }

    private fun bindCameraSafe() {
        val provider = cameraProvider ?: return
        try {
            bindCameraInternal(provider, config, control)
        } catch (primaryErr: Exception) {
            val reason = "Fallback to safe MJPEG 720p (primary failed: ${primaryErr.message})"
            DebugLogStore.log("WARN", reason)
            fallbackWarning = reason
            val safe = StreamConfig(
                codec = VideoCodec.MJPEG,
                cameraId = "0",
                width = 1280,
                height = 720,
                fps = 30,
                jpegQuality = 80
            )
            config = safe
            WebcamPrefs.saveConfig(this, safe)
            runCatching {
                bindCameraInternal(provider, safe, control, useDefaultSelector = true)
            }.onFailure { fatalErr ->
                fallbackWarning = "Camera bind failed even in safe mode: ${fatalErr.message}"
                DebugLogStore.log("ERROR", fallbackWarning)
            }
        }
    }

    private fun bindCameraInternal(
        provider: ProcessCameraProvider,
        cfg: StreamConfig,
        ctrl: CameraControlState,
        useDefaultSelector: Boolean = false
    ) {
        provider.unbindAll()
        h264Server.stop()

        val selector = if (useDefaultSelector) {
            if (provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) CameraSelector.DEFAULT_BACK_CAMERA
            else CameraSelector.DEFAULT_FRONT_CAMERA
        } else {
            CameraSelector.Builder()
                .addCameraFilter { infos ->
                    infos.filter { Camera2CameraInfo.from(it).cameraId == cfg.cameraId }
                        .ifEmpty { listOfNotNull(infos.firstOrNull()) }
                }
                .build()
        }

        val resSelector = ResolutionSelector.Builder()
            .setResolutionStrategy(
                ResolutionStrategy(
                    Size(cfg.width, cfg.height),
                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                )
            )
            .build()

        val stabMode = if (ctrl.eis) {
            CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON
        } else {
            CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF
        }

        val useCases = mutableListOf<UseCase>()
        if (cfg.codec == VideoCodec.H264) {
            val encoderSurface = h264Server.start(cfg.width, cfg.height, cfg.fps, cfg.bitrateBps)
            val builder = Preview.Builder().setResolutionSelector(resSelector)
            Camera2Interop.Extender(builder)
                .setCaptureRequestOption(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, Range(cfg.fps, cfg.fps))
                .setCaptureRequestOption(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, stabMode)
            useCases += builder.build().apply {
                setSurfaceProvider { req -> req.provideSurface(encoderSurface, cameraExecutor) {} }
            }
        } else {
            val analysisBuilder = ImageAnalysis.Builder()
                .setResolutionSelector(resSelector)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            Camera2Interop.Extender(analysisBuilder)
                .setCaptureRequestOption(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, Range(cfg.fps, cfg.fps))
                .setCaptureRequestOption(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, stabMode)
            useCases += analysisBuilder.build().apply {
                setAnalyzer(cameraExecutor) { image ->
                    try {
                        val jpeg = imageProxyToJpeg(image, config.jpegQuality)
                        mjpegServer.offerFrame(jpeg)
                        frameCounter.incrementAndGet()
                    } finally {
                        image.close()
                    }
                }
            }
            previewSurfaceProvider?.let { sp ->
                useCases += Preview.Builder().build().apply { setSurfaceProvider(sp) }
            }
        }

        activeCamera = provider.bindToLifecycle(this, selector, *useCases.toTypedArray())
        pushCameraControls()
        mainHandler.postDelayed({ pushCameraControls() }, 250L)
    }

    private fun pushCameraControls() {
        val cam = activeCamera ?: return
        val ctrl = control
        runCatching {
            val expRange = cam.cameraInfo.exposureState.exposureCompensationRange
            val clampedEv = ctrl.exposureEv.coerceIn(expRange.lower, expRange.upper)
            cam.cameraControl.setExposureCompensationIndex(clampedEv)

            val zoomState = cam.cameraInfo.zoomState.value
            if (zoomState != null) {
                cam.cameraControl.setZoomRatio(ctrl.zoomRatio.coerceIn(zoomState.minZoomRatio, zoomState.maxZoomRatio))
            }

            val afMode = if (ctrl.afLock) {
                CaptureRequest.CONTROL_AF_MODE_OFF
            } else {
                CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO
            }
            val optsBuilder = CaptureRequestOptions.Builder()
                .setCaptureRequestOption(CaptureRequest.CONTROL_AE_LOCK, ctrl.aeLock)
                .setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE, afMode)

            if (cam.cameraInfo.hasFlashUnit()) {
                optsBuilder.setCaptureRequestOption(
                    CaptureRequest.FLASH_MODE,
                    if (ctrl.torch) CaptureRequest.FLASH_MODE_TORCH else CaptureRequest.FLASH_MODE_OFF
                )
                if (ctrl.torch) {
                    optsBuilder.setCaptureRequestOption(
                        CaptureRequest.CONTROL_AE_MODE,
                        CaptureRequest.CONTROL_AE_MODE_ON
                    )
                }
            }

            Camera2CameraControl.from(cam.cameraControl).setCaptureRequestOptions(optsBuilder.build())
            if (cam.cameraInfo.hasFlashUnit()) {
                cam.cameraControl.enableTorch(ctrl.torch)
            }
        }.onFailure { err ->
            DebugLogStore.log("WARN", "pushCameraControls error: ${err.message}")
        }
    }

    private fun handleApiRequest(req: HttpRequest): HttpResponse {
        return when {
            req.method == "GET" && (req.path == "/api/capabilities" || req.path == "/api/cameras") -> {
                val caps = cachedCapabilities ?: CameraCapabilityScanner.scan(this).also { cachedCapabilities = it }
                RestApiServer.jsonOk(caps)
            }
            req.method == "GET" && req.path == "/api/status" -> {
                RestApiServer.jsonOk(buildStatusJson())
            }
            req.method == "POST" && (req.path == "/api/config" || req.path == "/api/control") -> {
                val body = JSONObject(req.body.ifBlank { "{}" })
                val hasStreamFields = body.has("codec") || body.has("camera_id") || body.has("width") ||
                    body.has("height") || body.has("fps") || body.has("bitrate_bps") || body.has("jpeg_quality")
                if (hasStreamFields) {
                    val cur = config
                    val nextCodec = if (body.has("codec")) {
                        VideoCodec.fromWire(body.optString("codec"))
                            ?: return RestApiServer.jsonError(400, "Bad Request", "codec must be mjpeg or h264")
                    } else cur.codec
                    applyConfig(
                        cur.copy(
                            codec = nextCodec,
                            cameraId = body.optString("camera_id", cur.cameraId),
                            width = body.optInt("width", cur.width),
                            height = body.optInt("height", cur.height),
                            fps = body.optInt("fps", cur.fps),
                            bitrateBps = body.optInt("bitrate_bps", cur.bitrateBps),
                            jpegQuality = body.optInt("jpeg_quality", cur.jpegQuality)
                        )
                    )
                }

                val hasControlFields = body.has("exposure_ev") || body.has("af_lock") || body.has("ae_lock") ||
                    body.has("torch") || body.has("eis") || body.has("zoom_ratio")
                if (hasControlFields) {
                    val cur = control
                    applyControl(
                        cur.copy(
                            exposureEv = body.optInt("exposure_ev", cur.exposureEv),
                            afLock = body.optBoolean("af_lock", cur.afLock),
                            aeLock = body.optBoolean("ae_lock", cur.aeLock),
                            torch = body.optBoolean("torch", cur.torch),
                            eis = body.optBoolean("eis", cur.eis),
                            zoomRatio = body.optDouble("zoom_ratio", cur.zoomRatio.toDouble()).toFloat()
                        )
                    )
                }

                if (body.has("blackout")) {
                    setBlackout(body.optBoolean("blackout", blackout))
                }
                RestApiServer.jsonOk(buildStatusJson())
            }
            req.method == "POST" && req.path == "/api/screen" -> {
                val body = JSONObject(req.body.ifBlank { "{}" })
                setBlackout(body.optBoolean("blackout", blackout))
                RestApiServer.jsonOk(JSONObject().put("blackout", blackout))
            }
            else -> RestApiServer.jsonError(404, "Not Found", "Unknown endpoint: ${req.method} ${req.path}")
        }
    }

    private fun buildStatusJson(): JSONObject {
        val st = _statusFlow.value
        return JSONObject().apply {
            put("ip", st.ip)
            put("connection_type", st.connectionType)
            put("ports", JSONObject().put("mjpeg", 28480).put("api", 28481).put("h264", 28482))
            put("codec", config.codec.wire)
            put("encoder_name", st.encoderName)
            put("camera_id", config.cameraId)
            put("width", config.width)
            put("height", config.height)
            put("fps_target", config.fps)
            put("fps_actual", st.fpsActual.toDouble())
            put("bitrate_bps", config.bitrateBps)
            put("jpeg_quality", config.jpegQuality)
            put("exposure_ev", control.exposureEv)
            put("af_lock", control.afLock)
            put("ae_lock", control.aeLock)
            put("torch", control.torch)
            put("eis", control.eis)
            put("zoom_ratio", control.zoomRatio.toDouble())
            put("blackout", blackout)
            put("clients_mjpeg", mjpegServer.clientCount)
            put("clients_h264", h264Server.clientCount)
            put("battery_percent", st.batteryPercent)
            put("battery_temp_c", st.batteryTempC.toDouble())
            put("overheat_warning", st.overheatWarning)
            put("fallback_warning", fallbackWarning)
        }
    }

    private fun imageProxyToJpeg(image: ImageProxy, quality: Int): ByteArray {
        val width = image.width
        val height = image.height
        val nv21 = ByteArray(width * height * 3 / 2)

        val yPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]

        val yBuf = yPlane.buffer
        val yRowStride = yPlane.rowStride
        var dst = 0
        for (row in 0 until height) {
            yBuf.position(row * yRowStride)
            yBuf.get(nv21, dst, width)
            dst += width
        }

        val uBuf = uPlane.buffer
        val vBuf = vPlane.buffer
        val uvRowStride = uPlane.rowStride
        val uvPixelStride = uPlane.pixelStride
        val halfH = height / 2
        val halfW = width / 2
        for (row in 0 until halfH) {
            val rowStart = row * uvRowStride
            for (col in 0 until halfW) {
                val idx = rowStart + col * uvPixelStride
                nv21[dst++] = vBuf.get(idx)
                nv21[dst++] = uBuf.get(idx)
            }
        }

        val out = ByteArrayOutputStream(width * height / 4)
        YuvImage(nv21, ImageFormat.NV21, width, height, null)
            .compressToJpeg(Rect(0, 0, width, height), quality, out)
        return out.toByteArray()
    }

    private fun readBattery(): Triple<Int, Float, Boolean> {
        val intent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val tempTenths = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
        val plugged = intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val pct = if (level >= 0 && scale > 0) (level * 100) / scale else -1
        val isUsb = (plugged and BatteryManager.BATTERY_PLUGGED_USB) != 0
        return Triple(pct, tempTenths / 10f, isUsb)
    }

    private fun getLanIp(): String {
        return runCatching {
            NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { it.inetAddresses.toList() }
                .firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
                ?.hostAddress ?: "0.0.0.0"
        }.getOrDefault("0.0.0.0")
    }

    private fun buildNotification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(CHANNEL_ID, "NosWebcam Stream", NotificationManager.IMPORTANCE_LOW)
        nm.createNotificationChannel(channel)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("NosWebcam Active")
            .setContentText("MJPEG :28480 | API :28481 | H.264 :28482")
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "noswebcam_stream"
        private const val NOTIF_ID = 1001

        private val _statusFlow = MutableStateFlow(WebcamStatus())
        val statusFlow: StateFlow<WebcamStatus> = _statusFlow

        @Volatile
        var instance: WebcamService? = null
            private set
    }
}
