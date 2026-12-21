using HolyVideo.Windows.Core.Interop;
using HolyVideo.Windows.Core.Models;
using HolyVideo.Windows.Core.Services;
using HolyVideo.Windows.Core.Utilities;
using HolyVideo.Windows.Core.ViewModels;
using Xunit;

namespace HolyVideo.Windows.Tests;

public sealed class ViewModelTests
{
    private static ClipRecord MakeClip(string id, string account, string mediaType, string mp4Url, string caption, string createdAt)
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
    public async Task CatalogViewModelLoadsFiltersImportsExportsAndDeletes()
    {
        var service = new FakeCatalogService();
        service.Catalogs.Add(new CatalogRecord { Id = "cat-1", Name = "目录一", ClipCount = 3, PlayableCount = 2 });
        service.Catalogs.Add(new CatalogRecord { Id = "cat-2", Name = "目录二", ClipCount = 0 });
        service.ClipsByCatalog["cat-1"] = new List<ClipRecord>
        {
            MakeClip("a", "Alice", "video", "https://cdn/1.mp4", "hello", "2026-02-01 10:00:00"),
            MakeClip("b", "Bob", "pikpak", string.Empty, "world", "2026-02-02 10:00:00"),
            MakeClip("c", "Alice", "telegram", string.Empty, "hello2", "2026-02-02 11:00:00"),
        };
        service.Exports["cat-1"] = "{\"meta\":{},\"posts\":[]}";

        var vm = new CatalogViewModel(service);
        await vm.LoadCatalogsAsync();
        Assert.Equal(2, vm.Catalogs.Count);
        Assert.Contains("2", vm.StatusMessage);

        await vm.SelectCatalogAsync(vm.Catalogs[0]);
        Assert.Equal(3, vm.FilteredClips.Count);
        Assert.Single(vm.Groups);

        vm.GroupBy = CatalogQuery.GroupAccount;
        Assert.Equal(2, vm.Groups.Count);
        Assert.Contains(vm.Groups, group => group.Title == "@alice");

        vm.SearchText = "hello";
        Assert.Equal(2, vm.FilteredClips.Count);

        vm.FilterMode = CatalogQuery.FilterPikPak;
        Assert.Empty(vm.FilteredClips);

        vm.FilterMode = CatalogQuery.FilterAll;
        vm.SearchText = string.Empty;
        Assert.Equal(3, vm.FilteredClips.Count);

        Assert.Equal("{\"meta\":{},\"posts\":[]}", await vm.ExportAsync("cat-1"));
        Assert.Null(await vm.ExportAsync("missing"));
        Assert.Contains("NOT_FOUND", vm.ErrorMessage);

        service.NextImportResult = new CatalogImportResult
        {
            Record = new CatalogRecord { Id = "cat-new", Name = "新目录", ClipCount = 1, PlayableCount = 1 },
            Clips = new List<ClipRecord>
            {
                MakeClip("n", "New", "video", "https://cdn/n.mp4", "new", "2026-02-03 10:00:00"),
            },
        };
        var imported = await vm.ImportAsync("{\"meta\":{},\"posts\":[]}", "new.json");
        Assert.NotNull(imported);
        Assert.Equal("cat-new", imported!.Record.Id);
        Assert.Equal(3, vm.Catalogs.Count);
        Assert.Equal("cat-new", vm.SelectedCatalog?.Id);
        Assert.Single(vm.FilteredClips);
        Assert.Contains("已导入", vm.StatusMessage);

        Assert.True(await vm.DeleteAsync("cat-new"));
        Assert.Equal(2, vm.Catalogs.Count);
        Assert.Equal(1, service.DeleteCalls);
        Assert.Null(vm.SelectedCatalog);
    }

