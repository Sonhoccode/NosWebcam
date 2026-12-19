using System.Diagnostics;
using System.IO;
using System.Net.Http;
using OpenCvSharp;

namespace NosWebcamManager.Services;

public sealed class MjpegStreamService : IDisposable
{
    private const int MaxBufferBytes = 4 * 1024 * 1024;
    private readonly HttpClient _http = new() { Timeout = Timeout.InfiniteTimeSpan };
    private CancellationTokenSource? _cts;
    private Task? _worker;

    public double CurrentFps { get; private set; }

    public void Start(string host, int port, Action<Mat> onFrame, Action<string> onStatus)
    {
        Stop();
        _cts = new CancellationTokenSource();
        var ct = _cts.Token;
        _worker = Task.Run(() => RunLoopAsync(host, port, onFrame, onStatus, ct), ct);
    }

    public void Stop()
    {
        _cts?.Cancel();
        try { _worker?.Wait(1500); } catch { }
        _cts?.Dispose();
        _cts = null;
        _worker = null;
        CurrentFps = 0;
    }

    private async Task RunLoopAsync(string host, int port, Action<Mat> onFrame, Action<string> onStatus, CancellationToken ct)
    {
        var url = $"http://{host}:{port}/mjpeg";
        var readBuf = new byte[32768];

        while (!ct.IsCancellationRequested)
        {
            onStatus($"MJPEG connecting to {host}:{port}...");
            var accum = new List<byte>(262144);
            var count = 0;
            var sw = Stopwatch.StartNew();

            try
            {
                using var reqCts = CancellationTokenSource.CreateLinkedTokenSource(ct);
                reqCts.CancelAfter(TimeSpan.FromSeconds(5));
                using var resp = await _http.GetAsync(url, HttpCompletionOption.ResponseHeadersRead, reqCts.Token);
                resp.EnsureSuccessStatusCode();
                await using var stream = await resp.Content.ReadAsStreamAsync(ct);
                onStatus($"MJPEG connected ({host}:{port})");

                while (!ct.IsCancellationRequested)
                {
                    using var readCts = CancellationTokenSource.CreateLinkedTokenSource(ct);
                    readCts.CancelAfter(TimeSpan.FromSeconds(5));
                    var n = await stream.ReadAsync(readBuf.AsMemory(0, readBuf.Length), readCts.Token);
                    if (n <= 0) throw new IOException("stream closed by phone");

                    for (var i = 0; i < n; i++) accum.Add(readBuf[i]);

                    byte[]? latestJpeg = null;
                    while (TryExtractJpeg(accum, out var jpeg))
                    {
                        latestJpeg = jpeg;
                    }

                    if (latestJpeg == null) continue;
                    using var mat = Cv2.ImDecode(latestJpeg, ImreadModes.Color);
                    if (mat.Empty()) continue;

                    count++;
                    if (sw.ElapsedMilliseconds >= 1000)
                    {
                        CurrentFps = count / sw.Elapsed.TotalSeconds;
                        count = 0;
                        sw.Restart();
                    }

                    onFrame(mat);
                }
            }
            catch (OperationCanceledException) when (ct.IsCancellationRequested)
            {
                break;
            }
            catch (Exception ex)
            {
                CurrentFps = 0;
                onStatus($"MJPEG reconnecting ({ex.Message})");
            }

            if (!ct.IsCancellationRequested)
            {
                try { await Task.Delay(1000, ct); } catch { break; }
            }
        }
        CurrentFps = 0;
    }

    private static bool TryExtractJpeg(List<byte> buf, out byte[] frame)
    {
        frame = Array.Empty<byte>();
        var soi = FindMarker(buf, 0, 0xFF, 0xD8);
        if (soi < 0)
        {
            if (buf.Count > 1) buf.RemoveRange(0, buf.Count - 1);
            return false;
        }
        if (soi > 0) buf.RemoveRange(0, soi);

        var eoi = FindMarker(buf, 2, 0xFF, 0xD9);
        if (eoi < 0)
        {
            if (buf.Count > MaxBufferBytes) buf.Clear();
            return false;
        }

        var len = eoi + 2;
        frame = new byte[len];
        buf.CopyTo(0, frame, 0, len);
        buf.RemoveRange(0, len);
        return true;
    }

    private static int FindMarker(List<byte> buf, int start, byte b0, byte b1)
    {
        for (var i = start; i < buf.Count - 1; i++)
        {
            if (buf[i] == b0 && buf[i + 1] == b1) return i;
        }
        return -1;
    }

    public void Dispose()
    {
        Stop();
        _http.Dispose();
    }
}
