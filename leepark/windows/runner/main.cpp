#include <flutter/dart_project.h>
#include <flutter/flutter_view_controller.h>
#include <windows.h>

#include <string>

#include "flutter_window.h"
#include "utils.h"

namespace {

// 宿主（HolyVideo.Windows）通过该环境变量把 LeePark 的独立数据目录放到宿主数据目录下。
// runner 本身不改写路径；Flutter 侧在 Windows 上读取该变量（见 lib/core/storage.dart）。
void EnsureSharedDataDirectoryEnvironment() {
  wchar_t buffer[MAX_PATH * 4];
  const DWORD length =
      ::GetEnvironmentVariableW(L"HV_LEEPARK_DATA_DIR", buffer, ARRAYSIZE(buffer));
  if (length == 0 || length >= ARRAYSIZE(buffer)) {
    return;
  }
  std::wstring directory(buffer, length);
  while (!directory.empty() &&
         (directory.back() == L'\\' || directory.back() == L'/')) {
    directory.pop_back();
  }
  if (directory.empty()) {
    return;
  }
  ::CreateDirectoryW(directory.c_str(), nullptr);
}

}  // namespace

int APIENTRY wWinMain(_In_ HINSTANCE instance, _In_opt_ HINSTANCE prev,
                      _In_ wchar_t *command_line, _In_ int show_command) {
  // Attach to console when present (e.g., 'flutter run') or create a
  // new console when running with a debugger.
  if (!::AttachConsole(ATTACH_PARENT_PROCESS) && ::IsDebuggerPresent()) {
    CreateAndAttachConsole();
  }

  EnsureSharedDataDirectoryEnvironment();

  // Initialize COM, so that it is available for use in the library and/or
  // plugins.
  ::CoInitializeEx(nullptr, COINIT_APARTMENTTHREADED);

  flutter::DartProject project(L"data");

  std::vector<std::string> command_line_arguments =
      GetCommandLineArguments();

  project.set_dart_entrypoint_arguments(std::move(command_line_arguments));

  FlutterWindow window(project);
  Win32Window::Point origin(10, 10);
  Win32Window::Size size(1280, 720);
  if (!window.Create(L"LeePark", origin, size)) {
    return EXIT_FAILURE;
  }
  window.SetQuitOnClose(true);

  ::MSG msg;
  while (::GetMessage(&msg, nullptr, 0, 0)) {
    ::TranslateMessage(&msg);
    ::DispatchMessage(&msg);
  }

  ::CoUninitialize();
  return EXIT_SUCCESS;
}
