// hv_core v1 会话客户端：ArkTS 侧解析统一 JSON 信封并映射错误。
// 通过 N-API 模块 libhvcore_napi.so 调用 hv_core 的 C-ABI；所有 char* 由原生层复制后释放。
import hvNapi from 'libhvcore_napi.so';
import { CoreVersionInfo, HvErrorInfo } from '../common/HvLogic';

interface FfiEnvelope<T> {
  ok?: boolean;
  apiVersion?: number;
  value?: T | null;
  error?: HvErrorInfo | null;
}

interface TaskPollEnvelope<T> {
  apiVersion?: number;
  state?: string;
  ok?: boolean;
  value?: T | null;
  error?: HvErrorInfo | null;
}

interface TaskPollResult<T> {
  state: string;
  value?: T | null;
}

interface DatabaseConfig {
  databasePath: string;
}

export class HvCoreError extends Error {
  code: string;
  status?: number;

  constructor(code: string, message: string, status?: number) {
    super(message);
    this.code = code;
    this.status = status;
    this.name = 'HvCoreError';
  }
}

export function describeError(error: Object): string {
  if (error instanceof HvCoreError) {
    let text = `[${error.code}] ${error.message}`;
    if (error.status !== undefined) {
      text += `（HTTP ${error.status}）`;
    }
    return text;
  }
  if (error instanceof Error) {
    const text = error.message;
    return text.length > 0 ? text : '未知错误';
  }
  return JSON.stringify(error);
}

export class TaskCancellation {
  cancelled: boolean = false;

  cancel(): void {
    this.cancelled = true;
  }
}

function errorFromInfo(info: HvErrorInfo): HvCoreError {
  const code = (info.code ?? '').trim().length === 0 ? 'FFI' : info.code;
  const message = (info.message ?? '').trim().length === 0 ? code : info.message;
  return new HvCoreError(code, message, info.status);
}

function delay(ms: number): Promise<void> {
  return new Promise<void>((resolve) => {
    setTimeout(() => {
      resolve();
    }, ms);
  });
}

export class HvCoreClient {
  static readonly expectedApiVersion: number = 1;
  static readonly libraryName: string = 'hv_core（libhvcore_napi.so 链接）';

  private handle: string = '';
  private closed: boolean = false;

  static apiVersion(): number {
    return hvNapi.apiVersion();
  }

  static versionJson(): string {
    return hvNapi.versionJson();
  }

  static lastError(): string {
    return hvNapi.lastError();
  }

  static versionInfo(): CoreVersionInfo | null {
    const raw = HvCoreClient.versionJson();
    if (raw.trim().length === 0) {
      return null;
    }
    try {
      return JSON.parse(raw) as CoreVersionInfo;
    } catch (error) {
      return null;
    }
  }

  static open(databasePath?: string): HvCoreClient {
    const version = hvNapi.apiVersion();
    if (version !== HvCoreClient.expectedApiVersion) {
      throw new HvCoreError(
        'FFI_VERSION',
        `hv_core ABI 版本不兼容：期望 ${HvCoreClient.expectedApiVersion}，实际 ${version}。`
      );
    }
    let configJson = '{}';
    const trimmed = (databasePath ?? '').trim();
    if (trimmed.length > 0) {
      const config: DatabaseConfig = { databasePath: trimmed };
      configJson = JSON.stringify(config);
    }
    const handle = hvNapi.sessionCreate(configJson);
    if (handle.length === 0 || handle === '0') {
      throw HvCoreClient.lastErrorError('会话创建失败。');
    }
    const client = new HvCoreClient();
    client.handle = handle;
    return client;
  }

  private static lastErrorError(fallback: string): HvCoreError {
    const raw = hvNapi.lastError().trim();
    if (raw.length === 0) {
      return new HvCoreError('FFI', fallback);
    }
    try {
      const info = JSON.parse(raw) as HvErrorInfo;
      if (info.code !== undefined || info.message !== undefined) {
        return errorFromInfo(info);
      }
    } catch (error) {
      // 非 JSON 错误文本，按普通 FFI 错误处理。
    }
    return new HvCoreError('FFI', `${fallback} ${raw}`);
  }

  isOpen(): boolean {
    return !this.closed && this.handle.length > 0;
  }

  close(): void {
    if (this.closed) {
      return;
    }
    this.closed = true;
    const current = this.handle;
    this.handle = '';
    if (current.length > 0 && current !== '0') {
      hvNapi.sessionDestroy(current);
    }
  }

  sessionInfoSync(): CoreVersionInfo {
    this.ensureOpen();
    const raw = hvNapi.sessionInfo(this.handle);
    const value = this.parseEnvelope<CoreVersionInfo>(raw);
    if (value === null) {
      throw new HvCoreError('FFI', '核心会话信息为空。');
    }
    return value;
  }

  async sessionInfoAsync(): Promise<CoreVersionInfo> {
    const raw = await this.invokeAsyncInfo();
    const value = this.parseEnvelope<CoreVersionInfo>(raw);
    if (value === null) {
      throw new HvCoreError('FFI', '核心会话信息为空。');
    }
    return value;
  }

  private async invokeAsyncInfo(): Promise<string> {
    this.ensureOpen();
    return await hvNapi.sessionInfoAsync(this.handle);
  }

