import SwiftUI

/// Onglet « Jeux » : présentation du jeu sélectionné en haut (fond, logo, infos), puis les rayons
/// « Reprendre », « En direct » et un rayon par console.
struct LibraryView: View {
    @EnvironmentObject var model: AppModel
    @State private var path: [Game] = []
    @FocusState private var focused: String?
    @State private var hero: Game?
    @State private var liveChoice: LiveGame?
    @State private var carouselID: String?

    var body: some View {
        NavigationStack(path: $path) {
            ScrollViewReader { proxy in
                ScrollView(.vertical) {
                    VStack(alignment: .leading, spacing: 34) {
                        Color.clear.frame(height: 1).id("top")
                        if !model.featuredGames.isEmpty {
                            FeaturedCarousel(games: model.featuredGames, current: $carouselID, focused: $focused) { g in
                                if model.currentSession?.recomp_id == g.id { model.resumeCurrent() } else { path = [g] }
                            }
                            .padding(.top, 50)
                        }

                        if model.games.isEmpty && !model.loading {
                            Text(model.error ?? "Aucun jeu disponible.")
                                .font(.title3).foregroundStyle(.secondary)
                                .padding(.horizontal, 80)
                        }

                        if let s = model.currentSession {
                            shelf("Reprendre") {
                                let g = model.game(id: s.recomp_id)
                                Button { model.resumeCurrent() } label: {
                                    Poster(game: g, title: s.recomp_name ?? g?.name ?? "Partie en cours",
                                           badge: "En cours", badgeColor: .green)
                                }
                                .buttonStyle(.borderless)
                                .focused($focused, equals: "resume")
                            }
                        }

                        if !model.live.isEmpty {
                            shelf("En direct") {
                                ForEach(model.live) { l in
                                    let g = model.game(id: l.recomp_id)
                                    Button { open(l) } label: {
                                        Poster(game: g, title: "\(l.user_name ?? "?") joue à \(l.recomp_name ?? g?.name ?? "un jeu")",
                                               badge: l.full == true ? "Complet" : "● EN DIRECT",
                                               badgeColor: l.full == true ? .gray : .red, off: l.full == true)
                                    }
                                    .buttonStyle(.borderless)
                                    .focused($focused, equals: "live:" + l.id)
                                }
                            }
                        }

                        ForEach(model.groupedGames, id: \.0) { group, games in
                            shelf(group) {
                                ForEach(games) { g in
                                    NavigationLink(value: g) { GamePoster(game: g) }
                                        .buttonStyle(.borderless)
                                        .focused($focused, equals: "g:" + g.id)
                                }
                            }
                        }
                    }
                    .padding(.bottom, 80)
                }
                .scrollClipDisabled()
                .onChange(of: focused) { _, id in
                    guard let id else { return }
                    updateHero(id)
                    // Premier rayon sélectionné : on remonte tout en haut. La barre d'onglets
                    // réapparaît et la flèche haut y mène (sinon le focus restait bloqué).
                    if id.hasPrefix("hero:") {
                        withAnimation(.easeOut(duration: 0.3)) { proxy.scrollTo("top", anchor: .top) }
                    }
                }
            }
            .background { backdrop }
            .navigationDestination(for: Game.self) { GameDetailView(game: $0) }
        }
        .liveChoice($liveChoice)
        .onChange(of: carouselID) { _, id in
            // le fond suit la vignette affichée du carrousel
            if let g = model.game(id: id), g != hero { withAnimation(.easeInOut(duration: 0.4)) { hero = g } }
        }
        .onChange(of: model.openGameRequest) { _, g in
            // jeu choisi dans le bandeau de l'écran d'accueil : sa page s'ouvre
            guard let g else { return }
            path = [g]
            model.openGameRequest = nil
        }
        // à l'ouverture : la sélection sur la première vignette du carrousel, pas sur la barre d'onglets
        .defaultFocus($focused, model.featuredGames.first.map { "hero:" + $0.id })
        .onChange(of: model.featuredGames.first?.id) { _, id in focusCarouselOnce(id) }
        .task {
            await model.refresh()
            focusCarouselOnce(model.featuredGames.first?.id)
            if hero == nil { hero = model.game(id: model.currentSession?.recomp_id) ?? model.groupedGames.first?.1.first }
            #if DEBUG
            let args = ProcessInfo.processInfo.arguments
            if let i = args.firstIndex(of: "-openGame"), i + 1 < args.count,
               let g = model.games.first(where: { $0.name.localizedCaseInsensitiveContains(args[i + 1]) }) {
                path = [g]
            }
            if args.contains("-resume"), model.currentSession != nil { model.resumeCurrent() }
            #endif
        }
    }

    @State private var didInitialFocus = false

    /// Une seule fois, à l'ouverture de l'app (pas à chaque retour sur l'onglet).
    private func focusCarouselOnce(_ id: String?) {
        guard !didInitialFocus, let id else { return }
        didInitialFocus = true
        // la barre d'onglets prend le focus au démarrage : on le déplace juste après
        Task { @MainActor in
            for _ in 0..<5 {
                try? await Task.sleep(for: .milliseconds(150))
                focused = "hero:" + id
                carouselID = id
                if focused == "hero:" + id { break }
            }
        }
    }

