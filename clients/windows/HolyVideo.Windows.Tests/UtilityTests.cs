using System.Text.Json;
using System.Text.Json.Nodes;
using HolyVideo.Windows.Core.Interop;
using HolyVideo.Windows.Core.Logging;
using HolyVideo.Windows.Core.Models;
using HolyVideo.Windows.Core.Services;
using HolyVideo.Windows.Core.Utilities;
using Xunit;

namespace HolyVideo.Windows.Tests;

public sealed class UtilityTests
{
    private static ClipRecord MakeClip(
        string id,
        string account,
        string mediaType,
        string mp4Url,
        string caption,
        string createdAt)
    {
        return new ClipRecord
        {
            CatalogId = "cat-1",
            ItemKey = id,
            PostId = id,
            MediaKey = "m-" + id,
            Account = account,
            Caption = caption,
            CreatedAtShanghai = createdAt,
            MediaType = mediaType,
            Mp4Url = mp4Url,
            DurationLabel = "0:10",
            Width = 1280,
            Height = 720,
            VariantsJson = "[]",
        };
    }

    [Fact]
    public void XCookieParserSupportsHeaderJsonAndInvalidInput()
    {
        var header = XCookieParser.Parse("auth_token=abc123; ct0=def456");
        Assert.True(header.Success);
        Assert.Equal("abc123", header.AuthToken);
        Assert.Equal("def456", header.Ct0);
        Assert.Null(header.Error);

        var multiline = XCookieParser.Parse("\nauth_token=line-token\nct0=line-ct0\n");
        Assert.True(multiline.Success);
        Assert.Equal("line-token", multiline.AuthToken);

        var json = XCookieParser.Parse("{\"authToken\":\"json-token\",\"ct0\":\"json-ct0\"}");
        Assert.True(json.Success);
        Assert.Equal("json-token", json.AuthToken);
        Assert.Equal("json-ct0", json.Ct0);

        var missing = XCookieParser.Parse("auth_token=only");
        Assert.False(missing.Success);
        Assert.Contains("缺少", missing.Error);

        var unsafeValue = XCookieParser.Parse("{\"auth_token\":\"bad\\nvalue\",\"ct0\":\"ok\"}");
        Assert.False(unsafeValue.Success);
        Assert.Contains("不能包含换行或分号", unsafeValue.Error);

        Assert.False(XCookieParser.Parse("").Success);
        Assert.False(XCookieParser.IsValidHeaderValue("bad;value"));
        Assert.True(XCookieParser.IsValidHeaderValue("good-token_123"));
    }

    [Fact]
    public void CatalogQueryFiltersSearchesAndGroups()
    {
        var clips = new List<ClipRecord>
        {
            MakeClip("1", "Alice", "video", "https://cdn/1.mp4", "Hello World", "2026-02-01 10:00:00"),
            MakeClip("2", "Bob", "pikpak", string.Empty, "Second clip", "2026-02-02 11:00:00"),
            MakeClip("3", "Alice", "telegram", string.Empty, "Third hello", "2026-02-02 12:00:00"),
            MakeClip("4", "Carol", "video", string.Empty, "No url", "2026-02-03 09:00:00"),
        };

        var all = CatalogQuery.FilterAndGroup(clips, string.Empty, CatalogQuery.FilterAll, CatalogQuery.GroupNone);
        Assert.Single(all);
        Assert.Equal(4, all[0].Items.Count);

        var searched = CatalogQuery.FilterAndGroup(clips, "hello", CatalogQuery.FilterAll, CatalogQuery.GroupNone);
        Assert.Equal(2, searched[0].Items.Count);

        var playable = CatalogQuery.FilterAndGroup(clips, string.Empty, CatalogQuery.FilterPlayable, CatalogQuery.GroupNone);
        Assert.Equal(3, playable[0].Items.Count);

        var pikpak = CatalogQuery.FilterAndGroup(clips, string.Empty, CatalogQuery.FilterPikPak, CatalogQuery.GroupNone);
        Assert.Single(pikpak[0].Items);
        Assert.Equal("2", pikpak[0].Items[0].ItemKey);

        var telegram = CatalogQuery.FilterAndGroup(clips, string.Empty, CatalogQuery.FilterTelegram, CatalogQuery.GroupNone);
        Assert.Single(telegram[0].Items);

        var byAccount = CatalogQuery.FilterAndGroup(clips, string.Empty, CatalogQuery.FilterAll, CatalogQuery.GroupAccount);
        Assert.Equal(3, byAccount.Count);
        var alice = byAccount.First(group => group.Title == "@alice");
        Assert.Equal(2, alice.Items.Count);

        var byType = CatalogQuery.FilterAndGroup(clips, string.Empty, CatalogQuery.FilterAll, CatalogQuery.GroupMediaType);
        Assert.Contains(byType, group => group.Title == "PikPak");
        Assert.Contains(byType, group => group.Title == "Telegram");

        var byDate = CatalogQuery.FilterAndGroup(clips, string.Empty, CatalogQuery.FilterAll, CatalogQuery.GroupDate);
        Assert.Equal(3, byDate.Count);
        Assert.Contains(byDate, group => group.Title == "2026-02-02" && group.Items.Count == 2);
    }

