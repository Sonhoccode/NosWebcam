using System.Collections.ObjectModel;
using System.Windows;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using System.Windows.Threading;
using CommunityToolkit.Mvvm.ComponentModel;
using CommunityToolkit.Mvvm.Input;
using Microsoft.Win32;
using NosWebcamManager.Models;
using NosWebcamManager.Services;
using OpenCvSharp;
using Wpf.Ui.Controls;

namespace NosWebcamManager.ViewModels;

public sealed partial class MainViewModel : ObservableObject, IDisposable
{
    private readonly AppConfig _cfg;
    private readonly AdbService _adb = new();
    private readonly CameraApiService _api = new();
    private readonly MjpegStreamService _mjpeg = new();
    private readonly H264StreamService _h264 = new();
    private readonly UnityCaptureService _unity = new(0);
    private readonly NvidiaControllerService _nvidia = new();
    private readonly UpdateService _updater = new();
    private UpdateInfo? _pendingUpdate;

    private readonly DispatcherTimer _previewTimer;
    private readonly DispatcherTimer _statusTimer;
    private readonly object _frameLock = new();
    private byte[]? _pendingBgr;
    private int _pendingW;
    private int _pendingH;
    private bool _suppressCallbacks = true;
    private DateTime _lastEvPushUtc = DateTime.MinValue;
    private int _activeMjpegPort = AdbService.RemoteMjpegPort;
    private int _activeApiPort = AdbService.RemoteApiPort;
    private int _activeH264Port = AdbService.RemoteH264Port;

    public LocalizationService Loc { get; } = new();

    public string[] ConnectionModes { get; } = { "USB", "Wi-Fi" };
    public string[] CodecOptions { get; } = { "MJPEG", "H.264" };
    public string[] BitrateOptions { get; } = { "2 Mbps", "4 Mbps", "6 Mbps", "8 Mbps" };
    public int[] RotationOptions { get; } = { 0, 90, 180, 270 };

    public ObservableCollection<string> ResolutionOptions { get; } = new()
    {
        "1280x720 (30fps)",
        "1920x1080 (30fps)",
        "640x480 (30fps)"
    };

    public ObservableCollection<CameraInfo> AvailableCameras { get; } = new()
    {
        new CameraInfo { CameraId = "0", Facing = "back", FocalLengthMm = 4.6, HasAfLock = true, HasFlash = true, HasEis = true }
    };

    [ObservableProperty] private string _selectedConnectionMode = "USB";
    [ObservableProperty] private string _wifiIp = "192.168.1.100";
    [ObservableProperty] private bool _isConnected;
    [ObservableProperty] private bool _isBusy;
    [ObservableProperty] private string _selectedCodec = "MJPEG";
    [ObservableProperty] private string _selectedBitrate = "4 Mbps";
    [ObservableProperty] private string _selectedResolution = "1280x720 (30fps)";
    [ObservableProperty] private CameraInfo? _selectedCamera;

    [ObservableProperty] private int _exposureEv;
    [ObservableProperty] private int _evMin = -20;
    [ObservableProperty] private int _evMax = 20;
    [ObservableProperty] private bool _afLock;
    [ObservableProperty] private bool _flashOn;
    [ObservableProperty] private bool _eisOn;
    [ObservableProperty] private bool _blackoutOn;
    [ObservableProperty] private bool _canAfLock = true;
    [ObservableProperty] private bool _canFlash = true;
    [ObservableProperty] private bool _canEis = true;

    [ObservableProperty] private bool _mirror;
    [ObservableProperty] private int _selectedRotation;
    [ObservableProperty] private bool _previewEnabled = true;
    [ObservableProperty] private WriteableBitmap? _previewBitmap;

    [ObservableProperty] private bool _nvidiaBroadcastEnabled;
    [ObservableProperty] private string _nvidiaBroadcastPath = "";
    [ObservableProperty] private string _nvidiaHintText = "";

