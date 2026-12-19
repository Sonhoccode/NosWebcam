using System.Diagnostics;
using System.IO;
using System.Net;
using System.Net.Sockets;

namespace NosWebcamManager.Services;

public sealed record ForwardedPorts(int MjpegPort, int ApiPort, int H264Port);

public sealed class AdbService
{
    public const int RemoteMjpegPort = 28480;
    public const int RemoteApiPort = 28481;
    public const int RemoteH264Port = 28482;

    private readonly List<int> _forwardedLocalPorts = new();

    public static string ResolveAdbPath()
    {
        var bundled = Path.Combine(AppContext.BaseDirectory, "tools", "adb.exe");
        return File.Exists(bundled) ? bundled : "adb";
    }

    public async Task<(bool Ok, string Message, ForwardedPorts? Ports)> SetupForwardAsync(CancellationToken ct = default)
    {
        var (devOk, devInfo) = await CheckDeviceAsync(ct);
        if (!devOk)
            return (false, devInfo, null);

        await RemoveForwardAsync();

        var localMjpeg = PickFreeLocalPort(RemoteMjpegPort);
        var localApi = PickFreeLocalPort(RemoteApiPort, exclude: localMjpeg);
        var localH264 = PickFreeLocalPort(RemoteH264Port, exclude: localMjpeg, exclude2: localApi);

        var pairs = new[]
        {
            (Local: localMjpeg, Remote: RemoteMjpegPort),
            (Local: localApi, Remote: RemoteApiPort),
            (Local: localH264, Remote: RemoteH264Port)
        };

        foreach (var (local, remote) in pairs)
        {
            var (code, _, err) = await RunAdbAsync($"forward tcp:{local} tcp:{remote}", ct);
            if (code != 0)
            {
                await RemoveForwardAsync();
                return (false, $"adb forward tcp:{local}->tcp:{remote} failed: {err}", null);
            }
            _forwardedLocalPorts.Add(local);
        }

        var ports = new ForwardedPorts(localMjpeg, localApi, localH264);
        return (true, $"USB ready ({devInfo}), local ports {localMjpeg}/{localApi}/{localH264}", ports);
    }

    public async Task RemoveForwardAsync()
    {
        if (_forwardedLocalPorts.Count == 0) return;
        var toRemove = _forwardedLocalPorts.ToArray();
        _forwardedLocalPorts.Clear();
        foreach (var local in toRemove)
        {
            await RunAdbAsync($"forward --remove tcp:{local}", CancellationToken.None);
        }
    }

    private static int PickFreeLocalPort(int preferred, int exclude = -1, int exclude2 = -1)
    {
        if (preferred != exclude && preferred != exclude2 && IsLocalPortFree(preferred))
            return preferred;

        for (var attempt = 0; attempt < 16; attempt++)
        {
            using var listener = new TcpListener(IPAddress.Loopback, 0);
            listener.Start();
            var port = ((IPEndPoint)listener.LocalEndpoint).Port;
            listener.Stop();
            if (port != exclude && port != exclude2)
                return port;
        }
        return preferred;
    }

    private static bool IsLocalPortFree(int port)
    {
        try
        {
            using var listener = new TcpListener(IPAddress.Loopback, port);
            listener.Start();
            listener.Stop();
            return true;
        }
        catch
        {
            return false;
        }
    }

    public async Task<(bool Ok, string Message)> CheckDeviceAsync(CancellationToken ct = default)
    {
        var (code, stdout, stderr) = await RunAdbAsync("devices", ct);
        if (code != 0)
            return (false, string.IsNullOrWhiteSpace(stderr) ? $"adb exited with code {code}" : stderr);

        var ready = new List<string>();
        var other = new List<string>();
        foreach (var raw in stdout.Split('\n', StringSplitOptions.RemoveEmptyEntries))
        {
            var line = raw.Trim();
            if (line.Length == 0 || line.StartsWith("List of devices") || line.StartsWith("*"))
                continue;
            var parts = line.Split((char[]?)null, StringSplitOptions.RemoveEmptyEntries);
            if (parts.Length < 2) continue;
            if (parts[1] == "device") ready.Add(parts[0]);
            else other.Add($"{parts[0]} ({parts[1]})");
        }

        if (ready.Count > 0) return (true, ready[0]);
        if (other.Count > 0) return (false, $"Device not ready: {string.Join(", ", other)}");
        return (false, "No USB Android device detected");
    }

    private static async Task<(int ExitCode, string StdOut, string StdErr)> RunAdbAsync(string args, CancellationToken ct)
    {
        try
        {
            using var proc = new Process
            {
                StartInfo = new ProcessStartInfo
                {
                    FileName = ResolveAdbPath(),
                    Arguments = args,
                    UseShellExecute = false,
                    CreateNoWindow = true,
                    RedirectStandardOutput = true,
                    RedirectStandardError = true
                }
            };
            proc.Start();
            var outTask = proc.StandardOutput.ReadToEndAsync(ct);
            var errTask = proc.StandardError.ReadToEndAsync(ct);
            await proc.WaitForExitAsync(ct);
            return (proc.ExitCode, (await outTask).Trim(), (await errTask).Trim());
        }
        catch (Exception ex)
        {
            return (-1, "", $"adb error: {ex.Message}");
        }
    }
}
