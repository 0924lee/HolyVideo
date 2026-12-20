using Windows.Storage;
using Windows.Storage.Pickers;

namespace HolyVideo.Windows.Platform;

/// <summary>unpackaged WinUI 3 文件选择器辅助（通过 WinRT.Interop 关联窗口句柄）。</summary>
public static class UiHelpers
{
    public static async Task<StorageFile?> PickOpenFileAsync(params string[] extensions)
    {
        var picker = new FileOpenPicker();
        foreach (var extension in extensions)
        {
            picker.FileTypeFilter.Add(extension);
        }

        WinRT.Interop.InitializeWithWindow.Initialize(picker, App.GetWindowHandle());
        return await picker.PickSingleFileAsync();
    }

    public static async Task<StorageFile?> PickSaveFileAsync(string suggestedName, string typeLabel, string extension)
    {
        var picker = new FileSavePicker
        {
            SuggestedStartLocation = PickerLocationId.DocumentsLibrary,
            SuggestedFileName = suggestedName,
        };
        picker.FileTypeChoices.Add(typeLabel, new List<string> { extension });
        WinRT.Interop.InitializeWithWindow.Initialize(picker, App.GetWindowHandle());
        return await picker.PickSaveFileAsync();
    }

    public static async Task<string> ReadTextAsync(StorageFile file)
    {
        return await FileIO.ReadTextAsync(file);
    }

    public static async Task WriteTextAsync(StorageFile file, string text)
    {
        await FileIO.WriteTextAsync(file, text);
    }

    public static string SafeFileName(string? raw, string fallback = "holyvideo")
    {
        var text = string.IsNullOrWhiteSpace(raw) ? fallback : raw!.Trim();
        foreach (var invalid in Path.GetInvalidFileNameChars())
        {
            text = text.Replace(invalid, '_');
        }

        text = text.Trim().TrimEnd('.');
        if (text.Length == 0)
        {
            text = fallback;
        }

        return text.Length > 80 ? text[..80] : text;
    }
}
