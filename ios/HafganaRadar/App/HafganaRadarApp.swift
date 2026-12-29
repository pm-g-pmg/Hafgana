import SwiftUI
import UIKit
import UserNotifications
import BackgroundTasks

@main
struct HafganaRadarApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) var appDelegate
    @StateObject private var model = AppModel.shared
    @Environment(\.scenePhase) private var scenePhase

    var body: some Scene {
        WindowGroup {
            RootView()
                .environmentObject(model)
                .appLanguage(model.hebrew)
                .tint(Brand.primary)
                .task {
                    await model.start()
                }
                .onChange(of: scenePhase) { _, phase in
                    if phase == .active {
                        Task { await model.refresh() }
                    }
                }
        }
    }
}

struct RootView: View {
    @EnvironmentObject var model: AppModel
    @Environment(\.scenePhase) private var scenePhase

    var body: some View {
        TabView {
            EventListView()
                .tabItem { Label(model.l("Demonstrations", "הפגנות"), systemImage: "megaphone") }
            EventsMapView()
                .tabItem { Label(model.l("Map", "מפה"), systemImage: "map") }
            SourcesView()
                .tabItem { Label(model.l("Sources", "מקורות"), systemImage: "newspaper") }
            SettingsView()
                .tabItem { Label(model.l("Settings", "הגדרות"), systemImage: "gearshape") }
        }
        .sheet(isPresented: onboardingBinding) {
            OnboardingView()
                .environmentObject(model)
                .appLanguage(model.hebrew)
                .interactiveDismissDisabled()
        }
        .task {
            // Gentle foreground refresh; the server list changes every minute.
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(60))
                await model.refresh()
            }
        }
        .task(id: scenePhase) {
            // Starts again whenever the app comes to the screen.
            guard scenePhase == .active else { return }
            while !Task.isCancelled {
                await model.refreshTraffic()
                try? await Task.sleep(for: .seconds(120))
            }
        }
    }

    private var onboardingBinding: Binding<Bool> {
        Binding(get: { !model.settings.onboarded }, set: { _ in })
    }
}

/// APNs callbacks and notification taps.
final class AppDelegate: NSObject, UIApplicationDelegate, UNUserNotificationCenterDelegate {
    nonisolated static let refreshTaskId = "il.hafgana.radar.refresh"

    /// Also called from the background queue of BGTaskScheduler.
    nonisolated static func scheduleRefresh() {
        let request = BGAppRefreshTaskRequest(identifier: refreshTaskId)
        request.earliestBeginDate = Date(timeIntervalSinceNow: 15 * 60)
        try? BGTaskScheduler.shared.submit(request)
    }

    func application(_ application: UIApplication,
                     didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil) -> Bool {
        UNUserNotificationCenter.current().delegate = self
        // Background refresh: this is how new demonstrations are found
        // (and alerted locally) while the app is closed. iOS decides when it runs; copy says so plainly.
        BGTaskScheduler.shared.register(
            forTaskWithIdentifier: Self.refreshTaskId, using: nil) { task in
            guard let refresh = task as? BGAppRefreshTask else {
                task.setTaskCompleted(success: false); return
            }
            Self.scheduleRefresh()
            let work = Task { @MainActor in
                await AppModel.shared.refresh()
                refresh.setTaskCompleted(success: true)
            }
            refresh.expirationHandler = { work.cancel() }
        }
        Self.scheduleRefresh()
        return true
    }

    func application(_ application: UIApplication,
                     didRegisterForRemoteNotificationsWithDeviceToken deviceToken: Data) {
        Task { @MainActor in
            PushManager.shared.didRegister(deviceToken: deviceToken)
            AppModel.shared.onTokenChange()
        }
    }

    func application(_ application: UIApplication,
                     didFailToRegisterForRemoteNotificationsWithError error: Error) {
        Task { @MainActor in PushManager.shared.didFailToRegister(error: error) }
    }

    /// Silent push (content-available): refresh the list in the background.
    func application(_ application: UIApplication,
                     didReceiveRemoteNotification userInfo: [AnyHashable: Any],
                     fetchCompletionHandler completionHandler: @escaping (UIBackgroundFetchResult) -> Void) {
        Task { @MainActor in
            await AppModel.shared.refresh()
            completionHandler(.newData)
        }
    }

    func userNotificationCenter(_ center: UNUserNotificationCenter,
                                didReceive response: UNNotificationResponse,
                                withCompletionHandler completionHandler: @escaping () -> Void) {
        let userInfo = response.notification.request.content.userInfo
        Task { @MainActor in
            PushManager.shared.handleNotification(userInfo: userInfo)
            await AppModel.shared.refresh()
            completionHandler()
        }
    }

    func userNotificationCenter(_ center: UNUserNotificationCenter,
                                willPresent notification: UNNotification,
                                withCompletionHandler completionHandler: @escaping (UNNotificationPresentationOptions) -> Void) {
        completionHandler([.banner, .sound, .badge])
    }
}
