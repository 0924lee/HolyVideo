using System.Collections.Concurrent;
using System.Net;
using System.Net.Sockets;
using System.Text;
using System.Text.Json;
using System.Text.Json.Nodes;
using HolyVideo.Windows.Core.Interop;
using HolyVideo.Windows.Core.Models;
using HolyVideo.Windows.Core.Services;
using HolyVideo.Windows.Core.Utilities;
using Xunit;

namespace HolyVideo.Windows.Tests;

/// <summary>
/// 真实加载 hv_core.dll 的 FFI 冒烟测试：
/// 版本、会话、目录解析、SQLite 存储 CRUD、错误信封、本地回环代理与异步任务。
/// </summary>
public sealed class FfiSmokeTests
{
    [Fact]
    public void VersionAndSessionOpen()
    {
        Assert.Equal(1u, HvCoreNative.ExpectedApiVersion);
        Assert.Equal(1u, HvCoreNative.ApiVersion());

        var versionJson = HvCoreNative.VersionJson();
        using var document = JsonDocument.Parse(versionJson);
        Assert.Equal(1, document.RootElement.GetProperty("apiVersion").GetInt32());
        Assert.False(string.IsNullOrWhiteSpace(document.RootElement.GetProperty("coreVersion").GetString()));
        Assert.True(document.RootElement.GetProperty("crates").GetArrayLength() >= 8);

        using var client = HvCoreClient.Open();
        Assert.True(client.IsOpen);
        Assert.Equal("hv_core.dll", client.LibraryName);

        var info = client.GetSessionInfo();
        Assert.NotNull(info);
        Assert.Equal(1, info!["apiVersion"]!.GetValue<int>());
        Assert.False(string.IsNullOrWhiteSpace(info["coreVersion"]!.GetValue<string>()));

        var ping = client.Call("ping");
        Assert.NotNull(ping);
        Assert.True(ping!["pong"]!.GetValue<bool>());
        Assert.Equal(1, ping["apiVersion"]!.GetValue<int>());

        var caps = client.Call("capabilities");
        Assert.NotNull(caps);
        Assert.True(caps!["sync"]!.GetValue<bool>());
        Assert.True(caps["asyncTasks"]!.GetValue<bool>());
    }

    [Fact]
    public void CatalogParseAndBuildClips()
    {
        var catalogText = """
        {
          "meta": {"name": "演示目录", "account": "DemoUser", "customMeta": "keep-me"},
          "posts": [{
            "account": "DemoUser",
            "id": "100",
            "url": "https://x.com/DemoUser/status/100",
            "caption": "caption",
            "created_at_shanghai": "2026-02-01 12:00:00",
            "unknownPostField": {"a": 1},
            "videos": [{
              "media_type": "video",
              "media_key": "m1",
              "duration_ms": 15000,
              "duration": "0:15",
              "width": 1280,
              "height": 720,
              "preview_image_url": "https://pbs.twimg.com/a.jpg",
              "best_mp4_url": "https://video.twimg.com/a.mp4",
              "best_mp4_bit_rate": 1200000,
              "customVideoField": "keep-video",
              "variants": [{"url": "https://video.twimg.com/a.mp4", "width": 1280, "height": 720, "bitRate": 1200000, "contentType": "video/mp4", "label": "720p"}]
            }]
          }]
        }
        """;

        using var client = HvCoreClient.Open();
        var value = client.Call("catalog.parse", new Dictionary<string, object?> { ["text"] = catalogText, ["validate"] = true });
        Assert.NotNull(value);
        Assert.Equal(1, value!["postCount"]!.GetValue<int>());
        Assert.Equal(1, value["videoCount"]!.GetValue<int>());
        Assert.Equal(1, value["clipCount"]!.GetValue<int>());
        Assert.Equal(1, value["playableCount"]!.GetValue<int>());
        Assert.Equal("keep-me", value["catalog"]!["meta"]!["customMeta"]!.GetValue<string>());
        Assert.Equal("keep-video", value["catalog"]!["posts"]![0]!["videos"]![0]!["customVideoField"]!.GetValue<string>());
        Assert.Contains("keep-video", value["canonicalJson"]!.GetValue<string>());

        var parsed = JsonSupport.Deserialize<CatalogParseResult>(value);
        Assert.NotNull(parsed);
        Assert.Equal("演示目录", parsed!.Catalog.Meta.Name);
        Assert.Single(parsed.Catalog.Posts);

        var built = client.Call("catalog.build_clips", new Dictionary<string, object?> { ["text"] = catalogText });
        Assert.NotNull(built);
        var clips = built!["clips"]!.AsArray();
        Assert.Single(clips);
        Assert.Equal("https://video.twimg.com/a.mp4", clips[0]!["mp4Url"]!.GetValue<string>());
        Assert.Equal(0, built["duplicatesSkipped"]!.GetValue<int>());
    }

