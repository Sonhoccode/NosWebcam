package com.noswebcam.camera.camera

import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Build
import com.noswebcam.camera.diagnostics.DebugLogStore
import com.noswebcam.camera.encoder.H264EncoderServer
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

object CameraCapabilityScanner {

    fun scan(context: Context): JSONObject {
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val camerasJson = JSONArray()

        val cameraIds = runCatching { manager.cameraIdList }.getOrElse {
            DebugLogStore.log("ERROR", "Failed to list cameras: ${it.message}")
            emptyArray()
        }

        // Collect back focal lengths first to classify wide / ultrawide / tele dynamically
        val backFocals = mutableListOf<Pair<String, Float>>()
        for (id in cameraIds) {
            runCatching {
                val c = manager.getCameraCharacteristics(id)
                if (c.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK) {
                    val fl = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull() ?: 4.0f
                    backFocals.add(id to fl)
                }
            }
        }
        val mainBackFocal = backFocals.firstOrNull()?.second ?: 4.0f

        for (id in cameraIds) {
            runCatching {
                val c = manager.getCameraCharacteristics(id)
                val facingInt = c.get(CameraCharacteristics.LENS_FACING)
                val facing = when (facingInt) {
                    CameraCharacteristics.LENS_FACING_BACK -> "back"
                    CameraCharacteristics.LENS_FACING_FRONT -> "front"
                    else -> "external"
                }

                val focal = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull() ?: 0f
                val aperture = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES)?.firstOrNull()?.toDouble() ?: 0.0
                val lensRole = when (facingInt) {
                    CameraCharacteristics.LENS_FACING_FRONT -> "front"
                    CameraCharacteristics.LENS_FACING_BACK -> when {
                        id == backFocals.firstOrNull()?.first -> "back_wide"
                        focal > 0f && focal < mainBackFocal * 0.72f -> "back_ultrawide"
                        focal > mainBackFocal * 1.45f -> "back_tele"
                        else -> "back_aux"
                    }
                    else -> "external"
                }

                val hwLevel = when (c.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)) {
                    CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> "LEGACY"
                    CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED"
                    CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL"
                    CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL_3"
                    else -> "UNKNOWN"
                }

                val map = c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                val allYuv = map?.getOutputSizes(ImageFormat.YUV_420_888)
                    ?.filter { it.width in 320..2560 && it.height in 240..1440 }
                    ?: emptyList()
                // Prefer 16:9 webcam resolutions (720p, 1080p, etc.), include 640x480 fallback
                val preferred = allYuv.filter { sz ->
                    val ratio = sz.width.toDouble() / sz.height.toDouble()
                    abs(ratio - (16.0 / 9.0)) < 0.06 || (sz.width == 640 && sz.height == 480)
                }.ifEmpty { allYuv }.sortedByDescending { it.width * it.height }

                val resolutionsJson = JSONArray().apply {
                    preferred.forEach { put("${it.width}x${it.height}") }
                }

                val fpsRangesJson = JSONArray().apply {
                    c.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)?.forEach { r ->
                        put(JSONArray().put(r.lower).put(r.upper))
                    }
                }

                val afModes = c.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES) ?: IntArray(0)
                val hasAf = afModes.any {
                    it == CameraCharacteristics.CONTROL_AF_MODE_CONTINUOUS_VIDEO ||
                        it == CameraCharacteristics.CONTROL_AF_MODE_AUTO
                }

                val eisModes = c.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES) ?: IntArray(0)
                val oisModes = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION) ?: IntArray(0)

                val evRange = c.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)
                val evStep = c.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP)?.toDouble() ?: 0.0

                val zoomRangeJson = JSONArray()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val zr = c.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
                    zoomRangeJson.put(zr?.lower?.toDouble() ?: 1.0)
                    zoomRangeJson.put(zr?.upper?.toDouble() ?: 1.0)
                } else {
                    val maxZoom = c.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM)?.toDouble() ?: 1.0
                    zoomRangeJson.put(1.0).put(maxZoom)
                }

                camerasJson.put(
                    JSONObject().apply {
                        put("camera_id", id)
                        put("facing", facing)
                        put("lens_role", lensRole)
                        put("focal_length_mm", focal.toDouble())
                        put("aperture", aperture)
                        put("hardware_level", hwLevel)
                        put("sensor_orientation", c.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0)
                        put("resolutions", resolutionsJson)
                        put("fps_ranges", fpsRangesJson)
                        put("has_autofocus", hasAf)
                        put("has_af_lock", hasAf)
                        put("has_ae_lock", c.get(CameraCharacteristics.CONTROL_AE_LOCK_AVAILABLE) == true)
                        put("has_flash", c.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true)
                        put("has_eis", eisModes.contains(CameraCharacteristics.CONTROL_VIDEO_STABILIZATION_MODE_ON))
                        put("has_ois", oisModes.contains(CameraCharacteristics.LENS_OPTICAL_STABILIZATION_MODE_ON))
                        put("ev_range", JSONArray().put(evRange?.lower ?: 0).put(evRange?.upper ?: 0))
                        put("ev_step", evStep)
                        put("zoom_range", zoomRangeJson)
                    }
                )
            }.onFailure { err ->
                DebugLogStore.log("WARN", "Skipped camera $id during scan: ${err.message}")
            }
        }

        return JSONObject().apply {
            put("device_manufacturer", Build.MANUFACTURER)
            put("device_model", Build.MODEL)
            put("android_release", Build.VERSION.RELEASE)
            put("android_sdk", Build.VERSION.SDK_INT)
            put("hardware_h264_encoder", H264EncoderServer.findBestAvcEncoderName() ?: "none")
            put("cameras", camerasJson)
        }
    }
}
