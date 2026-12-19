using System.Diagnostics;
using System.IO;

namespace NosWebcamManager.Services;

public sealed class NvidiaControllerService
{
    private static readonly string[] ProcessNames = { "NVIDIA Broadcast", "NVIDIA Broadcast UI" };

    public bool IsRunning()
    {
        foreach (var name in ProcessNames)
        {
            if (Process.GetProcessesByName(name).Length > 0)
                return true;
        }
        return false;
    }

    public (bool Ok, string Message) Start(string exePath)
    {
        if (string.IsNullOrWhiteSpace(exePath) || !File.Exists(exePath))
            return (false, $"NVIDIA Broadcast not found at: {exePath}");

        if (IsRunning())
            return (true, "NVIDIA Broadcast is already running");

        try
        {
            Process.Start(new ProcessStartInfo
            {
                FileName = exePath,
                WorkingDirectory = Path.GetDirectoryName(exePath) ?? "",
                UseShellExecute = true
            });
            return (true, "NVIDIA Broadcast launched");
        }
        catch (Exception ex)
        {
            return (false, $"Failed to start NVIDIA Broadcast: {ex.Message}");
        }
    }

    public (bool Ok, string Message) Stop()
    {
        var killed = false;
        foreach (var name in ProcessNames)
        {
            foreach (var proc in Process.GetProcessesByName(name))
            {
                try
                {
                    proc.Kill(entireProcessTree: true);
                    proc.WaitForExit(2000);
                    killed = true;
                }
                catch
                {
                    // Fallback to taskkill below
                }
                finally
                {
                    proc.Dispose();
                }
            }
        }

        if (!killed && IsRunning())
        {
            foreach (var img in new[] { "NVIDIA Broadcast.exe", "NVIDIA Broadcast UI.exe" })
            {
                try
                {
                    using var p = Process.Start(new ProcessStartInfo
                    {
                        FileName = "taskkill",
                        Arguments = $"/F /IM \"{img}\" /T",
                        UseShellExecute = false,
                        CreateNoWindow = true
                    });
                    p?.WaitForExit(3000);
                    if (p?.ExitCode == 0) killed = true;
                }
                catch { }
            }
        }

        return (true, killed ? "NVIDIA Broadcast terminated (GPU/VRAM freed)" : "NVIDIA Broadcast is not running");
    }
}