    [ObservableProperty] private string _streamStatus = "";
    [ObservableProperty] private string _fpsDisplay = "0.0 fps";
    [ObservableProperty] private string _unityStatusLabel = "";
    [ObservableProperty] private string _nvidiaStatusLabel = "";
    [ObservableProperty] private string _phonePowerDisplay = "--% | -- C";
    [ObservableProperty] private string _stageOverlayText = "";
    [ObservableProperty] private bool _isDriverMissing;
    [ObservableProperty] private bool _hasUpdateAvailable;
    [ObservableProperty] private string _updateBannerText = "";

    [ObservableProperty] private int _inspectorTabIndex;

    public bool IsWifiMode => SelectedConnectionMode == "Wi-Fi";
    public bool IsH264Selected => SelectedCodec == "H.264";
    public bool IsStreamTab => InspectorTabIndex == 0;
    public bool IsCameraTab => InspectorTabIndex == 1;
    public bool ShowPreviewPlaceholder => PreviewBitmap == null;
    public string ConnectButtonText => IsConnected ? Loc["Disconnect"] : (IsBusy ? Loc["Connecting"] : Loc["Connect"]);
    public ControlAppearance ConnectButtonAppearance => IsConnected ? ControlAppearance.Danger : ControlAppearance.Primary;
    public ControlAppearance StreamTabAppearance => IsStreamTab ? ControlAppearance.Primary : ControlAppearance.Secondary;
    public ControlAppearance CameraTabAppearance => IsCameraTab ? ControlAppearance.Primary : ControlAppearance.Secondary;
    public string ActiveResolutionShort => SelectedResolution.Split(' ')[0];
    public string OutputSummary => $"{Loc["OutputPrefix"]}: {ActiveResolutionShort} @ 30fps";
    public string RotateButtonLabel => $"{Loc["Rotate"]}: {SelectedRotation} deg";
    public string ExposureLabel => $"{Loc["Exposure"]}: {ExposureEv}";
    public string PreviewPlaceholderText => !IsConnected
        ? Loc["PlaceholderIdle"]
        : (PreviewEnabled ? Loc["PlaceholderWait"] : Loc["PlaceholderPaused"]);

    public SolidColorBrush ConnectionDotBrush => IsConnected
        ? new SolidColorBrush(Color.FromRgb(0x10, 0xB9, 0x81))
        : (IsBusy ? new SolidColorBrush(Color.FromRgb(0xF5, 0x9E, 0x0B)) : new SolidColorBrush(Color.FromRgb(0x64, 0x74, 0x8B)));

    public SolidColorBrush UnityDotBrush => _unity.IsActive
        ? new SolidColorBrush(Color.FromRgb(0x10, 0xB9, 0x81))
        : new SolidColorBrush(Color.FromRgb(0x64, 0x74, 0x8B));

    public SolidColorBrush NvidiaDotBrush => NvidiaBroadcastEnabled
        ? new SolidColorBrush(Color.FromRgb(0x38, 0xBD, 0xF8))
        : new SolidColorBrush(Color.FromRgb(0x64, 0x74, 0x8B));

    public MainViewModel()
    {
        _cfg = AppConfig.Load();
        Loc.Language = _cfg.Language;

        SelectedConnectionMode = _cfg.ConnectionMode;
        WifiIp = _cfg.WifiIp;
        SelectedCodec = _cfg.Codec;
        SelectedBitrate = $"{_cfg.BitrateMbps} Mbps";
        SelectedResolution = ResolutionOptions.FirstOrDefault(r => r.StartsWith(_cfg.Resolution)) ?? ResolutionOptions[0];
        SelectedCamera = AvailableCameras[0];
        ExposureEv = _cfg.ExposureEv;
        AfLock = _cfg.AfLock;
        FlashOn = _cfg.FlashOn;
        EisOn = _cfg.EisOn;
        BlackoutOn = _cfg.BlackoutOn;
        Mirror = _cfg.Mirror;
        SelectedRotation = _cfg.RotationDeg;
        PreviewEnabled = _cfg.PreviewEnabled;
        NvidiaBroadcastPath = _cfg.NvidiaBroadcastPath;
        NvidiaBroadcastEnabled = _nvidia.IsRunning();
        IsDriverMissing = !UnityCaptureService.IsDriverRegistered();

        StreamStatus = Loc["Ready"];
        RefreshLocalizedStrings();
        _suppressCallbacks = false;

        _previewTimer = new DispatcherTimer { Interval = TimeSpan.FromMilliseconds(40) };
        _previewTimer.Tick += (_, _) => RenderPreviewTick();
        _previewTimer.Start();

        _statusTimer = new DispatcherTimer { Interval = TimeSpan.FromMilliseconds(1200) };
        _statusTimer.Tick += async (_, _) => await StatusTickAsync();
        _statusTimer.Start();

        _ = CheckUpdateSilentAsync();
    }