    [Fact]
    public async Task StorageCrudWithRealSqlite()
    {
        var directory = Path.Combine(Path.GetTempPath(), "hv-storage-" + Guid.NewGuid().ToString("N"));
        Directory.CreateDirectory(directory);
        var databasePath = Path.Combine(directory, "test.db");
        try
        {
            using (var client = HvCoreClient.Open(databasePath))
            {
                client.Call("storage.set_setting", new Dictionary<string, object?> { ["key"] = "player_loop", ["value"] = "true" });
                var setting = client.Call("storage.get_setting", new Dictionary<string, object?> { ["key"] = "player_loop" });
                Assert.Equal("true", setting!["value"]!.GetValue<string>());
                var all = client.Call("storage.all_settings");
                Assert.Equal("true", all!["player_loop"]!.GetValue<string>());
                var deleted = client.Call("storage.delete_setting", new Dictionary<string, object?> { ["key"] = "player_loop" });
                Assert.True(deleted!["deleted"]!.GetValue<bool>());

                var catalog = new CatalogRecord
                {
                    Id = "cat-1",
                    Name = "目录",
                    SourceKind = "imported",
                    FileName = "a.json",
                    StoredPath = "/tmp/a.json",
                    ImportedAt = 1,
                    ClipCount = 1,
                    PlayableCount = 1,
                    CustomName = string.Empty,
                    SourcePlatform = "x",
                    SourceAccounts = "DemoUser",
                    RefreshedAt = 0,
                    CoverUrl = string.Empty,
                    ListOrder = 0,
                };
                await client.CallAsync("storage.upsert_catalog", new Dictionary<string, object?> { ["catalog"] = catalog });
                var catalogs = JsonSupport.Deserialize<List<CatalogRecord>>(client.Call("storage.catalogs"));
                Assert.NotNull(catalogs);
                Assert.Single(catalogs!);
                Assert.Equal("cat-1", catalogs![0].Id);

                var fetched = client.Call("storage.catalog", new Dictionary<string, object?> { ["id"] = "cat-1" });
                var fetchedRecord = JsonSupport.Deserialize<CatalogRecord>(fetched!["catalog"]);
                Assert.NotNull(fetchedRecord);
                Assert.Equal("目录", fetchedRecord!.Name);

                var clip = new ClipRecord
                {
                    CatalogId = "cat-1",
                    ItemKey = "100#m1",
                    PostId = "100",
                    MediaKey = "m1",
                    Account = "DemoUser",
                    PostUrl = "https://x.com/DemoUser/status/100",
                    Caption = "c",
                    CreatedAtShanghai = "2026-02-01 12:00:00",
                    CreatedAtEpochMs = 1,
                    PossiblySensitive = false,
                    MediaType = "video",
                    DurationMs = 15000,
                    DurationLabel = "0:15",
                    Width = 1280,
                    Height = 720,
                    PreviewImageUrl = string.Empty,
                    Mp4Url = "https://video.twimg.com/a.mp4",
                    BitRate = 1200000,
                    SortIndex = 0,
                    VariantsJson = "[]",
                };
                await client.CallAsync("storage.upsert_clips", new Dictionary<string, object?> { ["clips"] = new[] { clip } });
                var clips = JsonSupport.Deserialize<List<ClipRecord>>(
                    client.Call("storage.clips_for_catalog", new Dictionary<string, object?> { ["catalogId"] = "cat-1" }));
                Assert.NotNull(clips);
                Assert.Single(clips!);
                Assert.Equal("100#m1", clips![0].ItemKey);

                var favorite = new FavoriteRecord
                {
                    SiteKey = "site",
                    DramaId = "d1",
                    Title = "剧",
                    CoverUrl = string.Empty,
                    Rating = "9",
                    CategoryTag = "tag",
                    TotalEpisodes = 12,
                    Finished = 0,
                    Stream = string.Empty,
                    CreatedAt = 5,
                };
                await client.CallAsync("storage.upsert_favorite", new Dictionary<string, object?> { ["favorite"] = favorite });
                var favorites = JsonSupport.Deserialize<List<FavoriteRecord>>(client.Call("storage.favorites"));
                Assert.NotNull(favorites);
                Assert.Single(favorites!);
                Assert.Equal("剧", favorites![0].Title);
                var removedFavorite = client.Call("storage.delete_favorite", new Dictionary<string, object?> { ["siteKey"] = "site", ["dramaId"] = "d1" });
                Assert.True(removedFavorite!["deleted"]!.GetValue<bool>());

                var history = new HistoryRecord
                {
                    SiteKey = "site",
                    DramaId = "d1",
                    Title = "剧",
                    CoverUrl = string.Empty,
                    EpisodeIndex = 0,
                    EpisodeTitle = "第1集",
                    LineIndex = 0,
                    LineName = "线路",
                    TotalEpisodes = 12,
                    PositionMs = 1000,
                    DurationMs = 60000,
                    LastWatchedAt = 9,
                    Stream = string.Empty,
                    Score = string.Empty,
                    CategoryTag = "tag",
                    Finished = 0,
                };
                await client.CallAsync("storage.upsert_history", new Dictionary<string, object?> { ["history"] = history });
                var histories = JsonSupport.Deserialize<List<HistoryRecord>>(client.Call("storage.history"));
                Assert.NotNull(histories);
                Assert.Single(histories!);
                Assert.Equal(1000, histories![0].PositionMs);
                var removedHistory = client.Call("storage.delete_history", new Dictionary<string, object?> { ["siteKey"] = "site", ["dramaId"] = "d1" });
                Assert.True(removedHistory!["deleted"]!.GetValue<bool>());

                var deletedCatalog = client.Call("storage.delete_catalog", new Dictionary<string, object?> { ["id"] = "cat-1" });
                Assert.True(deletedCatalog!["deleted"]!.GetValue<bool>());
                await client.CallAsync("storage.set_setting", new Dictionary<string, object?> { ["key"] = "persist", ["value"] = "yes" });
            }

            // 重新打开同一 SQLite 文件验证真实持久化。
            using (var reopened = HvCoreClient.Open(databasePath))
            {
                var persisted = reopened.Call("storage.get_setting", new Dictionary<string, object?> { ["key"] = "persist" });
                Assert.Equal("yes", persisted!["value"]!.GetValue<string>());
            }
        }
        finally
        {
            try
            {
                Directory.Delete(directory, true);
            }
            catch
            {
                // 清理失败不影响断言结果。
            }
        }
    }

