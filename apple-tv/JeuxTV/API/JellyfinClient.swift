import Foundation
import UIKit

/// Client HTTP pour Jellyfin et les routes du plugin « Jeux » (/Games/*).
final class JellyfinClient {
    var baseURL: URL
    var token: String?
    let deviceId: String

    private let session: URLSession = {
        let c = URLSessionConfiguration.default
        c.timeoutIntervalForRequest = 20
        c.requestCachePolicy = .reloadIgnoringLocalCacheData
        return URLSession(configuration: c)
    }()

    init(baseURL: URL, token: String?) {
        self.baseURL = baseURL
        self.token = token
        if let id = Keychain.get("deviceId") {
            deviceId = id
        } else {
            let id = UUID().uuidString
            Keychain.set(id, for: "deviceId")
            deviceId = id
        }
    }

    private var authHeader: String {
        let version = Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "0.1"
        var h = "MediaBrowser Client=\"JeuxTV\", Device=\"Apple TV\", DeviceId=\"\(deviceId)\", Version=\"\(version)\""
        if let token { h += ", Token=\"\(token)\"" }
        return h
    }

    func url(_ path: String, query: [URLQueryItem] = []) -> URL {
        var c = URLComponents(url: baseURL, resolvingAgainstBaseURL: false)!
        let basePath = c.path.hasSuffix("/") ? String(c.path.dropLast()) : c.path
        c.path = basePath + path
        if !query.isEmpty { c.queryItems = query }
        return c.url!
    }

    @discardableResult
    func request(_ method: String, _ path: String, query: [URLQueryItem] = [], json: Any? = nil) async throws -> (Data, Int) {
        var req = URLRequest(url: url(path, query: query))
        req.httpMethod = method
        req.setValue(authHeader, forHTTPHeaderField: "Authorization")
        req.setValue("application/json", forHTTPHeaderField: "Accept")
        if let json {
            req.httpBody = try JSONSerialization.data(withJSONObject: json)
            req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        }
        let (data, resp) = try await session.data(for: req)
        let status = (resp as? HTTPURLResponse)?.statusCode ?? 0
        if !(200..<300).contains(status) {
            var text = Self.decodeErrorText(data)
            if status == 401 { text = "Session expirée : reconnecte-toi." }
            if status == 404, path.hasPrefix("/Games/"), text.isEmpty || text.hasPrefix("<") {
                text = "Le plugin JellyGames n'est pas installé sur ce serveur."
            }
            Log.error("\(method) \(path) -> \(status) \(text)")
            throw APIError(status: status, text: text)
        }
        return (data, status)
    }