    private async Task CheckUpdateSilentAsync()
    {
        var info = await _updater.CheckForUpdateAsync();
        if (info == null) return;
        _pendingUpdate = info;
        Application.Current?.Dispatcher.Invoke(() =>
        {
            UpdateBannerText = $"{Loc["UpdateAvailableTitle"]}: v{info.LatestVersion} (current v{UpdateService.CurrentVersion})";
            HasUpdateAvailable = true;
        });
    }

    [RelayCommand]
    private async Task CheckUpdateManualAsync()
    {
        var info = await _updater.CheckForUpdateAsync();
        if (info == null)
        {
            StreamStatus = $"{Loc["UpToDateMsg"]} (v{UpdateService.CurrentVersion})";
            return;
        }
        _pendingUpdate = info;
        UpdateBannerText = $"{Loc["UpdateAvailableTitle"]}: v{info.LatestVersion} (current v{UpdateService.CurrentVersion})";
        HasUpdateAvailable = true;
        AcceptUpdate();
    }

    [RelayCommand]
    private void AcceptUpdate()
    {
        if (_pendingUpdate == null) return;
        var msg = string.Format(Loc["UpdateConfirmBody"], _pendingUpdate.LatestVersion, UpdateService.CurrentVersion);
        var res = System.Windows.MessageBox.Show(msg, Loc["UpdateConfirmTitle"], System.Windows.MessageBoxButton.YesNo, MessageBoxImage.Question);
        if (res == System.Windows.MessageBoxResult.Yes)
        {
            UpdateService.OpenUrl(_pendingUpdate.DownloadUrl);
            HasUpdateAvailable = false;
        }
    }

    [RelayCommand]
    private void DismissUpdate()
    {
        HasUpdateAvailable = false;
    }

    [RelayCommand]
    private async Task InstallDriverAsync()
    {
        var (ok, msg) = await Task.Run(UnityCaptureService.RegisterBundledDriver);
        StreamStatus = msg;
        IsDriverMissing = !UnityCaptureService.IsDriverRegistered();
        if (ok) OnPropertyChanged(nameof(UnityDotBrush));
    }

    [RelayCommand]
    private void ToggleLanguage()
    {
        Loc.Language = Loc.Language == "vi" ? "en" : "vi";
        _cfg.Language = Loc.Language;
        _cfg.Save();
        RefreshLocalizedStrings();
    }

    private void RefreshLocalizedStrings()
    {
        OnPropertyChanged(nameof(ConnectButtonText));
        OnPropertyChanged(nameof(OutputSummary));
        OnPropertyChanged(nameof(RotateButtonLabel));
        OnPropertyChanged(nameof(ExposureLabel));
        OnPropertyChanged(nameof(PreviewPlaceholderText));
        UnityStatusLabel = _unity.IsActive ? Loc["UnityLive"] : Loc["UnityStandby"];
        NvidiaStatusLabel = _nvidia.IsRunning() ? Loc["NvidiaOn"] : Loc["NvidiaOff"];
        UpdateNvidiaHint(NvidiaBroadcastEnabled);
        UpdateStageOverlay();
    }

    partial void OnInspectorTabIndexChanged(int value)
    {
        OnPropertyChanged(nameof(IsStreamTab));
        OnPropertyChanged(nameof(IsCameraTab));
        OnPropertyChanged(nameof(StreamTabAppearance));
        OnPropertyChanged(nameof(CameraTabAppearance));
    }

