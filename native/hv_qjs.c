/*
 * JNI bridge for one QuickJS context per plugin.
 * The libc module is not linked. Scripts only reach the host through __hvBridge.
 */
#include <jni.h>
#include <pthread.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

#include "quickjs.h"

#define HV_MEM_LIMIT ((size_t)16 * 1024 * 1024)
#define HV_STACK_LIMIT ((size_t)512 * 1024)

typedef struct HvRuntime {
    JSRuntime *rt;
    JSContext *ctx;
    JNIEnv *env;
    jlong token;
    int64_t deadline_ms;
    int timed_out;
} HvRuntime;

static pthread_mutex_t g_quickjs_cache_lock = PTHREAD_MUTEX_INITIALIZER;
static jclass g_quickjs_class = NULL;
static jmethodID g_quickjs_dispatch = NULL;

static jmethodID load_dispatch_method(JNIEnv *env, jclass cls) {
    return (*env)->GetStaticMethodID(
        env,
        cls,
        "dispatch",
        "(JLjava/lang/String;Ljava/lang/String;)Ljava/lang/String;");
}

static void cache_quickjs_class(JNIEnv *env) {
    jclass local;
    jclass global;
    jmethodID mid;
    pthread_mutex_lock(&g_quickjs_cache_lock);
    if (g_quickjs_class != NULL && g_quickjs_dispatch != NULL) {
        pthread_mutex_unlock(&g_quickjs_cache_lock);
        return;
    }
    pthread_mutex_unlock(&g_quickjs_cache_lock);

    /* Never invoke JVM class loading or method lookup while holding g_quickjs_cache_lock. */
    local = (*env)->FindClass(env, "com/holyvideo/app/plugin/QuickJsNative");
    if (local == NULL) {
        (*env)->ExceptionClear(env);
        return;
    }
    global = (jclass)(*env)->NewGlobalRef(env, local);
    (*env)->DeleteLocalRef(env, local);
    if (global == NULL) {
        return;
    }
    mid = load_dispatch_method(env, global);
    if (mid == NULL) {
        (*env)->ExceptionClear(env);
        (*env)->DeleteGlobalRef(env, global);
        return;
    }
    pthread_mutex_lock(&g_quickjs_cache_lock);
    if (g_quickjs_class != NULL && g_quickjs_dispatch != NULL) {
        pthread_mutex_unlock(&g_quickjs_cache_lock);
        (*env)->DeleteGlobalRef(env, global);
    } else {
        g_quickjs_class = global;
        g_quickjs_dispatch = mid;
        pthread_mutex_unlock(&g_quickjs_cache_lock);
    }
}

static jclass quickjs_class(JNIEnv *env, jmethodID *mid_out) {
    jclass cls;
    jmethodID mid;
    pthread_mutex_lock(&g_quickjs_cache_lock);
    cls = g_quickjs_class;
    mid = g_quickjs_dispatch;
    pthread_mutex_unlock(&g_quickjs_cache_lock);
    if (cls == NULL || mid == NULL) {
        cache_quickjs_class(env);
        pthread_mutex_lock(&g_quickjs_cache_lock);
        cls = g_quickjs_class;
        mid = g_quickjs_dispatch;
        pthread_mutex_unlock(&g_quickjs_cache_lock);
    }
    *mid_out = mid;
    return cls;
}

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *vm, void *reserved) {
    JNIEnv *env = NULL;
    (void)reserved;
    if (vm == NULL) return JNI_ERR;
    if ((*vm)->GetEnv(vm, (void **)&env, JNI_VERSION_1_6) != JNI_OK || env == NULL) {
        return JNI_VERSION_1_6;
    }
    cache_quickjs_class(env);
    return JNI_VERSION_1_6;
}

