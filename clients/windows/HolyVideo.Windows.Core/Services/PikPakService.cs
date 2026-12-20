using System.Text.Json.Nodes;
using HolyVideo.Windows.Core.Interop;
using HolyVideo.Windows.Core.Models;
using HolyVideo.Windows.Core.Utilities;

namespace HolyVideo.Windows.Core.Services;

public sealed class PikPakService : IPikPakService
{
    private readonly IHvCoreClient _client;

    public PikPakService(IHvCoreClient client)
    {
        _client = client;
    }

    public async Task<PikPakShareLinkResult> ParseShareLinkAsync(string text, CancellationToken cancellationToken = default)
    {
        var value = await _client.CallAsync("pikpak.parse_share_link", new Dictionary<string, object?> { ["text"] = text }, cancellationToken).ConfigureAwait(false);
        return JsonSupport.Deserialize<PikPakShareLinkResult>(value)
            ?? throw new HvCoreException("PIKPAK", "核心返回了空的分享链接解析结果。");
    }

    public async Task<PikPakFileList> ParseFilesAsync(string json, CancellationToken cancellationToken = default)
    {
        var value = await _client.CallAsync("pikpak.parse_files", new Dictionary<string, object?> { ["json"] = json }, cancellationToken).ConfigureAwait(false);
        return JsonSupport.Deserialize<PikPakFileList>(value) ?? new PikPakFileList();
    }

    public async Task<PikPakFileDetail> ParseDetailAsync(string json, CancellationToken cancellationToken = default)
    {
        var value = await _client.CallAsync("pikpak.parse_detail", new Dictionary<string, object?> { ["json"] = json }, cancellationToken).ConfigureAwait(false);
        return JsonSupport.Deserialize<PikPakFileDetail>(value) ?? new PikPakFileDetail();
    }

    public async Task<PikPakShareInfo> ParseShareInfoAsync(string json, CancellationToken cancellationToken = default)
    {
        var value = await _client.CallAsync("pikpak.parse_share_info", new Dictionary<string, object?> { ["json"] = json }, cancellationToken).ConfigureAwait(false);
        return JsonSupport.Deserialize<PikPakShareInfo>(value) ?? new PikPakShareInfo();
    }

    public async Task<string> BuildCatalogDocumentAsync(
        string title,
        string accountId,
        string folderId,
        string folderPath,
        IReadOnlyList<PikPakNode> videos,
        CancellationToken cancellationToken = default)
    {
        var videoPayloads = videos.Select(node => new Dictionary<string, object?>
        {
            ["id"] = node.Id,
            ["name"] = node.Name,
            ["folder"] = node.Folder,
            ["mime"] = node.Mime,
            ["extension"] = node.Extension,
            ["size"] = node.Size,
            ["hash"] = node.Hash,
            ["thumbnail"] = node.Thumbnail,
            ["durationSec"] = node.DurationSec,
            ["width"] = node.Width,
            ["height"] = node.Height,
            ["variants"] = node.Variants.Select(variant => new Dictionary<string, object?>
            {
                ["mediaId"] = variant.MediaId,
                ["label"] = variant.Label,
                ["width"] = variant.Width,
                ["height"] = variant.Height,
                ["bitRate"] = variant.BitRate,
                ["original"] = variant.Original,
            }).ToList(),
        }).ToList();

        var payload = new Dictionary<string, object?>
        {
            ["title"] = title,
            ["accountId"] = accountId,
            ["folderId"] = folderId,
            ["folderPath"] = folderPath,
            ["videos"] = videoPayloads,
        };
        var value = await _client.CallAsync("pikpak.catalog_document", payload, cancellationToken).ConfigureAwait(false);
        if (value is JsonObject obj && JsonSupport.TryReadString(obj["json"], out var document))
        {
            return document;
        }

        throw new HvCoreException("PIKPAK", "核心未返回 PikPak 目录文档。");
    }

    public async Task<PikPakSession> SignInAsync(PikPakSignInPayload payload, CancellationToken cancellationToken = default)
    {
        var body = new Dictionary<string, object?>
        {
            ["clientId"] = payload.ClientId,
            ["clientSecret"] = payload.ClientSecret,
            ["deviceId"] = payload.DeviceId,
            ["username"] = payload.Username,
            ["password"] = payload.Password,
        };
        if (!string.IsNullOrWhiteSpace(payload.CaptchaToken))
        {
            body["captchaToken"] = payload.CaptchaToken;
        }

        if (!string.IsNullOrWhiteSpace(payload.UserBase))
        {
            body["userBase"] = payload.UserBase;
        }

        if (!string.IsNullOrWhiteSpace(payload.DriveBase))
        {
            body["driveBase"] = payload.DriveBase;
        }

        // 登录是配置错误敏感操作，走普通 CallAsync；错误消息由 core 脱敏。
        var value = await _client.CallAsync("pikpak.sign_in", body, cancellationToken).ConfigureAwait(false);
        return JsonSupport.Deserialize<PikPakSession>(value)
            ?? throw new HvCoreException("PIKPAK", "核心返回了空的登录会话。");
    }
}