    [RelayCommand]
    private void SelectInspectorTab(string indexStr)
    {
        if (int.TryParse(indexStr, out var idx))
            InspectorTabIndex = idx;
    }

    [RelayCommand]
    private void ResetExposure()
    {
        ExposureEv = 0;
        _cfg.ExposureEv = 0;
        _cfg.Save();
        if (IsConnected) _ = PushControlsAsync();
    }

    [RelayCommand]
    private void CycleRotation()
    {
        var idx = Array.IndexOf(RotationOptions, SelectedRotation);
        SelectedRotation = RotationOptions[(idx + 1) % RotationOptions.Length];
    }

    partial void OnSelectedConnectionModeChanged(string value)
    {
        OnPropertyChanged(nameof(IsWifiMode));
        if (_suppressCallbacks) return;
        _cfg.ConnectionMode = value;
        _cfg.Save();
    }

    partial void OnWifiIpChanged(string value)
    {
        if (_suppressCallbacks) return;
        _cfg.WifiIp = value.Trim();
        _cfg.Save();
    }

    partial void OnIsConnectedChanged(bool value)
    {
        OnPropertyChanged(nameof(ConnectButtonText));
        OnPropertyChanged(nameof(ConnectButtonAppearance));
        OnPropertyChanged(nameof(ConnectionDotBrush));
        OnPropertyChanged(nameof(PreviewPlaceholderText));
        UpdateStageOverlay();
    }

    partial void OnIsBusyChanged(bool value)
    {
        OnPropertyChanged(nameof(ConnectButtonText));
        OnPropertyChanged(nameof(ConnectionDotBrush));
    }

    partial void OnPreviewBitmapChanged(WriteableBitmap? value) => OnPropertyChanged(nameof(ShowPreviewPlaceholder));

    partial void OnSelectedCodecChanged(string value)
    {
        OnPropertyChanged(nameof(IsH264Selected));
        UpdateStageOverlay();
        if (_suppressCallbacks) return;
        _cfg.Codec = value;
        _cfg.Save();
        if (IsConnected) _ = SwitchCodecAsync(value);
    }

    partial void OnSelectedBitrateChanged(string value)
    {
        if (_suppressCallbacks) return;
        _cfg.BitrateMbps = ParseBitrateMbps(value);
        _cfg.Save();
        if (IsConnected && IsH264Selected)
            _ = _api.SetConfigAsync(TargetHost(), new { bitrate_bps = _cfg.BitrateMbps * 1_000_000 });
    }

    partial void OnSelectedResolutionChanged(string value)
    {
        OnPropertyChanged(nameof(ActiveResolutionShort));
        OnPropertyChanged(nameof(OutputSummary));
        UpdateStageOverlay();
        if (_suppressCallbacks || string.IsNullOrEmpty(value)) return;
        var resKey = value.Split(' ')[0];
        _cfg.Resolution = resKey;
        _cfg.Save();
        if (IsConnected)
        {
            var (w, h) = ParseResolution(resKey);
            _ = _api.SetConfigAsync(TargetHost(), new { width = w, height = h, fps = 30 });
        }
    }

    partial void OnSelectedCameraChanged(CameraInfo? value)
    {
        if (value == null) return;
        SyncCapabilitiesForCamera(value);
        if (_suppressCallbacks) return;
        _cfg.CameraId = value.CameraId;
        _cfg.Save();
        if (IsConnected)
            _ = _api.SetConfigAsync(TargetHost(), new { camera_id = value.CameraId });
    }

    partial void OnExposureEvChanged(int value)
    {
        OnPropertyChanged(nameof(ExposureLabel));
        if (_suppressCallbacks) return;
        _cfg.ExposureEv = value;
        _cfg.Save();
        if (!IsConnected) return;
        var now = DateTime.UtcNow;
        if ((now - _lastEvPushUtc).TotalMilliseconds < 120) return;
        _lastEvPushUtc = now;
        _ = PushControlsAsync();
    }

