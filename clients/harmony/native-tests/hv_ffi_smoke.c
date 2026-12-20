/* HolyVideo HarmonyOS 原生桥宿主 FFI 冒烟测试（GPL-3.0-only）。
 * 真实链接 hv_core 动态库（Linux 宿主为 libhv_core.so），验证 C-ABI、JSON 信封、
 * 目录/存储/插件/代理与异步任务；用于 CI 在无 OHOS 设备时验证 hv_core 产物。
 */
#include "hv_core.h"

#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

static int g_failures = 0;

static void check(int condition, const char* label)
{
    if (condition) {
        printf("ok   - %s\n", label);
    } else {
        printf("FAIL - %s\n", label);
        g_failures += 1;
    }
}

static char* take_string(char* raw)
{
    if (raw == NULL) {
        return NULL;
    }
    size_t length = strlen(raw);
    char* copy = (char*)malloc(length + 1);
    if (copy != NULL) {
        memcpy(copy, raw, length + 1);
    }
    hv_string_free(raw);
    return copy;
}

static char* call_raw(uint64_t handle, const char* method, const char* payload)
{
    return take_string(hv_session_call(handle, method, payload));
}

static int is_ok(const char* envelope)
{
    return envelope != NULL
        && strstr(envelope, "\"ok\":true") != NULL
        && strstr(envelope, "\"apiVersion\":1") != NULL;
}

static int has_failure_code(const char* envelope, const char* code)
{
    if (envelope == NULL || strstr(envelope, "\"ok\":false") == NULL) {
        return 0;
    }
    char needle[128];
    snprintf(needle, sizeof(needle), "\"code\":\"%s\"", code);
    return strstr(envelope, needle) != NULL;
}

static char* read_file(const char* path)
{
    FILE* file = fopen(path, "rb");
    if (file == NULL) {
        return NULL;
    }
    if (fseek(file, 0, SEEK_END) != 0) {
        fclose(file);
        return NULL;
    }
    long size = ftell(file);
    if (size < 0) {
        fclose(file);
        return NULL;
    }
    rewind(file);
    char* buffer = (char*)malloc((size_t)size + 1);
    if (buffer == NULL) {
        fclose(file);
        return NULL;
    }
    size_t read = fread(buffer, 1, (size_t)size, file);
    fclose(file);
    buffer[read] = '\0';
    return buffer;
}

static int call_ok(uint64_t handle, const char* method, const char* payload,
                   const char* label, char** out_envelope)
{
    char* envelope = call_raw(handle, method, payload);
    int ok = is_ok(envelope);
    if (!ok) {
        printf("     envelope for %s: %s\n", label, envelope == NULL ? "(null)" : envelope);
    }
    check(ok, label);
    if (out_envelope != NULL) {
        *out_envelope = envelope;
    } else {
        free(envelope);
    }
    return ok;
}

static void call_fail(uint64_t handle, const char* method, const char* payload,
                      const char* code, const char* label)
{
    char* envelope = call_raw(handle, method, payload);
    int ok = has_failure_code(envelope, code);
    if (!ok) {
        printf("     failure envelope for %s: %s\n", label, envelope == NULL ? "(null)" : envelope);
    }
    check(ok, label);
    free(envelope);
}