    [Fact]
    public void ErrorEnvelopeMapsToHvCoreException()
    {
        using var client = HvCoreClient.Open();

        var unsupported = Assert.Throws<HvCoreException>(() => client.Call("not.a.method"));
        Assert.Equal("UNSUPPORTED", unsupported.Code);
        Assert.False(string.IsNullOrWhiteSpace(unsupported.Message));
        Assert.Equal(1, JsonNode.Parse(unsupported.RawJson!)!["apiVersion"]!.GetValue<int>());

        var invalidCatalog = """{"meta":{},"posts":[{"id":"1","videos":[]},{"id":"1","videos":[]}]}""";
        var validation = Assert.Throws<HvCoreException>(() => client.Call(
            "catalog.parse",
            new Dictionary<string, object?> { ["text"] = invalidCatalog, ["validate"] = true }));
        Assert.Equal("VALIDATION", validation.Code);
        Assert.False(string.IsNullOrWhiteSpace(validation.Message));

        client.Dispose();
        var closed = Assert.Throws<HvCoreException>(() => client.Call("ping"));
        Assert.Equal("SESSION_CLOSED", closed.Code);

        // 无效数据库路径触发 hv_last_error 错误 JSON 解析。
        var directory = Path.Combine(Path.GetTempPath(), "hv-open-dir-" + Guid.NewGuid().ToString("N"));
        Directory.CreateDirectory(directory);
        try
        {
            var openFailure = Assert.Throws<HvCoreException>(() => HvCoreClient.Open(directory));
            Assert.False(string.IsNullOrWhiteSpace(openFailure.Code));
            Assert.False(string.IsNullOrWhiteSpace(openFailure.Message));
        }
        finally
        {
            Directory.Delete(directory, true);
        }
    }

