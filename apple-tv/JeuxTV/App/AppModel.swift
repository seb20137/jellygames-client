import Foundation
import SwiftUI
import GameController
import TVServices

@MainActor
final class AppModel: ObservableObject {
    enum Screen: Equatable { case login, library }

    @Published var screen: Screen = .login
    @Published var games: [Game] = []
    @Published var currentSession: GameSession?
    @Published var loading = false
    @Published var error: String?
    @Published var userName: String?

    /// Partie en cours d'affichage (plein écran).
    @Published var playing: PlayingGame?

    private(set) var client: JellyfinClient

    /// Pas d'adresse par défaut : chacun saisit la sienne (gardée ensuite sur l'appareil).
    static let defaultServer = ""
    private static let placeholderURL = URL(string: "http://jellyfin.local:8096")!

    var serverString: String {
        get { UserDefaults.standard.string(forKey: "server") ?? Self.defaultServer }
        set { UserDefaults.standard.set(newValue, forKey: "server") }
    }

    init() {
        let server = UserDefaults.standard.string(forKey: "server") ?? Self.defaultServer
        client = JellyfinClient(baseURL: URL(string: server).flatMap { $0.host != nil ? $0 : nil } ?? Self.placeholderURL,
                                token: Keychain.get("token"))
        userName = UserDefaults.standard.string(forKey: "userName")
        if client.token != nil { screen = .library }
        NotificationCenter.default.addObserver(forName: .GCControllerDidConnect, object: nil, queue: .main) { n in
            let c = n.object as? GCController
            Log.info("Manette branchée : \(c?.vendorName ?? "?") (\(c?.productCategory ?? "?"), complète : \(c?.extendedGamepad != nil))")
        }
        NotificationCenter.default.addObserver(forName: .GCControllerDidDisconnect, object: nil, queue: .main) { n in
            Log.info("Manette débranchée : \((n.object as? GCController)?.vendorName ?? "?")")
        }
    }

    // MARK: Connexion

    func setServer(_ s: String) -> Bool {
        var str = s.trimmingCharacters(in: .whitespacesAndNewlines)
        if !str.contains("://") { str = "http://" + str }
        while str.hasSuffix("/") { str.removeLast() }
        guard let u = URL(string: str), u.host != nil else { error = "Adresse de serveur invalide."; return false }
        serverString = str
        client = JellyfinClient(baseURL: u, token: nil)
        return true
    }

    func finishLogin(_ r: AuthResult) {
        Keychain.set(r.AccessToken, for: "token")
        UserDefaults.standard.set(r.User.Name, forKey: "userName")
        userName = r.User.Name
        client.token = r.AccessToken
        Log.info("Connecté en tant que \(r.User.Name ?? r.User.Id)")
        screen = .library
        Task { await refresh() }
    }

    /// Changer d'utilisateur : on garde le serveur.
    func logout() {
        let c = client
        Task { await c.logout() }
        Keychain.set(nil, for: "token")
        client.token = nil
        games = []
        live = []
        steamAccounts = nil
        canUseCatalog = false
        screen = .login
    }

    /// Changer de serveur : déconnexion et retour à l'adresse par défaut.
    func changeServer() {
        logout()
        UserDefaults.standard.removeObject(forKey: "server")
    }

    // MARK: Bibliothèque

    /// Ce que l'utilisateur peut ajouter (onglet « Ajouter »).
    @Published var steamAccounts: SteamAccounts?
    @Published var canUseCatalog = false
    var canAdd: Bool {
        canUseCatalog || (steamAccounts.map { !$0.accounts.isEmpty || $0.can_own == true } ?? false)
    }

    func refresh() async {
        guard client.token != nil else { return }
        loading = true
        defer { loading = false }
        do {
            async let lv = try? client.live()
            async let sa = client.steamAccounts()
            async let cat = client.canUseCatalog()
            let lib = try await client.library()
            games = lib.games
            currentSession = lib.session
            let byGroup = Dictionary(grouping: lib.games, by: \.group).map { "\($0.key) \($0.value.count)" }.sorted()
            Log.info("Bibliothèque : \(lib.games.count) jeux — \(byGroup.joined(separator: ", "))")
            refreshShelf()
            drawFeatured()
            steamAccounts = await sa
            canUseCatalog = await cat
            if let l = await lv { live = l }
            error = nil
            watchAvailability()
        } catch let e as APIError where e.status == 401 {
            logout()
            error = e.localizedDescription
        } catch {
            self.error = error.localizedDescription
        }
    }

