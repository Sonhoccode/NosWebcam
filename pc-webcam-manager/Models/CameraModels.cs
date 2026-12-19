using System.Text.Json.Serialization;

namespace NosWebcamManager.Models;

public sealed class CameraInfo
{
    [JsonPropertyName("camera_id")]
    public string CameraId { get; set; } = "0";

    [JsonPropertyName("facing")]
    public string Facing { get; set; } = "back";

    [JsonPropertyName("focal_length_mm")]
    public double FocalLengthMm { get; set; }

    [JsonPropertyName("resolutions")]
    public List<string> Resolutions { get; set; } = new();

    [JsonPropertyName("has_af_lock")]
    public bool HasAfLock { get; set; }

    [JsonPropertyName("has_flash")]
    public bool HasFlash { get; set; }

    [JsonPropertyName("has_eis")]
    public bool HasEis { get; set; }

    [JsonPropertyName("ev_range")]
    public List<int> EvRange { get; set; } = new() { -20, 20 };

    public string DisplayLabel => $"ID {CameraId} - {Facing} ({FocalLengthMm:F1}mm)";
    public override string ToString() => DisplayLabel;
}

public sealed class CapabilitiesData
{
    [JsonPropertyName("device_model")]
    public string DeviceModel { get; set; } = "";

    [JsonPropertyName("cameras")]
    public List<CameraInfo> Cameras { get; set; } = new();
}

public sealed class PhoneStatusData
{
    [JsonPropertyName("ip")]
    public string Ip { get; set; } = "";

    [JsonPropertyName("codec")]
    public string Codec { get; set; } = "mjpeg";

    [JsonPropertyName("fps_actual")]
    public double FpsActual { get; set; }

    [JsonPropertyName("battery_percent")]
    public int BatteryPercent { get; set; } = -1;

    [JsonPropertyName("battery_temp_c")]
    public double BatteryTempC { get; set; }
}
