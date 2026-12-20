using System.Diagnostics;
using System.Globalization;
using System.Runtime.InteropServices;
using System.Text;
using Microsoft.UI.Windowing;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Media.Imaging;
using Windows.Graphics;
using Windows.Graphics.Imaging;
using Windows.Storage.Streams;

namespace HolyVideo.Windows.Screenshot;

/// <summary>
/// 自动化 UI 截图模式：依次切换主要导航页，用 RenderTargetBitmap 渲染为 PNG，
/// 记录像素统计与诊断日志，完成后自动退出。带单页超时与整体超时保护。
/// </summary>
internal static class ScreenshotCoordinator
{
    private static readonly (string Tag, string FileName)[] Pages =
    {
        ("catalog", "01-catalog.png"),
        ("favorites", "02-favorites.png"),
        ("history", "03-history.png"),
        ("xcollect", "04-xcollect.png"),
        ("pikpak", "05-pikpak.png"),
        ("telegram", "06-telegram.png"),
        ("plugin", "07-plugin.png"),
        ("settings", "08-settings.png"),
        ("leepark", "09-leepark.png"),
    };

    private const int PageStabilizeMs = 3000;
    private const int PerPageTimeoutMs = 15000;
    private const int OverallTimeoutMs = 150000;
    private const int ExitOk = 0;
    private const int ExitInitFailed = 1;
    private const int ExitTimeout = 2;
    private const int ExitCaptureFailed = 3;
    private const int ExitAllBlank = 4;
    private const int ExitSomeBlank = 5;

    public static void Start(MainWindow window, string directory)
    {
        _ = RunAsync(window, directory);
    }

    private static async Task RunAsync(MainWindow window, string directory)
    {
        string outputDirectory;
        string logPath;
        ScreenshotLog log;
        try
        {
            outputDirectory = Path.GetFullPath(directory);
            Directory.CreateDirectory(outputDirectory);
            logPath = Path.Combine(outputDirectory, "screenshot.log");
            File.WriteAllText(logPath, string.Empty, new UTF8Encoding(false));
            log = new ScreenshotLog(logPath);
        }
        catch (Exception exception)
        {
            try
            {
                Console.Error.WriteLine("[screenshot] 无法初始化截图目录：" + exception);
                Console.Error.Flush();
            }
            catch
            {
                // 忽略标准错误输出失败。
            }

            Environment.Exit(ExitInitFailed);
            return;
        }

        var watchdog = new Thread(() =>
        {
            Thread.Sleep(OverallTimeoutMs);
            log.Write($"[TIMEOUT] 整体截图超时（{OverallTimeoutMs} ms），强制退出。");
            WriteStatusFile(
                outputDirectory,
                "status=TIMEOUT",
                "exitCode=" + ExitTimeout.ToString(CultureInfo.InvariantCulture));
            Environment.Exit(ExitTimeout);
        })
        {
            IsBackground = true,
            Name = "HolyVideoScreenshotWatchdog",
        };
        watchdog.Start();

        var exitCode = ExitCaptureFailed;
        try
        {
            WriteEnvironmentDiagnostics(window, log);
            AdjustWindowForScreenshot(window, log);
            exitCode = await CaptureAllPagesAsync(window, outputDirectory, log);
        }
        catch (Exception exception)
        {
            log.Write("[ERROR] 截图流程异常：" + exception);
            exitCode = ExitCaptureFailed;
        }

        try
        {
            log.Write($"[DONE] exitCode={exitCode}");
            WriteStatusFile(
                outputDirectory,
                "status=" + ExitStatusName(exitCode),
                "exitCode=" + exitCode.ToString(CultureInfo.InvariantCulture));
        }
        catch
        {
            // 忽略状态文件写入失败。
        }

        Environment.Exit(exitCode);
    }

