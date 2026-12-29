import Foundation

/// User settings, stored on-device only (UserDefaults). Mirrors the Android
/// Settings where iOS has an equivalent; alert places are the only part that
/// ever leaves the phone, and only when alerts are switched on (see Push).
struct AppSettings: Codable, Equatable {
    /// "en" or "he". Chosen in-app, like Android, so RTL follows the choice.
    var language: String = Locale.preferredLanguages.first?.hasPrefix("he") == true ? "he" : "en"
    var homePlaceId: String? = nil
    /// Further places to be alerted about besides home (gazetteer ids).
    var watchedPlaceIds: [String] = []
    /// Alert radius around chosen places, km. 0 = that place/city only.
    var radiusKm: Int = 25
    var alertsEnabled: Bool = false
    var minConfidence: Confidence = .low
    var quietEnabled: Bool = false
    /// "HH:mm" Israel time.
    var quietFrom: String = "23:00"
    var quietTo: String = "07:00"
    var shabbatQuiet: Bool = false
    var useGPS: Bool = false
    var sort: EventSort = .smart
    /// Where the event list and the traffic come from. Default: the same
    /// server as the Android app. Another Hafgana server (https), or a
    /// static .json feed, can replace it in Settings > Server.
    var serverURL: String = AppSettings.defaultServerURL
    /// Access code sent as X-Key; empty = server needs none.
    var serverKey: String = ""
    var onboarded: Bool = false

    /// Needs no access code.
    static let defaultServerURL = "https://hafgana-radar.onrender.com"
    /// Default of earlier builds; moved to the server on load.
    static let oldFeedURL =
        "https://raw.githubusercontent.com/pm-g-pmg/Hafgana/feed/events.json"
    /// The server cannot send push alerts yet (it has no /v1/push/register).
    /// Set to true once it can; until then alerts are made on the phone.
    static let serverHasPush = false

    var hebrew: Bool { language == "he" }
    var serverIsPlaceholder: Bool { serverURL.contains("REPLACE-WITH-HOSTED-SERVER") }
    /// Static-feed mode: a .json address. No access key and no traffic.
    var isFeedMode: Bool {
        serverURL.trimmingCharacters(in: .whitespacesAndNewlines).hasSuffix(".json")
    }
    /// True while the phone itself has to notice new demonstrations and
    /// alert about them. Then nothing about the user goes to the server.
    var alertsAreLocal: Bool { isFeedMode || !Self.serverHasPush }

    /// Places sent to the server for alert matching: home + watched, capped
    /// at the server's limit of 20. No places chosen = nationwide, which the
    /// onboarding/settings copy states plainly.
    var alertPlaceIds: [String] {
        var ids: [String] = []
        if let homePlaceId { ids.append(homePlaceId) }
        for id in watchedPlaceIds where !ids.contains(id) { ids.append(id) }
        if ids.isEmpty { return [Places.nationwide] }
        return Array(ids.prefix(20))
    }

    func subscription(token: String) -> PushSubscription {
        PushSubscription(
            token: token,
            platform: "ios",
            places: alertPlaceIds,
            radiusKm: min(max(radiusKm, 0), 200),
            minConfidence: minConfidence,
            quietFrom: quietEnabled ? quietFrom : nil,
            quietTo: quietEnabled ? quietTo : nil,
            shabbatQuiet: shabbatQuiet,
            lang: hebrew ? "he" : "en"
        )
    }
}

enum SettingsStore {
    private static let key = "hafgana.settings.v1"

    static func load() -> AppSettings {
        guard let data = UserDefaults.standard.data(forKey: key),
              var s = try? JSONDecoder().decode(AppSettings.self, from: data) else {
            return AppSettings()
        }
        if s.serverURL.isEmpty || s.serverIsPlaceholder || s.serverURL == AppSettings.oldFeedURL {
            s.serverURL = AppSettings.defaultServerURL
            s.serverKey = ""
        }
        return s
    }

    static func save(_ settings: AppSettings) {
        if let data = try? JSONEncoder().encode(settings) {
            UserDefaults.standard.set(data, forKey: key)
        }
    }
}

/// Bilingual UI text, mirroring Android's t(en, he). The in-app language
/// choice drives this and the layout direction together.
struct L {
    let hebrew: Bool
    func callAsFunction(_ en: String, _ he: String) -> String { hebrew ? he : en }
}