static const char BOOT[] =
    "var __hvExports = {};\n"
    "if (typeof setTimeout !== 'function') {\n"
    "  globalThis.setTimeout = function(fn){\n"
    "    Promise.resolve().then(function(){ if (typeof fn === 'function') fn(); });\n"
    "    return 0;\n"
    "  };\n"
    "  globalThis.clearTimeout = function(){};\n"
    "}\n"
    "var host = (function(){\n"
    "  function call(op, payload){\n"
    "    var result = JSON.parse(__hvBridge(op, JSON.stringify(payload == null ? {} : payload)));\n"
    "    if (result && result.ok === false && (result.userFacing || result.message)) {\n"
    "      var err = new Error(String(result.userFacing || result.message));\n"
    "      err.code = result.code || 'APP_ERROR';\n"
    "      err.userFacing = String(result.userFacing || result.message);\n"
    "      throw err;\n"
    "    }\n"
    "    return result;\n"
    "  }\n"
    "  function fields(op, names){\n"
    "    var obj = {};\n"
    "    names.forEach(function(name){\n"
    "      Object.defineProperty(obj, name, { enumerable: true, get: function(){ return call(op, {})[name]; } });\n"
    "    });\n"
    "    return obj;\n"
    "  }\n"
    "  return {\n"
    "    fetch: function(req){\n"
    "      var result = call('fetch', req || {});\n"
    "      if (!result || typeof result !== 'object' || typeof result.then === 'function') return result;\n"
    "      var pending = Promise.resolve(result);\n"
    "      Object.keys(result).forEach(function(key){\n"
    "        if (key === 'then') return;\n"
    "        try { pending[key] = result[key]; } catch (ignored) {}\n"
    "      });\n"
    "      return pending;\n"
    "    },\n"
    "    fetchAsync: function(req){\n"
    "      return new Promise(function(resolve, reject){\n"
    "        try { resolve(call('fetch', req || {})); }\n"
    "        catch (error) { reject(error); }\n"
    "      });\n"
    "    },\n"
    "    browserFetch: function(req){\n"
    "      return call('browserFetch', req || {});\n"
    "    },\n"
    "    storage: {\n"
    "      get: function(key){ return call('storage.get', {key: String(key)}).value; },\n"
    "      set: function(key, val){ return call('storage.set', {key: String(key), val: val == null ? '' : String(val)}); }\n"
    "    },\n"
    "    crypto: {\n"
    "      sha256: function(data){ return call('crypto.sha256', typeof data === 'string' ? {text: data} : (data || {})); },\n"
    "      sha256Hex: function(text){\n"
    "        var result = call('crypto.sha256Hex', {text: String(text == null ? '' : text)});\n"
    "        return result && typeof result.hex === 'string' ? result.hex : '';\n"
    "      },\n"
    "      hmacSha256: function(data){ return call('crypto.hmacSha256', data || {}); },\n"
    "      randomBytes: function(n){ return call('crypto.randomBytes', {n: n}); },\n"
    "      base64Encode: function(data){ return call('crypto.base64Encode', typeof data === 'string' ? {text: data} : (data || {})); },\n"
    "      base64Decode: function(data){\n"
    "        var result = call('crypto.base64Decode', typeof data === 'string' ? {b64: data} : (data || {}));\n"
    "        return result && typeof result.text === 'string' ? result.text : result;\n"
    "      },\n"
    "      p256: function(){ return call('crypto.p256', {}); },\n"
    "      p256Shared: function(data){ return call('crypto.p256Shared', data || {}); },\n"
    "      derive: function(data){ return call('crypto.derive', data || {}); },\n"
    "      aesGcmEncrypt: function(data){ return call('crypto.aesGcmEncrypt', data || {}); },\n"
    "      aesGcmDecrypt: function(data){ return call('crypto.aesGcmDecrypt', data || {}); },\n"
    "      ecdhP256Create: function(){ return call('crypto.ecdhP256Create', {}); },\n"
    "      ecdhP256Derive: function(handle, serverPub, salt, infos){\n"
    "        return call('crypto.ecdhP256Derive', { handle: handle == null ? '' : String(handle), serverPub: serverPub == null ? '' : String(serverPub), salt: salt == null ? '' : String(salt), infos: infos || [] });\n"
    "      },\n"
    "      aes256GcmEncrypt: function(data){ return call('crypto.aes256GcmEncrypt', data || {}); },\n"
    "      aes256GcmDecrypt: function(data){ return call('crypto.aes256GcmDecrypt', data || {}); },\n"
    "      aesCbcDecrypt: function(data){ return call('crypto.aesCbcDecrypt', data || {}); },\n"
    "      hash: function(data){ return call('crypto.hash', data || {}); },\n"
    "      utf8ToBytes: function(s){ return call('crypto.utf8ToBytes', {text: String(s == null ? '' : s)}); },\n"
    "      bytesToUtf8: function(arr){\n"
    "        var result = call('crypto.bytesToUtf8', {bytes: arr || []});\n"
    "        return result && typeof result.text === 'string' ? result.text : result;\n"
    "      },\n"
    "      hexDecodeBytes: function(hex){ return call('crypto.hexDecodeBytes', {hex: String(hex == null ? '' : hex)}); },\n"
    "      hexEncodeBytes: function(arr){\n"
    "        var result = call('crypto.hexEncodeBytes', {bytes: arr || []});\n"
    "        return result && typeof result.hex === 'string' ? result.hex : result;\n"
    "      },\n"
    "      base64DecodeBytes: function(b64){ return call('crypto.base64DecodeBytes', {b64: String(b64 == null ? '' : b64)}); },\n"
    "      base64EncodeBytes: function(arr){ return call('crypto.base64EncodeBytes', {bytes: arr || []}); }\n"
    "    },\n"
    "    htmlQuery: function(html, selector){\n"
    "      var result = call('htmlQuery', {html: html == null ? '' : String(html), selector: selector == null ? '' : String(selector)});\n"
    "      return result && result.items ? result.items : [];\n"
    "    },\n"
    "    info: fields('info', ['baseUrl','id','version','origins','mediaOrigins','publishOrigins','limits']),\n"
    "    auth: fields('auth', ['token'])\n"
    "  };\n"
    "})();\n"
    "function __hvInstall(code){\n"
    "  var module = { exports: {} };\n"
    "  var exports = module.exports;\n"
    "  (new Function('module', 'exports', 'host', String(code)))(module, exports, host);\n"
    "  __hvExports = module.exports || {};\n"
    "  return 'ok';\n"
    "}\n"
    "function __hvInvoke(name, argsJson){\n"
    "  var fn = __hvExports && __hvExports[name];\n"
    "  if (typeof fn !== 'function') return JSON.stringify({__hv:'missing'});\n"
    "  var args = {};\n"
    "  if (argsJson) args = JSON.parse(argsJson);\n"
    "  var result = fn.call(__hvExports, args, host);\n"
    "  if (result && typeof result.then === 'function') {\n"
    "    return result.then(function(v){\n"
    "      if (typeof v === 'undefined') v = null;\n"
    "      return JSON.stringify(v);\n"
    "    });\n"
    "  }\n"
    "  if (typeof result === 'undefined') result = null;\n"
    "  return JSON.stringify(result);\n"
    "}\n";

