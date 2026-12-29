import Foundation
import CoreLocation

// MARK: - Server schema
//
// These types mirror the Kotlin server exactly (engine/Models.kt,
// scan/State.kt Snapshot, server/Push.kt PushSubscription). The server
// encodes with kotlinx.serialization, encodeDefaults = true, so every
// field is present; nullable fields arrive as JSON null. Enum values are
// the Kotlin enum names. Do not rename fields without changing the server.

enum EventType: String, Codable, CaseIterable {
    case roadBlock = "ROAD_BLOCK"
    case prayer = "PRAYER"
    case strike = "STRIKE"
    case convoy = "CONVOY"
    case march = "MARCH"
    case vigil = "VIGIL"
    case rally = "RALLY"
    case demonstration = "DEMONSTRATION"
    case clashes = "CLASHES"

    var en: String {
        switch self {
        case .roadBlock: return "Road block"
        case .prayer: return "Prayer rally"
        case .strike: return "Strike"
        case .convoy: return "Convoy"
        case .march: return "March"
        case .vigil: return "Vigil"
        case .rally: return "Rally"
        case .demonstration: return "Demonstration"
        case .clashes: return "Clashes"
        }
    }
    var he: String {
        switch self {
        case .roadBlock: return "חסימת כביש"
        case .prayer: return "עצרת תפילה"
        case .strike: return "שביתה"
        case .convoy: return "שיירה"
        case .march: return "תהלוכה"
        case .vigil: return "משמרת מחאה"
        case .rally: return "עצרת"
        case .demonstration: return "הפגנה"
        case .clashes: return "עימותים"
        }
    }
}

enum Reason: String, Codable, CaseIterable {
    case draft = "DRAFT"
    case hostages = "HOSTAGES"
    case antiGov = "ANTI_GOV"
    case right = "RIGHT"
    case arabCrime = "ARAB_CRIME"
    case war = "WAR"
    case settlement = "SETTLEMENT"
    case labour = "LABOUR"
    case religion = "RELIGION"
    case police = "POLICE"
    case other = "OTHER"
    case unknown = "UNKNOWN"

    var en: String {
        switch self {
        case .draft: return "Draft law & arrests"
        case .hostages: return "Hostages"
        case .antiGov: return "Against the government"
        case .right: return "Right wing / against the courts"
        case .arabCrime: return "Crime in Arab society"
        case .war: return "War & security"
        case .settlement: return "Settlement & evictions"
        case .labour: return "Pay, jobs & cost of living"
        case .religion: return "Religion & Shabbat"
        case .police: return "Police conduct"
        case .other: return "Other"
        case .unknown: return "Not stated"
        }
    }
    var he: String {
        switch self {
        case .draft: return "גיוס ומעצרי בני ישיבות"
        case .hostages: return "חטופים"
        case .antiGov: return "נגד הממשלה"
        case .right: return "מחאת ימין / נגד מערכת המשפט"
        case .arabCrime: return "פשיעה בחברה הערבית"
        case .war: return "מלחמה וביטחון"
        case .settlement: return "התיישבות ופינויים"
        case .labour: return "שכר, עבודה ויוקר המחיה"
        case .religion: return "דת ושבת"
        case .police: return "התנהלות המשטרה"
        case .other: return "אחר"
        case .unknown: return "לא צוין"
        }
    }
}

enum Legal: String, Codable {
    case declaredIllegal = "DECLARED_ILLEGAL"
    case unlicensed = "UNLICENSED"
    case licensed = "LICENSED"
    case usuallyExempt = "USUALLY_EXEMPT"
    case notStated = "NOT_STATED"

    var en: String {
        switch self {
        case .declaredIllegal: return "Declared illegal by police"
        case .unlicensed: return "Reported without a licence"
        case .licensed: return "Reported licensed / coordinated"
        case .usuallyExempt: return "Vigil: licence usually not needed"
        case .notStated: return "Licence not stated"
        }
    }
    var he: String {
        switch self {
        case .declaredIllegal: return "הוכרזה בלתי חוקית"
        case .unlicensed: return "דווח: ללא אישור"
        case .licensed: return "דווח: באישור או בתיאום"
        case .usuallyExempt: return "משמרת: לרוב לא נדרש רישיון"
        case .notStated: return "אישור: לא צוין"
        }
    }
}