    private func updateHero(_ id: String) {
        var g: Game?
        if id == "resume" { g = model.game(id: model.currentSession?.recomp_id) }
        else if id.hasPrefix("live:") { g = model.game(id: model.live.first { "live:" + $0.id == id }?.recomp_id) }
        else if id.hasPrefix("g:") { g = model.game(id: String(id.dropFirst(2))) }
        else if id.hasPrefix("hero:") { g = model.game(id: String(id.dropFirst(5))) }
        if let g, g != hero { withAnimation(.easeInOut(duration: 0.35)) { hero = g } }
    }

    private func open(_ l: LiveGame) {
        if l.full == true { return }
        if l.free_pad != nil { liveChoice = l } else { model.join(l, role: "watch") }
    }

    private func shelf<Content: View>(_ title: String, @ViewBuilder content: () -> Content) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(title).font(.title3).bold().foregroundStyle(.white.opacity(0.9)).padding(.horizontal, 80)
            ScrollView(.horizontal) {
                HStack(alignment: .top, spacing: 44) { content() }
                    .padding(.horizontal, 80)
                    .padding(.vertical, 26)
            }
            .scrollClipDisabled()
        }
        .focusSection()
    }

    /// Fond : image du jeu sélectionné, en fondu, avec un dégradé vers le noir.
    private var backdrop: some View {
        ZStack {
            Color.black.ignoresSafeArea()
            if let g = hero {
                Backdrop(url: model.client.artURL(g, kind: "background") ?? model.client.artURL(g, kind: "cover"))
                    .id(g.id)
                    .transition(.opacity)
            }
            LinearGradient(colors: [.black.opacity(0.15), .black.opacity(0.7), .black.opacity(0.95)],
                           startPoint: .top, endPoint: .bottom)
                .ignoresSafeArea()
            LinearGradient(colors: [.black.opacity(0.65), .clear], startPoint: .leading, endPoint: .center)
                .ignoresSafeArea()
        }
    }

}

/// Affiche d'un jeu de la bibliothèque, avec ses badges (En cours, Bientôt, Indisponible, installation).
struct GamePoster: View {
    @EnvironmentObject var model: AppModel
    let game: Game

    var body: some View {
        let running = model.currentSession?.recomp_id == game.id
        var badge: String? = nil
        var color = Color.gray
        if running { badge = "En cours"; color = .green }
        else if let i = game.install { badge = i.error == true ? "Erreur" : "Installation"; color = i.error == true ? .red : .blue }
        else if !game.isReady { badge = "Bientôt" }
        else if game.unavailable != nil { badge = "Indisponible" }
        let subtitle = game.install?.text      // pas de description : seulement l'avancement d'une installation
        return Poster(game: game, title: game.name, subtitle: subtitle, badge: badge, badgeColor: color,
                      off: !running && (game.unavailable != nil || !game.isReady || game.install != nil))
    }
}

/// Affiche : l'image seule (coins arrondis, effet de sélection tvOS), titre et sous-titre dessous en gris.
struct Poster: View {
    @EnvironmentObject var model: AppModel
    let game: Game?
    let title: String
    var subtitle: String? = nil
    var badge: String? = nil
    var badgeColor: Color = .gray
    var off = false

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            // la taille vient du cadre, pas de l'image (sinon une image en scaledToFill déborde)
            Rectangle().fill(.white.opacity(0.08))
                .frame(width: 440, height: 248)
                .overlay {
                    if let g = game, let u = model.client.artURL(g, kind: "cover") ?? model.client.artURL(g, kind: "background") {
                        CachedImage(url: u, maxPixel: 900)
                    } else {
                        Text(title).font(.title3).bold().multilineTextAlignment(.center).padding()
                    }
                }
                .overlay { if off { Color.black.opacity(0.45) } }
                .overlay(alignment: .topLeading) {
                    if let badge {
                        Text(badge)
                            .font(.caption2).bold()
                            .padding(.horizontal, 12).padding(.vertical, 5)
                            .background(badgeColor.opacity(0.9), in: Capsule())
                            .foregroundStyle(.white)
                            .padding(12)
                    }
                }
                .clipShape(RoundedRectangle(cornerRadius: 18))
            .hoverEffect(.highlight)

            VStack(alignment: .leading, spacing: 2) {
                Text(title).font(.callout).foregroundStyle(.white.opacity(0.85)).lineLimit(1)
                if let subtitle, !subtitle.isEmpty {
                    Text(subtitle).font(.caption).foregroundStyle(.white.opacity(0.5)).lineLimit(1)
                }
            }
            .frame(width: 440, alignment: .leading)
        }
    }
}

/// Choix « Rejoindre comme joueur N » / « Regarder seulement » pour une partie en direct.
extension View {
    func liveChoice(_ choice: Binding<LiveGame?>) -> some View { modifier(LiveChoiceModifier(choice: choice)) }
}

struct LiveChoiceModifier: ViewModifier {
    @EnvironmentObject var model: AppModel
    @Binding var choice: LiveGame?

    func body(content: Content) -> some View {
        content.confirmationDialog(choice.map { "\($0.user_name ?? "?") joue à \($0.recomp_name ?? "un jeu")" } ?? "",
                                   isPresented: Binding(get: { choice != nil }, set: { if !$0 { choice = nil } }),
                                   titleVisibility: .visible, presenting: choice) { l in
            if let pad = l.free_pad {
                Button("🎮 Rejoindre comme joueur \(pad + 1)") { model.join(l, role: "play") }
            }
            Button("👀 Regarder seulement") { model.join(l, role: "watch") }
            Button("Annuler", role: .cancel) {}
        } message: { l in
            if let p = l.players, let m = l.max_players, m > 1 { Text("\(p)/\(m) joueurs dans le salon") }
        }
    }
}
