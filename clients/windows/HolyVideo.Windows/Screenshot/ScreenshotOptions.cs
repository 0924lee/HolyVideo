namespace HolyVideo.Windows.Screenshot;

internal static class ScreenshotOptions
{
    private const string Flag = "--screenshot-dir";

    /// <summary>
    /// 解析命令行参数 <c>--screenshot-dir &lt;dir&gt;</c>（同时兼容 <c>--screenshot-dir=&lt;dir&gt;</c>）。
    /// 未提供该参数时返回 null，应用保持正常启动行为。
    /// </summary>
    public static string? GetScreenshotDirectory(string[] args)
    {
        for (var index = 1; index < args.Length; index++)
        {
            var argument = args[index] ?? string.Empty;
            if (string.Equals(argument, Flag, StringComparison.OrdinalIgnoreCase))
            {
                if (index + 1 < args.Length && !string.IsNullOrWhiteSpace(args[index + 1]))
                {
                    return args[index + 1].Trim().Trim('"');
                }
                return null;
            }

            if (argument.StartsWith(Flag + "=", StringComparison.OrdinalIgnoreCase))
            {
                var value = argument.Substring(Flag.Length + 1).Trim().Trim('"');
                return string.IsNullOrWhiteSpace(value) ? null : value;
            }
        }

        return null;
    }
}