enum Tense: String, Codable {
    case future = "FUTURE"
    case now = "NOW"
    case past = "PAST"
    case unknown = "UNKNOWN"
}

enum EventStatus: Int, CaseIterable {
    case live, upcoming, unknown, ended, cancelled

    var en: String {
        switch self {
        case .live: return "Live now"
        case .upcoming: return "Upcoming"
        case .unknown: return "Time unclear"
        case .ended: return "Ended"
        case .cancelled: return "Cancelled"
        }
    }
    var he: String {
        switch self {
        case .live: return "מתקיימת עכשיו"
        case .upcoming: return "צפויה"
        case .unknown: return "מועד לא ברור"
        case .ended: return "הסתיימה"
        case .cancelled: return "בוטלה"
        }
    }
}

enum Confidence: String, Codable, CaseIterable, Comparable {
    case low = "LOW"
    case medium = "MEDIUM"
    case high = "HIGH"

    private var rank: Int {
        switch self { case .low: return 0; case .medium: return 1; case .high: return 2 }
    }
    static func < (lhs: Confidence, rhs: Confidence) -> Bool { lhs.rank < rhs.rank }

    var en: String {
        switch self {
        case .low: return "Single report"
        case .medium: return "Likely"
        case .high: return "Confirmed by several / official"
        }
    }
    var he: String {
        switch self {
        case .low: return "דיווח יחיד"
        case .medium: return "סביר"
        case .high: return "מאומת"
        }
    }
}

enum SourceCategory: String, Codable {
    case news = "NEWS"
    case haredi = "HAREDI"
    case local = "LOCAL"
    case police = "POLICE"
    case traffic = "TRAFFIC"
    case activist = "ACTIVIST"
    case arab = "ARAB"
    case x = "X"
}

struct SourceRef: Codable, Hashable, Identifiable {
    var outlet: String
    var category: SourceCategory
    var url: String
    var snippet: String
    /// Epoch milliseconds.
    var published: Int64

    var id: String { outlet + "|" + url + "|" + String(published) }
    var publishedDate: Date { Date(timeIntervalSince1970: Double(published) / 1000) }
    var link: URL? { URL(string: url) }
}

struct ProtestEvent: Codable, Hashable, Identifiable {
    var id: String
    var placeId: String?
    /// ISO local date in Israel (yyyy-MM-dd), if determined.
    var date: String?
    /// HH:mm, only when a source stated it.
    var time: String?
    var endTime: String?
    var types: [EventType]
    var reason: Reason
    var organizers: [String]
    var legal: Legal
    var legalEvidence: String?
    var roads: [String]
    var tense: Tense
    /// Epoch ms of the last "happening now" report.
    var liveSeen: Int64?
    var endedSeen: Int64?
    var cancelled: Bool
    var sources: [SourceRef]
    var firstSeen: Int64

    static let hourMs: Int64 = 3_600_000

    var place: Place? { Places.byId(placeId) }
    var lastReport: Int64 { sources.map(\.published).max() ?? firstSeen }

    /// Start instant, when both date and time are known (Israel time).
    var start: Date? {
        guard let date, let time else { return nil }
        return IsraelTime.date(date: date, time: time)
    }

    // Confidence, ported from ProtestEvent in engine/Models.kt: independent
    // newsrooms count as voices; copied text and same-newsroom outlets do not.
    var voices: Int {
        // Exact port of countVoices(): a source joins an existing voice when
        // it is the same newsroom or its text is copied from that voice.
        var groups: [(rooms: Set<String>, words: Set<String>)] = []
        for s in sources where s.category != .x {
            let room = Self.newsroom(s.outlet)
            let words = Set(s.snippet.split(separator: " ").filter { $0.count > 2 }.map(String.init))
            if let i = groups.firstIndex(where: { $0.rooms.contains(room) || Self.copied(Array($0.words), Array(words)) }) {
                groups[i].rooms.insert(room)
                groups[i].words.formUnion(words)
            } else {
                groups.append((rooms: [room], words: words))
            }
        }
        return max(groups.count, 1)
    }

    var outlets: Int { max(voices, 1) }