    [Fact]
    public void CatalogMappingAndClipPlaybackHandleReferences()
    {
        var document = new CatalogDocument
        {
            Meta = new CatalogMeta { Name = "演示目录", Source = string.Empty, Account = "@DemoUser", Accounts = new List<string> { "DemoUser", "Other" } },
            Posts = new List<CatalogPost>
            {
                new()
                {
                    Account = "DemoUser",
                    Id = "100",
                    Url = "https://x.com/DemoUser/status/100",
                    Caption = "caption",
                    Videos = new List<VideoAsset>
                    {
                        new()
                        {
                            MediaKey = "m1",
                            MediaType = "video",
                            Mp4Url = "https://video.twimg.com/a.mp4",
                            PreviewImageUrl = "https://pbs.twimg.com/a.jpg",
                            Width = 1280,
                            Height = 720,
                        },
                    },
                },
            },
        };
        var parse = new CatalogParseResult
        {
            Catalog = document,
            CanonicalJson = "{\"meta\":{},\"posts\":[]}\n",
            PostCount = 1,
            VideoCount = 1,
            ClipCount = 1,
            PlayableCount = 1,
        };

        Assert.Equal("x", CatalogMapping.InferSourcePlatform(document));
        Assert.Equal("DemoUser,Other", CatalogMapping.CollectAccounts(document));
        Assert.Equal("https://pbs.twimg.com/a.jpg", CatalogMapping.FindCoverUrl(document));

        var record = CatalogMapping.BuildRecord(parse, "cat-abc", "demo.json", "C:\\data\\cat-abc.json", 123);
        Assert.Equal("演示目录", record.Name);
        Assert.Equal("x", record.SourcePlatform);
        Assert.Equal("DemoUser,Other", record.SourceAccounts);
        Assert.Equal(1, record.ClipCount);
        Assert.Equal("https://pbs.twimg.com/a.jpg", record.CoverUrl);
        Assert.Equal("C:\\data\\cat-abc.json", record.StoredPath);

        var clip = new FeedClip
        {
            ItemKey = "100#m1",
            PostId = "100",
            MediaKey = "m1",
            Account = "DemoUser",
            Caption = "caption",
            MediaType = "video",
            Width = 1280,
            Height = 720,
            Mp4Url = "https://video.twimg.com/a.mp4",
            Variants = new List<SourceVariant>
            {
                new() { Url = "https://video.twimg.com/a.mp4", Width = 1280, Height = 720, BitRate = 1200000, ContentType = "video/mp4" },
            },
        };
        var clipRecord = CatalogMapping.ToClipRecord("cat-abc", clip);
        Assert.Equal("100#m1", clipRecord.ItemKey);
        var variants = JsonSerializer.Deserialize<List<SourceVariant>>(clipRecord.VariantsJson, HvCoreClient.JsonOptions);
        Assert.NotNull(variants);
        Assert.Single(variants!);
        Assert.Equal("https://video.twimg.com/a.mp4", variants![0].Url);

        var favorite = CatalogMapping.ToFavorite(clipRecord, 500);
        Assert.Equal("cat-abc", favorite.SiteKey);
        Assert.Equal("100#m1", favorite.DramaId);
        Assert.Equal("caption", favorite.Title);
        Assert.Equal(500, favorite.CreatedAt);

        var history = CatalogMapping.ToHistory(clipRecord, 1500, 60000, true, 600);
        Assert.Equal(1500, history.PositionMs);
        Assert.Equal(60000, history.DurationMs);
        Assert.Equal(1, history.Finished);
        Assert.Equal(600, history.LastWatchedAt);

        var id1 = CatalogMapping.ComputeCatalogId("{\"meta\":{},\"posts\":[]}");
        var id2 = CatalogMapping.ComputeCatalogId("{\"meta\":{},\"posts\":[]}");
        Assert.Equal(id1, id2);
        Assert.StartsWith("cat-", id1);
        Assert.Equal(20, id1.Length);

        var pikpakClip = MakeClip("pk", "user", "pikpak", string.Empty, "pk", "2026-02-01 00:00:00");
        pikpakClip.MediaKey = "pp1.GCID.FILE-1.-.FOLDER-9";
        Assert.Equal("holyvideo-pp://GCID/FILE-1/-", ClipPlayback.ResolveStreamUrl(pikpakClip));

        var variantClip = MakeClip("pv", "user", "pikpak", string.Empty, "pv", "2026-02-01 00:00:00");
        variantClip.VariantsJson = "[{\"url\":\"holyvideo-pp://A/B/C\",\"width\":1280,\"height\":720,\"bitRate\":0}]";
        Assert.Equal("holyvideo-pp://A/B/C", ClipPlayback.ResolveStreamUrl(variantClip));

        var telegramClip = MakeClip("tg", "user", "telegram", string.Empty, "tg", "2026-02-01 00:00:00");
        telegramClip.CatalogId = "cat-abc";
        var request = ClipPlayback.BuildRequest(telegramClip, record);
        Assert.Equal(string.Empty, request.Url);
        Assert.Equal("telegram", request.MediaType);
        Assert.Equal("cat-abc", request.CatalogId);
        Assert.Equal("tg", request.ItemKey);
    }

