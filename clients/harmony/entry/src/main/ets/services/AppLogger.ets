// 应用沙箱日志：保存在 <filesDir>/HolyVideo/logs/holyvideo.log。
import fs from '@ohos.file.fs';

export class AppLogger {
  readonly logFilePath: string;
  private lines: string[] = [];
  private readonly maxLines: number = 300;

  constructor(logDirectory: string) {
    this.logFilePath = `${logDirectory}/holyvideo.log`;
    this.ensureDirectory(logDirectory);
  }

  private ensureDirectory(path: string): void {
    try {
      fs.mkdirSync(path, true);
    } catch (error) {
      // 目录已存在时忽略。
    }
  }

  info(message: string): void {
    this.append('INFO', message);
  }

  warn(message: string): void {
    this.append('WARN', message);
  }

  error(message: string): void {
    this.append('ERROR', message);
  }

  private append(level: string, message: string): void {
    let timestamp = '';
    try {
      timestamp = new Date().toISOString();
    } catch (error) {
      timestamp = `${Date.now()}`;
    }
    this.lines.push(`[${timestamp}] ${level} ${message}`);
    if (this.lines.length > this.maxLines) {
      this.lines = this.lines.slice(this.lines.length - this.maxLines);
    }
    this.flush();
  }

  private flush(): void {
    try {
      const file = fs.openSync(
        this.logFilePath,
        fs.OpenMode.READ_WRITE | fs.OpenMode.CREATE | fs.OpenMode.TRUNC
      );
      try {
        fs.writeSync(file.fd, this.lines.join('\n'));
      } finally {
        fs.closeSync(file);
      }
    } catch (error) {
      // 日志写入失败不影响主流程。
    }
  }

  readLogTail(): string {
    try {
      if (fs.accessSync(this.logFilePath)) {
        return fs.readTextSync(this.logFilePath);
      }
    } catch (error) {
      // 文件不存在时回退到内存日志。
    }
    return this.lines.join('\n');
  }
}
