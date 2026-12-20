// HolyVideo hv_core N-API bridge for HarmonyOS NEXT (GPL-3.0-only).
// 所有从 hv_core 返回的 char* 都会先复制到 std::string，再调用 hv_string_free 释放。
#include <napi/native_api.h>

#include "hv_core.h"

#include <cerrno>
#include <cstdint>
#include <cstdlib>
#include <string>

namespace {

constexpr int kKindSessionInfo = 1;
constexpr int kKindSessionCall = 2;
constexpr int kKindTaskSubmit = 3;
constexpr int kKindTaskPoll = 4;

std::string TakeCoreString(char* raw)
{
    if (raw == nullptr) {
        return std::string();
    }
    std::string copied(raw);
    hv_string_free(raw);
    return copied;
}

napi_value MakeString(napi_env env, const std::string& text)
{
    napi_value result = nullptr;
    if (napi_create_string_utf8(env, text.c_str(), text.size(), &result) != napi_ok) {
        return nullptr;
    }
    return result;
}

napi_value MakeBool(napi_env env, bool value)
{
    napi_value result = nullptr;
    if (napi_get_boolean(env, value, &result) != napi_ok) {
        return nullptr;
    }
    return result;
}

bool ReadStringValue(napi_env env, napi_value value, std::string* out)
{
    if (env == nullptr || value == nullptr || out == nullptr) {
        return false;
    }
    napi_valuetype type = napi_undefined;
    if (napi_typeof(env, value, &type) != napi_ok || type != napi_string) {
        return false;
    }
    size_t length = 0;
    if (napi_get_value_string_utf8(env, value, nullptr, 0, &length) != napi_ok) {
        return false;
    }
    std::string buffer(length + 1, '\0');
    size_t copied = 0;
    if (napi_get_value_string_utf8(env, value, &buffer[0], length + 1, &copied) != napi_ok) {
        return false;
    }
    out->assign(buffer.data(), copied);
    return true;
}

bool ReadArg(napi_env env, size_t argc, napi_value* argv, size_t index,
             bool optional, const char* fallback, std::string* out)
{
    if (index < argc && ReadStringValue(env, argv[index], out)) {
        return true;
    }
    if (optional) {
        *out = fallback == nullptr ? std::string() : std::string(fallback);
        return true;
    }
    out->clear();
    return false;
}

bool ParseHandle(const std::string& text, uint64_t* out)
{
    if (text.empty()) {
        return false;
    }
    errno = 0;
    char* end = nullptr;
    unsigned long long value = std::strtoull(text.c_str(), &end, 10);
    if (errno != 0 || end == text.c_str() || *end != '\0') {
        return false;
    }
    *out = static_cast<uint64_t>(value);
    return true;
}

napi_value ApiVersion(napi_env env, napi_callback_info info)
{
    (void)info;
    napi_value result = nullptr;
    napi_create_uint32(env, hv_api_version(), &result);
    return result;
}

napi_value VersionJson(napi_env env, napi_callback_info info)
{
    (void)info;
    return MakeString(env, TakeCoreString(hv_version_json()));
}

napi_value LastError(napi_env env, napi_callback_info info)
{
    (void)info;
    return MakeString(env, TakeCoreString(hv_last_error()));
}

napi_value SessionCreate(napi_env env, napi_callback_info info)
{
    size_t argc = 1;
    napi_value argv[1] = {nullptr};
    napi_get_cb_info(env, info, &argc, argv, nullptr, nullptr);
    std::string config;
    ReadArg(env, argc, argv, 0, true, "{}", &config);
    uint64_t handle = hv_session_create(config.c_str());
    return MakeString(env, std::to_string(handle));
}

napi_value SessionDestroy(napi_env env, napi_callback_info info)
{
    size_t argc = 1;
    napi_value argv[1] = {nullptr};
    napi_get_cb_info(env, info, &argc, argv, nullptr, nullptr);
    std::string handleText;
    uint64_t handle = 0;
    if (!ReadStringValue(env, argc > 0 ? argv[0] : nullptr, &handleText)
        || !ParseHandle(handleText, &handle) || handle == 0) {
        return MakeBool(env, false);
    }
    return MakeBool(env, hv_session_destroy(handle) == 1);
}

napi_value SessionInfo(napi_env env, napi_callback_info info)
{
    size_t argc = 1;
    napi_value argv[1] = {nullptr};
    napi_get_cb_info(env, info, &argc, argv, nullptr, nullptr);
    std::string handleText;
    uint64_t handle = 0;
    if (!ReadStringValue(env, argc > 0 ? argv[0] : nullptr, &handleText)
        || !ParseHandle(handleText, &handle)) {
        return MakeString(env, std::string());
    }
    return MakeString(env, TakeCoreString(hv_session_info(handle)));
}

napi_value SessionCall(napi_env env, napi_callback_info info)
{
    size_t argc = 3;
    napi_value argv[3] = {nullptr, nullptr, nullptr};
    napi_get_cb_info(env, info, &argc, argv, nullptr, nullptr);
    std::string handleText;
    std::string method;
    std::string payload;
    if (!ReadStringValue(env, argc > 0 ? argv[0] : nullptr, &handleText)
        || !ReadArg(env, argc, argv, 1, false, nullptr, &method)
        || !ReadArg(env, argc, argv, 2, true, "{}", &payload)) {
        return MakeString(env, std::string());
    }
    uint64_t handle = 0;
    ParseHandle(handleText, &handle);
    return MakeString(env, TakeCoreString(hv_session_call(handle, method.c_str(), payload.c_str())));
}

napi_value TaskSubmit(napi_env env, napi_callback_info info)
{
    size_t argc = 3;
    napi_value argv[3] = {nullptr, nullptr, nullptr};
    napi_get_cb_info(env, info, &argc, argv, nullptr, nullptr);
    std::string handleText;
    std::string method;
    std::string payload;
    if (!ReadStringValue(env, argc > 0 ? argv[0] : nullptr, &handleText)
        || !ReadArg(env, argc, argv, 1, false, nullptr, &method)
        || !ReadArg(env, argc, argv, 2, true, "{}", &payload)) {
        return MakeString(env, "0");
    }
    uint64_t handle = 0;
    ParseHandle(handleText, &handle);
    uint64_t task = hv_task_submit(handle, method.c_str(), payload.c_str());
    return MakeString(env, std::to_string(task));
}

napi_value TaskPoll(napi_env env, napi_callback_info info)
{
    size_t argc = 1;
    napi_value argv[1] = {nullptr};
    napi_get_cb_info(env, info, &argc, argv, nullptr, nullptr);
    std::string taskText;
    uint64_t task = 0;
    if (!ReadStringValue(env, argc > 0 ? argv[0] : nullptr, &taskText)
        || !ParseHandle(taskText, &task)) {
        return MakeString(env, std::string());
    }
    return MakeString(env, TakeCoreString(hv_task_poll(task)));
}

napi_value TaskCancel(napi_env env, napi_callback_info info)
{
    size_t argc = 1;
    napi_value argv[1] = {nullptr};
    napi_get_cb_info(env, info, &argc, argv, nullptr, nullptr);
    std::string taskText;
    uint64_t task = 0;
    if (!ReadStringValue(env, argc > 0 ? argv[0] : nullptr, &taskText)
        || !ParseHandle(taskText, &task) || task == 0) {
        return MakeBool(env, false);
    }
    return MakeBool(env, hv_task_cancel(task) == 1);
}

struct AsyncWorkData {
    napi_async_work work = nullptr;
    napi_deferred deferred = nullptr;
    int kind = 0;
    uint64_t handle = 0;
    uint64_t taskHandle = 0;
    std::string method;
    std::string payload;
    std::string result;
};

void ExecuteAsync(napi_env env, void* raw)
{
    (void)env;
    AsyncWorkData* data = static_cast<AsyncWorkData*>(raw);
    if (data == nullptr) {
        return;
    }
    switch (data->kind) {
        case kKindSessionInfo:
            data->result = TakeCoreString(hv_session_info(data->handle));
            break;
        case kKindSessionCall:
            data->result = TakeCoreString(
                hv_session_call(data->handle, data->method.c_str(), data->payload.c_str()));
            break;
        case kKindTaskSubmit: {
            uint64_t task = hv_task_submit(data->handle, data->method.c_str(), data->payload.c_str());
            data->result = std::to_string(task);
            break;
        }
        case kKindTaskPoll:
            data->result = TakeCoreString(hv_task_poll(data->taskHandle));
            break;
        default:
            data->result.clear();
            break;
    }
}

void CompleteAsync(napi_env env, napi_status status, void* raw)
{
    AsyncWorkData* data = static_cast<AsyncWorkData*>(raw);
    if (data == nullptr) {
        return;
    }
    if (status == napi_ok) {
        napi_value value = MakeString(env, data->result);
        napi_resolve_deferred(env, data->deferred, value);
    } else {
        napi_value message = MakeString(env, "原生异步任务执行失败。");
        napi_value error = nullptr;
        napi_create_error(env, nullptr, message, &error);
        napi_reject_deferred(env, data->deferred, error);
    }
    if (data->work != nullptr) {
        napi_delete_async_work(env, data->work);
    }
    delete data;
}

napi_value StartAsync(napi_env env, AsyncWorkData* data, const char* name)
{
    napi_value promise = nullptr;
    if (napi_create_promise(env, &data->deferred, &promise) != napi_ok) {
        delete data;
        return MakeString(env, std::string());
    }
    napi_value resourceName = MakeString(env, name);
    napi_status status = napi_create_async_work(
        env, nullptr, resourceName, ExecuteAsync, CompleteAsync, data, &data->work);
    if (status != napi_ok) {
        napi_value message = MakeString(env, "无法创建原生异步任务。");
        napi_value error = nullptr;
        napi_create_error(env, nullptr, message, &error);
        napi_reject_deferred(env, data->deferred, error);
        delete data;
        return promise;
    }
    status = napi_queue_async_work(env, data->work);
    if (status != napi_ok) {
        napi_delete_async_work(env, data->work);
        napi_value message = MakeString(env, "无法排入原生异步任务。");
        napi_value error = nullptr;
        napi_create_error(env, nullptr, message, &error);
        napi_reject_deferred(env, data->deferred, error);
        delete data;
        return promise;
    }
    return promise;
}

napi_value SessionInfoAsync(napi_env env, napi_callback_info info)
{
    size_t argc = 1;
    napi_value argv[1] = {nullptr};
    napi_get_cb_info(env, info, &argc, argv, nullptr, nullptr);
    std::string handleText;
    AsyncWorkData* data = new AsyncWorkData();
    data->kind = kKindSessionInfo;
    uint64_t handle = 0;
    if (ReadStringValue(env, argc > 0 ? argv[0] : nullptr, &handleText)) {
        ParseHandle(handleText, &handle);
    }
    data->handle = handle;
    return StartAsync(env, data, "hv_core_session_info");
}

napi_value SessionCallAsync(napi_env env, napi_callback_info info)
{
    size_t argc = 3;
    napi_value argv[3] = {nullptr, nullptr, nullptr};
    napi_get_cb_info(env, info, &argc, argv, nullptr, nullptr);
    std::string handleText;
    AsyncWorkData* data = new AsyncWorkData();
    data->kind = kKindSessionCall;
    uint64_t handle = 0;
    if (ReadStringValue(env, argc > 0 ? argv[0] : nullptr, &handleText)) {
        ParseHandle(handleText, &handle);
    }
    data->handle = handle;
    ReadArg(env, argc, argv, 1, true, "", &data->method);
    ReadArg(env, argc, argv, 2, true, "{}", &data->payload);
    return StartAsync(env, data, "hv_core_session_call");
}

napi_value TaskSubmitAsync(napi_env env, napi_callback_info info)
{
    size_t argc = 3;
    napi_value argv[3] = {nullptr, nullptr, nullptr};
    napi_get_cb_info(env, info, &argc, argv, nullptr, nullptr);
    std::string handleText;
    AsyncWorkData* data = new AsyncWorkData();
    data->kind = kKindTaskSubmit;
    uint64_t handle = 0;
    if (ReadStringValue(env, argc > 0 ? argv[0] : nullptr, &handleText)) {
        ParseHandle(handleText, &handle);
    }
    data->handle = handle;
    ReadArg(env, argc, argv, 1, true, "", &data->method);
    ReadArg(env, argc, argv, 2, true, "{}", &data->payload);
    return StartAsync(env, data, "hv_core_task_submit");
}

napi_value TaskPollAsync(napi_env env, napi_callback_info info)
{
    size_t argc = 1;
    napi_value argv[1] = {nullptr};
    napi_get_cb_info(env, info, &argc, argv, nullptr, nullptr);
    std::string taskText;
    AsyncWorkData* data = new AsyncWorkData();
    data->kind = kKindTaskPoll;
    uint64_t task = 0;
    if (ReadStringValue(env, argc > 0 ? argv[0] : nullptr, &taskText)) {
        ParseHandle(taskText, &task);
    }
    data->taskHandle = task;
    return StartAsync(env, data, "hv_core_task_poll");
}

} // namespace

