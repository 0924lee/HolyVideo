// 应用沙箱文件、rawfile 与 DocumentViewPicker 辅助。
import fs from '@ohos.file.fs';
import picker from '@ohos.file.picker';
import { common } from '@kit.AbilityKit';
import { decodeUtf8 } from '../common/HvLogic';

export interface PickedTextFile {
  name: string;
  text: string;
}

export function ensureDirectory(path: string): void {
  try {
    if (fs.accessSync(path)) {
      return;
    }
  } catch (error) {
    // 不存在时创建。
  }
  try {
    fs.mkdirSync(path, true);
  } catch (error) {
    // 并发创建时忽略。
  }
}

export function writeTextFile(path: string, text: string): void {
  const file = fs.openSync(path, fs.OpenMode.READ_WRITE | fs.OpenMode.CREATE | fs.OpenMode.TRUNC);
  try {
    fs.writeSync(file.fd, text);
  } finally {
    fs.closeSync(file);
  }
}

export function readTextFile(path: string): string {
  const file = fs.openSync(path, fs.OpenMode.READ_ONLY);
  try {
    const stat = fs.statSync(file.fd);
    if (stat.size <= 0) {
      return '';
    }
    const buffer = new ArrayBuffer(stat.size);
    fs.readSync(file.fd, buffer);
    return decodeUtf8(new Uint8Array(buffer));
  } finally {
    fs.closeSync(file);
  }
}

export function fileExists(path: string): boolean {
  try {
    return fs.accessSync(path);
  } catch (error) {
    return false;
  }
}

export function removeFileQuietly(path: string): void {
  try {
    if (fs.accessSync(path)) {
      fs.unlinkSync(path);
    }
  } catch (error) {
    // 删除失败不抛给调用方。
  }
}

export function readRawFileText(context: common.UIAbilityContext, name: string): string {
  const bytes = context.resourceManager.getRawFileContentSync(name);
  return decodeUtf8(bytes);
}

function uriFileName(uri: string): string {
  const index = uri.lastIndexOf('/');
  return index >= 0 ? uri.substring(index + 1) : uri;
}

export async function pickTextFile(
  context: common.UIAbilityContext,
  suffixes: string[]
): Promise<PickedTextFile | undefined> {
  const documentPicker = new picker.DocumentViewPicker(context);
  const options = new picker.DocumentSelectOptions();
  options.maxSelectNumber = 1;
  options.fileSuffixFilters = suffixes;
  const uris = await documentPicker.select(options);
  if (uris.length === 0) {
    return undefined;
  }
  const uri = uris[0];
  const file = fs.openSync(uri, fs.OpenMode.READ_ONLY);
  let text = '';
  try {
    const stat = fs.statSync(file.fd);
    if (stat.size > 0) {
      const buffer = new ArrayBuffer(stat.size);
      fs.readSync(file.fd, buffer);
      text = decodeUtf8(new Uint8Array(buffer));
    }
  } finally {
    fs.closeSync(file);
  }
  const picked: PickedTextFile = { name: uriFileName(uri), text: text };
  return picked;
}

export async function saveTextFile(
  context: common.UIAbilityContext,
  fileName: string,
  text: string
): Promise<string | undefined> {
  const documentPicker = new picker.DocumentViewPicker(context);
  const options = new picker.DocumentSaveOptions();
  options.newFileNames = [fileName];
  const uris = await documentPicker.save(options);
  if (uris.length === 0) {
    return undefined;
  }
  const uri = uris[0];
  const file = fs.openSync(uri, fs.OpenMode.READ_WRITE | fs.OpenMode.CREATE | fs.OpenMode.TRUNC);
  try {
    fs.writeSync(file.fd, text);
  } finally {
    fs.closeSync(file);
  }
  return uri;
}
