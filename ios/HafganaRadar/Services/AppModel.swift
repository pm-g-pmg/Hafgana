import Foundation
import Combine
import CoreLocation
import SwiftUI
import UserNotifications

@MainActor
final class AppModel: ObservableObject {
    /// One for the whole app: iOS can start it in the background for a
    /// refresh without ever showing a window.
    static let shared = AppModel()

    @Published var settings: AppSettings {
        didSet {
            SettingsStore.save(settings)
            if settings.useGPS != oldValue.useGPS {
                if settings.useGPS { location.requestAndStart() } else { location.stop() }
            }
        }
    }
    @Published private(set) var snapshot: Snapshot
    @Published private(set) var isRefreshing = false
    @Published private(set) var lastError: String?
    @Published private(set) var lastFetchedAt: Date?
    @Published private var roads: [String: RoadNow] = [:]

    let push = PushManager.shared
    let location = LocationManager()
    private var watching: Set<AnyCancellable> = []

    private init() {
        settings = SettingsStore.load()
        snapshot = SnapshotCache.load() ?? .empty
        // Views watch only this object, so changes of these two are passed on.
        push.objectWillChange
            .sink { [weak self] _ in self?.objectWillChange.send() }.store(in: &watching)
        location.objectWillChange
            .sink { [weak self] _ in self?.objectWillChange.send() }.store(in: &watching)
    }

    var l: L { L(hebrew: settings.hebrew) }
    var hebrew: Bool { settings.hebrew }

    /// Reference point for distances: GPS when enabled and available,
    /// otherwise the chosen home place.
    var here: CLLocationCoordinate2D? {
        if settings.useGPS, let c = location.coordinate { return c }
        return Places.byId(settings.homePlaceId)?.coordinate
    }

    var events: [ProtestEvent] { snapshot.events }

    func event(id: String) -> ProtestEvent? { events.first { $0.id == id } }

    func visibleEvents(now: Date = Date()) -> [ProtestEvent] {
        Ranker.sort(events, by: settings.sort, here: here, now: now)
    }

    /// The road at a demonstration that is on now. Older readings are not shown.
    func road(at event: ProtestEvent, now: Date = Date()) -> RoadNow? {
        guard let id = event.placeId, let road = roads[id], event.status(now: now) == .live,
              now.timeIntervalSince(road.at) < RoadNow.maxAge else { return nil }
        return road
    }

    /// Only called while the app is on screen. Without an answer the last
    /// readings stay until they are too old.
    func refreshTraffic() async {
        let asked = settings.serverURL
        let api = APIClient(baseURLString: asked, key: settings.serverKey)
        guard let fresh = try? await api.fetchTraffic(), asked == settings.serverURL else { return }
        let now = Date()
        roads = fresh.mapValues { RoadNow(traffic: $0, at: now.addingTimeInterval(-Double($0.age))) }
    }

    func start() async {
        if settings.useGPS { location.requestAndStart() }
        await push.registerWithAPNsIfAuthorized()
        await refresh()
        if settings.alertsEnabled {
            try? await push.syncSubscription(settings: settings)
        }
    }

    func refresh() async {
        guard !isRefreshing else { return }
        isRefreshing = true
        defer { isRefreshing = false }
        let api = APIClient(baseURLString: settings.serverURL, key: settings.serverKey)
        do {
            if let fresh = try await api.fetchEvents(rev: snapshot.rev) {
                let known = Set(snapshot.events.map(\.id))
                snapshot = fresh
                SnapshotCache.save(fresh)
                // Without push from the server the phone alerts by itself
                // about new matching events found by this refresh
                // (foreground or background).
                if settings.alertsAreLocal {
                    await notifyNewLocally(fresh.events.filter { !known.contains($0.id) })
                }
            }
            lastFetchedAt = Date()
            lastError = nil
        } catch let e as APIError {
            // Keep showing the cached list; say plainly that it may be stale.
            lastError = e.message(hebrew: hebrew)
        } catch {
            lastError = error.localizedDescription
        }
    }

    /// Applies a settings change and re-syncs the push subscription when
    /// anything the server stores has changed.
    func updateSettings(_ change: (inout AppSettings) -> Void) {
        let before = settings
        var next = settings
        change(&next)
        settings = next
        if before.serverURL != next.serverURL { roads = [:] }
        let alertFieldsChanged =
            before.alertsEnabled != next.alertsEnabled
            || before.homePlaceId != next.homePlaceId
            || before.watchedPlaceIds != next.watchedPlaceIds
            || before.radiusKm != next.radiusKm
            || before.minConfidence != next.minConfidence
            || before.quietEnabled != next.quietEnabled
            || before.quietFrom != next.quietFrom
            || before.quietTo != next.quietTo
            || before.shabbatQuiet != next.shabbatQuiet
            || before.language != next.language
            || before.serverURL != next.serverURL
            || before.serverKey != next.serverKey
        guard alertFieldsChanged else { return }
        Task {
            if next.alertsEnabled {
                try? await push.syncSubscription(settings: next)
            } else if before.alertsEnabled {
                await push.deleteSubscription(settings: next)
            }
        }
    }