    [Fact]
    public async Task XCollectViewModelSavesSecretParsesCookieAndCollects()
    {
        var secrets = new InMemorySecretStore();
        var logger = new TestLogger();
        var service = new FakeXCollectService();
        var vm = new XCollectViewModel(service, secrets, logger)
        {
            Handle = "@DemoUser",
            AuthToken = "secret-auth-token",
            Ct0 = "secret-ct0",
            KeepForeignVideos = true,
            LimitText = "5",
        };

        Assert.True(await vm.SaveCookieAsync());
        var saved = await secrets.GetAsync(XCollectViewModel.SecretService, XCollectViewModel.SecretAccount);
        Assert.NotNull(saved);
        Assert.Contains("secret-auth-token", saved);
        Assert.DoesNotContain("secret-auth-token", logger.ReadLogTail());

        var vm2 = new XCollectViewModel(service, secrets, logger);
        await vm2.LoadSavedCookieAsync();
        Assert.Equal("secret-auth-token", vm2.AuthToken);
        Assert.Equal("secret-ct0", vm2.Ct0);

        Assert.True(vm2.ApplyPastedCookie("auth_token=abc; ct0=xyz"));
        Assert.Equal("abc", vm2.AuthToken);
        Assert.Equal("xyz", vm2.Ct0);
        Assert.False(vm2.ApplyPastedCookie("auth_token=abc"));
        Assert.NotNull(vm2.ErrorMessage);

        vm2.Handle = "DemoUser";
        vm2.IncludeRetweets = true;
        vm2.KeepForeignVideos = true;
        vm2.LimitText = "7";
        var result = await vm2.CollectAsync();
        Assert.NotNull(result);
        Assert.Equal(2, result!.Kept);
        Assert.Contains("2", vm2.ResultSummary);
        Assert.NotNull(service.LastRequest);
        Assert.Equal("DemoUser", service.LastRequest!.Handle);
        Assert.Equal(7, service.LastRequest.Limit);
        Assert.True(service.LastRequest.IncludeRetweets);
        Assert.True(service.LastRequest.KeepForeignVideos);
        Assert.Contains("done", service.States);

        service.Failure = new HvCoreException("LOGIN_REQUIRED", "需要重新登录");
        var failed = await vm2.CollectAsync();
        Assert.Null(failed);
        Assert.Contains("LOGIN_REQUIRED", vm2.ErrorMessage);
    }

    [Fact]
    public async Task PlayerViewModelProxiesHttpAndExplainsUnsupportedReferences()
    {
        var proxy = new FakeProxyService();
        var vm = new PlayerViewModel(proxy);
        var request = new PlayRequest
        {
            Title = "片",
            Url = "https://cdn.example/video.mp4",
            Headers = new Dictionary<string, string>
            {
                ["Referer"] = "https://site.example/watch",
                ["Cookie"] = "sid=1",
                ["User-Agent"] = "Test/1.0",
            },
        };
        var prepared = await vm.PrepareAsync(request);
        Assert.True(prepared.Ready);
        Assert.True(prepared.Proxied);
        Assert.Equal(proxy.LocalUrl, prepared.SourceUrl);
        Assert.Equal(1, proxy.StartCalls);
        Assert.Equal("https://cdn.example/video.mp4", proxy.LastUrl);
        Assert.NotNull(proxy.LastHeaders);
        Assert.Equal("https://site.example/watch", proxy.LastHeaders!["Referer"]);
        Assert.Equal("sid=1", proxy.LastHeaders["Cookie"]);
        Assert.Equal("Test/1.0", proxy.LastHeaders["User-Agent"]);

        var pikpak = await vm.PrepareAsync(new PlayRequest { Url = "holyvideo-pp://GCID/FILE/-" });
        Assert.False(pikpak.Ready);
        Assert.True(pikpak.RequiresPikPakResolve);
        Assert.Contains("PikPak", pikpak.Message);

        var telegram = await vm.PrepareAsync(new PlayRequest { Url = string.Empty, MediaType = "telegram" });
        Assert.False(telegram.Ready);
        Assert.True(telegram.RequiresTdlib);
        Assert.Contains("TDLib", telegram.Message);

        proxy.Failure = new HvCoreException("PROXY", "上游不可用");
        var failed = await vm.PrepareAsync(new PlayRequest { Url = "https://cdn.example/other.mp4" });
        Assert.False(failed.Ready);
        Assert.Contains("PROXY", failed.Message);
    }

