import Foundation

/// Une valeur JSON qui peut arriver en nombre ou en chaîne (numéros de version des images).
struct FlexString: Decodable, Hashable {
    let value: String
    init(from decoder: Decoder) throws {
        let c = try decoder.singleValueContainer()
        if let s = try? c.decode(String.self) { value = s }
        else if let i = try? c.decode(Int.self) { value = String(i) }
        else if let d = try? c.decode(Double.self) { value = String(d) }
        else if let b = try? c.decode(Bool.self) { value = b ? "1" : "0" }
        else { value = "" }
    }
}

struct Game: Decodable, Identifiable, Hashable {
    let id: String
    let name: String
    let description: String?
    let ready: Bool?
    let platform: String?
    let system: String?
    let year: FlexString?
    let genre: String?
    let developer: String?
    let art: [String: FlexString?]?
    let hasCover: Bool?
    /// Pourquoi le jeu ne peut pas démarrer maintenant (serveur plein…), nil s'il peut.
    var unavailable: String?
    /// En cours d'installation : « Étape 2/3 · Téléchargement 45 % ».
    let install: InstallStep?
    let uploadedBy: String?
    let steamOwner: String?

    var isReady: Bool { ready ?? true }
    var group: String {
        if let p = platform, !p.isEmpty { return p }
        if let s = system, !s.isEmpty { return s }
        return "PC"
    }
    /// « Envoyé par X » / « Steam de X ».
    var origin: String? {
        if let s = steamOwner, !s.isEmpty { return "Steam de \(s)" }
        if let u = uploadedBy, !u.isEmpty { return "Envoyé par \(u)" }
        return nil
    }
    var yearText: String? { year.map(\.value).flatMap { $0.isEmpty || $0 == "0" ? nil : $0 } }

    func artVersion(_ kind: String) -> String? {
        guard let art, let v = art[kind], let v else { return nil }
        return v.value.isEmpty ? nil : v.value
    }
}

struct InstallStep: Decodable, Hashable {
    let step: Int?
    let of: Int?
    let label: String?
    let progress: Int?
    let error: Bool?
    var text: String {
        "Étape \(step ?? 1)/\(of ?? 3) · \(label ?? "")" + (progress.map { " \($0) %" } ?? "")
    }
}

struct GameSession: Decodable, Hashable {
    let id: String?
    let state: String?
    let status: String?
    let message: String?
    let url: String?
    let recomp_id: String?
    let recomp_name: String?

    var isReady: Bool { status == "ready" && url != nil }
}

struct LibraryResponse: Decodable {
    let games: [Game]
    let session: GameSession?
}

struct LiveGame: Decodable, Identifiable, Hashable {
    let id: String
    let user_name: String?
    let recomp_id: String?
    let recomp_name: String?
    let players: Int?
    let max_players: Int?
    let viewers: Int?
    let full: Bool?
    let free_pad: Int?
}

struct WatchResult: Decodable {
    let state: String?
    let url: String?
    var pending: Bool { state == "pending" }
}

struct SteamAccount: Decodable, Identifiable, Hashable {
    let id: String
    let name: String?
    let mine: Bool?
    let server: Bool?
    let logged_in: Bool?
    let configured: Bool?
    let busy: String?
    let downloading: Bool?
    let share_guide_seen: Bool?
    var title: String { (server == true ? "🖥  " : "👤  ") + (mine == true ? "Mon Steam" : (name ?? "Steam")) }
}

struct SteamAccounts: Decodable {
    let accounts: [SteamAccount]
    let can_own: Bool?
}

struct SteamGame: Decodable, Identifiable, Hashable {
    let appid: FlexString
    let name: String?
    let state: String?
    let game_id: String?
    let size: Int64?
    let progress: Int?
    let header: String?
    let shared: Bool?
    let install: InstallStep?
    var id: String { appid.value }
}

struct SteamLibrary: Decodable {
    let account: SteamAccount?
    let games: [SteamGame]
}

struct AuthResult: Decodable {
    struct User: Decodable { let Id: String; let Name: String? }
    let AccessToken: String
    let User: User
}

struct QuickConnectState: Decodable {
    let Secret: String
    let Code: String
    let Authenticated: Bool?
}

struct APIError: LocalizedError {
    let status: Int
    let text: String
    var errorDescription: String? {
        if !text.isEmpty { return text }
        switch status {
        case 401: return "Session Jellyfin expirée, reconnecte-toi."
        case 403: return "Tu n'as pas accès à ce jeu."
        case 409: return "Ce jeu n'est pas encore prêt."
        case 503: return "Serveur plein, réessaie plus tard."
        default: return "Erreur du serveur (\(status))."
        }
    }
}