    /// Alerts toggle with the system permission flow.
    func setAlerts(enabled: Bool) async {
        if enabled {
            let granted = await push.requestAuthorizationAndRegister()
            updateSettings { $0.alertsEnabled = granted }
            if granted {
                // The APNs token may arrive after this; AppDelegate re-syncs
                // via onTokenChange. Sync now too in case we already hold one.
                try? await push.syncSubscription(settings: settings)
            }
        } else {
            updateSettings { $0.alertsEnabled = false }
        }
    }

    func onTokenChange() {
        guard settings.alertsEnabled else { return }
        Task { try? await push.syncSubscription(settings: settings) }
    }

    // MARK: - Local alerts (while the server cannot push)

    private static let notifiedKey = "hafgana.notifiedEventIds"

    /// One local notification per new live/upcoming demonstration near
    /// the chosen places, at/above the confidence floor, held back in
    /// quiet hours / on Shabbat when those are on. Timing depends on
    /// iOS background refresh, which Apple schedules — the settings and
    /// onboarding copy says so plainly; push alerts come with a server.
    private func notifyNewLocally(_ newEvents: [ProtestEvent]) async {
        guard settings.alertsEnabled, !newEvents.isEmpty, !isQuietNow() else { return }
        var notified = Set(UserDefaults.standard.stringArray(forKey: Self.notifiedKey) ?? [])
        let center = UNUserNotificationCenter.current()
        for event in newEvents {
            guard !notified.contains(event.id),
                  event.confidence >= settings.minConfidence,
                  [.live, .upcoming].contains(event.status()),
                  matchesAlertPlaces(event) else { continue }
            notified.insert(event.id)
            let content = UNMutableNotificationContent()
            let place = event.place?.name(hebrew: hebrew)
            content.title = l("Demonstration", "הפגנה") + (place.map { " — \($0)" } ?? "")
            content.body = event.types.first.map { hebrew ? $0.he : $0.en } ?? ""
            content.sound = .default
            content.userInfo = ["eventId": event.id]
            let request = UNNotificationRequest(
                identifier: "hafgana-\(event.id)", content: content, trigger: nil)
            try? await center.add(request)
        }
        UserDefaults.standard.set(Array(notified.suffix(500)), forKey: Self.notifiedKey)
    }

    private func matchesAlertPlaces(_ event: ProtestEvent) -> Bool {
        let chosen = settings.alertPlaceIds
        if chosen == [Places.nationwide] { return true }
        guard let placeId = event.placeId else { return false }
        if chosen.contains(placeId) { return true }
        if let cityId = Places.byId(placeId)?.cityId, chosen.contains(cityId) { return true }
        guard settings.radiusKm > 0, let eventPlace = Places.byId(placeId) else { return false }
        return chosen.compactMap { Places.byId($0) }.contains {
            Places.distanceKm(lat1: $0.lat, lon1: $0.lon,
                              lat2: eventPlace.lat, lon2: eventPlace.lon)
                <= Double(settings.radiusKm)
        }
    }

    /// Quiet hours and the fixed generous Shabbat window the server
    /// matcher uses (Fri 15:30 – Sat 19:30 Israel time, approximate).
    private func isQuietNow(now: Date = Date()) -> Bool {
        let cal = IsraelTime.calendar
        let comps = cal.dateComponents([.weekday, .hour, .minute], from: now)
        let minutes = (comps.hour ?? 0) * 60 + (comps.minute ?? 0)
        if settings.shabbatQuiet {
            if comps.weekday == 6 && minutes >= 15 * 60 + 30 { return true } // Friday
            if comps.weekday == 7 && minutes < 19 * 60 + 30 { return true }  // Saturday
        }
        guard settings.quietEnabled else { return false }
        func mins(_ s: String) -> Int {
            let parts = s.split(separator: ":").compactMap { Int($0) }
            return parts.count == 2 ? parts[0] * 60 + parts[1] : 0
        }
        let from = mins(settings.quietFrom), to = mins(settings.quietTo)
        return from <= to ? (minutes >= from && minutes < to)
                          : (minutes >= from || minutes < to)
    }
}
