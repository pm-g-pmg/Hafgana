import Foundation
import Combine
import UIKit
import UserNotifications

/// APNs registration and the server subscription.
///
/// Not in use while AppSettings.serverHasPush is false. Once it is: when alerts are on, the
/// server stores the anonymous device token plus the coarse places the user
/// chose (never GPS), radius, confidence floor, quiet hours, Shabbat flag
/// and language. Switching alerts off deletes the subscription server-side.
@MainActor
final class PushManager: ObservableObject {
    static let shared = PushManager()

    /// Hex APNs token, once Apple gives us one.
    @Published private(set) var deviceToken: String? {
        didSet {
            if let deviceToken {
                UserDefaults.standard.set(deviceToken, forKey: Self.tokenKey)
            }
        }
    }
    @Published private(set) var authorization: UNAuthorizationStatus = .notDetermined
    /// Event id from a tapped alert, consumed by the UI to open the detail.
    @Published var pendingEventId: String?

    private static let tokenKey = "hafgana.apnsToken"

    private init() {
        deviceToken = UserDefaults.standard.string(forKey: Self.tokenKey)
    }

    func refreshAuthorization() async {
        authorization = await UNUserNotificationCenter.current().notificationSettings().authorizationStatus
    }

    /// Asks permission (if needed) and registers with APNs. Returns true
    /// when notifications are allowed.
    @discardableResult
    func requestAuthorizationAndRegister() async -> Bool {
        let center = UNUserNotificationCenter.current()
        let granted = (try? await center.requestAuthorization(options: [.alert, .sound, .badge])) ?? false
        await refreshAuthorization()
        if granted, AppSettings.serverHasPush {
            UIApplication.shared.registerForRemoteNotifications()
        }
        return granted
    }

    func registerWithAPNsIfAuthorized() async {
        await refreshAuthorization()
        if AppSettings.serverHasPush, authorization == .authorized || authorization == .provisional {
            UIApplication.shared.registerForRemoteNotifications()
        }
    }

    func didRegister(deviceToken data: Data) {
        deviceToken = data.map { String(format: "%02x", $0) }.joined()
    }

    func didFailToRegister(error: Error) {
        // Simulator and unsigned builds land here; alerts simply stay off.
        print("APNs registration failed: \(error.localizedDescription)")
    }

    /// Sends/replaces the subscription on the server. No-op without a
    /// token, and no-op while alerts are local notifications from
    /// background refresh (see AppModel).
    func syncSubscription(settings: AppSettings) async throws {
        guard settings.alertsEnabled, !settings.alertsAreLocal, let token = deviceToken else { return }
        let api = APIClient(baseURLString: settings.serverURL, key: settings.serverKey)
        try await api.registerPush(settings.subscription(token: token))
    }

    /// Deletes the subscription server-side (alerts switched off).
    func deleteSubscription(settings: AppSettings) async {
        guard !settings.alertsAreLocal, let token = deviceToken else { return }
        let api = APIClient(baseURLString: settings.serverURL, key: settings.serverKey)
        try? await api.unregisterPush(token: token)
    }

    /// Alert payload from the server carries the event id (see Push.kt);
    /// the app fetches the current list and opens that event.
    func handleNotification(userInfo: [AnyHashable: Any]) {
        if let id = userInfo["eventId"] as? String {
            pendingEventId = id
        }
    }
}