    [Fact]
    public async Task PikPakViewModelSignsInAndPersistsSecretsThroughStore()
    {
        var secrets = new InMemorySecretStore();
        var logger = new TestLogger();
        var service = new FakePikPakService
        {
            FileList = new PikPakFileList
            {
                Files = new List<PikPakNode>
                {
                    new() { Id = "folder-1", Name = "目录", Folder = true },
                    new() { Id = "file-1", Name = "clip.mkv", Hash = "ABCDEF", Width = 1920, Height = 1080, DurationSec = 12 },
                },
                NextPageToken = "p2",
            },
            Detail = new PikPakFileDetail
            {
                Node = new PikPakNode { Id = "file-1", Name = "clip.mkv" },
                DownloadUrl = "https://cdn.example/original.mp4",
                Medias = new List<PikPakMediaDetail>
                {
                    new() { MediaId = "m1080", ResolutionName = "1080P", Url = "https://cdn.example/1080.mp4" },
                },
            },
            ShareInfo = new PikPakShareInfo
            {
                ShareStatus = "OK",
                Title = "分享",
                OwnerId = "owner-1",
                Files = new List<PikPakNode> { new() { Id = "f1", Name = "a.mp4" } },
            },
        };
        var vm = new PikPakViewModel(service, secrets, logger)
        {
            ClientId = "cid",
            ClientSecret = "csecret",
            DeviceId = "dev",
            Username = "user",
            Password = "super-secret-password",
        };

        Assert.True(await vm.SignInAsync());
        Assert.Equal(string.Empty, vm.Password);
        Assert.Contains("登录成功", vm.SignedInSummary);
        Assert.Equal("cid", service.LastSignIn!.ClientId);

        var storedSession = await secrets.GetAsync(PikPakViewModel.SessionSecretService, PikPakViewModel.SecretAccount);
        Assert.NotNull(storedSession);
        Assert.Contains("access-token-secret", storedSession);
        Assert.DoesNotContain("super-secret-password", storedSession);
        var storedConfig = await secrets.GetAsync(PikPakViewModel.ConfigSecretService, PikPakViewModel.SecretAccount);
        Assert.NotNull(storedConfig);
        Assert.Contains("cid", storedConfig);
        Assert.DoesNotContain("super-secret-password", storedConfig);
        Assert.DoesNotContain("super-secret-password", logger.ReadLogTail());

        var reloaded = new PikPakViewModel(service, secrets, logger);
        await reloaded.LoadSavedAsync();
        Assert.Equal("cid", reloaded.ClientId);
        Assert.Equal("csecret", reloaded.ClientSecret);
        Assert.Contains("user-1", reloaded.SignedInSummary);

        var share = await vm.ParseShareLinkAsync("https://mypikpak.com/s/abc12345?pass_code=Xy9");
        Assert.NotNull(share);
        Assert.Equal("abc12345", vm.ShareResult!.ShareId);

        Assert.True(await vm.ParseJsonAsync("files", "{}"));
        Assert.Equal(2, vm.LoadedFiles.Count);
        Assert.Single(vm.VideoNodes());

        var document = await vm.BuildCatalogFromLoadedFilesAsync("片子", "owner-1", "folder-1", "片子");
        Assert.NotNull(document);
        Assert.Equal(1, service.LastVideoCount);
        Assert.Equal("file-1", service.LastNodes[0].Id);

        Assert.True(await vm.ParseJsonAsync("detail", "{}"));
        Assert.NotNull(vm.FileDetail);
        Assert.Equal("https://cdn.example/original.mp4", vm.FileDetail!.DownloadUrl);
        Assert.Equal("1080P", vm.FileDetail.Medias[0].DisplayTitle);

        Assert.True(await vm.ParseJsonAsync("share", "{}"));
        Assert.NotNull(vm.ShareInfo);
        Assert.Equal("分享", vm.ShareInfo!.Title);
        Assert.Single(vm.LoadedFiles);
    }