/* QuickJS compares the C stack pointer with the top recorded when the runtime
 * was created. A later call on another worker sits farther than HV_STACK_LIMIT
 * below that top and is reported as "Maximum call stack size exceeded".
 * Record the top on the thread that is about to enter the runtime. */
static void note_stack(HvRuntime *hv) {
    if (hv != NULL && hv->rt != NULL) JS_UpdateStackTop(hv->rt);
}

static int64_t now_ms(void) {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (int64_t)ts.tv_sec * 1000 + ts.tv_nsec / 1000000;
}

static int interrupt_handler(JSRuntime *rt, void *opaque) {
    HvRuntime *hv = (HvRuntime *)opaque;
    (void)rt;
    if (hv->deadline_ms > 0 && now_ms() > hv->deadline_ms) {
        hv->timed_out = 1;
        return 1;
    }
    return 0;
}


/* Standard UTF-8 <-> jstring. NewStringUTF / GetStringUTFChars use modified UTF-8
 * and break supplementary-plane code points (emoji) that QuickJS emits as 4-byte UTF-8. */
static jstring utf8_to_jstring(JNIEnv *env, const char *utf8) {
    const unsigned char *p;
    const unsigned char *end;
    jchar *chars;
    size_t cap;
    size_t n;
    jstring out;
    if (utf8 == NULL) utf8 = "";
    p = (const unsigned char *)utf8;
    /* Worst case: every byte becomes one UTF-16 unit. */
    cap = strlen(utf8);
    chars = (jchar *)malloc((cap + 1) * sizeof(jchar));
    if (chars == NULL) return NULL;
    n = 0;
    end = p + cap;
    while (p < end) {
        unsigned int cp;
        unsigned char b = *p++;
        if (b < 0x80) {
            cp = b;
        } else if ((b & 0xE0) == 0xC0 && p < end) {
            cp = ((b & 0x1F) << 6) | (*p++ & 0x3F);
        } else if ((b & 0xF0) == 0xE0 && p + 1 < end) {
            cp = ((b & 0x0F) << 12) | ((p[0] & 0x3F) << 6) | (p[1] & 0x3F);
            p += 2;
        } else if ((b & 0xF8) == 0xF0 && p + 2 < end) {
            cp = ((b & 0x07) << 18) | ((p[0] & 0x3F) << 12) | ((p[1] & 0x3F) << 6) | (p[2] & 0x3F);
            p += 3;
        } else {
            cp = 0xFFFD;
        }
        if (cp > 0x10FFFF) cp = 0xFFFD;
        if (cp <= 0xFFFF) {
            chars[n++] = (jchar)cp;
        } else {
            cp -= 0x10000;
            chars[n++] = (jchar)(0xD800 + (cp >> 10));
            chars[n++] = (jchar)(0xDC00 + (cp & 0x3FF));
        }
    }
    out = (*env)->NewString(env, chars, (jsize)n);
    free(chars);
    return out;
}

