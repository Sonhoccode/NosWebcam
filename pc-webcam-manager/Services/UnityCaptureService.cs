using System.Diagnostics;
using System.IO;
using System.IO.MemoryMappedFiles;
using System.Runtime.InteropServices;
using Microsoft.Win32;
using OpenCvSharp;

namespace NosWebcamManager.Services;

/// <summary>
/// Pushes frames directly into UnityCaptureFilter64.dll via Windows Shared Memory (no OBS required).
/// Compatible with schellingb/UnityCapture CaptureDevice 0 ("Unity Video Capture").
/// </summary>
public sealed class UnityCaptureService : IDisposable
{
    private const string CaptureDevice0Clsid = @"{5C2CD55C-92AD-4999-8666-912BD3E70010}";
    private const int HeaderSize = 32;
    private const int MaxSharedImageSize = 0x3f48000; // 3840 * 2160 * 8 (MAX_SHARED_IMAGE_SIZE in UnityCapture)
    private const int TotalSharedMemBytes = HeaderSize + MaxSharedImageSize + 4; // 0x3f48024

    public static string GetBundledDriverPath()
        => Path.Combine(AppContext.BaseDirectory, "drivers", "UnityCaptureFilter64.dll");

    public static bool IsDriverRegistered()
    {
        try
        {
            using var key = Registry.ClassesRoot.OpenSubKey($@"CLSID\{CaptureDevice0Clsid}\InprocServer32");
            var path = key?.GetValue(null) as string;
            return !string.IsNullOrWhiteSpace(path) && File.Exists(path);
        }
        catch
        {
            return false;
        }
    }

    public static (bool Ok, string Message) RegisterBundledDriver()
    {
        var dll = GetBundledDriverPath();
        if (!File.Exists(dll))
            return (false, $"Driver file not found: {dll}");

        try
        {
            using var proc = Process.Start(new ProcessStartInfo
            {
                FileName = "regsvr32.exe",
                Arguments = $"/s \"{dll}\"",
                UseShellExecute = true,
                Verb = "runas"
            });
            proc?.WaitForExit(15000);
            if (IsDriverRegistered())
                return (true, "Unity Video Capture driver registered");
            return (false, $"regsvr32 exited with code {proc?.ExitCode}");
        }
        catch (Exception ex)
        {
            return (false, $"Driver registration canceled or failed: {ex.Message}");
        }
    }

    [StructLayout(LayoutKind.Sequential, Pack = 1)]
    private struct SharedMemHeader
    {
        public uint MaxSize;
        public int Width;
        public int Height;
        public int Stride;
        public int Format;     // 0 = FORMAT_UINT8 (RGBA)
        public int ResizeMode; // 1 = LinearResize
        public int MirrorMode; // 0 = Disabled (mirroring handled on PC frame)
        public int Timeout;    // ms
    }

    private readonly object _lock = new();
    private readonly int _deviceIndex;
    private Mutex? _mutex;
    private EventWaitHandle? _wantEvent;
    private EventWaitHandle? _sentEvent;
    private MemoryMappedFile? _mmf;
    private MemoryMappedViewAccessor? _accessor;
    private int _mappedCapacity;
    private byte[] _rgbaScratch = Array.Empty<byte>();

    public bool IsActive { get; private set; }
    public string LastError { get; private set; } = "";

    public UnityCaptureService(int deviceIndex = 0)
    {
        _deviceIndex = deviceIndex;
    }

    public bool SendFrame(Mat bgrFrame)
    {
        if (bgrFrame.Empty()) return false;
        var w = bgrFrame.Width;
        var h = bgrFrame.Height;
        var pixelBytes = w * h * 4;
        var requiredSize = HeaderSize + pixelBytes;

        lock (_lock)
        {
            if (!EnsureMapped(requiredSize))
                return false;

            if (_rgbaScratch.Length < pixelBytes)
                _rgbaScratch = new byte[pixelBytes];

            // UnityCapture DirectShow filter expects bottom-up RGBA8888
            using var flipped = new Mat();
            using var rgba = new Mat();
            Cv2.Flip(bgrFrame, flipped, FlipMode.X);
            Cv2.CvtColor(flipped, rgba, ColorConversionCodes.BGR2RGBA);
            Marshal.Copy(rgba.Data, _rgbaScratch, 0, pixelBytes);

            var locked = false;
            try
            {
                locked = _mutex!.WaitOne(15);
                if (!locked) return false;

                var header = new SharedMemHeader
                {
                    MaxSize = (uint)MaxSharedImageSize,
                    Width = w,
                    Height = h,
                    Stride = w,
                    Format = 0,
                    ResizeMode = 1,
                    MirrorMode = 0,
                    Timeout = 1000
                };
                _accessor!.Write(0, ref header);
                _accessor.WriteArray(HeaderSize, _rgbaScratch, 0, pixelBytes);
                _sentEvent!.Set();
                IsActive = true;
                LastError = "";
                return true;
            }
            catch (AbandonedMutexException)
            {
                locked = true;
                return false;
            }
            catch (Exception ex)
            {
                LastError = ex.Message;
                IsActive = false;
                return false;
            }
            finally
            {
                if (locked)
                {
                    try { _mutex?.ReleaseMutex(); } catch { }
                }
            }
        }
    }

    private bool EnsureMapped(int requiredSize)
    {
        if (_accessor != null && _mappedCapacity >= requiredSize)
            return true;

        ReleaseResources();
        try
        {
            // UnityCapture replaces the trailing '0' with '\0' for Capture Device #1 (deviceIndex == 0)
            var suffix = _deviceIndex == 0 ? string.Empty : ((char)('0' + _deviceIndex)).ToString();
            _mutex = new Mutex(false, $"UnityCapture_Mutx{suffix}");
            _wantEvent = new EventWaitHandle(false, EventResetMode.AutoReset, $"UnityCapture_Want{suffix}");
            _sentEvent = new EventWaitHandle(false, EventResetMode.AutoReset, $"UnityCapture_Sent{suffix}");

            var mapName = $"UnityCapture_Data{suffix}";
            var cap = Math.Max(TotalSharedMemBytes, requiredSize);
            try
            {
                _mmf = MemoryMappedFile.OpenExisting(mapName, MemoryMappedFileRights.ReadWrite);
                _accessor = _mmf.CreateViewAccessor(0, 0, MemoryMappedFileAccess.ReadWrite);
                _mappedCapacity = (int)Math.Min(_accessor.Capacity, int.MaxValue);
            }
            catch (FileNotFoundException)
            {
                _mmf = MemoryMappedFile.CreateOrOpen(mapName, cap, MemoryMappedFileAccess.ReadWrite);
                _accessor = _mmf.CreateViewAccessor(0, cap, MemoryMappedFileAccess.ReadWrite);
                _mappedCapacity = cap;
            }
            IsActive = true;
            return true;
        }
        catch (Exception ex)
        {
            LastError = ex.Message;
            IsActive = false;
            ReleaseResources();
            return false;
        }
    }

    public void Close()
    {
        lock (_lock)
        {
            ReleaseResources();
            IsActive = false;
        }
    }

    private void ReleaseResources()
    {
        _accessor?.Dispose(); _accessor = null;
        _mmf?.Dispose(); _mmf = null;
        _wantEvent?.Dispose(); _wantEvent = null;
        _sentEvent?.Dispose(); _sentEvent = null;
        _mutex?.Dispose(); _mutex = null;
        _mappedCapacity = 0;
    }

    public void Dispose() => Close();
}
