using System.Text;

namespace HolyVideo.Windows.Core.Logging;

public interface IAppLogger
{
    string LogDirectory { get; }
    string LogFilePath { get; }
    void Info(string message);
    void Warn(string message);
    void Error(string message, Exception? exception = null);

    /// <summary>读取最近的日志文本，供设置页导出。</summary>
    string ReadLogTail(int maxChars = 200_000);
}

/// <summary>
/// 写入 %LOCALAPPDATA%\HolyVideo\logs 的简单文件日志。绝不记录 Cookie、密码或令牌。
/// 所有 IO 失败都被吞掉，避免日志影响主流程。
/// </summary>
public sealed class FileLogger : IAppLogger
{
    private readonly object _gate = new();
    private readonly string _prefix;

    public string LogDirectory { get; }

    public string LogFilePath
    {
        get
        {
            var file = Path.Combine(LogDirectory, $"{_prefix}-{DateTime.Now:yyyyMMdd}.log");
            return file;
        }
    }

    public FileLogger(string? logDirectory = null, string prefix = "holyvideo")
    {
        LogDirectory = string.IsNullOrWhiteSpace(logDirectory)
            ? Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "HolyVideo", "logs")
            : logDirectory!;
        _prefix = string.IsNullOrWhiteSpace(prefix) ? "holyvideo" : prefix;
        try
        {
            Directory.CreateDirectory(LogDirectory);
        }
        catch
        {
            // 延迟到写入时再尝试，失败也不抛。
        }
    }

    public void Info(string message) => Write("INFO", message, null);

    public void Warn(string message) => Write("WARN", message, null);

    public void Error(string message, Exception? exception = null) => Write("ERROR", message, exception);

    private void Write(string level, string message, Exception? exception)
    {
        var line = new StringBuilder()
            .Append('[').Append(DateTime.Now.ToString("yyyy-MM-dd HH:mm:ss.fff")).Append("] [")
            .Append(level).Append("] ")
            .Append(message);
        if (exception is not null)
        {
            line.Append(" | ").Append(exception.GetType().Name).Append(": ").Append(exception.Message);
        }

        line.AppendLine();

        try
        {
            lock (_gate)
            {
                Directory.CreateDirectory(LogDirectory);
                File.AppendAllText(LogFilePath, line.ToString(), new UTF8Encoding(false));
            }
        }
        catch
        {
            // 忽略日志文件错误。
        }
    }

    public string ReadLogTail(int maxChars = 200_000)
    {
        try
        {
            if (!Directory.Exists(LogDirectory))
            {
                return string.Empty;
            }

            var files = Directory.GetFiles(LogDirectory, $"{_prefix}-*.log")
                .OrderByDescending(File.GetLastWriteTimeUtc)
                .Take(3)
                .Reverse()
                .ToArray();
            var builder = new StringBuilder();
            foreach (var file in files)
            {
                try
                {
                    builder.AppendLine($"===== {Path.GetFileName(file)} =====");
                    builder.Append(File.ReadAllText(file, Encoding.UTF8));
                }
                catch
                {
                    // 跳过不可读文件。
                }
            }

            var text = builder.ToString();
            if (text.Length > maxChars)
            {
                text = text[^maxChars..];
            }

            return text;
        }
        catch
        {
            return string.Empty;
        }
    }
}