  async callValue<T>(method: string, payload: Object): Promise<T | null> {
    const payloadJson = JSON.stringify(payload);
    return await this.callRaw<T>(method, payloadJson);
  }

  async callEmpty<T>(method: string): Promise<T | null> {
    return await this.callRaw<T>(method, '{}');
  }

  private async callRaw<T>(method: string, payloadJson: string): Promise<T | null> {
    this.ensureOpen();
    const raw = await hvNapi.sessionCallAsync(this.handle, method, payloadJson);
    return this.parseEnvelope<T>(raw);
  }

  async executeTask<T>(
    method: string,
    payload: Object,
    pollIntervalMs: number,
    cancellation?: TaskCancellation,
    onState?: (state: string) => void
  ): Promise<T | null> {
    this.ensureOpen();
    const payloadJson = JSON.stringify(payload);
    const taskHandle = await hvNapi.taskSubmitAsync(this.handle, method, payloadJson);
    if (taskHandle.length === 0 || taskHandle === '0') {
      throw HvCoreClient.lastErrorError('异步任务提交失败。');
    }
    const interval = pollIntervalMs < 10 ? 10 : pollIntervalMs;
    while (true) {
      if (cancellation !== undefined && cancellation.cancelled) {
        hvNapi.taskCancel(taskHandle);
        throw new HvCoreError('CANCELLED', '操作已取消。');
      }
      const raw = await hvNapi.taskPollAsync(taskHandle);
      const state = this.parseTaskPoll<T>(raw);
      if (state.state === 'pending' || state.state === 'running') {
        if (onState !== undefined) {
          onState(state.state);
        }
        await delay(interval);
        continue;
      }
      if (state.state === 'done') {
        if (onState !== undefined) {
          onState('done');
        }
        if (state.value === undefined || state.value === null) {
          return null;
        }
        return state.value;
      }
      if (onState !== undefined) {
        onState(state.state);
      }
      if (state.state === 'cancelled') {
        throw new HvCoreError('CANCELLED', '任务已取消。');
      }
      throw new HvCoreError('FFI', `未知的任务状态：${state.state}`);
    }
  }

  private ensureOpen(): void {
    if (this.closed || this.handle.length === 0) {
      throw new HvCoreError('SESSION_CLOSED', '核心会话已关闭。');
    }
  }

  private parseEnvelope<T>(raw: string): T | null {
    if (raw.trim().length === 0) {
      throw new HvCoreError('FFI', '核心返回了空响应。');
    }
    let envelope: FfiEnvelope<T>;
    try {
      envelope = JSON.parse(raw) as FfiEnvelope<T>;
    } catch (error) {
      throw new HvCoreError('FFI', '核心返回的 JSON 信封无效。');
    }
    if (typeof envelope.apiVersion !== 'number') {
      throw new HvCoreError('FFI', '核心响应缺少 apiVersion。');
    }
    if (envelope.apiVersion !== HvCoreClient.expectedApiVersion) {
      throw new HvCoreError(
        'FFI_VERSION',
        `核心响应 apiVersion 不兼容：期望 ${HvCoreClient.expectedApiVersion}，实际 ${envelope.apiVersion}。`
      );
    }
    if (typeof envelope.ok !== 'boolean') {
      throw new HvCoreError('FFI', '核心信封缺少 ok 字段。');
    }
    if (envelope.ok) {
      if (envelope.value === undefined || envelope.value === null) {
        return null;
      }
      return envelope.value;
    }
    const error = envelope.error;
    if (error === undefined || error === null) {
      throw new HvCoreError('FFI', '核心返回了失败状态但没有 error 字段。');
    }
    throw errorFromInfo(error);
  }

  private parseTaskPoll<T>(raw: string): TaskPollResult<T> {
    if (raw.trim().length === 0) {
      throw new HvCoreError('FFI', '核心返回了空的任务状态。');
    }
    let envelope: TaskPollEnvelope<T>;
    try {
      envelope = JSON.parse(raw) as TaskPollEnvelope<T>;
    } catch (error) {
      throw new HvCoreError('FFI', '核心返回的任务状态不是有效 JSON。');
    }
    if (typeof envelope.apiVersion !== 'number') {
      throw new HvCoreError('FFI', '核心响应缺少 apiVersion。');
    }
    if (envelope.apiVersion !== HvCoreClient.expectedApiVersion) {
      throw new HvCoreError(
        'FFI_VERSION',
        `核心响应 apiVersion 不兼容：期望 ${HvCoreClient.expectedApiVersion}，实际 ${envelope.apiVersion}。`
      );
    }
    if (typeof envelope.state !== 'string') {
      const error = envelope.error;
      if (error !== undefined && error !== null) {
        throw errorFromInfo(error);
      }
      throw new HvCoreError('FFI', '核心返回的任务状态缺少 state。');
    }
    if (envelope.state === 'failed') {
      const error = envelope.error;
      if (error !== undefined && error !== null) {
        throw errorFromInfo(error);
      }
      throw new HvCoreError('FFI', '任务失败但缺少 error 字段。');
    }
    if (envelope.state === 'done' && envelope.ok === false) {
      const error = envelope.error;
      if (error !== undefined && error !== null) {
        throw errorFromInfo(error);
      }
      throw new HvCoreError('FFI', '任务完成状态为失败。');
    }
    const result: TaskPollResult<T> = { state: envelope.state, value: envelope.value };
    return result;
  }
}