    /// Quels jeux peuvent démarrer : toutes les 10 s, mis à jour sans recharger.
    private var availabilityTask: Task<Void, Never>?
    private func watchAvailability() {
        guard availabilityTask == nil else { return }
        availabilityTask = Task { [weak self] in
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(10))
                guard let self, self.screen == .library, self.playing == nil, !self.loading,
                      let av = try? await self.client.availability() else { continue }
                var changed = false
                var next = self.games
                for i in next.indices {
                    let reason = av[next[i].id] ?? nil
                    if next[i].unavailable != reason { next[i].unavailable = reason; changed = true }
                }
                if changed { self.games = next }
            }
        }
    }

    func stopSession() async {
        await client.stopSession()
        currentSession = nil
        await refresh()
    }

    var groupedGames: [(String, [Game])] {
        let groups = Dictionary(grouping: games, by: \.group)
        return groups.keys.sorted { $0.localizedCompare($1) == .orderedAscending }
            .map { ($0, groups[$0]!.sorted { $0.name.localizedCompare($1.name) == .orderedAscending }) }
    }

    func game(id: String?) -> Game? { games.first { $0.id == id } }

    // MARK: Partie

    func play(_ game: Game) {
        playing = PlayingGame(game: game, name: game.name)
        rememberLaunched(game)
    }

    // MARK: Bandeau du haut de l'écran d'accueil (Top Shelf)

    /// Jeu à ouvrir depuis le bandeau (lien jellygames://game/<id>).
    @Published var openGameRequest: Game?

    private func shelfEntry(_ g: Game, running: Bool, recent: Bool) -> TopShelfStore.Entry {
        // la jaquette (portrait) ; à défaut l'image de couverture
        let img = client.artURL(g, kind: "poster") ?? client.artURL(g, kind: "cover") ?? client.artURL(g, kind: "background")
        let bg = client.artURL(g, kind: "background") ?? client.artURL(g, kind: "cover")
        return .init(id: g.id, name: g.name, image: img?.absoluteString, running: running, recent: recent,
                     background: bg?.absoluteString)
    }

    /// Le carrousel de l'accueil : la partie en cours (ou le dernier jeu lancé) en premier, puis
    /// des jeux tirés au hasard. Tiré une fois par ouverture de l'app (pas à chaque affichage).
    @Published private(set) var featuredGames: [Game] = []
    private var featuredDrawn = false

    private func drawFeatured(force: Bool = false) {
        guard force || !featuredDrawn || featuredGames.contains(where: { game(id: $0.id) == nil }) else {
            // même tirage : on met seulement les jeux à jour (disponibilité, images)
            featuredGames = featuredGames.compactMap { game(id: $0.id) }
            return
        }
        var out: [Game] = []
        if let first = game(id: currentSession?.recomp_id) ?? launchedIDs.lazy.compactMap({ self.game(id: $0) }).first {
            out.append(first)
        }
        let pool = games.filter { g in
            g.isReady && g.install == nil && g.artVersion("background") != nil && !out.contains(where: { $0.id == g.id })
        }
        out += pool.shuffled().prefix(6)
        featuredGames = out
        featuredDrawn = !out.isEmpty
        // images du carrousel (fonds, logos) et des affiches chargées d'avance : transitions immédiates
        ImageCache.shared.prefetch(out.compactMap { client.artURL($0, kind: "background") ?? client.artURL($0, kind: "cover") }, maxPixel: 1920)
        ImageCache.shared.prefetch(out.compactMap { client.artURL($0, kind: "logo") }, maxPixel: 1100)
        ImageCache.shared.prefetch(games.compactMap { client.artURL($0, kind: "cover") ?? client.artURL($0, kind: "background") }, maxPixel: 900)
    }

    /// Les jeux lancés, du plus récent au plus ancien (gardés sur l'appareil).
    private var launchedIDs: [String] {
        get { UserDefaults.standard.stringArray(forKey: "launchedGames") ?? [] }
        set { UserDefaults.standard.set(Array(newValue.prefix(12)), forKey: "launchedGames") }
    }

    /// Un jeu lancé passe en tête des « Derniers jeux ».
    private func rememberLaunched(_ g: Game) {
        launchedIDs = [g.id] + launchedIDs.filter { $0 != g.id }
        featuredDrawn = false     // au retour : ce jeu en premier, nouveau tirage pour la suite
        refreshShelf(running: g.id)
    }

    /// Le bandeau : partie en cours, derniers jeux lancés, puis d'autres jeux jouables (jusqu'à 30).
    private func refreshShelf(running forced: String? = nil) {
        let runningID = forced ?? currentSession?.recomp_id
        var ids = launchedIDs.filter { game(id: $0) != nil }      // jeu retiré ou plus accessible : enlevé
        if let r = runningID, game(id: r) != nil { ids = [r] + ids.filter { $0 != r } }
        var list = ids.compactMap { id in game(id: id).map { shelfEntry($0, running: $0.id == runningID, recent: true) } }
        let others = groupedGames.flatMap(\.1).filter { g in g.isReady && g.install == nil && !ids.contains(g.id) }
        list += others.map { shelfEntry($0, running: false, recent: false) }
        list = Array(list.prefix(30))
        // garder les images déjà dessinées (style « Grand fond + jaquette »)
        let previous = Dictionary(TopShelfStore.load().map { ($0.id, $0.composite) }, uniquingKeysWith: { a, _ in a })
        for i in list.indices { list[i].composite = previous[list[i].id] ?? nil }
        if list != TopShelfStore.load() {
            TopShelfStore.save(list)
            TVTopShelfContentProvider.topShelfContentDidChange()
        }
        if TopShelfStore.style == "composite" { composeShelf() }
    }

    /// Dessine les images « fond + jaquette » des 12 premiers jeux du bandeau (en arrière-plan).
    private var composing: Task<Void, Never>?
    func composeShelf() {
        composing?.cancel()
        let entries = Array(TopShelfStore.load().prefix(12))
        let jobs: [ShelfComposer.Job] = entries.compactMap { e in
            guard let g = game(id: e.id) else { return nil }
            let bg = client.artURL(g, kind: "background") ?? client.artURL(g, kind: "cover")
            let poster = client.artURL(g, kind: "poster") ?? client.artURL(g, kind: "cover")
            let key = [g.artVersion("background"), g.artVersion("poster"), g.artVersion("cover")]
                .map { $0 ?? "-" }.joined(separator: "_")
            return .init(id: g.id, background: bg, poster: poster, key: key)
        }
        composing = Task {
            let files = await ShelfComposer.compose(jobs)
            guard !Task.isCancelled else { return }
            var list = TopShelfStore.load()
            for i in list.indices { list[i].composite = files[list[i].id]?.absoluteString }
            TopShelfStore.save(list)
            TVTopShelfContentProvider.topShelfContentDidChange()
            Log.info("Bandeau : \(files.count) image(s) fond + jaquette")
        }
    }

    /// Liens du bandeau : jellygames://game/<id> (page du jeu) ou jellygames://play/<id> (jouer).
    func handle(url: URL) async {
        guard url.scheme == TopShelfStore.scheme, screen == .library else { return }
        let id = url.lastPathComponent
        if game(id: id) == nil { await refresh() }
        guard let g = game(id: id) else { return }
        Log.info("Bandeau : \(url.host ?? "?") \(g.name)")
        if url.host == "play" {
            if currentSession?.recomp_id == g.id { resumeCurrent() } else if g.isReady && g.unavailable == nil { play(g) }
            else { openGameRequest = g }
        } else {
            openGameRequest = g
        }
    }

    @Published var live: [LiveGame] = []

    func refreshLive() async {
        if let l = try? await client.live() { live = l }
    }

    func join(_ l: LiveGame, role: String) {
        let g = game(id: l.recomp_id)
        playing = PlayingGame(game: g, name: l.recomp_name ?? g?.name ?? "Partie", live: l, role: role)
    }

    /// Session de configuration Steam (le Steam du serveur en stream, connexion par QR code).
    func openSetup(path: String, name: String) {
        playing = PlayingGame(game: nil, name: name, setupPath: path)
    }

    func resumeCurrent() {
        guard let s = currentSession else { return }
        let g = game(id: s.recomp_id)
        playing = PlayingGame(game: g, name: s.recomp_name ?? g?.name ?? "Partie en cours")
    }
}

struct PlayingGame: Identifiable, Equatable {
    let id = UUID()
    let game: Game?
    let name: String
    /// Partie d'un autre joueur : rejoindre (« play ») ou regarder (« watch »).
    var live: LiveGame? = nil
    var role: String = "play"
    /// Session de configuration (ex. « /Games/Me/Steam/Setup ») au lieu d'un jeu.
    var setupPath: String? = nil
}
