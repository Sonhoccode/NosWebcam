# pc-webcam-manager (.NET 8 WPF + WPF-UI)

Ung dung Windows Desktop (C# .NET 8 WPF + WPF-UI Fluent Design + MVVM) nhan luong webcam tu dien thoai Android (MJPEG / H.264) va day truc tiep vao driver **Unity Capture** qua Shared Memory (khong can OBS Studio).

## Cau truc MVVM
- `Models/` - `AppConfig.cs` (luu/tai `config.json`), `CameraModels.cs`.
- `Services/`:
  - `AdbService.cs` - Kiem tra `adb devices` va tu dong `adb forward` 3 cong `8080`, `8081`, `8082`.
  - `CameraApiService.cs` - Goi REST API (`:8081/api/...`) dong bo capability, doi codec, bitrate, EV, AF Lock, Flash, EIS, AMOLED Black.
  - `MjpegStreamService.cs` - Doc luong MJPEG (`:8080/mjpeg`), giai ma bang `OpenCvSharp4`, auto-reconnect.
  - `H264StreamService.cs` - Giai ma H.264 raw Annex-B (`:8082` TCP) do tre thap bang `Sdcb.FFmpeg`, auto-reconnect.
  - `UnityCaptureService.cs` - Day frame RGBA vao `UnityCapture_Data0` (Shared Memory + Mutex + Event) cho `UnityCaptureFilter64.dll`.
  - `NvidiaControllerService.cs` - Bat `NVIDIA Broadcast.exe` cho che do Hop va dong han tien trinh khi chuyen ve che do Game.
- `ViewModels/MainViewModel.cs` - Logic MVVM (`CommunityToolkit.Mvvm`), preview `WriteableBitmap` bat/tat duoc.
- `Views/MainWindow.xaml` - Giao dien Windows 11 Fluent (`WPF-UI` Dark Mode + Mica).
- `install-driver.bat` - Tu dong xin quyen Admin dang ky `UnityCaptureFilter64.dll` bang `regsvr32`.

## Cai dat driver & Chay
1. Tai `UnityCaptureFilter64.dll` tu https://github.com/schellingb/UnityCapture/releases, dat cung thu muc voi `install-driver.bat` va chay `install-driver.bat`.
2. Build va chay:
   ```powershell
   cd pc-webcam-manager
   dotnet run
   ```
3. Dong goi file `.exe` gon gang:
   ```powershell
   dotnet publish -c Release -r win-x64 --no-self-contained
   ```