    partial void OnAfLockChanged(bool value)
    {
        if (_suppressCallbacks) return;
        _cfg.AfLock = value;
        _cfg.Save();
        if (IsConnected) _ = PushControlsAsync();
    }

    partial void OnFlashOnChanged(bool value)
    {
        if (_suppressCallbacks) return;
        _cfg.FlashOn = value;
        _cfg.Save();
        if (IsConnected) _ = PushControlsAsync();
    }

    partial void OnEisOnChanged(bool value)
    {
        if (_suppressCallbacks) return;
        _cfg.EisOn = value;
        _cfg.Save();
        if (IsConnected) _ = PushControlsAsync();
    }

    partial void OnBlackoutOnChanged(bool value)
    {
        if (_suppressCallbacks) return;
        _cfg.BlackoutOn = value;
        _cfg.Save();
        if (IsConnected) _ = _api.SetScreenAsync(TargetHost(), value);
    }

    partial void OnMirrorChanged(bool value)
    {
        if (_suppressCallbacks) return;
        _cfg.Mirror = value;
        _cfg.Save();
    }

    partial void OnSelectedRotationChanged(int value)
    {
        OnPropertyChanged(nameof(RotateButtonLabel));
        if (_suppressCallbacks) return;
        _cfg.RotationDeg = value;
        _cfg.Save();
    }

    partial void OnPreviewEnabledChanged(bool value)
    {
        OnPropertyChanged(nameof(PreviewPlaceholderText));
        if (_suppressCallbacks) return;
        _cfg.PreviewEnabled = value;
        _cfg.Save();
        if (!value) PreviewBitmap = null;
    }

    partial void OnUnityStatusLabelChanged(string value) => OnPropertyChanged(nameof(UnityDotBrush));

    partial void OnNvidiaBroadcastEnabledChanged(bool value)
    {
        OnPropertyChanged(nameof(NvidiaDotBrush));
        if (_suppressCallbacks) return;
        _ = Task.Run(() =>
        {
            var (ok, msg) = value
                ? _nvidia.Start(NvidiaBroadcastPath)
                : _nvidia.Stop();

            Application.Current?.Dispatcher.Invoke(() =>
            {
                StreamStatus = msg;
                if (value && !ok)
                {
                    _suppressCallbacks = true;
                    NvidiaBroadcastEnabled = false;
                    _suppressCallbacks = false;
                }
                UpdateNvidiaHint(NvidiaBroadcastEnabled);
                OnPropertyChanged(nameof(NvidiaDotBrush));
            });
        });
    }

    [RelayCommand]
    private async Task ToggleConnectAsync()
    {
        if (IsBusy) return;
        if (IsConnected)
        {
            Disconnect();
            return;
        }

        IsBusy = true;
        try
        {
            if (SelectedConnectionMode == "USB")
            {
                StreamStatus = Loc.Language == "vi"
                    ? "Đang kiểm tra ADB và chọn cổng local trống..."
                    : "Checking ADB & allocating free local ports...";
                var (ok, msg, fwd) = await _adb.SetupForwardAsync();
                if (!ok || fwd == null)
                {
                    StreamStatus = $"[ERROR] {msg}";
                    return;
                }
                _activeMjpegPort = fwd.MjpegPort;
                _activeApiPort = fwd.ApiPort;
                _activeH264Port = fwd.H264Port;
            }
            else
            {
                if (string.IsNullOrWhiteSpace(WifiIp))
                {
                    StreamStatus = Loc.Language == "vi"
                        ? "[LỖI] Vui lòng nhập địa chỉ IP Wi-Fi"
                        : "[ERROR] Please enter phone LAN IP";
                    return;
                }
                _activeMjpegPort = AdbService.RemoteMjpegPort;
                _activeApiPort = AdbService.RemoteApiPort;
                _activeH264Port = AdbService.RemoteH264Port;
            }

            _api.ApiPort = _activeApiPort;

            var host = TargetHost();
            var caps = await _api.GetCapabilitiesAsync(host);
            if (caps != null && caps.Cameras.Count > 0)
                ApplyCapabilities(caps);

            var (w, h) = ParseResolution(ActiveResolutionShort);
            var codecWire = IsH264Selected ? "h264" : "mjpeg";
            await _api.SetConfigAsync(host, new
            {
                codec = codecWire,
                camera_id = SelectedCamera?.CameraId ?? _cfg.CameraId,
                width = w,
                height = h,
                fps = 30,
                bitrate_bps = ParseBitrateMbps(SelectedBitrate) * 1_000_000
            });

            // Sync saved camera controls (Flash, EV, AF Lock, EIS, Blackout) right after config
            await PushControlsAsync();
            if (BlackoutOn)
                await _api.SetScreenAsync(host, true);

            IsConnected = true;
            StartActiveReader();
        }
        finally
        {
            IsBusy = false;
        }
    }

