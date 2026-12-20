using System.Reflection;
using System.Runtime.InteropServices;

namespace HolyVideo.Windows.Core.Interop;

/// <summary>
/// hv_core.dll v1 C-ABI 的 P/Invoke 声明。
/// 所有字符串均为 UTF-8，返回的指针必须立即复制并用 hv_string_free 释放。
/// </summary>
public static class HvCoreNative
{
    public const string LibraryName = "hv_core.dll";
    public const uint ExpectedApiVersion = 1;

    private static readonly object ResolverLock = new();
    private static bool _resolverInstalled;

    static HvCoreNative()
    {
        EnsureResolver();
    }

    /// <summary>强制触发静态构造函数，确保 DllImport 解析器先注册。</summary>
    public static void EnsureInitialized()
    {
        EnsureResolver();
    }

    private static void EnsureResolver()
    {
        lock (ResolverLock)
        {
            if (_resolverInstalled)
            {
                return;
            }

            NativeLibrary.SetDllImportResolver(typeof(HvCoreNative).Assembly, ResolveLibrary);
            _resolverInstalled = true;
        }
    }

    private static IntPtr ResolveLibrary(string libraryName, Assembly assembly, DllImportSearchPath? searchPath)
    {
        if (!string.Equals(libraryName, LibraryName, StringComparison.OrdinalIgnoreCase))
        {
            return IntPtr.Zero;
        }

        static bool TryLoad(string? path, out IntPtr handle)
        {
            handle = IntPtr.Zero;
            if (string.IsNullOrWhiteSpace(path))
            {
                return false;
            }

            string fullPath;
            try
            {
                fullPath = Path.GetFullPath(path);
            }
            catch
            {
                return false;
            }

            return File.Exists(fullPath) && NativeLibrary.TryLoad(fullPath, out handle);
        }

        // 1. 显式环境变量 HV_CORE_LIB（测试与本地调试用）。
        var overridePath = Environment.GetEnvironmentVariable("HV_CORE_LIB");
        if (TryLoad(overridePath, out var handle))
        {
            return handle;
        }

        // 2. 应用/测试输出目录中的 hv_core.dll。
        var baseDir = AppContext.BaseDirectory;
        if (TryLoad(Path.Combine(baseDir, LibraryName), out handle))
        {
            return handle;
        }

        // 3. 非 Windows 本地测试可选产物名（Linux libhv_core.so / macOS libhv_core.dylib）。
        if (OperatingSystem.IsLinux() && TryLoad(Path.Combine(baseDir, "libhv_core.so"), out handle))
        {
            return handle;
        }

        if (OperatingSystem.IsMacOS() && TryLoad(Path.Combine(baseDir, "libhv_core.dylib"), out handle))
        {
            return handle;
        }

        // 4. 交给运行时默认搜索（PATH 等）。
        if (NativeLibrary.TryLoad(LibraryName, assembly, searchPath, out handle))
        {
            return handle;
        }

        return IntPtr.Zero;
    }

    public static uint ApiVersion()
    {
        EnsureInitialized();
        return hv_api_version();
    }

    public static string VersionJson()
    {
        EnsureInitialized();
        return TakeString(hv_version_json());
    }

    public static string LastError()
    {
        EnsureInitialized();
        return TakeString(hv_last_error());
    }

    internal static ulong SessionCreate(IntPtr configJson)
    {
        EnsureInitialized();
        return hv_session_create(configJson);
    }

    internal static int SessionDestroy(ulong handle)
    {
        EnsureInitialized();
        return hv_session_destroy(handle);
    }

    internal static string SessionInfo(ulong handle)
    {
        EnsureInitialized();
        return TakeString(hv_session_info(handle));
    }

    internal static string SessionCall(ulong handle, IntPtr method, IntPtr payloadJson)
    {
        EnsureInitialized();
        return TakeString(hv_session_call(handle, method, payloadJson));
    }

    internal static ulong TaskSubmit(ulong handle, IntPtr method, IntPtr payloadJson)
    {
        EnsureInitialized();
        return hv_task_submit(handle, method, payloadJson);
    }

    internal static string TaskPoll(ulong taskHandle)
    {
        EnsureInitialized();
        return TakeString(hv_task_poll(taskHandle));
    }

    internal static int TaskCancel(ulong taskHandle)
    {
        EnsureInitialized();
        return hv_task_cancel(taskHandle);
    }

    internal static IntPtr AllocUtf8(string? text)
    {
        if (text is null)
        {
            return IntPtr.Zero;
        }

        return Marshal.StringToCoTaskMemUTF8(text);
    }

    internal static void FreeUtf8(IntPtr pointer)
    {
        if (pointer != IntPtr.Zero)
        {
            Marshal.FreeCoTaskMem(pointer);
        }
    }

    /// <summary>立即复制 UTF-8 字符串并用 hv_string_free 释放原指针。</summary>
    internal static string TakeString(IntPtr pointer)
    {
        if (pointer == IntPtr.Zero)
        {
            return string.Empty;
        }

        try
        {
            return Marshal.PtrToStringUTF8(pointer) ?? string.Empty;
        }
        finally
        {
            hv_string_free(pointer);
        }
    }

    [DllImport(LibraryName, EntryPoint = "hv_api_version", CallingConvention = CallingConvention.Cdecl, ExactSpelling = true)]
    private static extern uint hv_api_version();

    [DllImport(LibraryName, EntryPoint = "hv_version_json", CallingConvention = CallingConvention.Cdecl, ExactSpelling = true)]
    private static extern IntPtr hv_version_json();

    [DllImport(LibraryName, EntryPoint = "hv_string_free", CallingConvention = CallingConvention.Cdecl, ExactSpelling = true)]
    private static extern void hv_string_free(IntPtr pointer);

    [DllImport(LibraryName, EntryPoint = "hv_last_error", CallingConvention = CallingConvention.Cdecl, ExactSpelling = true)]
    private static extern IntPtr hv_last_error();

    [DllImport(LibraryName, EntryPoint = "hv_session_create", CallingConvention = CallingConvention.Cdecl, ExactSpelling = true)]
    private static extern ulong hv_session_create(IntPtr configJson);

    [DllImport(LibraryName, EntryPoint = "hv_session_destroy", CallingConvention = CallingConvention.Cdecl, ExactSpelling = true)]
    private static extern int hv_session_destroy(ulong handle);

    [DllImport(LibraryName, EntryPoint = "hv_session_info", CallingConvention = CallingConvention.Cdecl, ExactSpelling = true)]
    private static extern IntPtr hv_session_info(ulong handle);

    [DllImport(LibraryName, EntryPoint = "hv_session_call", CallingConvention = CallingConvention.Cdecl, ExactSpelling = true)]
    private static extern IntPtr hv_session_call(ulong handle, IntPtr method, IntPtr payloadJson);

    [DllImport(LibraryName, EntryPoint = "hv_task_submit", CallingConvention = CallingConvention.Cdecl, ExactSpelling = true)]
    private static extern ulong hv_task_submit(ulong handle, IntPtr method, IntPtr payloadJson);

    [DllImport(LibraryName, EntryPoint = "hv_task_poll", CallingConvention = CallingConvention.Cdecl, ExactSpelling = true)]
    private static extern IntPtr hv_task_poll(ulong taskHandle);

    [DllImport(LibraryName, EntryPoint = "hv_task_cancel", CallingConvention = CallingConvention.Cdecl, ExactSpelling = true)]
    private static extern int hv_task_cancel(ulong taskHandle);
}