EXTERN_C_START
static napi_value Init(napi_env env, napi_value exports)
{
    napi_property_descriptor desc[] = {
        {"apiVersion", nullptr, ApiVersion, nullptr, nullptr, nullptr, napi_default, nullptr},
        {"versionJson", nullptr, VersionJson, nullptr, nullptr, nullptr, napi_default, nullptr},
        {"lastError", nullptr, LastError, nullptr, nullptr, nullptr, napi_default, nullptr},
        {"sessionCreate", nullptr, SessionCreate, nullptr, nullptr, nullptr, napi_default, nullptr},
        {"sessionDestroy", nullptr, SessionDestroy, nullptr, nullptr, nullptr, napi_default, nullptr},
        {"sessionInfo", nullptr, SessionInfo, nullptr, nullptr, nullptr, napi_default, nullptr},
        {"sessionCall", nullptr, SessionCall, nullptr, nullptr, nullptr, napi_default, nullptr},
        {"taskSubmit", nullptr, TaskSubmit, nullptr, nullptr, nullptr, napi_default, nullptr},
        {"taskPoll", nullptr, TaskPoll, nullptr, nullptr, nullptr, napi_default, nullptr},
        {"taskCancel", nullptr, TaskCancel, nullptr, nullptr, nullptr, napi_default, nullptr},
        {"sessionInfoAsync", nullptr, SessionInfoAsync, nullptr, nullptr, nullptr, napi_default, nullptr},
        {"sessionCallAsync", nullptr, SessionCallAsync, nullptr, nullptr, nullptr, napi_default, nullptr},
        {"taskSubmitAsync", nullptr, TaskSubmitAsync, nullptr, nullptr, nullptr, napi_default, nullptr},
        {"taskPollAsync", nullptr, TaskPollAsync, nullptr, nullptr, nullptr, napi_default, nullptr}
    };
    if (napi_define_properties(env, exports, sizeof(desc) / sizeof(desc[0]), desc) != napi_ok) {
        return nullptr;
    }
    return exports;
}
EXTERN_C_END

static napi_module hvcoreModule = {
    .nm_version = 1,
    .nm_flags = 0,
    .nm_filename = nullptr,
    .nm_register_func = Init,
    .nm_modname = "hvcore_napi",
    .nm_priv = ((void*)0),
    .reserved = { 0 }
};

extern "C" __attribute__((constructor)) void RegisterHvCoreModule(void)
{
    napi_module_register(&hvcoreModule);
}
