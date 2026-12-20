using System.Runtime.InteropServices;
using System.Text;

namespace HolyVideo.Windows.Core.Interop;

/// <summary>
/// Windows Credential Locker 桥接（advapi32 的 CredWriteW/CredReadW/CredDeleteW）。
/// unpackaged 桌面应用也可使用；target 使用 service:account，值以 UTF-8 字节存入。
/// </summary>
public sealed class CredentialLockerSecretStore : ISecretStore
{
    private const uint CredTypeGeneric = 1;
    private const uint CredPersistLocalMachine = 2;
    private const int ErrorNotFound = 1168;
    private const int MaxBlobBytes = 2560;

    [StructLayout(LayoutKind.Sequential)]
    private struct CredentialW
    {
        public uint Flags;
        public uint Type;
        public IntPtr TargetName;
        public IntPtr Comment;
        public System.Runtime.InteropServices.ComTypes.FILETIME LastWritten;
        public uint CredentialBlobSize;
        public IntPtr CredentialBlob;
        public uint Persist;
        public uint AttributeCount;
        public IntPtr Attributes;
        public IntPtr TargetAlias;
        public IntPtr UserName;
    }

    [DllImport("advapi32.dll", EntryPoint = "CredWriteW", SetLastError = true)]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static extern bool CredWrite(ref CredentialW credential, uint flags);

    [DllImport("advapi32.dll", EntryPoint = "CredReadW", CharSet = CharSet.Unicode, SetLastError = true)]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static extern bool CredRead(string target, uint type, uint flags, out IntPtr credential);

    [DllImport("advapi32.dll", EntryPoint = "CredDeleteW", CharSet = CharSet.Unicode, SetLastError = true)]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static extern bool CredDelete(string target, uint type, uint flags);

    [DllImport("advapi32.dll", EntryPoint = "CredFree", SetLastError = false)]
    private static extern void CredFree(IntPtr buffer);

    public Task SetAsync(string service, string account, string secret)
    {
        Set(service, account, secret);
        return Task.CompletedTask;
    }

    public Task<string?> GetAsync(string service, string account)
    {
        return Task.FromResult(Get(service, account));
    }

    public Task<bool> DeleteAsync(string service, string account)
    {
        return Task.FromResult(Delete(service, account));
    }

    private static void EnsureWindows()
    {
        if (!OperatingSystem.IsWindows())
        {
            throw new PlatformNotSupportedException("Windows Credential Locker 仅在 Windows 上可用。");
        }
    }

    private static void Validate(string service, string account)
    {
        if (string.IsNullOrWhiteSpace(service))
        {
            throw new ArgumentException("service 不能为空。", nameof(service));
        }

        if (string.IsNullOrWhiteSpace(account))
        {
            throw new ArgumentException("account 不能为空。", nameof(account));
        }

        if (service.Contains('\0') || account.Contains('\0'))
        {
            throw new ArgumentException("service/account 不能包含 NUL 字符。");
        }
    }

    private static string TargetOf(string service, string account) => $"{service}:{account}";

    public static void Set(string service, string account, string secret)
    {
        EnsureWindows();
        Validate(service, account);
        ArgumentNullException.ThrowIfNull(secret);

        var bytes = Encoding.UTF8.GetBytes(secret);
        if (bytes.Length > MaxBlobBytes)
        {
            throw new InvalidOperationException($"凭据过大（{bytes.Length} 字节），超过 Windows 凭据管理器 {MaxBlobBytes} 字节上限。");
        }

        var target = TargetOf(service, account);
        var targetPtr = IntPtr.Zero;
        var commentPtr = IntPtr.Zero;
        var userPtr = IntPtr.Zero;
        var blobPtr = IntPtr.Zero;
        try
        {
            targetPtr = Marshal.StringToHGlobalUni(target);
            commentPtr = Marshal.StringToHGlobalUni("HolyVideo");
            userPtr = Marshal.StringToHGlobalUni(account);
            blobPtr = Marshal.AllocHGlobal(Math.Max(1, bytes.Length));
            if (bytes.Length > 0)
            {
                Marshal.Copy(bytes, 0, blobPtr, bytes.Length);
            }
            else
            {
                Marshal.WriteByte(blobPtr, 0);
            }

            var credential = new CredentialW
            {
                Flags = 0,
                Type = CredTypeGeneric,
                TargetName = targetPtr,
                Comment = commentPtr,
                CredentialBlobSize = (uint)bytes.Length,
                CredentialBlob = blobPtr,
                Persist = CredPersistLocalMachine,
                AttributeCount = 0,
                Attributes = IntPtr.Zero,
                TargetAlias = IntPtr.Zero,
                UserName = userPtr,
            };

            if (!CredWrite(ref credential, 0))
            {
                var error = Marshal.GetLastWin32Error();
                throw new InvalidOperationException($"写入 Windows 凭据管理器失败（Win32 错误 {error}）。");
            }
        }
        finally
        {
            if (blobPtr != IntPtr.Zero)
            {
                Marshal.FreeHGlobal(blobPtr);
            }

            if (userPtr != IntPtr.Zero)
            {
                Marshal.FreeHGlobal(userPtr);
            }

            if (commentPtr != IntPtr.Zero)
            {
                Marshal.FreeHGlobal(commentPtr);
            }

            if (targetPtr != IntPtr.Zero)
            {
                Marshal.FreeHGlobal(targetPtr);
            }
        }
    }

    public static string? Get(string service, string account)
    {
        EnsureWindows();
        Validate(service, account);
        var target = TargetOf(service, account);
        if (!CredRead(target, CredTypeGeneric, 0, out var credentialPtr))
        {
            var error = Marshal.GetLastWin32Error();
            if (error == ErrorNotFound)
            {
                return null;
            }

            throw new InvalidOperationException($"读取 Windows 凭据管理器失败（Win32 错误 {error}）。");
        }

        try
        {
            var credential = Marshal.PtrToStructure<CredentialW>(credentialPtr);
            if (credential.CredentialBlobSize == 0 || credential.CredentialBlob == IntPtr.Zero)
            {
                return string.Empty;
            }

            var bytes = new byte[credential.CredentialBlobSize];
            Marshal.Copy(credential.CredentialBlob, bytes, 0, bytes.Length);
            return Encoding.UTF8.GetString(bytes);
        }
        finally
        {
            CredFree(credentialPtr);
        }
    }

    public static bool Delete(string service, string account)
    {
        EnsureWindows();
        Validate(service, account);
        var target = TargetOf(service, account);
        if (!CredDelete(target, CredTypeGeneric, 0))
        {
            var error = Marshal.GetLastWin32Error();
            if (error == ErrorNotFound)
            {
                return false;
            }

            throw new InvalidOperationException($"删除 Windows 凭据管理器条目失败（Win32 错误 {error}）。");
        }

        return true;
    }
}