    /// Les erreurs arrivent parfois en chaîne JSON ("Tu n'as pas accès…").
    static func decodeErrorText(_ data: Data) -> String {
        if let s = try? JSONDecoder().decode(String.self, from: data) { return s }
        if let obj = try? JSONSerialization.jsonObject(with: data) as? [String: Any] {
            for k in ["message", "Message", "detail", "error", "title"] { if let s = obj[k] as? String { return s } }
        }
        let s = String(data: data, encoding: .utf8) ?? ""
        return s.count > 300 ? "" : s.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    func decode<T: Decodable>(_ type: T.Type, _ data: Data) throws -> T {
        do { return try JSONDecoder().decode(T.self, from: data) }
        catch {
            Log.error("Décodage \(T.self) : \(error)")
            throw error
        }
    }

    // MARK: Connexion

    func publicInfo() async throws -> String {
        let (data, _) = try await request("GET", "/System/Info/Public")
        let obj = try JSONSerialization.jsonObject(with: data) as? [String: Any]
        return obj?["ServerName"] as? String ?? "Jellyfin"
    }

    func login(username: String, password: String) async throws -> AuthResult {
        let (data, _) = try await request("POST", "/Users/AuthenticateByName", json: ["Username": username, "Pw": password])
        return try decode(AuthResult.self, data)
    }

    func quickConnectInitiate() async throws -> QuickConnectState {
        let (data, _) = try await request("POST", "/QuickConnect/Initiate")
        return try decode(QuickConnectState.self, data)
    }

    func quickConnectState(secret: String) async throws -> QuickConnectState {
        let (data, _) = try await request("GET", "/QuickConnect/Connect", query: [.init(name: "secret", value: secret)])
        return try decode(QuickConnectState.self, data)
    }

    func quickConnectAuthenticate(secret: String) async throws -> AuthResult {
        let (data, _) = try await request("POST", "/Users/AuthenticateWithQuickConnect", json: ["Secret": secret])
        return try decode(AuthResult.self, data)
    }

    // MARK: Jeux

    func library() async throws -> LibraryResponse {
        let (data, _) = try await request("GET", "/Games/Library")
        return try decode(LibraryResponse.self, data)
    }

    func artURL(_ game: Game, kind: String) -> URL? {
        if let v = game.artVersion(kind) {
            return url("/Games/Art/\(game.id)/\(kind)", query: [.init(name: "v", value: v)])
        }
        if kind == "cover", game.hasCover == true { return url("/Games/Cover/\(game.id)") }
        return nil
    }

    func play(_ game: Game) async throws -> GameSession {
        let (data, _) = try await request("POST", "/Games/\(game.id)/Play")
        return try decode(GameSession.self, data)
    }

    func currentSession() async throws -> GameSession? {
        let (data, _) = try await request("GET", "/Games/Session")
        if data.isEmpty || String(data: data, encoding: .utf8)?.trimmingCharacters(in: .whitespaces) == "null" { return nil }
        return try decode(GameSession.self, data)
    }

    func stopSession() async {
        _ = try? await request("DELETE", "/Games/Session")
    }

    func live() async throws -> [LiveGame] {
        let (data, _) = try await request("GET", "/Games/Live")
        return try decode([LiveGame].self, data)
    }

    /// Jeux qui peuvent démarrer maintenant : { id: nil | "raison" } (toutes les 10 s).
    func availability() async throws -> [String: String?] {
        let (data, _) = try await request("GET", "/Games/Availability")
        let obj = try JSONSerialization.jsonObject(with: data) as? [String: Any] ?? [:]
        return obj.mapValues { $0 as? String }
    }

    /// Page d'un jeu ouverte : le serveur prépare à l'avance (VM, cache). Facultatif.
    func prepare(_ game: Game) async {
        _ = try? await request("POST", "/Games/\(game.id)/Prepare")
    }

    /// Session de configuration de son propre Steam (même déroulé que Play).
    func setup(path: String) async throws -> GameSession {
        let (data, _) = try await request("POST", path)
        return try decode(GameSession.self, data)
    }

    func logout() async {
        _ = try? await request("POST", "/Sessions/Logout")
    }

    // MARK: Ajouter (Steam)

    /// Comptes Steam utilisables ; nil si l'utilisateur n'a pas le droit.
    func steamAccounts() async -> SteamAccounts? {
        guard let (data, _) = try? await request("GET", "/Games/Steam/Accounts") else { return nil }
        return try? decode(SteamAccounts.self, data)
    }

    /// Le catalogue n'est lisible que si l'utilisateur peut ajouter des jeux.
    func canUseCatalog() async -> Bool {
        (try? await request("GET", "/Games/Catalog")) != nil
    }

    func steamGames(_ acc: String) async throws -> SteamLibrary {
        let (data, _) = try await request("GET", "/Games/Steam/Accounts/\(acc)/Games")
        return try decode(SteamLibrary.self, data)
    }

    func steamInstall(_ acc: String, appids: [String], share: Bool) async throws {
        try await request("POST", "/Games/Steam/Accounts/\(acc)/Install", json: ["appids": appids, "share": share])
    }

    func steamShare(_ acc: String, gameId: String, share: Bool) async throws {
        try await request("POST", "/Games/Steam/Accounts/\(acc)/Share", json: ["game_id": gameId, "share": share])
    }

    func steamCancel(_ acc: String, appid: String) async throws {
        try await request("POST", "/Games/Steam/Accounts/\(acc)/Cancel", query: [.init(name: "appid", value: appid)])
    }

    /// Envoie une ROM au serveur (corps brut, sans délai d'expiration). Le serveur reconnaît la
    /// console, installe l'émulateur s'il manque et ajoute le jeu à la bibliothèque.
    func uploadRom(file: URL, name: String, progress: @escaping @Sendable (Double) -> Void) async throws -> String {
        var req = URLRequest(url: url("/Games/Me/Upload", query: [.init(name: "emulator", value: "auto"),
                                                                  .init(name: "filename", value: name)]))
        req.httpMethod = "PUT"
        req.setValue(authHeader, forHTTPHeaderField: "Authorization")
        req.setValue("application/octet-stream", forHTTPHeaderField: "Content-Type")
        let cfg = URLSessionConfiguration.default
        cfg.timeoutIntervalForRequest = 3600
        cfg.timeoutIntervalForResource = 24 * 3600
        let s = URLSession(configuration: cfg)
        defer { s.finishTasksAndInvalidate() }
        let (data, resp) = try await s.upload(for: req, fromFile: file, delegate: UploadProgress(progress))
        let status = (resp as? HTTPURLResponse)?.statusCode ?? 0
        guard (200..<300).contains(status) else {
            let text = Self.decodeErrorText(data)
            Log.error("Envoi de \(name) -> \(status) \(text)")
            throw APIError(status: status, text: text)
        }
        // réponse : le jeu ajouté (nom, console) si le serveur la donne
        if let obj = try? JSONSerialization.jsonObject(with: data) as? [String: Any] {
            let n = obj["name"] as? String ?? (obj["game"] as? [String: Any])?["name"] as? String
            let sys = obj["system"] as? String ?? obj["platform"] as? String
            if let n { return sys.map { "\(n) (\($0))" } ?? n }
        }
        return name
    }

    /// Rejoindre (role=play) ou regarder (role=watch) la partie d'un autre joueur.
    /// Tant que l'hôte n'a pas répondu, l'état est « pending » : on réinterroge.
    func watch(_ live: LiveGame, role: String) async throws -> WatchResult {
        let (data, _) = try await request("POST", "/Games/Live/\(live.id)/Watch", query: [.init(name: "role", value: role)])
        if data.isEmpty { return WatchResult(state: "pending", url: nil) }
        return try decode(WatchResult.self, data)
    }

    /// Adresse complète du stream (l'URL renvoyée peut être relative).
    func streamURL(_ s: GameSession) -> URL? { streamURL(raw: s.url) }

    func streamURL(raw: String?) -> URL? {
        guard let raw else { return nil }
        if let u = URL(string: raw), u.scheme != nil { return u }
        return URL(string: raw, relativeTo: baseURL)?.absoluteURL
    }
}

/// Suit l'avancement d'un envoi (octets envoyés / total).
final class UploadProgress: NSObject, URLSessionTaskDelegate, @unchecked Sendable {
    let onProgress: @Sendable (Double) -> Void
    init(_ p: @escaping @Sendable (Double) -> Void) { onProgress = p }
    func urlSession(_ session: URLSession, task: URLSessionTask, didSendBodyData bytesSent: Int64,
                    totalBytesSent: Int64, totalBytesExpectedToSend: Int64) {
        guard totalBytesExpectedToSend > 0 else { return }
        onProgress(Double(totalBytesSent) / Double(totalBytesExpectedToSend))
    }
}