    private static void WriteEnvironmentDiagnostics(MainWindow window, ScreenshotLog log)
    {
        log.Write(
            $"[ENV] pid={Environment.ProcessId} sessionId={Process.GetCurrentProcess().SessionId} " +
            $"userInteractive={Environment.UserInteractive} os={RuntimeInformation.OSDescription} " +
            $"runtime={RuntimeInformation.FrameworkDescription}");
        log.Write($"[ENV] baseDirectory={AppContext.BaseDirectory} currentDirectory={Environment.CurrentDirectory}");
        log.Write($"[ENV] runtimeReady={App.Runtime.IsReady} initError={App.Runtime.InitializationError ?? "<none>"}");

        try
        {
            var hwnd = WinRT.Interop.WindowNative.GetWindowHandle(window);
            var appWindow = window.AppWindow;
            var displayArea = DisplayArea.GetFromWindowId(appWindow.Id, DisplayAreaFallback.Primary);
            var workArea = displayArea.WorkArea;
            log.Write(
                $"[ENV] hwnd=0x{hwnd.ToInt64():X} appWindowId={appWindow.Id.Value} " +
                $"windowSize={appWindow.Size.Width}x{appWindow.Size.Height} " +
                $"workArea={workArea.Width}x{workArea.Height}@{workArea.X},{workArea.Y}");
        }
        catch (Exception exception)
        {
            log.Write("[ENV] 读取窗口/显示信息失败：" + exception.Message);
        }
    }

    private static void AdjustWindowForScreenshot(MainWindow window, ScreenshotLog log)
    {
        try
        {
            var appWindow = window.AppWindow;
            var displayArea = DisplayArea.GetFromWindowId(appWindow.Id, DisplayAreaFallback.Primary);
            var workArea = displayArea.WorkArea;
            var width = workArea.Width > 80 ? Math.Min(1280, workArea.Width - 40) : 1280;
            var height = workArea.Height > 80 ? Math.Min(800, workArea.Height - 40) : 800;
            var x = workArea.Width > 80 ? workArea.X + 20 : 0;
            var y = workArea.Height > 80 ? workArea.Y + 20 : 0;
            appWindow.MoveAndResize(new RectInt32(x, y, width, height));
            log.Write($"[ENV] 截图窗口已调整为 {width}x{height} @ {x},{y}");
        }
        catch (Exception exception)
        {
            log.Write("[ENV] 调整窗口位置/尺寸失败，使用默认布局：" + exception.Message);
        }
    }

    private static async Task<int> CaptureAllPagesAsync(MainWindow window, string directory, ScreenshotLog log)
    {
        if (window.Content is not FrameworkElement root)
        {
            log.Write("[ERROR] 主窗口 Content 不是 FrameworkElement，无法渲染。");
            return ExitCaptureFailed;
        }

        try
        {
            if (!root.IsLoaded)
            {
                var loaded = new TaskCompletionSource<bool>(TaskCreationOptions.RunContinuationsAsynchronously);
                RoutedEventHandler? handler = null;
                handler = (_, _) =>
                {
                    root.Loaded -= handler;
                    loaded.TrySetResult(true);
                };
                root.Loaded += handler;
                await Task.WhenAny(loaded.Task, Task.Delay(5000));
            }
        }
        catch (Exception exception)
        {
            log.Write("[WARN] 等待主窗口加载失败：" + exception.Message);
        }

        // 给首帧渲染、主题应用和首屏异步加载留出稳定时间。
        await Task.Delay(1800);

        var saved = 0;
        var blank = 0;
        var failed = 0;

        foreach (var (tag, fileName) in Pages)
        {
            var stopwatch = Stopwatch.StartNew();
            log.Write($"[PAGE] {tag} 开始，目标文件 {fileName}");
            try
            {
                window.NavigateForScreenshot(tag);
                await Task.Delay(PageStabilizeMs);

                var outputPath = Path.Combine(directory, fileName);
                var captureTask = CaptureAndSaveAsync(root, outputPath, tag, log);
                var completed = await Task.WhenAny(captureTask, Task.Delay(PerPageTimeoutMs));
                if (completed != captureTask)
                {
                    log.Write($"[TIMEOUT] 页面 {tag} 渲染/保存超过 {PerPageTimeoutMs} ms，终止流程。");
                    return ExitTimeout;
                }

                var result = await captureTask;
                log.Write($"[PAGE] {tag} 结束，用时 {stopwatch.ElapsedMilliseconds} ms，{result.Summary}");
                if (!result.Saved)
                {
                    failed++;
                }
                else
                {
                    saved++;
                    if (result.Blank)
                    {
                        blank++;
                    }
                }
            }
            catch (Exception exception)
            {
                failed++;
                log.Write($"[ERROR] 页面 {tag} 截图异常：{exception}");
            }
        }

        log.Write($"[SUMMARY] total={Pages.Length} saved={saved} blank={blank} failed={failed}");
        if (saved == 0 || failed > 0)
        {
            return ExitCaptureFailed;
        }

        if (blank == saved)
        {
            log.Write("[WARN] 全部截图均判定为空白/全黑，返回状态 ALL_BLANK。");
            return ExitAllBlank;
        }

        if (blank > 0)
        {
            log.Write($"[WARN] 有 {blank} 张截图判定为空白/全黑，返回状态 SOME_BLANK。");
            return ExitSomeBlank;
        }

        return ExitOk;
    }