int main(int argc, char** argv)
{
    check(hv_api_version() == 1, "hv_api_version() == 1");

    char* version = take_string(hv_version_json());
    check(version != NULL && strstr(version, "\"apiVersion\":1") != NULL
        && strstr(version, "\"coreVersion\":") != NULL
        && strstr(version, "\"hv-ffi\"") != NULL, "hv_version_json 返回版本与 crates");
    free(version);
    hv_string_free(NULL);

    uint64_t bad_handle = hv_session_create("{bad json");
    check(bad_handle == 0, "hv_session_create 非法 JSON 返回 0");
    char* last_error = take_string(hv_last_error());
    check(last_error != NULL && strstr(last_error, "\"code\":\"JSON\"") != NULL,
        "hv_last_error 记录 JSON 错误");
    free(last_error);

    uint64_t handle = hv_session_create("{\"databasePath\":\":memory:\"}");
    check(handle > 0, "hv_session_create 内存 SQLite 会话成功");
    if (handle == 0) {
        return 1;
    }

    char* info = take_string(hv_session_info(handle));
    check(is_ok(info), "hv_session_info 返回 OK 信封");
    free(info);

    call_ok(handle, "ping", "{}", "ping", NULL);
    char* caps = NULL;
    call_ok(handle, "capabilities", "{}", "capabilities", &caps);
    check(caps != NULL && strstr(caps, "\"asyncTasks\":true") != NULL, "capabilities 声明 asyncTasks");
    free(caps);

    call_fail(handle, "not.a.method", "{}", "UNSUPPORTED", "未知方法返回 UNSUPPORTED 信封");
    char* invalid_session = call_raw(0, "ping", "{}");
    check(has_failure_code(invalid_session, "NOT_FOUND"), "无效会话句柄返回 NOT_FOUND");
    free(invalid_session);

    const char* catalog_json =
        "{\"meta\":{\"name\":\"演示目录\",\"account\":\"DemoUser\",\"customMeta\":\"keep-me\"},"
        "\"posts\":[{\"account\":\"DemoUser\",\"id\":\"100\",\"url\":\"https://x.com/DemoUser/status/100\","
        "\"caption\":\"caption\",\"created_at_shanghai\":\"2026-02-01 12:00:00\",\"videos\":[{"
        "\"media_type\":\"video\",\"media_key\":\"m1\",\"duration_ms\":15000,\"duration\":\"0:15\","
        "\"width\":1280,\"height\":720,\"preview_image_url\":\"https://pbs.twimg.com/a.jpg\","
        "\"best_mp4_url\":\"https://video.twimg.com/a.mp4\",\"best_mp4_bit_rate\":1200000,"
        "\"customVideoField\":\"keep-video\"}]}]}";
    const char* parse_payload =
        "{\"text\":\"{\\\"meta\\\":{\\\"name\\\":\\\"演示目录\\\",\\\"account\\\":\\\"DemoUser\\\",\\\"customMeta\\\":\\\"keep-me\\\"},"
        "\\\"posts\\\":[{\\\"account\\\":\\\"DemoUser\\\",\\\"id\\\":\\\"100\\\",\\\"url\\\":\\\"https://x.com/DemoUser/status/100\\\","
        "\\\"caption\\\":\\\"caption\\\",\\\"created_at_shanghai\\\":\\\"2026-02-01 12:00:00\\\",\\\"videos\\\":[{"
        "\\\"media_type\\\":\\\"video\\\",\\\"media_key\\\":\\\"m1\\\",\\\"duration_ms\\\":15000,\\\"duration\\\":\\\"0:15\\\","
        "\\\"width\\\":1280,\\\"height\\\":720,\\\"preview_image_url\\\":\\\"https://pbs.twimg.com/a.jpg\\\","
        "\\\"best_mp4_url\\\":\\\"https://video.twimg.com/a.mp4\\\",\\\"best_mp4_bit_rate\\\":1200000,"
        "\\\"customVideoField\\\":\\\"keep-video\\\"}]}]}\"}";
    (void)catalog_json;
    char* parsed = NULL;
    call_ok(handle, "catalog.parse", parse_payload, "catalog.parse", &parsed);
    check(parsed != NULL && strstr(parsed, "\"clipCount\":1") != NULL
        && strstr(parsed, "\"playableCount\":1") != NULL
        && strstr(parsed, "keep-video") != NULL, "catalog.parse 统计与未知字段保留");
    free(parsed);

    call_ok(handle, "catalog.validate", parse_payload, "catalog.validate", NULL);
    call_ok(handle, "catalog.build_clips", parse_payload, "catalog.build_clips", NULL);

    call_ok(handle, "storage.set_setting", "{\"key\":\"ui.theme\",\"value\":\"dark\"}",
        "storage.set_setting", NULL);
    char* setting = NULL;
    call_ok(handle, "storage.get_setting", "{\"key\":\"ui.theme\"}", "storage.get_setting", &setting);
    check(setting != NULL && strstr(setting, "\"value\":\"dark\"") != NULL, "storage.get_setting 值正确");
    free(setting);
    call_ok(handle, "storage.delete_setting", "{\"key\":\"ui.theme\"}", "storage.delete_setting", NULL);

    call_ok(handle, "secrets.set",
        "{\"service\":\"holyvideo.x.cookies\",\"account\":\"default\",\"secret\":\"auth_token=abc\"}",
        "secrets.set", NULL);
    char* secret = NULL;
    call_ok(handle, "secrets.get",
        "{\"service\":\"holyvideo.x.cookies\",\"account\":\"default\"}", "secrets.get", &secret);
    check(secret != NULL && strstr(secret, "\"found\":true") != NULL, "secrets.get 返回 found=true");
    free(secret);

    char* proxy_start = NULL;
    call_ok(handle, "proxy.start", "{\"port\":0}", "proxy.start", &proxy_start);
    check(proxy_start != NULL && strstr(proxy_start, "http://127.0.0.1:") != NULL,
        "proxy.start 返回回环地址");
    free(proxy_start);
    char* route = NULL;
    call_ok(handle, "proxy.add_route",
        "{\"url\":\"https://cdn.example/video.mp4\",\"headers\":{\"Referer\":\"https://example.com/\"}}",
        "proxy.add_route", &route);
    check(route != NULL && strstr(route, "\"localUrl\":\"http://127.0.0.1:") != NULL,
        "proxy.add_route 返回本地回环地址");
    free(route);
    char* proxy_status = NULL;
    call_ok(handle, "proxy.status", "{}", "proxy.status", &proxy_status);
    check(proxy_status != NULL && strstr(proxy_status, "\"running\":true") != NULL
        && strstr(proxy_status, "\"routes\":1") != NULL, "proxy.status 运行中且路由 1 条");
    free(proxy_status);
    call_ok(handle, "proxy.stop", "{}", "proxy.stop", NULL);

    const char* plugin_script =
        "Park.register({\n"
        "  key: 'ffi', name: 'FFI Plugin', version: '1.0.0', type: 'video', category: 'test',\n"
        "  homepage: 'https://example.com', domains: ['example.com'], network: {mode: 'native'},\n"
        "  defaultFeed: 'home', feeds: [{key: 'home', label: '首页'}],\n"
        "  capabilities: {search: true, detail: true, videos: true},\n"
        "  async feed(key, request) { return {items: [{id: 'w1', title: '作品一'}], page: request.page || 1, hasNext: false}; },\n"
        "  async search(request) { return {items: [{id: 'w2', title: String(request.keyword || '')}], page: 1, hasNext: false}; },\n"
        "  async detail(id) { return {id: id, title: '详情-' + id, tags: ['标签']}; },\n"
        "  async videos(id, episodeId) {\n"
        "    return [{url: 'https://cdn.example/' + id + '.m3u8', label: '原画', quality: 1080,\n"
        "             format: 'hls', preferred: true, headers: {Referer: 'https://example.com/' + episodeId}}];\n"
        "  }\n"
        "});\n";
    char* load_payload = NULL;
    size_t load_payload_size = strlen(plugin_script) * 2 + 256;
    load_payload = (char*)malloc(load_payload_size);
    if (load_payload == NULL) {
        printf("FAIL - 无法分配插件 payload 内存\n");
        return 1;
    }
    /* 插件脚本只包含单引号与换行，转义反斜杠/双引号/换行后可以作为 JSON 字符串值。 */
    snprintf(load_payload, load_payload_size, "{\"key\":\"ffi\",\"script\":\"");
    size_t used = strlen(load_payload);
    for (size_t i = 0; plugin_script[i] != '\0'; i++) {
        char c = plugin_script[i];
        if (c == '\n') {
            load_payload[used++] = '\\';
            load_payload[used++] = 'n';
        } else if (c == '"' || c == '\\') {
            load_payload[used++] = '\\';
            load_payload[used++] = c;
        } else {
            load_payload[used++] = c;
        }
    }
    load_payload[used++] = '"';
    load_payload[used++] = '}';
    load_payload[used] = '\0';

    char* loaded = NULL;
    call_ok(handle, "plugin.load", load_payload, "plugin.load", &loaded);
    check(loaded != NULL && strstr(loaded, "\"name\":\"FFI Plugin\"") != NULL,
        "plugin.load 返回 manifest");
    free(loaded);
    free(load_payload);

    char* manifest = NULL;
    call_ok(handle, "plugin.manifest", "{\"key\":\"ffi\"}", "plugin.manifest", &manifest);
    check(manifest != NULL && strstr(manifest, "\"version\":\"1.0.0\"") != NULL, "plugin.manifest 版本正确");
    free(manifest);

    char* feed = NULL;
    call_ok(handle, "plugin.feed", "{\"key\":\"ffi\",\"feed\":\"home\",\"request\":{\"page\":2}}",
        "plugin.feed", &feed);
    check(feed != NULL && strstr(feed, "\"page\":2") != NULL && strstr(feed, "作品一") != NULL,
        "plugin.feed 返回条目与页码");
    free(feed);

    char* search = NULL;
    call_ok(handle, "plugin.search", "{\"key\":\"ffi\",\"request\":{\"keyword\":\"abc\"}}",
        "plugin.search", &search);
    check(search != NULL && strstr(search, "\"id\":\"w2\"") != NULL, "plugin.search 返回条目");
    free(search);

    char* detail = NULL;
    call_ok(handle, "plugin.detail", "{\"key\":\"ffi\",\"id\":\"w1\"}", "plugin.detail", &detail);
    check(detail != NULL && strstr(detail, "详情-w1") != NULL, "plugin.detail 返回标题");
    free(detail);

    char* videos = NULL;
    call_ok(handle, "plugin.videos", "{\"key\":\"ffi\",\"id\":\"w1\",\"episodeId\":\"ep1\"}",
        "plugin.videos", &videos);
    check(videos != NULL && strstr(videos, "https://cdn.example/w1.m3u8") != NULL
        && strstr(videos, "\"preferred\":true") != NULL, "plugin.videos 返回播放地址与 headers");
    free(videos);

    call_fail(handle, "plugin.detail", "{\"key\":\"missing\",\"id\":\"w1\"}",
        "NOT_FOUND", "未加载插件返回 NOT_FOUND");

    uint64_t task = hv_task_submit(handle, "plugin.detail", "{\"key\":\"ffi\",\"id\":\"task-1\"}");
    check(task > 0, "hv_task_submit 返回任务句柄");
    int task_done = 0;
    for (int i = 0; i < 500; i++) {
        char* poll = take_string(hv_task_poll(task));
        if (poll == NULL) {
            break;
        }
        if (strstr(poll, "\"state\":\"done\"") != NULL) {
            check(strstr(poll, "详情-task-1") != NULL, "hv_task_poll 任务完成并返回 value");
            task_done = 1;
            free(poll);
            break;
        }
        if (strstr(poll, "\"state\":\"failed\"") != NULL) {
            printf("     task failed: %s\n", poll);
            free(poll);
            break;
        }
        free(poll);
    }
    check(task_done, "异步任务在轮询窗口内完成");
    check(hv_task_cancel(task) == 0, "已完成任务不可取消");
    char* missing_poll = take_string(hv_task_poll(999999));
    check(has_failure_code(missing_poll, "NOT_FOUND"), "无效任务句柄返回 NOT_FOUND 信封");
    free(missing_poll);

    char* unloaded = NULL;
    call_ok(handle, "plugin.unload", "{\"key\":\"ffi\"}", "plugin.unload", &unloaded);
    check(unloaded != NULL && strstr(unloaded, "\"unloaded\":true") != NULL, "plugin.unload 成功");
    free(unloaded);

    char* tdjson = NULL;
    call_ok(handle, "telegram.tdjson_status", "{}", "telegram.tdjson_status", &tdjson);
    check(tdjson != NULL && strstr(tdjson, "\"loaded\":") != NULL, "telegram.tdjson_status 返回状态对象");
    free(tdjson);

    if (argc > 1) {
        char* leehaven = read_file(argv[1]);
        check(leehaven != NULL && strlen(leehaven) > 100, "读取 rawfile leehaven.js");
        if (leehaven != NULL) {
            size_t file_size = strlen(leehaven);
            char* payload = (char*)malloc(file_size * 2 + 256);
            if (payload != NULL) {
                snprintf(payload, file_size * 2 + 256, "{\"key\":\"Leehaven\",\"script\":\"");
                size_t pos = strlen(payload);
                for (size_t i = 0; leehaven[i] != '\0'; i++) {
                    char c = leehaven[i];
                    if (c == '\n') {
                        payload[pos++] = '\\';
                        payload[pos++] = 'n';
                    } else if (c == '\r') {
                        payload[pos++] = '\\';
                        payload[pos++] = 'r';
                    } else if (c == '"' || c == '\\') {
                        payload[pos++] = '\\';
                        payload[pos++] = c;
                    } else {
                        payload[pos++] = c;
                    }
                }
                payload[pos++] = '"';
                payload[pos++] = '}';
                payload[pos] = '\0';
                char* lee_loaded = NULL;
                call_ok(handle, "plugin.load", payload, "plugin.load 内置 leehaven.js", &lee_loaded);
                check(lee_loaded != NULL && strstr(lee_loaded, "\"name\":\"LeeHaven\"") != NULL,
                    "leehaven.js manifest 名称为 LeeHaven");
                free(lee_loaded);
                call_ok(handle, "plugin.unload", "{\"key\":\"Leehaven\"}",
                    "plugin.unload Leehaven", NULL);
                free(payload);
            }
            free(leehaven);
        }
    }

    check(hv_session_destroy(handle) == 1, "hv_session_destroy 首次返回 1");
    check(hv_session_destroy(handle) == 0, "hv_session_destroy 重复返回 0");

    printf("\n%d failure(s)\n", g_failures);
    return g_failures == 0 ? 0 : 1;
}
