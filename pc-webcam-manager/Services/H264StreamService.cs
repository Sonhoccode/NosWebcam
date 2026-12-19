using System.Diagnostics;
using System.IO;
using System.Net.Sockets;
using OpenCvSharp;
using Sdcb.FFmpeg.Codecs;
using Sdcb.FFmpeg.Common;
using Sdcb.FFmpeg.Raw;
using Sdcb.FFmpeg.Swscales;
using Sdcb.FFmpeg.Utils;

namespace NosWebcamManager.Services;

public sealed class H264StreamService : IDisposable
{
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
        var recvBuf = new byte[65536];

        while (!ct.IsCancellationRequested)
        {
            onStatus($"H.264 connecting to {host}:{port}...");
            var count = 0;
            var sw = Stopwatch.StartNew();

            try
            {
                using var tcp = new TcpClient { NoDelay = true };
                using var connCts = CancellationTokenSource.CreateLinkedTokenSource(ct);
                connCts.CancelAfter(TimeSpan.FromSeconds(5));
                await tcp.ConnectAsync(host, port, connCts.Token);
                await using var netStream = tcp.GetStream();

                var codec = Codec.FindDecoderById(AVCodecID.H264);
                using var ctx = new CodecContext(codec)
                {
                    Flags = AV_CODEC_FLAG.LowDelay,
                    Flags2 = (int)AV_CODEC_FLAG2.Fast
                };
                ctx.Open(codec);

                using var parser = new CodecParserContext(AVCodecID.H264);
                using var packet = new Packet();
                using var decoded = new Frame();
                using var converter = new VideoFrameConverter();

                onStatus($"H.264 connected ({host}:{port})");

                while (!ct.IsCancellationRequested)
                {
                    using var readCts = CancellationTokenSource.CreateLinkedTokenSource(ct);
                    readCts.CancelAfter(TimeSpan.FromSeconds(5));
                    var n = await netStream.ReadAsync(recvBuf.AsMemory(0, recvBuf.Length), readCts.Token);
                    if (n <= 0) throw new IOException("stream closed by phone");

                    var offset = 0;
                    while (offset < n && !ct.IsCancellationRequested)
                    {
                        var consumed = ParsePacket(parser, ctx, recvBuf, offset, n - offset, packet);
                        offset += consumed;

                        if (packet.Data.Length <= 0) continue;

                        try
                        {
                            ctx.SendPacket(packet);
                            while (ctx.ReceiveFrame(decoded) == CodecResult.Success)
                            {
                                var w = decoded.Width;
                                var h = decoded.Height;
                                if (w <= 0 || h <= 0) continue;

                                using var bgrFrame = Frame.CreateVideo(w, h, AVPixelFormat.Bgr24);
                                converter.ConvertFrame(decoded, bgrFrame);

                                unsafe
                                {
                                    using var mat = Mat.FromPixelData(h, w, MatType.CV_8UC3, bgrFrame.Data._0, bgrFrame.Linesize[0]);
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
                        }
                        catch
                        {
                            // Wait for next IDR keyframe on corrupt packet
                        }
                        finally
                        {
                            packet.Unref();
                        }
                    }
                }
            }
            catch (OperationCanceledException) when (ct.IsCancellationRequested)
            {
                break;
            }
            catch (Exception ex)
            {
                CurrentFps = 0;
                onStatus($"H.264 reconnecting ({ex.Message})");
            }

            if (!ct.IsCancellationRequested)
            {
                try { await Task.Delay(1000, ct); } catch { break; }
            }
        }
        CurrentFps = 0;
    }

    private static unsafe int ParsePacket(CodecParserContext parser, CodecContext ctx, byte[] buf, int offset, int length, Packet packet)
    {
        byte* outBuf = null;
        int outSize = 0;
        fixed (byte* pIn = &buf[offset])
        {
            var consumed = ffmpeg.av_parser_parse2(
                (AVCodecParserContext*)parser,
                (AVCodecContext*)ctx,
                &outBuf,
                &outSize,
                pIn,
                length,
                ffmpeg.AV_NOPTS_VALUE,
                ffmpeg.AV_NOPTS_VALUE,
                0);

            if (outSize > 0 && outBuf != null)
            {
                packet.Data = new DataPointer((nint)outBuf, outSize);
            }
            return Math.Max(consumed, 1);
        }
    }

    public void Dispose() => Stop();
}