    [Fact]
    public async Task TelegramViewModelDetectsTdJsonMapsPhasesLinksAndCatalog()
    {
        var settings = new FakeSettingsService();
        settings.Values[SettingKeys.TdJsonPath] = "C:\\td.json";
        var service = new FakeTelegramService
        {
            Status = new TdJsonStatus { Loaded = false, Error = "missing" },
        };
        service.AuthPhases["authorizationStateWaitPassword"] = "NeedPassword";
        service.Target = new TelegramTarget { Username = "demochan" };

        var vm = new TelegramViewModel(service, settings);
        await vm.LoadSettingsAsync();
        Assert.Equal("C:\\td.json", vm.TdJsonPath);

        var status = await vm.DetectTdJsonAsync();
        Assert.NotNull(status);
        Assert.False(status!.Loaded);
        Assert.Equal("C:\\td.json", service.LastConfiguredPath);
        Assert.Contains("未检测到 tdjson", vm.TdJsonSummary);
        Assert.Contains("missing", vm.TdJsonSummary);

        var phase = await vm.CheckAuthPhaseAsync("authorizationStateWaitPassword");
        Assert.Equal("NeedPassword", phase);
        Assert.Contains("两步验证", vm.AuthPhaseSummary);
        var unknown = await vm.CheckAuthPhaseAsync("bogus");
        Assert.Null(unknown);
        Assert.Contains("未知", vm.AuthPhaseSummary);

        vm.LinkInput = "https://t.me/demochan";
        var target = await vm.ParseLinkAsync();
        Assert.NotNull(target);
        Assert.Contains("demochan", vm.LinkSummary);

        service.Status = new TdJsonStatus { Loaded = true, Path = "C:\\td.json" };
        await vm.DetectTdJsonAsync();
        Assert.Contains("C:\\td.json", vm.TdJsonSummary);

        vm.TdJsonPath = "D:\\custom\\tdjson.dll";
        await vm.SaveTdJsonPathAsync();
        Assert.Equal("D:\\custom\\tdjson.dll", settings.Values[SettingKeys.TdJsonPath]);

        const string videosJson = """
        [{"chatId":-100,"messageId":5,"dateUnix":1769918400,"caption":"hi","width":1920,"height":1080,"durationSec":12,"mime":"video/mp4","albumId":0,"protectedContent":false,"username":"demochan"}]
        """;
        var document = await vm.BuildCatalogDocumentAsync("频道", "demochan", "-100", videosJson);
        Assert.NotNull(document);
        Assert.Equal(1, service.LastVideoCount);
        Assert.Equal(-100, service.LastChatId);
        Assert.Equal(document, vm.CatalogDocument);

        var bad = await vm.BuildCatalogDocumentAsync("频道", "demochan", "abc", videosJson);
        Assert.Null(bad);
        Assert.Contains("chatId", vm.ErrorMessage);

        var badJson = await vm.BuildCatalogDocumentAsync("频道", "demochan", "-100", "{bad");
        Assert.Null(badJson);
        Assert.Contains("视频 JSON 无效", vm.ErrorMessage);
    }

