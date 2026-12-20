using HolyVideo.Windows.Core.Models;

namespace HolyVideo.Windows.Core.Services;

public interface IPikPakService
{
    Task<PikPakShareLinkResult> ParseShareLinkAsync(string text, CancellationToken cancellationToken = default);
    Task<PikPakFileList> ParseFilesAsync(string json, CancellationToken cancellationToken = default);
    Task<PikPakFileDetail> ParseDetailAsync(string json, CancellationToken cancellationToken = default);
    Task<PikPakShareInfo> ParseShareInfoAsync(string json, CancellationToken cancellationToken = default);
    Task<string> BuildCatalogDocumentAsync(
        string title,
        string accountId,
        string folderId,
        string folderPath,
        IReadOnlyList<PikPakNode> videos,
        CancellationToken cancellationToken = default);
    Task<PikPakSession> SignInAsync(PikPakSignInPayload payload, CancellationToken cancellationToken = default);
}