static char *jstring_to_utf8(JNIEnv *env, jstring str) {
    const jchar *chars;
    jsize len;
    size_t cap;
    size_t n;
    char *out;
    jsize i;
    if (str == NULL) {
        out = (char *)malloc(1);
        if (out != NULL) out[0] = 0;
        return out;
    }
    chars = (*env)->GetStringChars(env, str, NULL);
    if (chars == NULL) return NULL;
    len = (*env)->GetStringLength(env, str);
    /* Worst case: every code unit is a 3-byte BMP char, or surrogates make 4. */
    cap = (size_t)len * 3 + 1;
    out = (char *)malloc(cap);
    if (out == NULL) {
        (*env)->ReleaseStringChars(env, str, chars);
        return NULL;
    }
    n = 0;
    for (i = 0; i < len; i++) {
        unsigned int cp = chars[i];
        if (cp >= 0xD800 && cp <= 0xDBFF && i + 1 < len) {
            unsigned int low = chars[i + 1];
            if (low >= 0xDC00 && low <= 0xDFFF) {
                cp = 0x10000 + (((cp - 0xD800) << 10) | (low - 0xDC00));
                i++;
            }
        }
        if (cp < 0x80) {
            out[n++] = (char)cp;
        } else if (cp < 0x800) {
            out[n++] = (char)(0xC0 | (cp >> 6));
            out[n++] = (char)(0x80 | (cp & 0x3F));
        } else if (cp < 0x10000) {
            out[n++] = (char)(0xE0 | (cp >> 12));
            out[n++] = (char)(0x80 | ((cp >> 6) & 0x3F));
            out[n++] = (char)(0x80 | (cp & 0x3F));
        } else {
            out[n++] = (char)(0xF0 | (cp >> 18));
            out[n++] = (char)(0x80 | ((cp >> 12) & 0x3F));
            out[n++] = (char)(0x80 | ((cp >> 6) & 0x3F));
            out[n++] = (char)(0x80 | (cp & 0x3F));
        }
    }
    out[n] = 0;
    (*env)->ReleaseStringChars(env, str, chars);
    return out;
}

