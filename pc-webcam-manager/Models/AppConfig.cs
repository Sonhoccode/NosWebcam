using System.IO;
using System.Text.Json;

namespace NosWebcamManager.Models;

public sealed class AppConfig
{
    public string Language { get; set; } = "en";
    public string ConnectionMode { get; set; } = "USB";
    public string WifiIp { get; set; } = "192.168.1.100";
    public string Codec { get; set; } = "MJPEG";
    public int BitrateMbps { get; set; } = 4;
    public string Resolution { get; set; } = "1280x720";
    public string CameraId { get; set; } = "0";
    public int ExposureEv { get; set; } = 0;
    public bool AfLock { get; set; } = false;
    public bool FlashOn { get; set; } = false;
    public bool EisOn { get; set; } = false;
    public bool BlackoutOn { get; set; } = false;
    public bool Mirror { get; set; } = false;
    public int RotationDeg { get; set; } = 0;
    public bool PreviewEnabled { get; set; } = true;
    public string NvidiaBroadcastPath { get; set; } =
        @"C:\Program Files\NVIDIA Corporation\NVIDIA Broadcast\NVIDIA Broadcast.exe";

    private static readonly string ConfigDir =
        Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "NosWebcam");
    private static readonly string ConfigFilePath = Path.Combine(ConfigDir, "config.json");
    private static readonly JsonSerializerOptions JsonOpts = new() { WriteIndented = true };

    public static AppConfig Load()
    {
        try
        {
            if (File.Exists(ConfigFilePath))
            {
                var json = File.ReadAllText(ConfigFilePath);
                return JsonSerializer.Deserialize<AppConfig>(json) ?? new AppConfig();
            }
        }
        catch
        {
            // Fall back to defaults on corrupt config
        }
        return new AppConfig();
    }

    public void Save()
    {
        try
        {
            Directory.CreateDirectory(ConfigDir);
            File.WriteAllText(ConfigFilePath, JsonSerializer.Serialize(this, JsonOpts));
        }
        catch
        {
            // Ignore write failures
        }
    }
}
