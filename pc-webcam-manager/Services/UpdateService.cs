using System.Diagnostics;
using System.Net.Http;
using System.Reflection;
using System.Text.Json;

namespace NosWebcamManager.Services;

public sealed record UpdateInfo(string LatestVersion, string DownloadUrl, string ReleaseNotes);

public sealed class UpdateService : IDisposable
{
    private const string LatestReleaseApi = "https://api.github.com/repos/Sonhoccode/NosWebcam/releases/latest";
    private readonly HttpClient _http;

    public static string CurrentVersion
    {
        get
        {
            var v = Assembly.GetExecutingAssembly().GetName().Version;
            return v != null ? $"{v.Major}.{v.Minor}.{v.Build}" : "1.0.0";
        }
    }

    public UpdateService()
    {
        _http = new HttpClient { Timeout = TimeSpan.FromSeconds(5) };
        _http.DefaultRequestHeaders.UserAgent.ParseAdd($"NosWebcamStudio/{CurrentVersion}");
    }

    public async Task<UpdateInfo?> CheckForUpdateAsync(CancellationToken ct = default)
    {
        try
        {
            using var resp = await _http.GetAsync(LatestReleaseApi, ct);
            if (!resp.IsSuccessStatusCode) return null;

            using var doc = JsonDocument.Parse(await resp.Content.ReadAsStringAsync(ct));
            var root = doc.RootElement;
            var tag = root.TryGetProperty("tag_name", out var t) ? t.GetString() ?? "" : "";
            var htmlUrl = root.TryGetProperty("html_url", out var u) ? u.GetString() ?? "" : "";
            var notes = root.TryGetProperty("body", out var b) ? b.GetString() ?? "" : "";

            var cleanTag = tag.Trim().TrimStart('v', 'V');
            if (!Version.TryParse(cleanTag, out var latest) || !Version.TryParse(CurrentVersion, out var current))
                return null;

            if (latest <= current) return null;

            var downloadUrl = htmlUrl;
            if (root.TryGetProperty("assets", out var assets) && assets.ValueKind == JsonValueKind.Array)
            {
                foreach (var a in assets.EnumerateArray())
                {
                    var name = a.TryGetProperty("name", out var n) ? n.GetString() ?? "" : "";
                    var url = a.TryGetProperty("browser_download_url", out var d) ? d.GetString() ?? "" : "";
                    if (name.Contains("Setup", StringComparison.OrdinalIgnoreCase) && name.EndsWith(".exe", StringComparison.OrdinalIgnoreCase) && !string.IsNullOrEmpty(url))
                    {
                        downloadUrl = url;
                        break;
                    }
                }
            }

            return new UpdateInfo(cleanTag, downloadUrl, notes);
        }
        catch
        {
            return null;
        }
    }

    public static void OpenUrl(string url)
    {
        if (string.IsNullOrWhiteSpace(url)) return;
        try
        {
            Process.Start(new ProcessStartInfo { FileName = url, UseShellExecute = true });
        }
        catch { }
    }

    public void Dispose() => _http.Dispose();
}
