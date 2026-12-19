using System.ComponentModel;

namespace NosWebcamManager.Services;

public sealed class LocalizationService : INotifyPropertyChanged
{
    private string _language = "en";

    public event PropertyChangedEventHandler? PropertyChanged;

    public string Language
    {
        get => _language;
        set
        {
            var norm = value == "en" ? "en" : "vi";
            if (_language == norm) return;
            _language = norm;
            PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(Language)));
            PropertyChanged?.Invoke(this, new PropertyChangedEventArgs("Item[]"));
        }
    }

    public string this[string key] => Get(key);

    public string Get(string key)
    {
        var table = _language == "en" ? En : Vi;
        return table.TryGetValue(key, out var val) ? val : key;
    }

    private static readonly Dictionary<string, string> Vi = new()
    {
        ["LangBtn"] = "VI / EN",
        ["KpiConn"] = "KẾT NỐI",
        ["KpiPipe"] = "LUỒNG VIDEO",
        ["KpiVcam"] = "WEBCAM ẢO",
        ["KpiNvidia"] = "NVIDIA BROADCAST",
        ["OutputPrefix"] = "Đầu ra",
        ["Preview"] = "Xem trước",
        ["PreviewTip"] = "Tắt xem trước khi chơi game nặng để tiết kiệm CPU/GPU",
        ["Connect"] = "Kết nối",
        ["Connecting"] = "Đang kết nối...",
        ["Disconnect"] = "Ngắt kết nối",
        ["Mirror"] = "Lật gương",
        ["Rotate"] = "Xoay",
        ["Blackout"] = "Màn hình đen",
        ["BlackoutTip"] = "Phủ đen màn hình điện thoại để chống lưu ảnh AMOLED",
        ["UseNvidia"] = "Sử dụng NVIDIA Broadcast",
        ["On"] = "Bật",
        ["Off"] = "Tắt",
        ["TabStream"] = "Kết nối & Luồng",
        ["TabCamera"] = "Camera & Cài đặt",
        ["ConnSection"] = "Phương thức kết nối",
        ["Transport"] = "Chế độ",
        ["PhoneIp"] = "IP điện thoại",
        ["UsbTip"] = "Chế độ USB tự chọn cổng local trống trên PC và nối tới cổng 28480/28481/28482 trên điện thoại qua adb forward.",
        ["VideoSection"] = "Video & Mã hóa (Codec)",
        ["Codec"] = "Codec",
        ["Bitrate"] = "Bitrate",
        ["Resolution"] = "Độ phân giải",
        ["Lens"] = "Ống kính",
        ["CodecTip"] = "Gợi ý: Dùng MJPEG + 720p qua USB để độ trễ thấp nhất khi chơi game; H.264 4-6 Mbps cho Wi-Fi hoặc họp lâu.",
        ["Exposure"] = "Bù sáng (EV)",
        ["Reset"] = "Đặt lại",
        ["OpticsSection"] = "Điều khiển quang học",
        ["AfLock"] = "Khóa lấy nét (AF Lock)",
        ["AfLockDesc"] = "Giữ cố định điểm nét (chỉ camera sau)",
        ["Flash"] = "Đèn Flash / Đèn pin",
        ["FlashDesc"] = "Bật đèn trợ sáng phía sau",
        ["Eis"] = "Chống rung điện tử (EIS)",
        ["EisDesc"] = "Giảm rung nhẹ khi đặt máy trên bàn",
        ["NvidiaPathSection"] = "Đường dẫn NVIDIA Broadcast",
        ["BrowseNvidia"] = "Chọn file NVIDIA Broadcast.exe",
        ["Ready"] = "Sẵn sàng kết nối",
        ["Disconnected"] = "Đã ngắt kết nối",
        ["Live"] = "TRỰC TIẾP",
        ["Offline"] = "CHƯA KẾT NỐI",
        ["UnityLive"] = "ĐANG PHÁT",
        ["UnityStandby"] = "CHỜ TÍN HIỆU",
        ["NvidiaOn"] = "Đang bật",
        ["NvidiaOff"] = "Tắt (Nhẹ GPU)",
        ["NvidiaHintOn"] = "Đang bật NVIDIA Broadcast: chọn 'Camera (NVIDIA Broadcast)' trong Zoom / Google Meet.",
        ["NvidiaHintOff"] = "Đã tắt NVIDIA Broadcast (tối ưu GPU chơi game): chọn 'Unity Video Capture' trong Discord / Zoom.",
        ["PlaceholderIdle"] = "Cắm cáp USB hoặc nhập IP Wi-Fi của Galaxy A32 rồi bấm Kết nối",
        ["PlaceholderWait"] = "Đang chờ khung hình từ điện thoại...",
        ["PlaceholderPaused"] = "Đã tắt xem trước (Unity Video Capture vẫn chạy nền)",
        ["DriverMissingTitle"] = "Chưa đăng ký driver Unity Video Capture",
        ["DriverMissingDesc"] = "Ứng dụng cần đăng ký driver UnityCaptureFilter64.dll (1 lần duy nhất) để Zoom/Discord nhận webcam ảo.",
        ["InstallDriverBtn"] = "Cài Driver (1-Click)",
        ["CodecTooltip"] = "MJPEG: độ trễ cực thấp (tối ưu cáp USB chơi game). H.264: tiết kiệm băng thông, mát máy hơn (tối ưu Wi-Fi & họp lâu).",
        ["NvidiaTooltip"] = "Bật để dùng xóa phông / lia cam AI của NVIDIA. Tắt khi chơi game để giải phóng 100% GPU & VRAM.",
        ["WifiTooltip"] = "Nhập IP LAN hiển thị trên app điện thoại (điện thoại cũng tự phát mDNS _pcwebcam._tcp).",
        ["UpdateAvailableTitle"] = "Đã có phiên bản mới",
        ["UpdateNowBtn"] = "Cập nhật ngay",
        ["UpdateLaterBtn"] = "Để sau",
        ["CheckUpdateBtn"] = "Kiểm tra phiên bản mới",
        ["UpToDateMsg"] = "Bạn đang dùng phiên bản mới nhất",
        ["UpdateConfirmTitle"] = "Xác nhận cập nhật",
        ["UpdateConfirmBody"] = "Có phiên bản mới v{0} (hiện tại v{1}). Bạn có muốn tải bộ cài đặt mới ngay không?"
    };

    private static readonly Dictionary<string, string> En = new()
    {
        ["LangBtn"] = "EN / VI",
        ["KpiConn"] = "CONNECTION",
        ["KpiPipe"] = "PIPELINE",
        ["KpiVcam"] = "VIRTUAL CAM",
        ["KpiNvidia"] = "NVIDIA BROADCAST",
        ["OutputPrefix"] = "Output",
        ["Preview"] = "Preview",
        ["PreviewTip"] = "Disable preview during heavy games to save CPU/GPU",
        ["Connect"] = "Connect",
        ["Connecting"] = "Connecting...",
        ["Disconnect"] = "Disconnect",
        ["Mirror"] = "Mirror",
        ["Rotate"] = "Rotate",
        ["Blackout"] = "AMOLED Black",
        ["BlackoutTip"] = "Turn phone screen pure black to prevent AMOLED burn-in",
        ["UseNvidia"] = "Use NVIDIA Broadcast",
        ["On"] = "On",
        ["Off"] = "Off",
        ["TabStream"] = "Stream & Link",
        ["TabCamera"] = "Camera & Settings",
        ["ConnSection"] = "Connection Mode",
        ["Transport"] = "Transport",
        ["PhoneIp"] = "Phone IP",
        ["UsbTip"] = "USB automatically picks free local ports on PC and forwards them to phone ports 28480/28481/28482 via adb forward.",
        ["VideoSection"] = "Video & Codec",
        ["Codec"] = "Codec",
        ["Bitrate"] = "Bitrate",
        ["Resolution"] = "Resolution",
        ["Lens"] = "Lens",
        ["CodecTip"] = "Tip: Use MJPEG + 720p over USB for lowest gaming latency; H.264 4-6 Mbps for Wi-Fi or long calls.",
        ["Exposure"] = "Exposure (EV)",
        ["Reset"] = "Reset",
        ["OpticsSection"] = "Hardware Optics",
        ["AfLock"] = "Auto-Focus Lock",
        ["AfLockDesc"] = "Lock focus distance (rear camera only)",
        ["Flash"] = "Flash / Torch",
        ["FlashDesc"] = "LED fill light on rear camera",
        ["Eis"] = "Electronic Stabilization (EIS)",
        ["EisDesc"] = "Smooth minor desk vibrations",
        ["NvidiaPathSection"] = "NVIDIA Broadcast Path",
        ["BrowseNvidia"] = "Browse NVIDIA Broadcast.exe",
        ["Ready"] = "Ready to connect",
        ["Disconnected"] = "Disconnected",
        ["Live"] = "LIVE",
        ["Offline"] = "OFFLINE",
        ["UnityLive"] = "LIVE",
        ["UnityStandby"] = "STANDBY",
        ["NvidiaOn"] = "Active",
        ["NvidiaOff"] = "Off (Low GPU)",
        ["NvidiaHintOn"] = "NVIDIA Broadcast is active: select 'Camera (NVIDIA Broadcast)' in Zoom / Google Meet.",
        ["NvidiaHintOff"] = "NVIDIA Broadcast is closed (max gaming GPU): select 'Unity Video Capture' in Discord / Zoom.",
        ["PlaceholderIdle"] = "Connect your Galaxy A32 via USB or Wi-Fi and click Connect",
        ["PlaceholderWait"] = "Waiting for video frames...",
        ["PlaceholderPaused"] = "Preview paused (Unity Video Capture is still live in background)",
        ["DriverMissingTitle"] = "Unity Video Capture driver not registered",
        ["DriverMissingDesc"] = "Register UnityCaptureFilter64.dll once so Zoom, Meet, and Discord can detect the virtual webcam.",
        ["InstallDriverBtn"] = "Install Driver (1-Click)",
        ["CodecTooltip"] = "MJPEG: ultra-low latency (best for USB gaming). H.264: lower bandwidth & cooler phone (best for Wi-Fi & long calls).",
        ["NvidiaTooltip"] = "Enable for AI background blur / auto-frame. Turn off while gaming to free 100% GPU & VRAM.",
        ["WifiTooltip"] = "Enter the LAN IP shown on the phone app (phone also advertises mDNS _pcwebcam._tcp).",
        ["UpdateAvailableTitle"] = "New version available",
        ["UpdateNowBtn"] = "Update Now",
        ["UpdateLaterBtn"] = "Later",
        ["CheckUpdateBtn"] = "Check for Updates",
        ["UpToDateMsg"] = "You are on the latest version",
        ["UpdateConfirmTitle"] = "Confirm Update",
        ["UpdateConfirmBody"] = "Version v{0} is available (current v{1}). Download the new installer now?"
    };
}
