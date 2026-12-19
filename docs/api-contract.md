# API Contract: android-camera-app <-> pc-webcam-manager

Tai lieu nay thong nhat giao thuc truyen hinh anh (MJPEG / H.264), kham pha mang LAN (NSD / mDNS) va REST API dieu khien tu xa giua `android-camera-app` (Android 8.0+ / API 26-35) va `pc-webcam-manager` (.NET 8 Windows).

---

## 1. Cong ket noi & Kham pha dich vu

| Cong | Giao thuc | Muc dich | Ghi chu |
| :--- | :--- | :--- | :--- |
| `28480` | HTTP / TCP (`GET /mjpeg`, `/snapshot`) | Luong video **MJPEG** (`multipart/x-mixed-replace`) | Do tre cuc thap (USB & Safe Fallback) |
| `28481` | HTTP / JSON (`/api/...`) | **REST API** dieu khien, trang thai & quet phan cung | Ho tro ca `Content-Length` va `chunked` |
| `28482` | Raw TCP socket | Luong video **H.264** (`video/avc`, Annex-B, 0 B-frames) | Tiet kiem bang thong, toi uu Wi-Fi |

### Ket noi USB (`adb forward`)
App PC tu dong chon 3 cong local trong tren Windows (uu tien `28480/28481/28482`, neu ban thi chon cong ephemeral trong):
```powershell
adb forward tcp:<local-mjpeg> tcp:28480
adb forward tcp:<local-api> tcp:28481
adb forward tcp:<local-h264> tcp:28482
```

### Ket noi Wi-Fi (NSD / mDNS)
- Android quang ba dich vu mDNS qua `NsdManager`:
  - **Service Type:** `_pcwebcam._tcp.`
  - **Service Name:** `NosWebcam-<MODEL>`
  - **Port:** `28481` (REST API; MJPEG mac dinh `28480`, H.264 mac dinh `28482`)

---

## 2. REST API (Cong `28481`)

Moi response tra ve JSON dang:
- Thanh cong: `{ "ok": true, "data": { ... } }`
- Loi: `{ "ok": false, "error": "message" }`

### 2.1. `GET /api/capabilities` (alias: `GET /api/cameras`)
Quet dong 100% tu `CameraManager` & `CameraCharacteristics` tren thiet bi:
```json
{
  "ok": true,
  "data": {
    "device_manufacturer": "samsung",
    "device_model": "SM-A325F",
    "android_release": "13",
    "android_sdk": 33,
    "hardware_h264_encoder": "c2.mtk.avc.encoder",
    "cameras": [
      {
        "camera_id": "0",
        "facing": "back",
        "lens_role": "back_wide",
        "focal_length_mm": 4.6,
        "aperture": 1.8,
        "hardware_level": "LIMITED",
        "sensor_orientation": 90,
        "resolutions": ["1920x1080", "1280x720", "640x480"],
        "fps_ranges": [[10, 10], [15, 15], [15, 20], [20, 20], [5, 30], [30, 30]],
        "has_autofocus": true,
        "has_af_lock": true,
        "has_ae_lock": true,
        "has_flash": true,
        "has_eis": true,
        "has_ois": false,
        "ev_range": [-20, 20],
        "ev_step": 0.1,
        "zoom_range": [1.0, 4.0]
      }
    ]
  }
}
```

### 2.2. `GET /api/status`
Tra trang thai thoi gian thuc, nhiet do/pin va canh bao Safe Fallback (neu co):
```json
{
  "ok": true,
  "data": {
    "ip": "192.168.1.25",
    "connection_type": "usb_or_lan",
    "ports": { "mjpeg": 28480, "api": 28481, "h264": 28482 },
    "codec": "mjpeg",
    "encoder_name": "YuvImage-JPEG",
    "camera_id": "0",
    "width": 1280,
    "height": 720,
    "fps_target": 30,
    "fps_actual": 29.8,
    "bitrate_bps": 4000000,
    "jpeg_quality": 80,
    "exposure_ev": 0,
    "af_lock": false,
    "ae_lock": false,
    "torch": false,
    "eis": false,
    "zoom_ratio": 1.0,
    "blackout": false,
    "clients_mjpeg": 1,
    "clients_h264": 0,
    "battery_percent": 82,
    "battery_temp_c": 35.4,
    "overheat_warning": false,
    "fallback_warning": ""
  }
}
```

### 2.3. `POST /api/config` (Hot-swap hop nhat)
Nhan bat ky truong nao can doi ma khong can khoi dong lai app (dong thoi van giu alias `POST /api/control` va `POST /api/screen` de tuong thich nguoc):
```json
{
  "codec": "h264",
  "camera_id": "0",
  "width": 1920,
  "height": 1080,
  "fps": 30,
  "bitrate_bps": 4000000,
  "jpeg_quality": 80,
  "exposure_ev": 0,
  "af_lock": false,
  "ae_lock": false,
  "torch": false,
  "eis": false,
  "zoom_ratio": 1.0,
  "blackout": false
}
```
- Neu ong kinh / do phan giai / encoder H.264 bi loi tren may nguoi dung, app Android **khong crash** ma tu dong lui ve **Back Main Camera + `1280x720@30fps` + `MJPEG`** va tra ly do trong `data.fallback_warning`.