static JSValue js_bridge(JSContext *ctx, JSValueConst this_val, int argc, JSValueConst *argv) {
    HvRuntime *hv = (HvRuntime *)JS_GetContextOpaque(ctx);
    const char *op = NULL;
    const char *payload = NULL;
    jstring jop = NULL;
    jstring jpayload = NULL;
    jstring jresult = NULL;
    const char *result_chars = NULL;
    jclass cls = NULL;
    jmethodID mid = NULL;
    JSValue out;
    (void)this_val;
    if (hv == NULL || hv->env == NULL) {
        return JS_ThrowInternalError(ctx, "host is closed");
    }
    if (argc > 0) op = JS_ToCString(ctx, argv[0]);
    if (argc > 1) payload = JS_ToCString(ctx, argv[1]);
    jop = utf8_to_jstring(hv->env, op != NULL ? op : "");
    jpayload = utf8_to_jstring(hv->env, payload != NULL ? payload : "{}");
    if (op != NULL) JS_FreeCString(ctx, op);
    if (payload != NULL) JS_FreeCString(ctx, payload);
    if (jop == NULL || jpayload == NULL) {
        out = JS_ThrowInternalError(ctx, "host call failed");
        goto cleanup;
    }
    cls = quickjs_class(hv->env, &mid);
    if (cls == NULL || mid == NULL) {
        out = JS_ThrowInternalError(ctx, "host call failed");
        goto cleanup;
    }
    jresult = (jstring)(*hv->env)->CallStaticObjectMethod(hv->env, cls, mid, hv->token, jop, jpayload);
    if ((*hv->env)->ExceptionCheck(hv->env)) {
        (*hv->env)->ExceptionClear(hv->env);
        out = JS_ThrowInternalError(ctx, "host call failed");
        goto cleanup;
    }
    if (jresult == NULL) {
        out = JS_ThrowInternalError(ctx, "host call failed");
        goto cleanup;
    }
    result_chars = jstring_to_utf8(hv->env, jresult);
    out = JS_NewString(ctx, result_chars != NULL ? result_chars : "");
    free((void *)result_chars);
cleanup:
    if (jresult != NULL) (*hv->env)->DeleteLocalRef(hv->env, jresult);
    if (jpayload != NULL) (*hv->env)->DeleteLocalRef(hv->env, jpayload);
    if (jop != NULL) (*hv->env)->DeleteLocalRef(hv->env, jop);
    return out;
}

static char *exception_message(JSContext *ctx) {
    JSValue exc = JS_GetException(ctx);
    const char *text = JS_ToCString(ctx, exc);
    char *copy = strdup(text != NULL ? text : "脚本运行失败。");
    if (text != NULL) JS_FreeCString(ctx, text);
    JS_FreeValue(ctx, exc);
    return copy;
}

static jstring return_status(JNIEnv *env, int failed, const char *text) {
    char *buffer;
    jstring out;
    size_t len = strlen(text != NULL ? text : "");
    buffer = (char *)malloc(len + 3);
    if (buffer == NULL) {
        return utf8_to_jstring(env, "1\n脚本运行失败。");
    }
    buffer[0] = failed ? '1' : '0';
    buffer[1] = '\n';
    memcpy(buffer + 2, text != NULL ? text : "", len + 1);
    out = utf8_to_jstring(env, buffer);
    free(buffer);
    return out;
}

static int is_thenable(JSContext *ctx, JSValueConst value) {
    JSValue then;
    int ok;
    if (!JS_IsObject(value)) return 0;
    then = JS_GetPropertyStr(ctx, value, "then");
    ok = JS_IsFunction(ctx, then);
    JS_FreeValue(ctx, then);
    return ok;
}