    [Fact]
    public async Task ProxyLoopbackForwardsHeadersAndRange()
    {
        var listener = new TcpListener(IPAddress.Loopback, 0);
        listener.Start();
        var upstreamPort = ((IPEndPoint)listener.LocalEndpoint).Port;
        var captured = new TaskCompletionSource<Dictionary<string, string>>(TaskCreationOptions.RunContinuationsAsynchronously);
        using var timeout = new CancellationTokenSource(TimeSpan.FromSeconds(30));
        var serverTask = Task.Run(async () =>
        {
            try
            {
                using var tcp = await listener.AcceptTcpClientAsync(timeout.Token);
                using var stream = tcp.GetStream();
                var buffer = new List<byte>();
                var one = new byte[1];
                while (buffer.Count < 65536)
                {
                    var read = await stream.ReadAsync(one.AsMemory(0, 1), timeout.Token);
                    if (read == 0)
                    {
                        break;
                    }

                    buffer.Add(one[0]);
                    if (buffer.Count >= 4
                        && buffer[^4] == (byte)'\r' && buffer[^3] == (byte)'\n'
                        && buffer[^2] == (byte)'\r' && buffer[^1] == (byte)'\n')
                    {
                        break;
                    }
                }

                var text = Encoding.ASCII.GetString(buffer.ToArray());
                var headers = new Dictionary<string, string>(StringComparer.OrdinalIgnoreCase);
                var lines = text.Split("\r\n", StringSplitOptions.RemoveEmptyEntries);
                foreach (var line in lines.Skip(1))
                {
                    var index = line.IndexOf(':');
                    if (index > 0)
                    {
                        headers[line[..index].Trim()] = line[(index + 1)..].Trim();
                    }
                }

                captured.TrySetResult(headers);
                const string response = "HTTP/1.1 206 Partial Content\r\n"
                    + "Content-Type: video/mp4\r\n"
                    + "Content-Length: 5\r\n"
                    + "Content-Range: bytes 0-4/11\r\n"
                    + "Accept-Ranges: bytes\r\n"
                    + "Connection: close\r\n\r\nhello";
                var bytes = Encoding.ASCII.GetBytes(response);
                await stream.WriteAsync(bytes, timeout.Token);
                await stream.FlushAsync(timeout.Token);

                // 优雅半关闭：先发 FIN，再继续读取直到对端（ureq/代理）关闭或短暂超时，
                // 避免 Windows 在接收缓冲区仍有未读数据时直接 Dispose 触发 RST，
                // 导致代理或 HttpClient 读到 WSAECONNABORTED。
                try
                {
                    tcp.Client.Shutdown(SocketShutdown.Send);
                }
                catch (SocketException)
                {
                    // 对端已经关闭时忽略。
                }

                try
                {
                    using var drainTimeout = CancellationTokenSource.CreateLinkedTokenSource(timeout.Token);
                    drainTimeout.CancelAfter(TimeSpan.FromSeconds(2));
                    var drain = new byte[256];
                    while (await stream.ReadAsync(drain.AsMemory(0, drain.Length), drainTimeout.Token) > 0)
                    {
                    }
                }
                catch (OperationCanceledException)
                {
                    // 对端未及时关闭连接时，超时后正常释放 socket。
                }
                catch (IOException)
                {
                    // 对端重置或关闭连接属于正常收尾。
                }
                catch (SocketException)
                {
                }
            }
            catch (OperationCanceledException)
            {
                captured.TrySetCanceled();
            }
            catch (Exception error)
            {
                captured.TrySetException(error);
            }
        });

        try
        {
            using var client = HvCoreClient.Open();
            var started = client.Call("proxy.start", new Dictionary<string, object?> { ["port"] = 0 });
            Assert.NotNull(started);
            var address = started!["address"]!.GetValue<string>();
            Assert.StartsWith("127.0.0.1:", address);

            var upstreamUrl = $"http://127.0.0.1:{upstreamPort}/media/clip.mp4";
            var route = client.Call(
                "proxy.add_route",
                new Dictionary<string, object?>
                {
                    ["url"] = upstreamUrl,
                    ["headers"] = new Dictionary<string, string>
                    {
                        ["Referer"] = "https://site.example/watch",
                        ["Cookie"] = "sid=ffi",
                        ["User-Agent"] = "FFIProxy/1.0",
                    },
                });
            Assert.NotNull(route);
            var localUrl = route!["localUrl"]!.GetValue<string>();
            Assert.StartsWith("http://127.0.0.1:", localUrl);

            using var http = new HttpClient { Timeout = TimeSpan.FromSeconds(15) };
            using var request = new HttpRequestMessage(HttpMethod.Get, localUrl);
            request.Headers.TryAddWithoutValidation("Range", "bytes=0-4");
            using var response = await http.SendAsync(request);
            Assert.Equal(HttpStatusCode.PartialContent, response.StatusCode);
            Assert.Equal("hello", await response.Content.ReadAsStringAsync());
            var contentRange = response.Content.Headers.TryGetValues("Content-Range", out var values)
                ? values.FirstOrDefault()
                : null;
            Assert.Equal("bytes 0-4/11", contentRange);

            var upstreamHeaders = await captured.Task.WaitAsync(TimeSpan.FromSeconds(10));
            Assert.Equal("bytes=0-4", upstreamHeaders["Range"]);
            Assert.Equal("https://site.example/watch", upstreamHeaders["Referer"]);
            Assert.Equal("sid=ffi", upstreamHeaders["Cookie"]);
            Assert.Equal("FFIProxy/1.0", upstreamHeaders["User-Agent"]);

            var status = client.Call("proxy.status");
            Assert.True(status!["running"]!.GetValue<bool>());
            Assert.Equal(1, status["routes"]!.GetValue<int>());
            var stopped = client.Call("proxy.stop");
            Assert.True(stopped!["stopped"]!.GetValue<bool>());
            var statusAfter = client.Call("proxy.status");
            Assert.False(statusAfter!["running"]!.GetValue<bool>());
        }
        finally
        {
            listener.Stop();
            timeout.Cancel();
            try
            {
                await serverTask;
            }
            catch (OperationCanceledException)
            {
            }
            catch (ObjectDisposedException)
            {
            }
            catch (SocketException)
            {
            }
        }
    }