    [Fact]
    public void PluginResultParserAndMediaSnifferWork()
    {
        var page = PluginResultParser.ParsePage(
            JsonNode.Parse("""{"items":[{"id":"w1","title":"作品一","cover":"https://img/1.jpg","description":"d"},{"slug":"w2","name":"作品二"}],"page":2,"hasNext":true}"""),
            1);
        Assert.Equal(2, page.Page);
        Assert.True(page.HasNext);
        Assert.Equal(2, page.Items.Count);
        Assert.Equal("w1", page.Items[0].Id);
        Assert.Equal("作品一", page.Items[0].Title);
        Assert.Equal("https://img/1.jpg", page.Items[0].Cover);
        Assert.Equal("w2", page.Items[1].Id);
        Assert.Equal("作品二", page.Items[1].Title);

        var detail = PluginResultParser.ParseDetail(
            JsonNode.Parse("""{"id":"w1","title":"作品一","cover":"https://img/c.jpg","description":"desc","tags":["标签A","标签B"],"chapters":[{"id":"1","title":"第 1 集","url":"https://site/w1/episode-1"}]}"""));
        Assert.Equal("w1", detail.Id);
        Assert.Equal("作品一", detail.Title);
        Assert.Equal(2, detail.Tags.Count);
        Assert.Single(detail.Chapters);
        Assert.Equal("1", detail.Chapters[0].Id);
        Assert.NotNull(detail.Raw);

        Assert.True(MediaUrlSniffer.IsLikelyMediaUrl("https://cdn.example/a.mp4"));
        Assert.True(MediaUrlSniffer.IsLikelyMediaUrl("https://cdn.example/live/index.m3u8?token=1"));
        Assert.True(MediaUrlSniffer.IsLikelyMediaUrl("https://cdn.example/stream", "video/mp4"));
        Assert.True(MediaUrlSniffer.IsLikelyMediaUrl("https://cdn.example/stream", "application/vnd.apple.mpegurl"));
        Assert.False(MediaUrlSniffer.IsLikelyMediaUrl("https://cdn.example/page.html", "text/html"));
        Assert.False(MediaUrlSniffer.IsLikelyMediaUrl("not a url"));

        Assert.Contains("两步验证", TelegramAuthPhases.Describe("NeedPassword"));
        Assert.Contains("手机号", TelegramAuthPhases.Describe("NeedPhone"));
        Assert.Equal("未知阶段", TelegramAuthPhases.Describe(null));
        Assert.True(TelegramAuthPhases.Stages.Count >= 10);
    }