    var confidence: Confidence {
        if voices >= 3 || sources.contains(where: { $0.category == .police }) { return .high }
        if voices == 2 || sources.contains(where: { $0.category == .activist || $0.category == .traffic }) { return .medium }
        return .low
    }

    private static func copied(_ a: [String], _ b: [String]) -> Bool {
        let sa = Set(a), sb = Set(b)
        let m = min(sa.count, sb.count)
        guard m >= 9 else { return false }
        return Double(sa.intersection(sb).count) >= 0.8 * Double(m)
    }

    private static let sameNewsroom: [String: String] = [
        "ynetnews": "ynet", "N12 reporters": "mako N12", "Haaretz English": "Haaretz",
        "Israel National News": "Arutz Sheva", "103FM": "Maariv",
        "Kaplan protest updates": "Kaplan Force", "אם תרצו": "Im Tirtzu",
    ]
    static func newsroom(_ outlet: String) -> String {
        let base = outlet.hasSuffix(" Telegram") ? String(outlet.dropLast(" Telegram".count)) : outlet
        return sameNewsroom[base] ?? base
    }

    /// Ported from ProtestEvent.status(now) in engine/Models.kt.
    func status(now: Date = Date()) -> EventStatus {
        if cancelled { return .cancelled }
        let n = Int64(now.timeIntervalSince1970 * 1000)
        if let ended = endedSeen, ended >= (liveSeen ?? 0) { return .ended }
        if let s = start {
            let length: Int64 = types.contains(.strike) ? 12 * Self.hourMs : 3 * Self.hourMs
            var end = Int64(s.timeIntervalSince1970 * 1000) + length
            if let endTime, let date, let e = IsraelTime.date(date: date, time: endTime) {
                var endMs = Int64(e.timeIntervalSince1970 * 1000)
                if endMs <= Int64(s.timeIntervalSince1970 * 1000) { endMs += 24 * Self.hourMs }
                end = endMs
            }
            if let live = liveSeen { end = max(end, live + 2 * Self.hourMs) }
            if n < Int64(s.timeIntervalSince1970 * 1000) { return .upcoming }
            return n < end ? .live : .ended
        }
        if let live = liveSeen { return n - live < 3 * Self.hourMs ? .live : .ended }
        if tense == .past { return .ended }
        if let date {
            let today = IsraelTime.todayString(now: now)
            if date < today { return .ended }
            if date > today || tense == .future { return .upcoming }
            return .unknown
        }
        return n - lastReport > 12 * Self.hourMs ? .ended : .unknown
    }

    func distanceKm(from here: CLLocationCoordinate2D?) -> Double? {
        guard let here, let p = place else { return nil }
        return Places.distanceKm(lat1: here.latitude, lon1: here.longitude, lat2: p.lat, lon2: p.lon)
    }
}

struct Health: Codable, Hashable {
    var ok: Bool
    var items: Int
    var error: String?
    /// Epoch milliseconds.
    var at: Int64
}

/// GET /v1/events response (scan/State.kt Snapshot).
struct Snapshot: Codable {
    var v: Int
    var rev: String
    /// Epoch milliseconds of the last server scan.
    var scannedAt: Int64
    var health: [String: Health]
    var events: [ProtestEvent]

    static let empty = Snapshot(v: 1, rev: "", scannedAt: 0, health: [:], events: [])
    var scannedDate: Date? {
        scannedAt > 0 ? Date(timeIntervalSince1970: Double(scannedAt) / 1000) : nil
    }
}

/// Wraps an element that this version may not be able to read.
struct Lenient<T: Decodable>: Decodable {
    let value: T?
    init(from decoder: Decoder) throws { value = try? T(from: decoder) }
}

extension Snapshot {
    /// An event of a kind this version does not know is left out, as on
    /// Android; it must not cost the user the whole list.
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        v = try c.decode(Int.self, forKey: .v)
        rev = try c.decode(String.self, forKey: .rev)
        scannedAt = try c.decode(Int64.self, forKey: .scannedAt)
        health = try c.decode([String: Health].self, forKey: .health)
        events = try c.decode([Lenient<ProtestEvent>].self, forKey: .events).compactMap(\.value)
    }
}

// MARK: - Traffic (GET /v1/traffic, scan/Traffic.kt)

enum Flow: String, Codable {
    case unsure = "UNSURE"
    case normal = "NORMAL"
    case slow = "SLOW"
    case jam = "JAM"
    case closed = "CLOSED"