static jstring settle_result(JNIEnv *env, HvRuntime *hv, JSValue result) {
    jstring out;
    if (hv->timed_out || JS_IsException(result)) {
        char *message = hv->timed_out ? strdup("脚本运行超时。") : exception_message(hv->ctx);
        JS_FreeValue(hv->ctx, result);
        out = return_status(env, 1, message != NULL ? message : "脚本运行失败。");
        free(message);
        return out;
    }
    if (is_thenable(hv->ctx, result)) {
        /* Pump microtasks until the Promise settles or the deadline hits. */
        while (1) {
            JSPromiseStateEnum state = JS_PromiseState(hv->ctx, result);
            if (state == JS_PROMISE_FULFILLED) {
                JSValue value = JS_PromiseResult(hv->ctx, result);
                JS_FreeValue(hv->ctx, result);
                result = value;
                break;
            }
            if (state == JS_PROMISE_REJECTED) {
                JSValue reason = JS_PromiseResult(hv->ctx, result);
                JS_FreeValue(hv->ctx, result);
                JS_Throw(hv->ctx, reason);
                {
                    char *message = exception_message(hv->ctx);
                    out = return_status(env, 1, message != NULL ? message : "脚本运行失败。");
                    free(message);
                    return out;
                }
            }
            if (hv->deadline_ms > 0 && now_ms() > hv->deadline_ms) {
                hv->timed_out = 1;
                JS_FreeValue(hv->ctx, result);
                return return_status(env, 1, "脚本运行超时。");
            }
            if (JS_IsJobPending(hv->rt)) {
                JSContext *job_ctx = NULL;
                int job = JS_ExecutePendingJob(hv->rt, &job_ctx);
                if (job < 0) {
                    char *message = exception_message(job_ctx != NULL ? job_ctx : hv->ctx);
                    JS_FreeValue(hv->ctx, result);
                    out = return_status(env, 1, message != NULL ? message : "脚本运行失败。");
                    free(message);
                    return out;
                }
                continue;
            }
            /* Pending with an empty job queue will never settle. */
            JS_FreeValue(hv->ctx, result);
            return return_status(env, 1, "脚本 Promise 没有完成。");
        }
    }
    {
        const char *text = JS_ToCString(hv->ctx, result);
        out = return_status(env, 0, text != NULL ? text : "");
        if (text != NULL) JS_FreeCString(hv->ctx, text);
        JS_FreeValue(hv->ctx, result);
        return out;
    }
}

static jstring call_named(JNIEnv *env, HvRuntime *hv, const char *name, int argc, JSValueConst *argv, int timeout_ms) {
    JSValue global;
    JSValue fn;
    JSValue result;
    jstring out;
    note_stack(hv);
    hv->env = env;
    hv->timed_out = 0;
    hv->deadline_ms = now_ms() + (timeout_ms > 0 ? timeout_ms : 12000);
    global = JS_GetGlobalObject(hv->ctx);
    fn = JS_GetPropertyStr(hv->ctx, global, name);
    if (JS_IsException(fn) || JS_IsUndefined(fn)) {
        JS_FreeValue(hv->ctx, fn);
        JS_FreeValue(hv->ctx, global);
        hv->env = NULL;
        hv->deadline_ms = 0;
        return return_status(env, 1, "脚本运行失败。");
    }
    result = JS_Call(hv->ctx, fn, JS_UNDEFINED, argc, argv);
    JS_FreeValue(hv->ctx, fn);
    JS_FreeValue(hv->ctx, global);
    out = settle_result(env, hv, result);
    hv->deadline_ms = 0;
    hv->env = NULL;
    return out;
}

