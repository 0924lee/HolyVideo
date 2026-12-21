import SwiftUI

@main
struct HolyVideoApp: App {
    @UIApplicationDelegateAdaptor(HolyVideoAppDelegate.self) private var appDelegate

    var body: some Scene {
        WindowGroup {
            RootView()
        }
    }
}