    var en: String {
        switch self {
        case .closed: return "Road closed"
        case .jam: return "Heavy traffic"
        case .slow: return "Slow traffic"
        case .normal: return "Traffic is moving"
        case .unsure: return "Not enough live data"
        }
    }
    var he: String {
        switch self {
        case .closed: return "הכביש סגור"
        case .jam: return "פקק כבד"
        case .slow: return "תנועה איטית"
        case .normal: return "התנועה זורמת"
        case .unsure: return "אין מספיק נתונים חיים"
        }
    }
}

/// One reading of the main road nearest to a place.
struct Traffic: Codable, Hashable {
    var flow: Flow
    var kmh: Int
    /// Speed on the same road when it is clear.
    var clear: Int
    /// Speed in the hour before the demonstration, if it was measured.
    var before: Int?
    /// Seconds since the reading.
    var age: Int64

    var plausible: Bool { age >= 0 && (0...250).contains(kmh) && (0...250).contains(clear) }

    func detail(hebrew: Bool) -> String? {
        guard flow != .closed, flow != .unsure else { return nil }
        var s = hebrew ? "\(kmh) קמ״ש. כשהכביש פנוי: \(clear) קמ״ש."
            : "\(kmh) km/h. When the road is clear: \(clear) km/h."
        if let before {
            if Double(kmh) >= Double(before) * 0.8 {
                s += hebrew ? " דומה למצב לפני ההפגנה (\(before) קמ״ש)."
                    : " About the same as before the protest (\(before) km/h)."
            } else {
                s += hebrew ? " לפני ההפגנה: \(before) קמ״ש." : " Before the protest: \(before) km/h."
            }
        }
        return s
    }
}

struct TrafficList: Decodable {
    var places: [String: Traffic]

    enum CodingKeys: String, CodingKey { case places }
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        places = try c.decode([String: Lenient<Traffic>].self, forKey: .places)
            .compactMapValues(\.value).filter { $0.value.plausible }
    }
}

/// A reading and when it was made, by the clock of this phone.
struct RoadNow: Hashable {
    var traffic: Traffic
    var at: Date
    static let maxAge: TimeInterval = 20 * 60
}

/// POST /v1/push/register body (server/Push.kt PushSubscription).
struct PushSubscription: Codable {
    var token: String
    var platform: String = "ios"
    var places: [String]
    var radiusKm: Int
    var minConfidence: Confidence
    var quietFrom: String?
    var quietTo: String?
    var shabbatQuiet: Bool
    var lang: String
}

// MARK: - Places (gazetteer, generated from engine places.tsv)

struct Place: Codable, Hashable, Identifiable {
    var id: String
    var en: String
    var he: String
    var lat: Double
    var lon: Double
    var kind: String
    var cityId: String?

    var coordinate: CLLocationCoordinate2D { CLLocationCoordinate2D(latitude: lat, longitude: lon) }
    func name(hebrew: Bool) -> String { hebrew ? he : en }
}

enum Places {
    static let nationwide = "nationwide"

    static let all: [Place] = {
        guard let url = Bundle.main.url(forResource: "places", withExtension: "json"),
              let data = try? Data(contentsOf: url),
              let list = try? JSONDecoder().decode([Place].self, from: data) else { return [] }
        return list
    }()

    private static let index: [String: Place] = Dictionary(uniqueKeysWithValues: all.map { ($0.id, $0) })

    static func byId(_ id: String?) -> Place? {
        guard let id else { return nil }
        return index[id]
    }

    static var cities: [Place] { all.filter { $0.kind == "city" }.sorted { $0.en < $1.en } }

    static func distanceKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double) -> Double {
        let r = Double.pi / 180
        let h = pow(sin((lat2 - lat1) * r / 2), 2)
            + cos(lat1 * r) * cos(lat2 * r) * pow(sin((lon2 - lon1) * r / 2), 2)
        return 12742 * asin(sqrt(h))
    }
}

// MARK: - Israel time helpers

enum IsraelTime {
    static let zone = TimeZone(identifier: "Asia/Jerusalem") ?? .current

    static var calendar: Calendar {
        var c = Calendar(identifier: .gregorian)
        c.timeZone = zone
        return c
    }