    [Fact]
    public async Task CatalogServiceImportExportWithRealCore()
    {
        var directory = Path.Combine(Path.GetTempPath(), "hv-catalog-real-" + Guid.NewGuid().ToString("N"));
        Directory.CreateDirectory(directory);
        try
        {
            const string catalogText = """
            {"meta":{"name":"真实目录","source":"x","account":"DemoUser","post_count":1,"customMeta":"keep"},"posts":[{"account":"DemoUser","id":"200","url":"https://x.com/DemoUser/status/200","caption":"caption","created_at_shanghai":"2026-02-01 12:00:00","videos":[{"media_type":"video","media_key":"m2","duration_ms":15000,"duration":"0:15","width":1280,"height":720,"preview_image_url":"https://pbs.twimg.com/b.jpg","best_mp4_url":"https://video.twimg.com/b.mp4","best_mp4_bit_rate":1200000,"customVideoField":"keep-video","variants":[{"url":"https://video.twimg.com/b.mp4","width":1280,"height":720,"bitRate":1200000,"contentType":"video/mp4"}]}]}]}
            """;

            using var client = HvCoreClient.Open();
            var service = new CatalogService(client, directory);
            var imported = await service.ImportCatalogAsync(catalogText, "real.json");
            Assert.Equal("真实目录", imported.Record.Name);
            Assert.Equal("x", imported.Record.SourcePlatform);
            Assert.Equal(1, imported.Record.ClipCount);
            Assert.Equal(1, imported.Record.PlayableCount);
            Assert.True(File.Exists(imported.Record.StoredPath));

            var catalogs = await service.ListCatalogsAsync();
            Assert.Single(catalogs);
            Assert.Equal(imported.Record.Id, catalogs[0].Id);

            var clips = await service.LoadClipsAsync(imported.Record.Id);
            Assert.Single(clips);
            Assert.Equal("200#m2", clips[0].ItemKey);
            Assert.Equal("caption", clips[0].Caption);
            Assert.Equal("https://video.twimg.com/b.mp4", clips[0].Mp4Url);

            var exported = await service.ExportCatalogJsonAsync(imported.Record.Id);
            Assert.Contains("keep-video", exported);
            Assert.Contains("customMeta", exported);

            Assert.True(await service.DeleteCatalogAsync(imported.Record.Id));
            Assert.Empty(await service.ListCatalogsAsync());
            Assert.False(File.Exists(imported.Record.StoredPath));
        }
        finally
        {
            try
            {
                Directory.Delete(directory, true);
            }
            catch
            {
                // 清理失败不影响断言结果。
            }
        }
    }