    private static async Task<CaptureResult> CaptureAndSaveAsync(
        FrameworkElement root,
        string outputPath,
        string tag,
        ScreenshotLog log)
    {
        if (root.ActualWidth <= 0 || root.ActualHeight <= 0)
        {
            return new CaptureResult(false, true, $"根元素尺寸无效 {root.ActualWidth:F0}x{root.ActualHeight:F0}");
        }

        var bitmap = new RenderTargetBitmap();
        await bitmap.RenderAsync(root);
        var width = bitmap.PixelWidth;
        var height = bitmap.PixelHeight;
        if (width <= 0 || height <= 0)
        {
            return new CaptureResult(false, true, $"RenderTargetBitmap 像素尺寸为空 {width}x{height}");
        }

        var buffer = await bitmap.GetPixelsAsync();
        var pixels = new byte[(int)buffer.Length];
        using (var reader = DataReader.FromBuffer(buffer))
        {
            reader.ReadBytes(pixels);
        }

        var stats = AnalyzePixels(pixels, width, height);
        log.Write($"[PIXELS] {tag} {stats.ToLogString()}");

        var png = await EncodePngAsync(pixels, width, height);
        await File.WriteAllBytesAsync(outputPath, png);
        var size = new FileInfo(outputPath).Length;
        return new CaptureResult(
            true,
            stats.Blank,
            $"png={outputPath} bytes={size} pixel={width}x{height} blank={stats.Blank}");
    }

    private static async Task<byte[]> EncodePngAsync(byte[] pixels, int width, int height)
    {
        var stream = new InMemoryRandomAccessStream();
        try
        {
            var encoder = await BitmapEncoder.CreateAsync(BitmapEncoder.PngEncoderId, stream);
            encoder.SetPixelData(
                BitmapPixelFormat.Bgra8,
                BitmapAlphaMode.Premultiplied,
                (uint)width,
                (uint)height,
                96.0,
                96.0,
                pixels);
            await encoder.FlushAsync();

            stream.Seek(0);
            var size = (int)stream.Size;
            if (size <= 0)
            {
                throw new InvalidOperationException("PNG 编码结果为空。");
            }

            var bytes = new byte[size];
            using (var reader = new DataReader(stream.GetInputStreamAt(0)))
            {
                await reader.LoadAsync((uint)size);
                reader.ReadBytes(bytes);
            }

            return bytes;
        }
        finally
        {
            stream.Dispose();
        }
    }

    private static PixelStats AnalyzePixels(byte[] pixels, int width, int height)
    {
        var total = width * height;
        var sampled = 0;
        var black = 0;
        var transparent = 0;
        long luminanceSum = 0;
        var counts = new Dictionary<uint, int>();

        if (total > 0 && pixels.Length >= total * 4)
        {
            var step = Math.Max(1, total / 20000);
            for (var index = 0; index < total; index += step)
            {
                var offset = index * 4;
                var blue = pixels[offset];
                var green = pixels[offset + 1];
                var red = pixels[offset + 2];
                var alpha = pixels[offset + 3];
                sampled++;

                if (alpha == 0)
                {
                    transparent++;
                }

                if (red < 8 && green < 8 && blue < 8)
                {
                    black++;
                }

                luminanceSum += (299 * red + 587 * green + 114 * blue) / 1000;
                var key = ((uint)alpha << 24) | ((uint)red << 16) | ((uint)green << 8) | blue;
                counts[key] = counts.TryGetValue(key, out var count) ? count + 1 : 1;
            }
        }

        var uniqueColors = counts.Count;
        var dominantCount = 0;
        uint dominantColor = 0;
        foreach (var pair in counts)
        {
            if (pair.Value > dominantCount)
            {
                dominantCount = pair.Value;
                dominantColor = pair.Key;
            }
        }

        var denominator = Math.Max(1, sampled);
        var dominantRatio = dominantCount / (double)denominator;
        var nonDominantRatio = 1.0 - dominantRatio;
        var blackRatio = black / (double)denominator;
        var transparentRatio = transparent / (double)denominator;
        var averageLuminance = luminanceSum / (double)denominator;
        var blank = sampled == 0
            || uniqueColors <= 1
            || nonDominantRatio < 0.001
            || blackRatio > 0.999
            || transparentRatio > 0.999;

        return new PixelStats
        {
            Width = width,
            Height = height,
            Sampled = sampled,
            UniqueColors = uniqueColors,
            DominantColor = dominantColor,
            DominantRatio = dominantRatio,
            NonDominantRatio = nonDominantRatio,
            BlackRatio = blackRatio,
            TransparentRatio = transparentRatio,
            AverageLuminance = averageLuminance,
            Blank = blank,
        };
    }

