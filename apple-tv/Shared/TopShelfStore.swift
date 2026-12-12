import Foundation

/// Données partagées entre l'app et l'extension Top Shelf (le bandeau du haut de l'écran
/// d'accueil quand JellyGames est dans le dock) : les derniers jeux lancés.
///
/// Elles passent par un « groupe d'apps ». Un outil de signature (atvloadly) peut renommer ce
/// groupe : on lit donc son vrai nom dans le profil de signature intégré à l'app, et on se rabat
/// sur le nom d'origine sinon. Sans groupe utilisable, rien n'est partagé (le bandeau reste l'image fixe).
enum TopShelfStore {
    struct Entry: Codable, Equatable {
        let id: String
        let name: String
        let image: String?       // URL anonyme de la jaquette (Games/Art/.../poster)
        var running: Bool
        var recent: Bool = false // lancé récemment (sinon : un jeu de la bibliothèque)
        var background: String? = nil   // grande image du jeu (style carrousel)
        var composite: String? = nil    // image dessinée par l'app : fond + jaquette (fichier local)
    }

    /// Style du bandeau : « posters » (jaquettes, par défaut), « carousel » (tout l'écran prend
    /// l'image du jeu) ou « composite » (pareil, avec la jaquette dessinée sur l'image)
    /// ou « posters » (une rangée de jaquettes).
    static var style: String {
        get { defaults?.string(forKey: "shelfStyle") ?? "posters" }
        set { defaults?.set(newValue, forKey: "shelfStyle") }
    }

    /// Le groupe d'apps demandé à la compilation (réglage JG_APP_GROUP de project.yml, copié dans
    /// l'Info.plist). Les outils de signature peuvent le renommer : voir `groupID`.
    static let defaultGroup = Bundle.main.object(forInfoDictionaryKey: "JGAppGroup") as? String
        ?? "group.org.jellygames.tv"
    static let scheme = "jellygames"
    private static let key = "recentGames"

    /// Le nom du groupe d'apps tel que signé (profil intégré), ou celui d'origine.
    /// Le groupe d'apps réellement partagé par l'app et l'extension.
    ///
    /// Selon l'outil qui signe l'app (Xcode, atvloadly, Sideloadly, AltStore…), le groupe garde son
    /// nom, reçoit un suffixe (« ….<équipe> ») ou est remplacé, et des groupes en plus peuvent être
    /// ajoutés. Règle universelle, appliquée à l'identique des deux côtés : on lit les profils de
    /// signature de l'app ET de l'extension, et on prend un groupe présent dans les deux (de
    /// préférence celui qui commence par notre nom). Sans profil (App Store, TestFlight), les noms
    /// ne sont pas modifiés : on prend le nom demandé.
    static let groupID: String = {
        let app = appGroups, ext = extensionGroups() ?? []
        let common = Set(app).intersection(ext).sorted()
        if let g = common.first(where: { $0.hasPrefix(defaultGroup) }) ?? common.first { return g }
        if app.isEmpty && ext.isEmpty { return defaultGroup }
        // pas de groupe commun : le bandeau ne pourra pas lire les jeux (voir le diagnostic)
        return app.first(where: { $0.hasPrefix(defaultGroup) }) ?? ext.first(where: { $0.hasPrefix(defaultGroup) }) ?? defaultGroup
    }()

    /// Vrai dans l'extension du bandeau (son bundle est un .appex dans l'app).
    private static var isExtension: Bool { Bundle.main.bundleURL.pathExtension == "appex" }

    /// Le bundle de l'app (vu de l'extension : deux dossiers au-dessus, …/JeuxTV.app/PlugIns/TopShelf.appex).
    private static var appBundleURL: URL {
        isExtension ? Bundle.main.bundleURL.deletingLastPathComponent().deletingLastPathComponent() : Bundle.main.bundleURL
    }

    /// Les groupes du profil de l'app.
    static var appGroups: [String] {
        provisionedGroups(at: appBundleURL.appendingPathComponent("embedded.mobileprovision"))
    }

    static var defaults: UserDefaults? {
        guard FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: groupID) != nil else { return nil }
        return UserDefaults(suiteName: groupID)
    }

    /// L'extension note quand tvOS lui a demandé le bandeau (pour le diagnostic dans l'app).
    static func markRead(count: Int) {
        defaults?.set(Date().timeIntervalSince1970, forKey: "shelfLastRead")
        defaults?.set(count, forKey: "shelfLastCount")
    }

    struct Diagnostic { let group: String; let reachable: Bool; let entries: Int; let lastRead: String? }

    static func diagnostic() -> Diagnostic {
        var last: String?
        if let t = defaults?.object(forKey: "shelfLastRead") as? Double {
            let f = DateFormatter(); f.locale = Locale(identifier: "fr_FR"); f.dateFormat = "d MMM HH:mm"
            last = f.string(from: Date(timeIntervalSince1970: t)) + " (\(defaults?.integer(forKey: "shelfLastCount") ?? 0) jeux)"
        }
        return Diagnostic(group: groupID, reachable: defaults != nil, entries: load().count, lastRead: last)
    }

    static func load() -> [Entry] {
        guard let d = defaults?.data(forKey: key) else { return [] }
        return (try? JSONDecoder().decode([Entry].self, from: d)) ?? []
    }

    static func save(_ entries: [Entry]) {
        guard let d = try? JSONEncoder().encode(Array(entries.prefix(30))) else { return }
        defaults?.set(d, forKey: key)
    }

    /// Les groupes du profil de l'extension du bandeau ; nil si l'app n'a pas d'extension.
    static func extensionGroups() -> [String]? {
        let appex = appBundleURL.appendingPathComponent("PlugIns/TopShelf.appex")
        guard FileManager.default.fileExists(atPath: appex.path) else { return nil }
        return provisionedGroups(at: appex.appendingPathComponent("embedded.mobileprovision"))
    }

    /// Lit `com.apple.security.application-groups` dans un embedded.mobileprovision (plist signé).
    static func provisionedGroups(at url: URL?) -> [String] {
        guard let url,
              let raw = try? Data(contentsOf: url),
              let start = raw.range(of: Data("<?xml".utf8)),
              let end = raw.range(of: Data("</plist>".utf8), in: start.lowerBound..<raw.endIndex)
        else { return [] }
        let xml = raw[start.lowerBound..<end.upperBound]
        guard let plist = try? PropertyListSerialization.propertyList(from: xml, format: nil) as? [String: Any],
              let ent = plist["Entitlements"] as? [String: Any],
              let groups = ent["com.apple.security.application-groups"] as? [String] else { return [] }
        return groups
    }
}
