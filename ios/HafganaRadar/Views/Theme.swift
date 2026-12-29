import SwiftUI

/// Brand colours from the Android palette (ui/Theme.kt).
enum Brand {
    static let hero = Color(red: 0x0C / 255, green: 0x3F / 255, blue: 0x46 / 255)      // #0C3F46 teal
    static let onHero = Color(red: 0xF6 / 255, green: 0xF1 / 255, blue: 0xE7 / 255)    // #F6F1E7 cream
    static let onHeroSoft = Color(red: 0xB5 / 255, green: 0xD3 / 255, blue: 0xD1 / 255)
    static let signal = Color(red: 0x7B / 255, green: 0xE3 / 255, blue: 0xCF / 255)    // mint
    static let primary = Color(red: 0x0D / 255, green: 0x56 / 255, blue: 0x60 / 255)

    static func statusColor(_ status: EventStatus) -> Color {
        switch status {
        case .live: return Color(red: 0xC2 / 255, green: 0x15 / 255, blue: 0x4A / 255)
        case .upcoming: return Color(red: 0x3C / 255, green: 0x57 / 255, blue: 0xC4 / 255)
        case .unknown: return Color(red: 0x8A / 255, green: 0x61 / 255, blue: 0x00 / 255)
        case .ended, .cancelled: return Color(red: 0x61 / 255, green: 0x70 / 255, blue: 0x6E / 255)
        }
    }

    static func flowColor(_ flow: Flow) -> Color {
        switch flow {
        case .closed, .jam: return statusColor(.live)
        case .slow: return statusColor(.unknown)
        case .normal: return primary
        case .unsure: return statusColor(.ended)
        }
    }
}

struct StatusBadge: View {
    let status: EventStatus
    let hebrew: Bool

    var body: some View {
        Text(hebrew ? status.he : status.en)
            .font(.caption.weight(.semibold))
            .padding(.horizontal, 8)
            .padding(.vertical, 3)
            .foregroundStyle(.white)
            .background(Brand.statusColor(status), in: Capsule())
    }
}

struct Chip: View {
    let text: String
    var body: some View {
        Text(text)
            .font(.caption)
            .padding(.horizontal, 8)
            .padding(.vertical, 3)
            .background(Color.secondary.opacity(0.15), in: Capsule())
    }
}

/// "Today 18:30", "Tomorrow", "Fri 26 Dec 18:30" — Israel time, app language.
enum WhenText {
    static func text(for event: ProtestEvent, hebrew: Bool, now: Date = Date()) -> String {
        let l = L(hebrew: hebrew)
        guard let date = event.date else {
            if let live = event.liveSeen {
                let d = Date(timeIntervalSince1970: Double(live) / 1000)
                return l("Reported live ", "דווח כמתקיימת ") + relative(d, hebrew: hebrew, now: now)
            }
            return l("Time not stated", "מועד לא צוין")
        }
        let today = IsraelTime.todayString(now: now)
        let tomorrow = IsraelTime.todayString(now: now.addingTimeInterval(24 * 3600))
        let day: String
        if date == today {
            day = l("Today", "היום")
        } else if date == tomorrow {
            day = l("Tomorrow", "מחר")
        } else if let d = IsraelTime.date(date: date, time: "12:00") {
            day = IsraelTime.formatter(hebrew: hebrew, dateStyle: .medium, timeStyle: .none).string(from: d)
        } else {
            day = date
        }
        if let time = event.time {
            var s = day + " " + time
            if let end = event.endTime { s += "–" + end }
            return s
        }
        return day + " · " + l("time not stated", "שעה לא צוינה")
    }

    static func relative(_ date: Date, hebrew: Bool, now: Date = Date()) -> String {
        let f = RelativeDateTimeFormatter()
        f.locale = Locale(identifier: hebrew ? "he_IL" : "en_GB")
        f.unitsStyle = .short
        return f.localizedString(for: date, relativeTo: now)
    }

    static func distance(_ km: Double, hebrew: Bool) -> String {
        let l = L(hebrew: hebrew)
        if km < 1 { return l("under 1 km away", "פחות מק״מ מכאן") }
        let rounded = Int(km.rounded())
        return l("\(rounded) km away", "\(rounded) ק״מ מכאן")
    }
}

extension View {
    /// App language drives layout direction, like Android.
    func appLanguage(_ hebrew: Bool) -> some View {
        environment(\.layoutDirection, hebrew ? .rightToLeft : .leftToRight)
            .environment(\.locale, Locale(identifier: hebrew ? "he_IL" : "en_GB"))
    }
}