    [RelayCommand]
    private void BrowseNvidiaExe()
    {
        var dlg = new OpenFileDialog
        {
            Title = Loc["BrowseNvidia"],
            Filter = "Executable (*.exe)|*.exe"
        };
        if (dlg.ShowDialog() == true)
        {
            NvidiaBroadcastPath = dlg.FileName;
            _cfg.NvidiaBroadcastPath = dlg.FileName;
            _cfg.Save();
            StreamStatus = $"NVIDIA path: {System.IO.Path.GetFileName(dlg.FileName)}";
        }
    }

    private void Disconnect()
    {
        IsConnected = false;
        StopReaders();
        _unity.Close();
        _ = _adb.RemoveForwardAsync();
        PreviewBitmap = null;
        StreamStatus = Loc["Disconnected"];
        FpsDisplay = "0.0 fps";
        UnityStatusLabel = Loc["UnityStandby"];
    }

    private async Task SwitchCodecAsync(string codecUi)
    {
        StreamStatus = $"Switching codec -> {codecUi}...";
        StopReaders();
        var wire = codecUi == "H.264" ? "h264" : "mjpeg";
        await _api.SetConfigAsync(TargetHost(), new
        {
            codec = wire,
            bitrate_bps = ParseBitrateMbps(SelectedBitrate) * 1_000_000
        });
        await PushControlsAsync();
        if (IsConnected) StartActiveReader();
    }

    private void StartActiveReader()
    {
        StopReaders();
        var host = TargetHost();
        Action<string> report = msg => Application.Current?.Dispatcher.BeginInvoke(() => StreamStatus = msg);
        if (IsH264Selected)
            _h264.Start(host, _activeH264Port, OnFrameReceived, report);
        else
            _mjpeg.Start(host, _activeMjpegPort, OnFrameReceived, report);
    }

    private void StopReaders()
    {
        _mjpeg.Stop();
        _h264.Stop();
    }

    private void OnFrameReceived(Mat bgrFrame)
    {
        Mat? transformed = null;
        try
        {
            var work = bgrFrame;
            if (SelectedRotation != 0 || Mirror)
            {
                transformed = new Mat();
                if (SelectedRotation == 90) Cv2.Rotate(work, transformed, RotateFlags.Rotate90Clockwise);
                else if (SelectedRotation == 180) Cv2.Rotate(work, transformed, RotateFlags.Rotate180);
                else if (SelectedRotation == 270) Cv2.Rotate(work, transformed, RotateFlags.Rotate90Counterclockwise);
                else work.CopyTo(transformed);

                if (Mirror) Cv2.Flip(transformed, transformed, FlipMode.Y);
                work = transformed;
            }

            _unity.SendFrame(work);

            if (PreviewEnabled)
            {
                var byteLen = work.Width * work.Height * 3;
                lock (_frameLock)
                {
                    if (_pendingBgr == null || _pendingBgr.Length != byteLen)
                        _pendingBgr = new byte[byteLen];
                    System.Runtime.InteropServices.Marshal.Copy(work.Data, _pendingBgr, 0, byteLen);
                    _pendingW = work.Width;
                    _pendingH = work.Height;
                }
            }
        }
        finally
        {
            transformed?.Dispose();
        }
    }

