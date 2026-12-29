import Foundation

enum APIError: LocalizedError {
    case badServerURL
    case placeholderServer
    case unauthorized
    case rateLimited
    case serverStarting
    case http(Int)
    case network(String)
    case decoding

    func message(hebrew: Bool) -> String {
        let l = L(hebrew: hebrew)
        switch self {
        case .badServerURL:
            return l("The server address is not a valid https address. Check Settings > Server.",
                     "כתובת השרת אינה כתובת https תקינה. בדקו בהגדרות > שרת.")
        case .placeholderServer:
            return l("No server is set yet. Enter the server address in Settings > Server.",
                     "עדיין לא הוגדר שרת. הזינו את כתובת השרת בהגדרות > שרת.")
        case .unauthorized:
            return l("The server refused the access code. Check Settings > Server.",
                     "השרת דחה את קוד הגישה. בדקו בהגדרות > שרת.")
        case .rateLimited:
            return l("Too many requests just now. Wait a minute and try again.",
                     "יותר מדי בקשות כרגע. המתינו דקה ונסו שוב.")
        case .serverStarting:
            return l("The server is still starting. Try again in a minute.",
                     "השרת עדיין מתחיל. נסו שוב בעוד דקה.")
        case .http(let code):
            return l("The server answered with an error (\(code)).", "השרת השיב בשגיאה (\(code)).")
        case .network(let why):
            return l("Could not reach the server. \(why)", "לא ניתן להגיע לשרת. \(why)")
        case .decoding:
            return l("The server sent data this app could not read.", "השרת שלח נתונים שהאפליקציה לא הצליחה לקרוא.")
        }
    }

    var errorDescription: String? { message(hebrew: false) }
}

/// Two modes, chosen by the address shape:
///   Feed mode (address ends .json): GET that file — the static
///     Snapshot published by GitHub Actions. No key, no long-poll;
///     an unchanged rev is reported as nil, like the server's 204.
///   Server mode (server/Hub.kt):
///     GET    /v1/events?rev=R&wait=S   header X-Key; 204 = unchanged
///     GET    /v1/traffic               roads at live demonstrations
///     POST   /v1/push/register         PushSubscription JSON
///     DELETE /v1/push/register         {"token": "…"}
struct APIClient {
    var baseURLString: String
    var key: String

    private func baseURL() throws -> URL {
        if baseURLString.contains("REPLACE-WITH-HOSTED-SERVER") { throw APIError.placeholderServer }
        let trimmed = baseURLString.trimmingCharacters(in: .whitespacesAndNewlines)
            .trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        guard let url = URL(string: trimmed), url.scheme == "https", url.host != nil else {
            throw APIError.badServerURL
        }
        return url
    }

    private func request(path: String, query: [URLQueryItem] = []) throws -> URLRequest {
        var comps = URLComponents(url: try baseURL(), resolvingAgainstBaseURL: false)!
        comps.path = (comps.path == "/" ? "" : comps.path) + path
        if !query.isEmpty { comps.queryItems = query }
        guard let url = comps.url else { throw APIError.badServerURL }
        var req = URLRequest(url: url)
        req.cachePolicy = .reloadIgnoringLocalCacheData
        if !key.isEmpty { req.setValue(key, forHTTPHeaderField: "X-Key") }
        return req
    }

    /// Fetches the snapshot. Returns nil when the server says 204 (the rev
    /// we already hold is current). waitSeconds long-polls on the server.
    var isFeedMode: Bool {
        baseURLString.trimmingCharacters(in: .whitespacesAndNewlines).hasSuffix(".json")
    }

    func fetchEvents(rev: String, waitSeconds: Int = 0) async throws -> Snapshot? {
        if isFeedMode {
            var req = URLRequest(url: try baseURL())
            req.cachePolicy = .reloadIgnoringLocalCacheData
            req.timeoutInterval = 30
            let (data, response) = try await send(req)
            try check(response)
            let snapshot: Snapshot
            do {
                snapshot = try JSONDecoder().decode(Snapshot.self, from: data)
            } catch {
                throw APIError.decoding
            }
            return snapshot.rev == rev ? nil : snapshot
        }
        var req = try request(path: "/v1/events", query: [
            URLQueryItem(name: "rev", value: rev),
            URLQueryItem(name: "wait", value: String(waitSeconds)),
        ])
        req.httpMethod = "GET"
        req.timeoutInterval = TimeInterval(waitSeconds) + 75 // a sleeping server needs about a minute to wake
        let (data, response) = try await send(req)
        if response.statusCode == 204 { return nil }
        try check(response)
        do {
            return try JSONDecoder().decode(Snapshot.self, from: data)
        } catch {
            throw APIError.decoding
        }
    }

    /// Readings by place id. Empty from a static feed, which has none.
    func fetchTraffic() async throws -> [String: Traffic] {
        guard !isFeedMode else { return [:] }
        var req = try request(path: "/v1/traffic")
        req.timeoutInterval = 30
        let (data, response) = try await send(req)
        try check(response)
        do {
            return try JSONDecoder().decode(TrafficList.self, from: data).places
        } catch {
            throw APIError.decoding
        }
    }

    func registerPush(_ sub: PushSubscription) async throws {
        var req = try request(path: "/v1/push/register")
        req.httpMethod = "POST"
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        req.httpBody = try JSONEncoder().encode(sub)
        let (_, response) = try await send(req)
        try check(response)
    }

    func unregisterPush(token: String) async throws {
        var req = try request(path: "/v1/push/register")
        req.httpMethod = "DELETE"
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        req.httpBody = try JSONSerialization.data(withJSONObject: ["token": token])
        let (_, response) = try await send(req)
        try check(response)
    }

    private func send(_ req: URLRequest) async throws -> (Data, HTTPURLResponse) {
        do {
            let (data, response) = try await URLSession.shared.data(for: req)
            guard let http = response as? HTTPURLResponse else { throw APIError.network("") }
            return (data, http)
        } catch let e as APIError {
            throw e
        } catch {
            throw APIError.network(error.localizedDescription)
        }
    }

    private func check(_ response: HTTPURLResponse) throws {
        switch response.statusCode {
        case 200...299: return
        case 401: throw APIError.unauthorized
        case 429: throw APIError.rateLimited
        case 503: throw APIError.serverStarting
        default: throw APIError.http(response.statusCode)
        }
    }
}

/// Offline cache: the last snapshot, kept in Application Support so the list
/// is there at launch and when the server cannot be reached.
enum SnapshotCache {
    private static var fileURL: URL? {
        let dir = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first
        return dir?.appendingPathComponent("snapshot.json")
    }

    static func load() -> Snapshot? {
        guard let url = fileURL, let data = try? Data(contentsOf: url) else { return nil }
        return try? JSONDecoder().decode(Snapshot.self, from: data)
    }

    static func save(_ snapshot: Snapshot) {
        guard let url = fileURL, let data = try? JSONEncoder().encode(snapshot) else { return }
        try? FileManager.default.createDirectory(
            at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
        try? data.write(to: url, options: .atomic)
    }
}