    [Fact]
    public void BootstrapConfigAndFileLoggerRoundTrip()
    {
        var directory = Path.Combine(Path.GetTempPath(), "hv-config-" + Guid.NewGuid().ToString("N"));
        Directory.CreateDirectory(directory);
        try
        {
            var store = new BootstrapConfigStore(directory);
            var initial = store.Load();
            Assert.Null(initial.DataDirectory);
            Assert.Equal(store.DefaultDataDirectory, store.ResolveDataDirectory(initial));
            Assert.Equal(Path.Combine(store.DefaultDataDirectory, "holyvideo.db"), store.ResolveDatabasePath(store.DefaultDataDirectory));
            Assert.Equal(Path.Combine(store.DefaultDataDirectory, "catalogs"), store.ResolveCatalogDirectory(store.DefaultDataDirectory));

            var customDirectory = Path.Combine(directory, "custom");
            store.Save(new BootstrapFileSettings { DataDirectory = customDirectory });
            Assert.True(File.Exists(store.ConfigFilePath));
            var reloaded = new BootstrapConfigStore(directory).Load();
            Assert.Equal(customDirectory, reloaded.DataDirectory);
            Assert.Equal(Path.GetFullPath(customDirectory), store.ResolveDataDirectory(reloaded));

            var logger = new FileLogger(Path.Combine(directory, "logs"), "test");
            logger.Info("hello log");
            logger.Warn("warn log");
            logger.Error("error log", new InvalidOperationException("boom"));
            var tail = logger.ReadLogTail();
            Assert.Contains("hello log", tail);
            Assert.Contains("warn log", tail);
            Assert.Contains("boom", tail);
            Assert.True(File.Exists(logger.LogFilePath));
        }
        finally
        {
            Directory.Delete(directory, true);
        }
    }

    [Fact]
    public void LeeparkLauncherDetectsAndLaunchesExecutable()
    {
        var directory = Path.Combine(Path.GetTempPath(), "hv-leepark-" + Guid.NewGuid().ToString("N"));
        Directory.CreateDirectory(directory);
        try
        {
            var launcher = new LeeparkLauncher();
            var missing = launcher.Resolve(null, directory);
            Assert.False(missing.Found);
            Assert.Contains("未找到", missing.Message);

            var exePath = Path.Combine(directory, "leepark.exe");
            File.WriteAllText(exePath, "fake");
            var resolved = launcher.Resolve(null, directory);
            Assert.True(resolved.Found);
            Assert.Equal(Path.GetFullPath(exePath), resolved.ExecutablePath);

            var resolvedByConfiguredDirectory = launcher.Resolve(directory);
            Assert.True(resolvedByConfiguredDirectory.Found);

            System.Diagnostics.ProcessStartInfo? started = null;
            var sharedDirectory = Path.Combine(directory, "shared-data");
            var launching = new LeeparkLauncher(
                startProcess: info => started = info,
                tryActivateExisting: _ => false);
            var launchResult = launching.Launch(null, directory, sharedDirectory);
            Assert.True(launchResult.Found);
            Assert.NotNull(started);
            Assert.Equal(Path.GetFullPath(exePath), started!.FileName);
            Assert.False(started.UseShellExecute);
            Assert.Equal(Path.GetDirectoryName(Path.GetFullPath(exePath)), started.WorkingDirectory);
            Assert.Equal(
                Path.GetFullPath(sharedDirectory),
                started.Environment[LeeparkLauncher.SharedDataDirectoryEnvironmentVariable]);
            Assert.True(Directory.Exists(sharedDirectory));
            Assert.Contains("共享数据目录", launchResult.Message);

            var activationStarted = false;
            var activating = new LeeparkLauncher(
                startProcess: _ => activationStarted = true,
                tryActivateExisting: _ => true);
            var activated = activating.Launch(null, directory);
            Assert.True(activated.Found);
            Assert.False(activationStarted);
            Assert.Contains("激活", activated.Message);

            var emptyDirectory = Path.Combine(directory, "empty");
            Directory.CreateDirectory(emptyDirectory);
            var failed = new LeeparkLauncher(startProcess: info => throw new InvalidOperationException("should not start")).Launch(null, emptyDirectory);
            Assert.False(failed.Found);
            Assert.Contains("未找到", failed.Message);

            var defaultNameDirectory = Path.Combine(directory, "default-name");
            Directory.CreateDirectory(defaultNameDirectory);
            var defaultNameExe = Path.Combine(defaultNameDirectory, "Lee_park.exe");
            File.WriteAllText(defaultNameExe, "fake");
            var resolvedDefaultName = new LeeparkLauncher().Resolve(null, defaultNameDirectory);
            Assert.True(resolvedDefaultName.Found);
            Assert.Equal(Path.GetFullPath(defaultNameExe), resolvedDefaultName.ExecutablePath);
        }
        finally
        {
            Directory.Delete(directory, true);
        }
    }

