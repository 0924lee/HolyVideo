using HolyVideo.Windows.Core.Models;

namespace HolyVideo.Windows.Core.Services;

public interface ITelegramService
{
    Task<TdJsonStatus> GetTdJsonStatusAsync(string? configuredPath = null, CancellationToken cancellationToken = default);
    Task<TelegramTarget?> ParseLinkAsync(string input, CancellationToken cancellationToken = default);
    Task<string?> GetAuthPhaseAsync(string updateName, CancellationToken cancellationToken = default);
    Task<string> BuildCatalogDocumentAsync(
        string title,
        string username,
        long chatId,
        IReadOnlyList<TelegramVideoMessage> videos,
        CancellationToken cancellationToken = default);
}