JNIEXPORT jlong JNICALL Java_com_holyvideo_app_plugin_QuickJsNative_nativeCreate(JNIEnv *env, jclass cls) {
    HvRuntime *hv;
    JSValue global;
    JSValue bridge;
    JSValue boot;
    (void)cls;
    hv = (HvRuntime *)calloc(1, sizeof(HvRuntime));
    if (hv == NULL) return 0;
    hv->rt = JS_NewRuntime();
    if (hv->rt == NULL) {
        free(hv);
        return 0;
    }
    JS_SetMemoryLimit(hv->rt, HV_MEM_LIMIT);
    JS_SetMaxStackSize(hv->rt, HV_STACK_LIMIT);
    JS_SetInterruptHandler(hv->rt, interrupt_handler, hv);
    hv->ctx = JS_NewContext(hv->rt);
    if (hv->ctx == NULL) {
        JS_FreeRuntime(hv->rt);
        free(hv);
        return 0;
    }
    hv->token = (jlong)hv;
    JS_SetContextOpaque(hv->ctx, hv);
    global = JS_GetGlobalObject(hv->ctx);
    bridge = JS_NewCFunction(hv->ctx, js_bridge, "__hvBridge", 2);
    JS_SetPropertyStr(hv->ctx, global, "__hvBridge", bridge);
    JS_FreeValue(hv->ctx, global);
    hv->env = env;
    note_stack(hv);
    boot = JS_Eval(hv->ctx, BOOT, sizeof(BOOT) - 1, "hv-boot.js", JS_EVAL_TYPE_GLOBAL);
    hv->env = NULL;
    if (JS_IsException(boot)) {
        char *message = exception_message(hv->ctx);
        free(message);
        JS_FreeValue(hv->ctx, boot);
        JS_FreeContext(hv->ctx);
        JS_FreeRuntime(hv->rt);
        free(hv);
        return 0;
    }
    JS_FreeValue(hv->ctx, boot);
    return (jlong)hv;
}

JNIEXPORT void JNICALL Java_com_holyvideo_app_plugin_QuickJsNative_nativeDestroy(JNIEnv *env, jclass cls, jlong token) {
    HvRuntime *hv = (HvRuntime *)token;
    (void)env;
    (void)cls;
    if (hv == NULL) return;
    JS_FreeContext(hv->ctx);
    JS_FreeRuntime(hv->rt);
    free(hv);
}

JNIEXPORT jstring JNICALL Java_com_holyvideo_app_plugin_QuickJsNative_nativeInstall(
    JNIEnv *env,
    jclass cls,
    jlong token,
    jstring code,
    jint timeout_ms) {
    HvRuntime *hv = (HvRuntime *)token;
    const char *chars;
    JSValue arg;
    jstring out;
    (void)cls;
    if (hv == NULL || code == NULL) return return_status(env, 1, "脚本运行失败。");
    chars = jstring_to_utf8(env, code);
    if (chars == NULL) return return_status(env, 1, "脚本运行失败。");
    arg = JS_NewString(hv->ctx, chars);
    free((void *)chars);
    out = call_named(env, hv, "__hvInstall", 1, &arg, timeout_ms);
    JS_FreeValue(hv->ctx, arg);
    return out;
}

JNIEXPORT jstring JNICALL Java_com_holyvideo_app_plugin_QuickJsNative_nativeCall(
    JNIEnv *env,
    jclass cls,
    jlong token,
    jstring method,
    jstring args,
    jint timeout_ms) {
    HvRuntime *hv = (HvRuntime *)token;
    const char *method_chars;
    const char *args_chars;
    JSValue argv[2];
    jstring out;
    (void)cls;
    if (hv == NULL || method == NULL) return return_status(env, 1, "脚本运行失败。");
    method_chars = jstring_to_utf8(env, method);
    args_chars = args != NULL ? jstring_to_utf8(env, args) : NULL;
    if (method_chars == NULL) {
        free((void *)args_chars);
        return return_status(env, 1, "脚本运行失败。");
    }
    argv[0] = JS_NewString(hv->ctx, method_chars);
    argv[1] = JS_NewString(hv->ctx, args_chars != NULL ? args_chars : "{}");
    free((void *)method_chars);
    free((void *)args_chars);
    out = call_named(env, hv, "__hvInvoke", 2, argv, timeout_ms);
    JS_FreeValue(hv->ctx, argv[0]);
    JS_FreeValue(hv->ctx, argv[1]);
    return out;
}
