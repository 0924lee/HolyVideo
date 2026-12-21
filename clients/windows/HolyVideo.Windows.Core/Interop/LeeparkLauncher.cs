using System.Diagnostics;
using System.ComponentModel;
using System.Runtime.InteropServices;

namespace HolyVideo.Windows.Core.Interop;

/// <summary>LeePark 可执行文件检测/启动结果。</summary>
public sealed record LeeparkResolution(bool Found, string? ExecutablePath, string Message);

public interface ILeeparkLauncher
{
    LeeparkResolution Resolve(string? configuredPath, string? baseDirectory = null);
    LeeparkResolution Launch(string? configuredPath, string? baseDirectory = null, string? sharedDataDirectory = null);
}

/// <summary>
/// 检测并启动独立构建的 Flutter Windows 版 LeePark（leepark）可执行文件。
/// 不修改 leepark/ 原目录，也不依赖其源码位置。
/// </summary>
public sealed class LeeparkLauncher : ILeeparkLauncher
{
    /// <summary>宿主传给 LeePark 子进程的共享数据目录环境变量。</summary>
    public const string SharedDataDirectoryEnvironmentVariable = "HV_LEEPARK_DATA_DIR";

    private const int SwRestore = 9;

    private static readonly string[] CandidateNames =
    {
        "leepark.exe",
        "LeePark.exe",
        "Lee_park.exe",
        "Park.App.exe",
    };

    private static readonly string[] CandidateSubdirectories =
    {
        "leepark",
        "LeePark",
        "Park.App",
    };

    private readonly Func<string, bool> _fileExists;
    private readonly Action<ProcessStartInfo> _startProcess;
    private readonly Func<string, bool> _tryActivateExisting;

    public LeeparkLauncher(
        Func<string, bool>? fileExists = null,
        Action<ProcessStartInfo>? startProcess = null,
        Func<string, bool>? tryActivateExisting = null)
    {
        _fileExists = fileExists ?? File.Exists;
        _startProcess = startProcess ?? (info => Process.Start(info));
        _tryActivateExisting = tryActivateExisting ?? TryActivateExistingProcess;
    }

    public LeeparkResolution Resolve(string? configuredPath, string? baseDirectory = null)
    {
        var baseDir = string.IsNullOrWhiteSpace(baseDirectory) ? AppContext.BaseDirectory : baseDirectory!;
        var candidates = new List<string>();

        if (!string.IsNullOrWhiteSpace(configuredPath))
        {
            var expanded = Environment.ExpandEnvironmentVariables(configuredPath!.Trim().Trim('"'));
            if (!string.IsNullOrWhiteSpace(expanded))
            {
                if (Directory.Exists(expanded))
                {
                    AddCandidates(candidates, expanded);
                }
                else
                {
                    candidates.Add(expanded);
                }
            }
        }

        if (!string.IsNullOrWhiteSpace(baseDir))
        {
            AddCandidates(candidates, baseDir);
            foreach (var sub in CandidateSubdirectories)
            {
                AddCandidates(candidates, Path.Combine(baseDir, sub));
            }
        }

        foreach (var candidate in candidates)
        {
            string fullPath;
            try
            {
                fullPath = Path.GetFullPath(candidate);
            }
            catch
            {
                continue;
            }

            if (_fileExists(fullPath))
            {
                return new LeeparkResolution(true, fullPath, $"已找到 LeePark：{fullPath}");
            }
        }

        return new LeeparkResolution(
            false,
            null,
            "未找到 LeePark 可执行文件。请确认随包 leepark/leepark.exe 存在，或在设置页填写 exe 完整路径。本程序不会修改 leepark/ 源码目录。");
    }

    public LeeparkResolution Launch(string? configuredPath, string? baseDirectory = null, string? sharedDataDirectory = null)
    {
        var resolved = Resolve(configuredPath, baseDirectory);
        if (!resolved.Found || string.IsNullOrWhiteSpace(resolved.ExecutablePath))
        {
            return resolved;
        }

        var executablePath = resolved.ExecutablePath!;
        try
        {
            if (_tryActivateExisting(executablePath))
            {
                return new LeeparkResolution(
                    true,
                    executablePath,
                    $"已激活正在运行的 LeePark 窗口：{executablePath}");
            }

            var sharedDirectory = NormalizeDirectory(sharedDataDirectory);
            var info = new ProcessStartInfo
            {
                FileName = executablePath,
                WorkingDirectory = Path.GetDirectoryName(executablePath) ?? AppContext.BaseDirectory,
                // 需要写入 HV_LEEPARK_DATA_DIR 环境变量，UseShellExecute 必须为 false。
                UseShellExecute = false,
            };
            if (sharedDirectory is not null)
            {
                Directory.CreateDirectory(sharedDirectory);
                info.Environment[SharedDataDirectoryEnvironmentVariable] = sharedDirectory;
            }

            _startProcess(info);
            var message = sharedDirectory is null
                ? $"已启动 LeePark：{executablePath}"
                : $"已启动 LeePark：{executablePath}（共享数据目录：{sharedDirectory}）";
            return new LeeparkResolution(true, executablePath, message);
        }
        catch (Exception error) when (
            error is Win32Exception or InvalidOperationException or IOException
                or UnauthorizedAccessException or NotSupportedException or ArgumentException)
        {
            return new LeeparkResolution(false, executablePath, $"启动 LeePark 失败：{error.Message}");
        }
    }

    private static string? NormalizeDirectory(string? directory)
    {
        if (string.IsNullOrWhiteSpace(directory))
        {
            return null;
        }

        try
        {
            var expanded = Environment.ExpandEnvironmentVariables(directory.Trim().Trim('"'));
            return string.IsNullOrWhiteSpace(expanded) ? null : Path.GetFullPath(expanded);
        }
        catch
        {
            return null;
        }
    }

    private static void AddCandidates(List<string> candidates, string directory)
    {
        foreach (var name in CandidateNames)
        {
            candidates.Add(Path.Combine(directory, name));
        }
    }

    private static bool TryActivateExistingProcess(string executablePath)
    {
        try
        {
            var expectedPath = Path.GetFullPath(executablePath);
            var processName = Path.GetFileNameWithoutExtension(expectedPath);
            if (string.IsNullOrWhiteSpace(processName))
            {
                return false;
            }

            foreach (var process in Process.GetProcessesByName(processName))
            {
                using (process)
                {
                    var handle = process.MainWindowHandle;
                    if (handle == IntPtr.Zero)
                    {
                        continue;
                    }

                    try
                    {
                        var modulePath = process.MainModule?.FileName;
                        if (!string.IsNullOrWhiteSpace(modulePath) &&
                            !string.Equals(
                                Path.GetFullPath(modulePath),
                                expectedPath,
                                StringComparison.OrdinalIgnoreCase))
                        {
                            continue;
                        }
                    }
                    catch
                    {
                        // 无法读取进程路径时仅按进程名与主窗口判断。
                    }

                    ShowWindow(handle, SwRestore);
                    SetForegroundWindow(handle);
                    return true;
                }
            }
        }
        catch
        {
            // 枚举进程失败时继续走正常启动流程。
        }

        return false;
    }

    [DllImport("user32.dll")]
    private static extern bool ShowWindow(IntPtr hWnd, int nCmdShow);

    [DllImport("user32.dll")]
    private static extern bool SetForegroundWindow(IntPtr hWnd);
}