    [Fact]
    public async Task PluginViewModelLoadsFeedSearchDetailAndVideos()
    {
        var service = new FakePluginService
        {
            FeedResult = new PluginPageResult
            {
                Page = 1,
                HasNext = true,
                Items = new List<PluginItem>
                {
                    new() { Id = "w1", Title = "作品一", Cover = "https://img/1.jpg" },
                    new() { Id = "w2", Title = "作品二" },
                },
            },
            SearchResult = new PluginPageResult
            {
                Page = 2,
                Items = new List<PluginItem> { new() { Id = "w3", Title = "搜索：abc" } },
            },
            DetailResult = new PluginDetail
            {
                Id = "w1",
                Title = "作品一",
                Chapters = new List<PluginChapter> { new() { Id = "ep1", Title = "第 1 集" } },
            },
            VideosResult = new List<PluginVideo>
            {
                new()
                {
                    Url = "https://cdn.example/w1.m3u8",
                    Label = "原画",
                    Format = "hls",
                    Preferred = true,
                    Headers = new Dictionary<string, string> { ["Referer"] = "https://site.example/ep1" },
                },
            },
        };
        var logger = new TestLogger();
        var vm = new PluginViewModel(service, logger);

        var manifest = await vm.LoadAsync("demo", "Park.register({})");
        Assert.NotNull(manifest);
        Assert.Equal("demo", vm.LoadedKey);
        Assert.Equal("home", vm.FeedKey);
        Assert.Contains("Demo Plugin", vm.ManifestSummary);

        Assert.True(await vm.LoadFeedAsync());
        Assert.Equal(2, vm.Items.Count);
        Assert.Equal("home", service.LastFeed);
        Assert.Equal(1, service.LastPage);

        vm.PageText = "2";
        vm.SearchKeyword = "abc";
        Assert.True(await vm.SearchAsync());
        Assert.Single(vm.Items);
        Assert.Equal("abc", service.LastSearch);
        Assert.Equal(2, service.LastPage);

        var detail = await vm.LoadDetailAsync("w1");
        Assert.NotNull(detail);
        Assert.Equal("w1", vm.Detail!.Id);
        Assert.Single(vm.Detail.Chapters);

        var videos = await vm.LoadVideosAsync("w1", "ep1");
        Assert.Single(videos);
        Assert.Single(vm.Videos);
        Assert.Equal("ep1", service.LastEpisode);
        Assert.Equal("https://cdn.example/w1.m3u8", vm.Videos[0].Url);
        Assert.Equal("https://site.example/ep1", vm.Videos[0].Headers!["Referer"]);

        Assert.True(await vm.UnloadAsync());
        Assert.Null(vm.LoadedKey);
        Assert.Null(await vm.LoadAsync("demo", string.Empty));
        Assert.False(string.IsNullOrWhiteSpace(vm.ErrorMessage));
    }

    [Fact]
    public async Task SettingsViewModelPersistsSettingsDataDirectoryAndLogs()
    {
        var directory = Path.Combine(Path.GetTempPath(), "hv-settings-" + Guid.NewGuid().ToString("N"));
        Directory.CreateDirectory(directory);
        try
        {
            var bootstrap = new BootstrapConfigStore(directory);
            var settings = new FakeSettingsService();
            settings.Values[SettingKeys.Theme] = "dark";
            settings.Values[SettingKeys.TdJsonPath] = "C:\\td.dll";
            settings.Values[SettingKeys.LeeparkPath] = "C:\\leepark.exe";
            var logger = new TestLogger();
            var vm = new SettingsViewModel(settings, bootstrap, logger);

            await vm.LoadAsync();
            Assert.Equal("dark", vm.Theme);
            Assert.Equal("C:\\td.dll", vm.TdJsonPath);
            Assert.Equal("C:\\leepark.exe", vm.LeeparkPath);
            Assert.Equal(bootstrap.DefaultDataDirectory, vm.CurrentDataDirectory);
            Assert.Equal(string.Empty, vm.DataDirectory);
            Assert.Equal(logger.LogFilePath, vm.LogFilePath);

            Assert.True(await vm.SaveThemeAsync("LIGHT"));
            Assert.Equal("light", vm.Theme);
            Assert.Equal("light", settings.Values[SettingKeys.Theme]);
            Assert.True(await vm.SaveThemeAsync("nonsense"));
            Assert.Equal("default", settings.Values[SettingKeys.Theme]);

            var customDirectory = Path.Combine(directory, "custom-data");
            vm.DataDirectory = customDirectory;
            Assert.True(vm.SaveDataDirectory());
            Assert.Equal(Path.GetFullPath(customDirectory), vm.CurrentDataDirectory);
            Assert.Equal(customDirectory, new BootstrapConfigStore(directory).Load().DataDirectory);

            vm.DataDirectory = string.Empty;
            Assert.True(vm.SaveDataDirectory());
            Assert.Null(new BootstrapConfigStore(directory).Load().DataDirectory);
            Assert.Equal(bootstrap.DefaultDataDirectory, vm.CurrentDataDirectory);

            vm.TdJsonPath = "D:\\tdjson.dll";
            Assert.True(await vm.SaveTdJsonPathAsync());
            Assert.Equal("D:\\tdjson.dll", settings.Values[SettingKeys.TdJsonPath]);

            vm.LeeparkPath = "D:\\leepark.exe";
            Assert.True(await vm.SaveLeeparkPathAsync());
            Assert.Equal("D:\\leepark.exe", settings.Values[SettingKeys.LeeparkPath]);

            logger.Info("log-line");
            Assert.Contains("log-line", vm.ReadLogText());
        }
        finally
        {
            Directory.Delete(directory, true);
        }
    }

