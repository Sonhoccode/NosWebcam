using System.Net.Http;
using System.Text;
using System.Text.Json;
using NosWebcamManager.Models;

namespace NosWebcamManager.Services;

public sealed class CameraApiService : IDisposable
{
    private readonly HttpClient _http = new() { Timeout = TimeSpan.FromSeconds(2.5) };

    public int ApiPort { get; set; } = AdbService.RemoteApiPort;

    public async Task<CapabilitiesData?> GetCapabilitiesAsync(string host, CancellationToken ct = default)
    {
        try
        {
            using var resp = await _http.GetAsync($"http://{host}:{ApiPort}/api/capabilities", ct);
            if (!resp.IsSuccessStatusCode) return null;
            using var doc = JsonDocument.Parse(await resp.Content.ReadAsStringAsync(ct));
            if (!doc.RootElement.TryGetProperty("ok", out var ok) || !ok.GetBoolean()) return null;
            if (!doc.RootElement.TryGetProperty("data", out var data)) return null;
            return JsonSerializer.Deserialize<CapabilitiesData>(data.GetRawText());
        }
        catch
        {
            return null;
        }
    }

    public async Task<PhoneStatusData?> GetStatusAsync(string host, CancellationToken ct = default)
    {
        try
        {
            using var resp = await _http.GetAsync($"http://{host}:{ApiPort}/api/status", ct);
            if (!resp.IsSuccessStatusCode) return null;
            using var doc = JsonDocument.Parse(await resp.Content.ReadAsStringAsync(ct));
            if (!doc.RootElement.TryGetProperty("ok", out var ok) || !ok.GetBoolean()) return null;
            if (!doc.RootElement.TryGetProperty("data", out var data)) return null;
            return JsonSerializer.Deserialize<PhoneStatusData>(data.GetRawText());
        }
        catch
        {
            return null;
        }
    }

    public Task<bool> SetConfigAsync(string host, object payload, CancellationToken ct = default)
        => PostJsonAsync($"http://{host}:{ApiPort}/api/config", payload, ct);

    public Task<bool> SetControlAsync(string host, object payload, CancellationToken ct = default)
        => PostJsonAsync($"http://{host}:{ApiPort}/api/control", payload, ct);

    public Task<bool> SetScreenAsync(string host, bool blackout, CancellationToken ct = default)
        => PostJsonAsync($"http://{host}:{ApiPort}/api/screen", new { blackout }, ct);

    private async Task<bool> PostJsonAsync(string url, object payload, CancellationToken ct)
    {
        try
        {
            // StringContent sets explicit Content-Length (unlike PostAsJsonAsync which uses chunked encoding)
            var json = JsonSerializer.Serialize(payload);
            using var content = new StringContent(json, Encoding.UTF8, "application/json");
            using var resp = await _http.PostAsync(url, content, ct);
            return resp.IsSuccessStatusCode;
        }
        catch
        {
            return false;
        }
    }

    public void Dispose() => _http.Dispose();
}