    private static string ExitStatusName(int exitCode)
    {
        return exitCode switch
        {
            ExitOk => "OK",
            ExitInitFailed => "INIT_FAILED",
            ExitTimeout => "TIMEOUT",
            ExitCaptureFailed => "CAPTURE_FAILED",
            ExitAllBlank => "ALL_BLANK",
            ExitSomeBlank => "SOME_BLANK",
            _ => "UNKNOWN",
        };
    }

    private static void WriteStatusFile(string directory, params string[] lines)
    {
        try
        {
            File.WriteAllLines(
                Path.Combine(directory, "screenshot-status.txt"),
                lines,
                new UTF8Encoding(false));
        }
        catch
        {
            // 忽略状态文件写入失败。
        }
    }

    private sealed class PixelStats
    {
        public int Width { get; init; }
        public int Height { get; init; }
        public int Sampled { get; init; }
        public int UniqueColors { get; init; }
        public uint DominantColor { get; init; }
        public double DominantRatio { get; init; }
        public double NonDominantRatio { get; init; }
        public double BlackRatio { get; init; }
        public double TransparentRatio { get; init; }
        public double AverageLuminance { get; init; }
        public bool Blank { get; init; }

        public string ToLogString()
        {
            var dominantHex = "#" + DominantColor.ToString("X8", CultureInfo.InvariantCulture);
            var dominantPercent = (DominantRatio * 100.0).ToString("F2", CultureInfo.InvariantCulture);
            var nonDominantPercent = (NonDominantRatio * 100.0).ToString("F2", CultureInfo.InvariantCulture);
            var blackPercent = (BlackRatio * 100.0).ToString("F2", CultureInfo.InvariantCulture);
            var transparentPercent = (TransparentRatio * 100.0).ToString("F2", CultureInfo.InvariantCulture);
            var averageLuminance = AverageLuminance.ToString("F2", CultureInfo.InvariantCulture);
            return $"size={Width}x{Height} sampled={Sampled} uniqueColors={UniqueColors} " +
                   $"dominant={dominantHex} dominantColorRatio={dominantPercent}% " +
                   $"nonBackgroundRatio={nonDominantPercent}% blackRatio={blackPercent}% " +
                   $"transparentRatio={transparentPercent}% avgLuminance={averageLuminance} blank={Blank}";
        }
    }

    private readonly record struct CaptureResult(bool Saved, bool Blank, string Summary);

    private sealed class ScreenshotLog
    {
        private readonly string _path;
        private readonly object _gate = new();

        public ScreenshotLog(string path)
        {
            _path = path;
        }

        public void Write(string message)
        {
            var line = DateTimeOffset.Now.ToString("yyyy-MM-dd HH:mm:ss.fff zzz", CultureInfo.InvariantCulture)
                + " " + message;
            lock (_gate)
            {
                try
                {
                    File.AppendAllText(_path, line + Environment.NewLine, new UTF8Encoding(false));
                }
                catch
                {
                    // 忽略文件日志写入失败。
                }

                try
                {
                    Console.WriteLine(line);
                    Console.Out.Flush();
                }
                catch
                {
                    // 无控制台时忽略 stdout 输出失败。
                }

                try
                {
                    Debug.WriteLine(line);
                }
                catch
                {
                    // 忽略调试输出失败。
                }
            }
        }
    }
}
