<p align="center">
  <img src="docs/images/logo.png" alt="NosWebcam Logo" width="84" />
</p>

# NosWebcam

Turn any Android 8.0+ phone into a low-latency Windows virtual webcam -- no ads, no watermark, and no OBS Studio required.

NosWebcam splits the workload cleanly: the Android app acts purely as a lightweight camera encoder (no on-device AI blur that overheats the phone), while the Windows `.NET 8` desktop app decodes the stream and pushes frames directly into the **Unity Video Capture** DirectShow driver over Shared Memory.

---

## Screenshots

| Windows Desktop (`NosWebcam Studio` - WPF Fluent Dark) | Android (`NosWebcam` - Jetpack Compose Material 3) |
| :---: | :---: |
| ![NosWebcam Studio PC App](docs/images/pc-studio-main.png) | <img src="docs/images/android-app-main.png" alt="NosWebcam Android App" width="240" /> |

---

## Quick Start (End Users)

1. **Install the Windows app:** Run `NosWebcam-Setup-v1.0.0.exe` (Admin privileges). The installer automatically registers `UnityCaptureFilter64.dll`, bundles `adb.exe`, and opens Private Windows Firewall rules for LAN streaming (`TCP 28480-28482`, `UDP 5353`).
2. **Install the Android app:** Sideload `NosWebcam-Android-v1.0.0.apk` onto any Android 8.0+ (API 26+) phone.
3. **Start streaming on the phone:** Open **NosWebcam**, grant Camera permission, and tap **Start Webcam**.
4. **Connect on Windows:** Open **NosWebcam Studio**, choose **USB** (plug in cable with USB Debugging enabled) or **Wi-Fi** (enter the phone's LAN IP), and click **Connect**.
5. **Select your virtual camera:**
   - **Normal / Gaming (ultra-light):** Select `Unity Video Capture` in Discord, Zoom, or Google Meet (NVIDIA Broadcast stays closed to free 100% GPU/VRAM).
   - **AI Blur / Auto-Frame:** Toggle **Use NVIDIA Broadcast** ON in NosWebcam Studio, then select `Camera (NVIDIA Broadcast)` in Zoom or Google Meet.

---

## Key Features

### Android Camera App (`android-camera-app/`)
- **CameraX + Dynamic Camera2 Scanning:** Automatically detects available lenses (wide, ultrawide, tele, front), 16:9 resolutions, FPS ranges, EV range, Flash/Torch, AF Lock, and EIS/OIS at runtime (`GET /api/capabilities`).
- **Dual Video Codecs (Hot-Swappable):**
  - **MJPEG (`:28480/mjpeg`):** Adjustable JPEG quality (70-90%), latest-frame-only drop strategy for lowest USB latency.
  - **H.264 (`:28482` raw TCP Annex-B):** Hardware `MediaCodec` (`video/avc`) selected via `MediaCodecList`, zero B-frames, 2-8 Mbps bitrate, periodic SPS/PPS headers for fast reconnects.
- **Safe Fallback Engine:** Wraps camera/encoder initialization in `try-catch`; if an auxiliary lens, resolution, or H.264 encoder fails on an unfamiliar device, falls back to the main rear camera at `1280x720@30fps MJPEG` instead of crashing.
- **Hardware Protection & Diagnostics:** Foreground Service (`foregroundServiceType="camera"`), AMOLED Black Screen Mode (pure `#000000`, minimum brightness, double-tap to unlock), thermal warning above 42 C, Battery Optimization exemption prompt, mDNS (`_pcwebcam._tcp`) advertisement, and 1-tap Debug Log export.

### Windows Manager (`pc-webcam-manager/`)
- **Zero-OBS Virtual Webcam:** Writes RGBA frames directly to `UnityCaptureFilter64.dll` via Windows Shared Memory (`UnityCapture_Data0`). Includes automatic driver health detection and a 1-click driver installer banner.
- **USB & Wi-Fi with Auto-Reconnect:** USB mode uses bundled `tools\adb.exe` and dynamically allocates free local TCP ports (`adb forward tcp:<local> tcp:<28480..28482>`) to avoid port conflicts.
- **Remote Camera Control & PC Transforms:** Live Exposure (EV), AF Lock, Flash/Torch, EIS, Lens/Resolution/Codec/Bitrate switching, Mirror, Rotate (`0/90/180/270 deg`), AMOLED Black toggle, and toggleable `WriteableBitmap` preview (turn off while gaming to save CPU/GPU).
- **NVIDIA Broadcast Controller:** Launches `NVIDIA Broadcast.exe` on demand and terminates it cleanly when toggled off.
- **Bilingual & Persistent:** Instant **EN / VI** language switcher (defaults to English) with full settings persistence on both PC (`%LocalAppData%\NosWebcam\config.json`) and Android (`SharedPreferences`).

---

## Architecture & Ports

```text
+--------------------------------------+
|    Android App (Kotlin + CameraX)    |
|  - MJPEG HTTP Server    (:28480)     |
|  - REST JSON API        (:28481)     |
|  - H.264 Raw TCP Server (:28482)     |
|  - mDNS (_pcwebcam._tcp :28481)      |
+------------------+-------------------+
                   |
     [USB]    adb forward tcp:<free-local> -> tcp:28480..28482
     [Wi-Fi]  Direct LAN TCP to <phone-ip>:28480..28482
                   |
                   v
+--------------------------------------+
|  Windows PC (.NET 8 WPF + WPF-UI)    |
|  - OpenCvSharp4 (MJPEG)              |
|  - Sdcb.FFmpeg  (H.264 Annex-B)      |
|  - Shared Memory -> Unity Capture    |
+------------------+-------------------+
                   |
                   v
         [Unity Video Capture]
           |               |
           |               +--> [Optional] NVIDIA Broadcast
           v                               |
   Discord / Zoom / Meet                   v
   (Zero GPU overhead)         Camera (NVIDIA Broadcast)
```

For full REST JSON schemas and device hardware notes, see:
- [docs/api-contract.md](docs/api-contract.md)
- [docs/galaxy-a32-hardware.md](docs/galaxy-a32-hardware.md)

---

## Project Structure

```text
NosWebcam/
|-- android-camera-app/     # Kotlin + Jetpack Compose (M3) + CameraX (minSdk 26, targetSdk 35)
|   +-- app/src/main/java/com/noswebcam/camera/
|       |-- camera/         # Dynamic Camera2 scanner, config models, SharedPreferences
|       |-- encoder/        # MjpegServer (:28480), H264EncoderServer (:28482)
|       |-- network/        # RestApiServer (:28481), NsdAdvertiser (_pcwebcam._tcp)
|       |-- service/        # WebcamService (Foreground Service + Safe Fallback)
|       |-- diagnostics/    # DebugLogStore (device + CameraCharacteristics report)
|       +-- ui/             # MainActivity (Compose Material 3 + AMOLED Black Mode)
|-- pc-webcam-manager/      # .NET 8 C# WPF + WPF-UI (MVVM)
|   |-- Models/             # AppConfig, CameraModels
|   |-- Services/           # AdbService, CameraApiService, Mjpeg/H264, UnityCapture, Nvidia, Localization
|   |-- ViewModels/         # MainViewModel (CommunityToolkit.Mvvm)
|   |-- Views/              # MainWindow.xaml (Fluent Dark + Mica)
|   |-- tools/              # Bundled adb.exe, AdbWinApi.dll, AdbWinUsbApi.dll
|   +-- drivers/            # Bundled UnityCaptureFilter64.dll
|-- installer/              # Inno Setup 6 script (NosWebcamSetup.iss), BMP assets, Vietnamese.isl
|-- scripts/                # Automated release build script (build-release.ps1)
+-- docs/                   # API contract, hardware probe notes, README screenshots
```

---

## Building from Source

### Prerequisites
- **Windows PC App:** .NET 8 SDK (`net8.0-windows`), Windows 10/11 x64
- **Android App:** JDK 17, Android SDK Platform 35 + Build-Tools 34
- **Windows Installer (optional):** Inno Setup 6 (`ISCC.exe`)

### Run PC App (Dev)
```powershell
cd pc-webcam-manager
dotnet run
```

### Build & Install Android App (Debug)
```powershell
cd android-camera-app
.\gradlew.bat testDebugUnitTest assembleDebug
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

### Build All Release Artifacts (Portable ZIP + Setup EXE + Android APK)
```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\build-release.ps1
```
Outputs are written to `releases/` (git-ignored):
- `releases/NosWebcam-Setup-v1.0.0.exe`
- `releases/NosWebcam-Portable-v1.0.0-win-x64.zip`
- `releases/NosWebcam-Android-v1.0.0.apk`

---

## Known Limitations & Scope

- **No on-device AI effects:** Background blur and auto-framing are intentionally offloaded to NVIDIA Broadcast on PC to avoid phone overheating and FPS drops.
- **Third-party camera restrictions:** Some OEMs (such as Samsung One UI) hide ultrawide/macro/depth lenses from third-party Camera2/CameraX apps; NosWebcam dynamically exposes every lens the OS permits.
- **Release APK signing:** `build.gradle.kts` currently signs the `release` build with the debug keystore for direct sideloading; configure a dedicated upload keystore before publishing to Google Play.

---

## Contact & Support

- **Email:** magonsilver05@gmail.com
- **Donate:** https://paypal.me/HSon1209

---

## License

This project is licensed under the MIT License -- see the [LICENSE](LICENSE) file for details.
