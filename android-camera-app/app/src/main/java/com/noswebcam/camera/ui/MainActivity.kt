package com.noswebcam.camera.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.noswebcam.camera.camera.VideoCodec
import com.noswebcam.camera.camera.WebcamPrefs
import com.noswebcam.camera.camera.WebcamStatus
import com.noswebcam.camera.diagnostics.DebugLogStore
import com.noswebcam.camera.network.AppUpdateInfo
import com.noswebcam.camera.network.UpdateChecker
import com.noswebcam.camera.service.WebcamService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    private val permLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { granted ->
        if (granted[Manifest.permission.CAMERA] == true) {
            startWebcamService()
        } else {
            DebugLogStore.log("WARN", "Camera permission denied by user")
            Toast.makeText(this, "Camera permission is required", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        setContent {
            val colors = darkColorScheme(
                background = Color(0xFF090C10),
                surface = Color(0xFF151922),
                primary = Color(0xFF10B981),
                secondary = Color(0xFF38BDF8),
                error = Color(0xFFEF4444)
            )
            MaterialTheme(colorScheme = colors) {
                NosWebcamScreen()
            }
        }
    }

    @Composable
    private fun NosWebcamScreen() {
        val rawStatus by WebcamService.statusFlow.collectAsState()
        val status = remember(rawStatus) {
            if (rawStatus.running) rawStatus
            else rawStatus.copy(
                config = WebcamPrefs.loadConfig(this),
                control = WebcamPrefs.loadControl(this),
                blackout = WebcamPrefs.loadBlackout(this)
            )
        }

        var lang by remember { mutableStateOf(WebcamPrefs.loadLang(this)) }
        var previewEnabled by remember { mutableStateOf(WebcamPrefs.loadPreviewEnabled(this)) }
        var localBlackout by remember { mutableStateOf(status.blackout) }
        var lastTapMs by remember { mutableStateOf(0L) }
        var updateInfo by remember { mutableStateOf<AppUpdateInfo?>(null) }

        LaunchedEffect(Unit) {
            updateInfo = withContext(Dispatchers.IO) { UpdateChecker.check(this@MainActivity) }
        }

        LaunchedEffect(status.blackout) {
            localBlackout = status.blackout
        }

        LaunchedEffect(localBlackout) {
            val lp = window.attributes
            lp.screenBrightness = if (localBlackout) 0.0f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            window.attributes = lp
        }

        val vi = lang == "vi"
        val isBatteryExempt = isIgnoringBatteryOptimizations()

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF090C10))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("NosWebcam", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color(0xFFF1F5F9))
                        Text(
                            text = if (status.running) (if (vi) "ĐANG PHÁT" else "LIVE") else (if (vi) "ĐÃ DỪNG" else "STOPPED"),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (status.running) Color(0xFF10B981) else Color(0xFF94A3B8)
                        )
                    }
                    OutlinedButton(onClick = {
                        lang = if (lang == "en") "vi" else "en"
                        WebcamPrefs.saveLang(this@MainActivity, lang)
                    }) {
                        Text(if (vi) "VI / EN" else "EN / VI", fontSize = 12.sp)
                    }
                }

                // Overheat Warning (> 42 C)
                if (status.overheatWarning) {
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF451A03))) {
                        Text(
                            text = if (vi)
                                "[CẢNH BÁO NHIỆT] Pin đang ${String.format("%.1f", status.batteryTempC)} C (> 42 C). Nên giảm xuống 720p hoặc bật màn hình đen."
                            else
                                "[THERMAL WARN] Battery is ${String.format("%.1f", status.batteryTempC)} C (> 42 C). Consider 720p or Black Screen.",
                            color = Color(0xFFFBBF24),
                            fontSize = 12.sp,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                // Safe Fallback Warning
                if (status.fallbackWarning.isNotBlank()) {
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF3F1D2B))) {
                        Text(
                            text = "[FALLBACK] ${status.fallbackWarning}",
                            color = Color(0xFFFCA5A5),
                            fontSize = 12.sp,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                // Mini Preview Card (toggleable)
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF151922)),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (vi) "Xem trước nhỏ" else "Mini Preview",
                                color = Color(0xFFF1F5F9),
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp
                            )
                            Switch(
                                checked = previewEnabled,
                                onCheckedChange = {
                                    previewEnabled = it
                                    WebcamPrefs.savePreviewEnabled(this@MainActivity, it)
                                    if (!it) WebcamService.instance?.attachPreview(null)
                                }
                            )
                        }

                        if (previewEnabled && status.running && status.config.codec == VideoCodec.MJPEG) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(16f / 9f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color.Black)
                            ) {
                                AndroidView(
                                    factory = { ctx ->
                                        PreviewView(ctx).apply {
                                            scaleType = PreviewView.ScaleType.FIT_CENTER
                                            WebcamService.instance?.attachPreview(surfaceProvider)
                                        }
                                    },
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                            DisposableEffect(Unit) {
                                onDispose { WebcamService.instance?.attachPreview(null) }
                            }
                        } else if (previewEnabled && status.running && status.config.codec == VideoCodec.H264) {
                            Text(
                                text = if (vi)
                                    "Đang chạy H.264 phần cứng trực tiếp (${status.encoderName}) — tắt preview nội bộ để giữ 0% copy CPU."
                                else
                                    "Hardware H.264 zero-copy active (${status.encoderName}) — preview off to save CPU.",
                                color = Color(0xFF94A3B8),
                                fontSize = 12.sp,
                                modifier = Modifier.padding(top = 6.dp)
                            )
                        }
                    }
                }

                // Telemetry & Network Card
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF151922)),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "${if (vi) "Kết nối" else "Link"}: ${status.connectionType}  |  LAN IP: ${status.ip}",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            color = Color(0xFFF1F5F9)
                        )
                        Text(
                            text = "mDNS (_pcwebcam._tcp): ${if (status.nsdRegistered) "ON" else "OFF"}",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            color = if (status.nsdRegistered) Color(0xFF38BDF8) else Color(0xFF94A3B8)
                        )
                        Text(
                            text = "MJPEG :28480 (${status.clientsMjpeg}) | API :28481 | H.264 :28482 (${status.clientsH264})",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = Color(0xFF94A3B8)
                        )
                        val mbps = status.config.bitrateBps / 1_000_000f
                        Text(
                            text = "Codec: ${status.config.codec.name} (${String.format("%.1f", mbps)} Mbps) | Cam ${status.config.cameraId} ${status.config.width}x${status.config.height}",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            color = Color(0xFFCBD5E1)
                        )
                        Text(
                            text = "FPS: ${String.format("%.1f", status.fpsActual)}  |  ${if (vi) "Pin" else "Battery"}: ${status.batteryPercent}% (${String.format("%.1f", status.batteryTempC)} C)",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            color = Color(0xFF10B981)
                        )
                    }
                }

                // Primary Actions
                Button(
                    onClick = {
                        if (status.running) stopService(Intent(this@MainActivity, WebcamService::class.java))
                        else ensurePermissionsAndStart()
                    },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (status.running) Color(0xFFDC2626) else Color(0xFF10B981)
                    )
                ) {
                    Text(
                        text = if (status.running) (if (vi) "Dừng Webcam" else "Stop Webcam")
                        else (if (vi) "Bật Webcam" else "Start Webcam"),
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                }

                OutlinedButton(
                    onClick = {
                        val svc = WebcamService.instance ?: return@OutlinedButton
                        val next = if (status.config.codec == VideoCodec.MJPEG) VideoCodec.H264 else VideoCodec.MJPEG
                        svc.applyConfig(status.config.copy(codec = next))
                    },
                    enabled = status.running,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        if (status.config.codec == VideoCodec.MJPEG) {
                            if (vi) "Đổi Codec: MJPEG -> H.264" else "Switch Codec: MJPEG -> H.264"
                        } else {
                            if (vi) "Đổi Codec: H.264 -> MJPEG" else "Switch Codec: H.264 -> MJPEG"
                        },
                        fontSize = 13.sp
                    )
                }

                Button(
                    onClick = {
                        localBlackout = true
                        WebcamService.instance?.setBlackout(true)
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1E293B))
                ) {
                    Text(
                        text = if (vi) "Chế độ màn hình đen AMOLED" else "AMOLED Black Screen Mode",
                        color = Color(0xFFF1F5F9)
                    )
                }

                // Device Protection & Diagnostics
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (!isBatteryExempt) {
                        OutlinedButton(
                            onClick = { requestBatteryOptimizationExemption() },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(if (vi) "Bỏ tối ưu pin" else "Battery Exempt", fontSize = 11.sp)
                        }
                    }

                    OutlinedButton(
                        onClick = { exportDebugLog(status) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (vi) "Xuất Debug Log" else "Export Debug Log", fontSize = 11.sp)
                    }
                }
            }

            // Fullscreen Pure Black AMOLED Overlay (double-tap to exit)
            if (localBlackout) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black)
                        .clickable {
                            val now = SystemClock.elapsedRealtime()
                            if (now - lastTapMs < 400L) {
                                localBlackout = false
                                WebcamService.instance?.setBlackout(false)
                            }
                            lastTapMs = now
                        }
                )
            }

            updateInfo?.let { upd ->
                AlertDialog(
                    onDismissRequest = { updateInfo = null },
                    title = { Text(if (vi) "Có phiên bản mới v${upd.latestVersion}" else "New Version v${upd.latestVersion}") },
                    text = {
                        Text(
                            if (vi) "Phiên bản mới v${upd.latestVersion} đã sẵn sàng (hiện tại v${upd.currentVersion}). Bạn có muốn tải APK mới không?"
                            else "Version v${upd.latestVersion} is available (current v${upd.currentVersion}). Download the new APK now?"
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            updateInfo = null
                            runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(upd.downloadUrl))) }
                        }) {
                            Text(if (vi) "Cập nhật" else "Update")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { updateInfo = null }) {
                            Text(if (vi) "Để sau" else "Later")
                        }
                    }
                )
            }
        }
    }

    private fun ensurePermissionsAndStart() {
        val needed = mutableListOf(Manifest.permission.CAMERA)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            needed += Manifest.permission.POST_NOTIFICATIONS
        }
        val missing = needed.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            startWebcamService()
        } else {
            permLauncher.launch(missing.toTypedArray())
        }
    }

    private fun startWebcamService() {
        runCatching {
            ContextCompat.startForegroundService(this, Intent(this, WebcamService::class.java))
        }.onFailure { err ->
            DebugLogStore.log("ERROR", "Failed to start WebcamService: ${err.message}")
            Toast.makeText(this, "Start failed: ${err.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun isIgnoringBatteryOptimizations(): Boolean {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        return pm.isIgnoringBatteryOptimizations(packageName)
    }

    @SuppressLint("BatteryLife")
    private fun requestBatteryOptimizationExemption() {
        runCatching {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:$packageName")
            }
            startActivity(intent)
        }.onFailure {
            runCatching { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
        }
    }

    private fun exportDebugLog(status: WebcamStatus) {
        val report = DebugLogStore.buildReport(this, status)
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("NosWebcam Debug Log", report))
        Toast.makeText(this, "Debug log copied to clipboard", Toast.LENGTH_SHORT).show()

        val share = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "NosWebcam Debug Report (${Build.MODEL})")
            putExtra(Intent.EXTRA_TEXT, report)
        }
        runCatching { startActivity(Intent.createChooser(share, "Share Debug Log")) }
    }
}
