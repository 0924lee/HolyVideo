using HolyVideo.Windows.Core.Interop;

namespace HolyVideo.Windows.Core.Utilities;

public static class ErrorDescriber
{
    public static string Describe(Exception exception)
    {
        if (exception is HvCoreException core)
        {
            var status = core.Status.HasValue ? $"（HTTP {core.Status.Value}）" : string.Empty;
            return $"[{core.Code}] {core.Message}{status}";
        }

        if (exception is OperationCanceledException)
        {
            return "操作已取消。";
        }

        return exception.Message;
    }
}