    private void RenderPreviewTick()
    {
        if (!PreviewEnabled) return;
        byte[]? copy = null;
        int w = 0, h = 0;
        lock (_frameLock)
        {
            if (_pendingBgr == null || _pendingW <= 0 || _pendingH <= 0) return;
            copy = _pendingBgr;
            w = _pendingW;
            h = _pendingH;
            _pendingBgr = null;
        }

        if (PreviewBitmap == null || PreviewBitmap.PixelWidth != w || PreviewBitmap.PixelHeight != h)
            PreviewBitmap = new WriteableBitmap(w, h, 96, 96, PixelFormats.Bgr24, null);

        PreviewBitmap.WritePixels(new Int32Rect(0, 0, w, h), copy, w * 3, 0);
    }

    private async Task StatusTickAsync()
    {
        var fps = IsH264Selected ? _h264.CurrentFps : _mjpeg.CurrentFps;
        FpsDisplay = $"{fps:F1} fps";
        UnityStatusLabel = _unity.IsActive ? Loc["UnityLive"] : Loc["UnityStandby"];
        var nvRunning = _nvidia.IsRunning();
        NvidiaStatusLabel = nvRunning ? Loc["NvidiaOn"] : Loc["NvidiaOff"];

        if (IsConnected)
        {
            var st = await _api.GetStatusAsync(TargetHost());
            if (st != null)
                PhonePowerDisplay = $"{st.BatteryPercent}% | {st.BatteryTempC:F1} C";
        }
        else
        {
            PhonePowerDisplay = "--% | -- C";
        }
    }

    private void UpdateStageOverlay()
    {
        StageOverlayText = IsConnected
            ? $"{Loc["Live"]}  |  {SelectedCodec}  |  {ActiveResolutionShort}"
            : Loc["Offline"];
    }

    private void ApplyCapabilities(CapabilitiesData caps)
    {
        _suppressCallbacks = true;
        AvailableCameras.Clear();
        foreach (var cam in caps.Cameras) AvailableCameras.Add(cam);
        var chosen = AvailableCameras.FirstOrDefault(c => c.CameraId == _cfg.CameraId) ?? AvailableCameras[0];
        SelectedCamera = chosen;
        SyncCapabilitiesForCamera(chosen);
        _suppressCallbacks = false;
    }

    private void SyncCapabilitiesForCamera(CameraInfo cam)
    {
        if (cam.EvRange.Count >= 2 && cam.EvRange[1] > cam.EvRange[0])
        {
            EvMin = cam.EvRange[0];
            EvMax = cam.EvRange[1];
        }
        CanAfLock = cam.HasAfLock;
        CanFlash = cam.HasFlash;
        CanEis = cam.HasEis;
    }

    private async Task PushControlsAsync()
    {
        var ok = await _api.SetControlAsync(TargetHost(), new
        {
            exposure_ev = ExposureEv,
            af_lock = AfLock,
            torch = FlashOn,
            eis = EisOn
        });
        if (!ok && IsConnected)
            StreamStatus = "[WARN] Control API request failed";
    }

    private void UpdateNvidiaHint(bool active)
    {
        NvidiaHintText = active ? Loc["NvidiaHintOn"] : Loc["NvidiaHintOff"];
    }

    private string TargetHost() => SelectedConnectionMode == "USB" ? "127.0.0.1" : WifiIp.Trim();

    private static int ParseBitrateMbps(string label)
        => int.TryParse(label.Split(' ')[0], out var m) ? m : 4;

    private static (int W, int H) ParseResolution(string key)
    {
        var p = key.Split('x');
        return p.Length == 2 && int.TryParse(p[0], out var w) && int.TryParse(p[1], out var h)
            ? (w, h)
            : (1280, 720);
    }

    public void Dispose()
    {
        _previewTimer.Stop();
        _statusTimer.Stop();
        StopReaders();
        _unity.Dispose();
        try { _adb.RemoveForwardAsync().Wait(1500); } catch { }
        _updater.Dispose();
        _api.Dispose();
        _cfg.Save();
    }
}