    /// "yyyy-MM-dd" + "HH:mm" in Israel time -> Date.
    static func date(date: String, time: String) -> Date? {
        let d = date.split(separator: "-").compactMap { Int($0) }
        let t = time.split(separator: ":").compactMap { Int($0) }
        guard d.count == 3, t.count == 2 else { return nil }
        var comps = DateComponents()
        comps.year = d[0]; comps.month = d[1]; comps.day = d[2]
        comps.hour = t[0]; comps.minute = t[1]
        comps.timeZone = zone
        return calendar.date(from: comps)
    }

    static func todayString(now: Date) -> String {
        let f = DateFormatter()
        f.calendar = calendar
        f.timeZone = zone
        f.dateFormat = "yyyy-MM-dd"
        f.locale = Locale(identifier: "en_US_POSIX")
        return f.string(from: now)
    }

    static func formatter(hebrew: Bool, dateStyle: DateFormatter.Style, timeStyle: DateFormatter.Style) -> DateFormatter {
        let f = DateFormatter()
        f.calendar = calendar
        f.timeZone = zone
        f.locale = Locale(identifier: hebrew ? "he_IL" : "en_GB")
        f.dateStyle = dateStyle
        f.timeStyle = timeStyle
        return f
    }
}

// MARK: - Sorting (ported from Ranker in engine/Merger.kt)

enum EventSort: String, Codable, CaseIterable {
    case smart, live, nearest, soonest, newest, confirmed

    var en: String {
        switch self {
        case .smart: return "Smart"
        case .live: return "Live now"
        case .nearest: return "Nearest"
        case .soonest: return "Soonest"
        case .newest: return "Newest report"
        case .confirmed: return "Most confirmed"
        }
    }
    var he: String {
        switch self {
        case .smart: return "חכם"
        case .live: return "עכשיו"
        case .nearest: return "קרוב אליי"
        case .soonest: return "מוקדם"
        case .newest: return "דיווח אחרון"
        case .confirmed: return "הכי מאומת"
        }
    }
}

enum Ranker {
    static func sort(_ list: [ProtestEvent], by sort: EventSort, here: CLLocationCoordinate2D?, now: Date = Date()) -> [ProtestEvent] {
        func statusRank(_ e: ProtestEvent) -> Int { e.status(now: now).rawValue }
        func dist(_ e: ProtestEvent) -> Double { e.distanceKm(from: here) ?? .greatestFiniteMagnitude }
        func soon(_ e: ProtestEvent) -> Double {
            if let s = e.start { return s.timeIntervalSince1970 }
            if let d = e.date, let end = IsraelTime.date(date: d, time: "23:59") { return end.timeIntervalSince1970 }
            return .greatestFiniteMagnitude
        }
        func endedRank(_ e: ProtestEvent) -> Int { e.status(now: now).rawValue >= EventStatus.ended.rawValue ? 1 : 0 }

        return list.sorted { a, b in
            switch sort {
            case .smart:
                if statusRank(a) != statusRank(b) { return statusRank(a) < statusRank(b) }
                let da = a.status(now: now) == .live ? "" : (a.date ?? "9999")
                let db = b.status(now: now) == .live ? "" : (b.date ?? "9999")
                if da != db { return da < db }
                if dist(a) != dist(b) { return dist(a) < dist(b) }
                return soon(a) < soon(b)
            case .live:
                if statusRank(a) != statusRank(b) { return statusRank(a) < statusRank(b) }
                return a.lastReport > b.lastReport
            case .nearest:
                if endedRank(a) != endedRank(b) { return endedRank(a) < endedRank(b) }
                if dist(a) != dist(b) { return dist(a) < dist(b) }
                return statusRank(a) < statusRank(b)
            case .soonest:
                if endedRank(a) != endedRank(b) { return endedRank(a) < endedRank(b) }
                if soon(a) != soon(b) { return soon(a) < soon(b) }
                return dist(a) < dist(b)
            case .newest:
                return a.lastReport > b.lastReport
            case .confirmed:
                if endedRank(a) != endedRank(b) { return endedRank(a) < endedRank(b) }
                if a.confidence != b.confidence { return a.confidence > b.confidence }
                return a.outlets > b.outlets
            }
        }
    }
}
