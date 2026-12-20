using Microsoft.UI.Xaml.Media;
using Windows.UI;

namespace HolyVideo.Windows.Platform;

/// <summary>不依赖主题资源键的轻量颜色辅助，避免代码构建的列表项在主题切换时丢失画刷。</summary>
public static class UiBrushes
{
    public static Brush Card { get; } = new SolidColorBrush(Color.FromArgb(28, 128, 128, 128));
    public static Brush Subtle { get; } = new SolidColorBrush(Color.FromArgb(16, 128, 128, 128));
}