    [Fact]
    public async Task AsyncTaskPollingWithPlugin()
    {
        const string script = """
        Park.register({
          key: 'ffi-test', name: 'FFI Test', version: '1.0.0', type: 'video', category: 'other',
          homepage: 'https://example.com', domains: ['example.com'], network: {mode: 'native'},
          defaultFeed: 'home', feeds: [{key: 'home', label: '首页'}],
          async detail(id) { return {id: id, title: '详情-' + id, tags: ['标签']}; }
        });
        """;

        using var client = HvCoreClient.Open();
        var loaded = await client.CallAsync("plugin.load", new Dictionary<string, object?> { ["key"] = "ffi-test", ["script"] = script });
        Assert.NotNull(loaded);
        Assert.Equal("FFI Test", loaded!["manifest"]!["name"]!.GetValue<string>());

        var states = new ConcurrentBag<string>();
        var value = await client.ExecuteTaskAsync(
            "plugin.detail",
            new Dictionary<string, object?> { ["key"] = "ffi-test", ["id"] = "task-1" },
            TimeSpan.FromMilliseconds(20),
            CancellationToken.None,
            state => states.Add(state));
        Assert.NotNull(value);
        Assert.Equal("详情-task-1", value!["title"]!.GetValue<string>());
        Assert.Contains("done", states);

        var unloaded = await client.CallAsync("plugin.unload", new Dictionary<string, object?> { ["key"] = "ffi-test" });
        Assert.True(unloaded!["unloaded"]!.GetValue<bool>());
    }
}
