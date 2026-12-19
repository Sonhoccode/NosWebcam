# android-camera-app

Ung dung Android (Kotlin + CameraX + Camera2 Interop) bien Samsung Galaxy A32 thanh webcam nhe, khong AI tren may.

## Kien truc & Cong ket noi
- **MJPEG (`:8080/mjpeg`, `:8080/snapshot`):** `ImageAnalysis` YUV_420_888 -> NV21 -> JPEG, drop frame cu de giu do tre thap (toi uu USB).
- **REST API (`:8081/api/...`):** `GET /api/capabilities`, `GET /api/status`, `POST /api/config`, `POST /api/control`, `POST /api/screen`.
- **H.264 (`:8082` raw TCP Annex-B):** `MediaCodec` (`video/avc`) nhan truc tiep `Surface` tu CameraX `Preview` (khong copy qua CPU), ho tro doi bitrate dong `2-8 Mbps` (toi uu Wi-Fi).
- **AMOLED Black Mode:** Phu den `#000000` + ha do sang ve `0` + giu `FLAG_KEEP_SCREEN_ON`, cham 2 lan de thoat. Chay bang `Foreground Service` (`camera`).

## Build & Cai len Galaxy A32
1. Mo thu muc `android-camera-app/` bang **Android Studio** (JDK 17, Android SDK 34).
2. Nhan **Run** len thiet bi `SM-A325F` (hoac chay `./gradlew assembleDebug` va `adb install -r app/build/outputs/apk/debug/app-debug.apk`).
3. Neu dung USB, chay tren PC:
   ```powershell
   adb forward tcp:8080 tcp:8080
   adb forward tcp:8081 tcp:8081
   adb forward tcp:8082 tcp:8082
   ```
4. Kiem tra nhanh API sau khi bam **Start Webcam** tren dien thoai:
   ```powershell
   curl http://127.0.0.1:8081/api/capabilities
   curl http://127.0.0.1:8081/api/status
   ```