    [Fact]
    public async Task CatalogServiceImportExportUsesFfiContracts()
    {
        var catalogDirectory = Path.Combine(Path.GetTempPath(), "hv-catalog-" + Guid.NewGuid().ToString("N"));
        try
        {
            const string catalogObject = """
            {"meta":{"name":"演示目录","source":"x","account":"DemoUser","post_count":1},"posts":[{"account":"DemoUser","id":"100","url":"https://x.com/DemoUser/status/100","caption":"caption","created_at_shanghai":"2026-02-01 12:00:00","videos":[{"media_type":"video","media_key":"m1","duration_ms":15000,"duration":"0:15","width":1280,"height":720,"preview_image_url":"https://pbs.twimg.com/a.jpg","best_mp4_url":"https://video.twimg.com/a.mp4","best_mp4_bit_rate":1200000,"unknownVideoField":"keep"}]}]}
            """;
            var canonical = catalogObject + "\n";
            var fake = new FakeHvCoreClient();
            var parseResponse = new JsonObject
            {
                ["catalog"] = JsonNode.Parse(catalogObject),
                ["canonicalJson"] = canonical,
                ["warnings"] = new JsonArray(),
                ["postCount"] = 1,
                ["videoCount"] = 1,
                ["clipCount"] = 1,
                ["playableCount"] = 1,
            };
            fake.SetNode("catalog.parse", parseResponse);
            fake.SetNode("storage.upsert_catalog", JsonValue.Create(true));
            fake.SetJson(
                "catalog.build_clips",
                """
                {"clips":[{"itemKey":"100#m1","postId":"100","mediaKey":"m1","account":"DemoUser","postUrl":"https://x.com/DemoUser/status/100","caption":"caption","createdAtShanghai":"2026-02-01 12:00:00","createdAtEpochMs":1769918400000,"possiblySensitive":false,"mediaType":"video","durationMs":15000,"durationLabel":"0:15","width":1280,"height":720,"previewImageUrl":"https://pbs.twimg.com/a.jpg","mp4Url":"https://video.twimg.com/a.mp4","bitRate":1200000,"variants":[{"url":"https://video.twimg.com/a.mp4","width":1280,"height":720,"bitRate":1200000,"contentType":"video/mp4"}],"sortIndex":0}],"duplicatesSkipped":0}
                """);
            fake.SetJson("storage.upsert_clips", """{"count":1}""");

            var service = new CatalogService(fake, catalogDirectory);
            var imported = await service.ImportCatalogAsync(catalogObject, "demo.json");
            Assert.Equal("演示目录", imported.Record.Name);
            Assert.Equal("x", imported.Record.SourcePlatform);
            Assert.Equal("DemoUser", imported.Record.SourceAccounts);
            Assert.Equal("demo.json", imported.Record.FileName);
            Assert.Equal(1, imported.Record.ClipCount);
            Assert.Equal(1, imported.Record.PlayableCount);
            Assert.StartsWith("cat-", imported.Record.Id);
            Assert.True(File.Exists(imported.Record.StoredPath));
            Assert.Equal(canonical, await File.ReadAllTextAsync(imported.Record.StoredPath));
            Assert.Single(imported.Clips);
            Assert.Contains("https://video.twimg.com/a.mp4", imported.Clips[0].VariantsJson);

            var upsertCatalogCall = fake.Calls.First(call => call.Method == "storage.upsert_catalog");
            var upsertPayload = JsonNode.Parse(upsertCatalogCall.Payload)!;
            Assert.Equal("x", upsertPayload["catalog"]!["sourcePlatform"]!.GetValue<string>());
            Assert.Equal(imported.Record.Id, upsertPayload["catalog"]!["id"]!.GetValue<string>());

            var upsertClipsCall = fake.Calls.First(call => call.Method == "storage.upsert_clips");
            var clipsPayload = JsonNode.Parse(upsertClipsCall.Payload)!;
            Assert.Equal(imported.Record.Id, clipsPayload["clips"]![0]!["catalogId"]!.GetValue<string>());
            Assert.Equal("100#m1", clipsPayload["clips"]![0]!["itemKey"]!.GetValue<string>());
            Assert.Contains("variantsJson", upsertClipsCall.Payload);

            var wrapper = new JsonObject
            {
                ["catalog"] = JsonSerializer.SerializeToNode(imported.Record, HvCoreClient.JsonOptions),
            };
            fake.SetNode("storage.catalog", wrapper);
            var exported = await service.ExportCatalogJsonAsync(imported.Record.Id);
            Assert.Equal(canonical, exported);

            fake.SetJson("storage.delete_catalog", """{"deleted":true}""");
            Assert.True(await service.DeleteCatalogAsync(imported.Record.Id));
            Assert.False(File.Exists(imported.Record.StoredPath));
        }
        finally
        {
            if (Directory.Exists(catalogDirectory))
            {
                Directory.Delete(catalogDirectory, true);
            }
        }
    }
}
