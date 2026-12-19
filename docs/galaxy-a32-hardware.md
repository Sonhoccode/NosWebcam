# Thong so phan cung: Samsung Galaxy A32 (SM-A325F)

Tai lieu nay ghi nhan ket qua do thuc te qua `adb` va `dumpsys media.camera` tren chiec Samsung Galaxy A32 phuc vu cho du an NosWebcam.

---

## 1. Thong tin he thong (Da do thuc te qua ADB)

- **Model:** `SM-A325F` (Device: `a32`, Manufacturer: `samsung`)
- **He dieu hanh:** Android `13` (SDK `33`), One UI `5.1` (`ro.build.version.oneui=50100`, `ro.build.version.sep=140100`)
- **Build ID:** `TP1A.220624.014.A325FXXSCDYB2`
- **SoC / CPU:** MediaTek Helio G80 (`ro.hardware=mt6769t`, `ro.board.platform=mt6768`, ABI: `arm64-v8a`)
- **Man hinh:** Super AMOLED `1080x2400` @ `420 dpi` -> **Bat buoc co che do man hinh den (AMOLED Blackout)** khi cam lam webcam lau dai de chong burn-in / luu anh.
- **Cong ket noi:** USB Type-C 2.0 (ho tro `adb forward` on dinh cho MJPEG 1080p@30fps va 720p@30fps).

---

## 2. Ket qua do Camera2 API (`dumpsys media.camera`)

Tong so thiet bi trong Camera HAL: **8** (`0, 1, 2, 3, 23, 50, 52, 54`), nhung Samsung chi expose **3 camera cong khai** (`Number of normal camera devices: 3`) cho ung dung ben thu 3 qua `CameraManager.cameraIdList`.

### 2.1. Camera cong khai (App ben thu 3 / CameraX truy cap truc tiep)

| Camera ID | Huong (Facing) | Vai tro / Ong kinh | Active Array | Khau do / Tieu cu | Sensor Orient | Hardware Level | Auto-Focus (AF Modes) | Flash | EV Range (Step) | Zoom | FPS chuan (`aeAvailableTargetFpsRanges`) |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **`0`** | `BACK` | **Chinh (Wide - Uu tien)** | `4624x3468` (16MP binned) | `f/1.8`, `4.60 mm` | `90` deg | `LIMITED` | Co (`0,1,2,3,4`: OFF, AUTO, MACRO, CONT_VIDEO, CONT_PIC) | `TRUE` | `-20..+20` (`0.1 EV` -> `-2..+2 EV`) | `1.0x..4.0x` | `[10,10], [15,15], [15,20], [20,20], [5,30], [30,30]` |
| **`1`** | `FRONT` | Truoc (Goc rong) | `2592x1944` (5MP binned) | `f/2.2`, `3.75 mm` | `270` deg | `LIMITED` | Fixed focus (`0` only) | `FALSE` | `-20..+20` (`0.1 EV`) | `1.0x..4.0x` | `[10,10], [15,15], [15,20], [20,20], [5,30], [30,30]` |
| **`2`** | `FRONT` | Truoc (Crop / Goc hep) | `2304x1584` | `f/2.2`, `3.75 mm` | `270` deg | `LIMITED` | Fixed focus (`0` only) | `FALSE` | `-20..+20` (`0.1 EV`) | `1.0x..4.0x` | `[10,10], [15,15], [15,20], [20,20], [5,30], [30,30]` |

**Ghi chu chung cho ca 3 camera cong khai:**
- **AE Lock & AWB Lock:** Deu ho tro (`TRUE`).
- **Chong rung (EIS / OIS):** Ho tro **EIS** (`android.control.availableVideoStabilizationModes = [0, 1]`: OFF, ON). **Khong** co **OIS** (`availableOpticalStabilization = [0]`).
- **Capabilities:** `BACKWARD_COMPATIBLE`, `BURST_CAPTURE`, `CONSTRAINED_HIGH_SPEED_VIDEO`.
- **High-Speed Video (`availableHighSpeedVideoConfigurations`):** Co cau hinh `1280x720@30-120fps` va `640x480@30-120fps`, nhung chi dung trong phien Constrained High Speed (Surface/MediaCodec), **khong** ap dung cho luong `ImageAnalysis` YUV thong thuong cua CameraX.

### 2.2. Do phan giai ho tro (`YUV_420_888` & `JPEG/BLOB`)

Cac muc do phan giai 16:9 / 4:3 huu ich cho webcam (tu `android.scaler.availableStreamConfigurations`):