    [Fact]
    public async Task LeeparkViewModelLoadsDetectsAndLaunches()
    {
        var settings = new FakeSettingsService();
        settings.Values[SettingKeys.LeeparkPath] = "C:\\LeePark\\leepark.exe";
        var launcher = new FakeLeeparkLauncher
        {
            Resolution = new LeeparkResolution(true, "C:\\LeePark\\leepark.exe", "已找到 LeePark"),
            LaunchResult = new LeeparkResolution(true, "C:\\LeePark\\leepark.exe", "已启动 LeePark"),
        };
        var vm = new LeeparkViewModel(launcher, settings, "C:\\Shared\\leepark");

        await vm.LoadAsync();
        Assert.True(vm.Found);
        Assert.Equal("C:\\LeePark\\leepark.exe", vm.DetectedPath);
        Assert.Equal("C:\\LeePark\\leepark.exe", launcher.LastPath);
        Assert.Equal("C:\\Shared\\leepark", vm.SharedDataDirectory);

        vm.LeeparkPath = "D:\\leepark.exe";
        Assert.True(vm.Launch());
        Assert.True(launcher.LaunchCalled);
        Assert.Equal("C:\\Shared\\leepark", launcher.LastSharedDataDirectory);
        Assert.Contains("已启动", vm.StatusMessage);

        launcher.LaunchResult = new LeeparkResolution(false, null, "未找到 LeePark");
        Assert.False(vm.Launch());
        Assert.Contains("未找到", vm.ErrorMessage);
    }

    [Fact]
    public async Task LibraryMappingRoundTripsThroughFakeLibrary()
    {
        var library = new FakeLibraryService();
        var clip = MakeClip("x", "Alice", "video", "https://cdn/x.mp4", "标题", "2026-02-01 10:00:00");
        var favorite = CatalogMapping.ToFavorite(clip, 100);
        await library.AddFavoriteAsync(favorite);
        var favorites = await library.ListFavoritesAsync();
        Assert.Single(favorites);
        Assert.Equal("标题", favorites[0].Title);

        var history = CatalogMapping.ToHistory(clip, 500, 1000, false, 200);
        await library.SaveHistoryAsync(history);
        var histories = await library.ListHistoryAsync();
        Assert.Single(histories);
        Assert.Equal(500, histories[0].PositionMs);

        Assert.True(await library.RemoveFavoriteAsync(favorite.SiteKey, favorite.DramaId));
        Assert.True(await library.RemoveHistoryAsync(history.SiteKey, history.DramaId));
        Assert.Empty(await library.ListFavoritesAsync());
        Assert.Empty(await library.ListHistoryAsync());
    }
}
