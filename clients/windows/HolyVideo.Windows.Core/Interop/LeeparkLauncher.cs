using System.Diagnostics;
using System.ComponentModel;

namespace HolyVideo.Windows.Core.Interop;

/// <summary>LeePark 可执行文件检测/启动结果。</summary>
public sealed record LeeparkResolution(bool Found, string? ExecutablePath, string Message);

public interface ILeeparkLauncher
{
    LeeparkResolution Resolve(string? configuredPath, string? baseDirectory = null);
    LeeparkResolution Launch(string? configuredPath, string? baseDirectory = null);
}

/// <summary>
/// 检测并启动独立构建的 Flutter Windows 版 LeePark（leepark）可执行文件。
/// 不修改 leepark/ 原目录，也不依赖其源码位置。
/// </summary>
public sealed class LeeparkLauncher : ILeeparkLauncher
{
    private static readonly string[] CandidateNames =
    {
        "leepark.exe",
        "LeePark.exe",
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

    public LeeparkLauncher(Func<string, bool>? fileExists = null, Action<ProcessStartInfo>? startProcess = null)
    {
        _fileExists = fileExists ?? File.Exists;
        _startProcess = startProcess ?? (info => Process.Start(info));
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
            "未找到 LeePark 可执行文件。请先单独构建 Flutter Windows 版 leepark，把 leepark.exe 放到本程序同目录（或 leepark 子目录），或在设置页填写 exe 完整路径。本程序不会修改 leepark/ 源码目录。");
    }

    public LeeparkResolution Launch(string? configuredPath, string? baseDirectory = null)
    {
        var resolved = Resolve(configuredPath, baseDirectory);
        if (!resolved.Found || string.IsNullOrWhiteSpace(resolved.ExecutablePath))
        {
            return resolved;
        }

        try
        {
            var info = new ProcessStartInfo
            {
                FileName = resolved.ExecutablePath,
                WorkingDirectory = Path.GetDirectoryName(resolved.ExecutablePath) ?? AppContext.BaseDirectory,
                UseShellExecute = true,
            };
            _startProcess(info);
            return new LeeparkResolution(true, resolved.ExecutablePath, $"已启动 LeePark：{resolved.ExecutablePath}");
        }
        catch (Exception error) when (error is Win32Exception or InvalidOperationException or IOException)
        {
            return new LeeparkResolution(false, resolved.ExecutablePath, $"启动 LeePark 失败：{error.Message}");
        }
    }

    private static void AddCandidates(List<string> candidates, string directory)
    {
        foreach (var name in CandidateNames)
        {
            candidates.Add(Path.Combine(directory, name));
        }
    }
}