- **Camera `0` (Back Wide):**
  - `YUV_420_888` (format `35`): `2560x1440`, `1920x1080`, `1440x1080`, `1280x960`, `1280x720`, `960x720`, `720x480`, `640x480` (max `4624x3468`)
  - `JPEG/BLOB` (format `33`): `2560x1440`, `1920x1080`, `1440x1080`, `1280x960`, `1280x720`, `640x480`, `320x240` (max `4624x3468`)
- **Camera `1` (Front Wide):**
  - `YUV_420_888` (format `35`): `2560x1440`, `1920x1080`, `1440x1080`, `1280x960`, `1280x720`, `960x720`, `720x480`, `640x480` (max `2592x1944`)
  - `JPEG/BLOB` (format `33`): `2560x1440`, `1920x1080`, `1440x1080`, `1280x960`, `1280x720`, `640x480`, `320x240` (max `2592x1944`)
- **Camera `2` (Front Crop):**
  - `YUV_420_888` (format `35`): `1920x1080`, `1440x1080`, `1280x960`, `1280x720`, `960x720`, `720x480`, `640x480` (max `2304x1584`)
  - `JPEG/BLOB` (format `33`): `1920x1080`, `1440x1080`, `1280x960`, `1280x720`, `640x480`, `320x240` (max `2304x1584`)

### 2.3. Camera an cua Samsung HAL (Khong co trong `cameraIdList`)

| Camera ID | Huong (Facing) | Vai tro | Active Array | Khau do / Tieu cu | Ghi chu |
| :--- | :--- | :--- | :--- | :--- | :--- |
| `50` | `BACK` | Ultra-Wide (8MP) | `3264x2448` | `f/2.2`, `1.42 mm` | Fixed focus, bi Samsung an khoi app ben thu 3 |
| `52` | `BACK` | Depth (5MP) | `2576x1932` | `f/2.53`, `2.13 mm` | Cam bien do sau cho che do chan dung |
| `54` | `BACK` | Macro (5MP) | `2576x1932` | `f/2.28`, `1.13 mm` | Fixed focus, flash `TRUE`, bi an |
| `23` | `BACK` | Logical Multi-Camera | `4624x3468` | `f/1.8`, `4.60 mm` | Gop physical ID `0` + `52` (Live Focus / Bokeh) |
| `3` | `FRONT` | Secure Camera | `2592x1944` | `f/2.28`, `3.75 mm` | `SECURE_IMAGE_DATA` (dung cho mo khoa khuon mat) |

---

## 3. Quyet dinh thiet ke rut ra cho NosWebcam

1. **Tran FPS thuc te la 30 FPS:**
   - Tat ca 3 camera cong khai deu co dai FPS toi da la `[30, 30]` o che do quay thong thuong (khong co 60 FPS trong `aeAvailableTargetFpsRanges`).
   - Khi cau hinh CameraX + Camera2 Interop, nen khoa `CONTROL_AE_TARGET_FPS_RANGE = [30, 30]` (hoac `[20, 20]` / `[15, 15]` neu chon muc thap) thay vi `[5, 30]` de tranh bi tut FPS khi phong hoi toi.
2. **Bo profile do phan giai khuyen nghi:**
   - **Hop online (Chat luong cao):** `1920x1080 @ 30fps` (Camera `0`, JPEG quality `80-85`).
   - **Choi game / Discord (Nhe, tre thap):** `1280x720 @ 30fps` (Camera `0`, JPEG quality `75-80`).
   - **Du phong / Mang yeu:** `640x480 @ 30fps`.
3. **Dieu khien lay net (AF Lock) & Den Flash:**
   - Chi **Camera `0`** ho tro Auto-Focus (`CONTINUOUS_VIDEO` + AF Lock) va Flash/Torch.
   - Camera `1` va `2` la fixed-focus (`afAvailableModes = [0]`), khong co flash -> App PC se doc `GET /api/cameras` de tu dong an/vo hieu hoa nut AF Lock va Flash khi chuyen sang camera truoc.
4. **Bu sang (EV Compensation):**
   - Dai thuc te tren Galaxy A32 la `-20` den `+20` voi buoc `0.1 EV` (`-2.0 EV` den `+2.0 EV`). App Android se tra dung gia tri nay qua `GET /api/cameras` de thanh truot tren PC khop chinh xac.
5. **Xoay khung hinh (Sensor Orientation):**
   - Camera sau (`0`) co `sensorOrientation = 90` deg, camera truoc (`1`, `2`) co `270` deg. Khi dat dien thoai nam ngang (landscape) lam webcam, can xu ly rotation ro rang de hinh luon dung chieu tren PC.
