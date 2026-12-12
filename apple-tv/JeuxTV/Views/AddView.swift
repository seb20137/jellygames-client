import SwiftUI

/// Onglet « Ajouter » : jeux Steam (on coche, le serveur télécharge) et connexion de son Steam.
/// Les ROM ne se choisissent pas sur une Apple TV (pas de fichiers) : on renvoie vers la page web.
struct AddView: View {
    @EnvironmentObject var model: AppModel
    @State private var steam = false
    @State private var roms = false

    var body: some View {
        NavigationStack {
            ZStack {
                RadialGradient(colors: [Color(red: 0.16, green: 0.16, blue: 0.35), Color(red: 0.08, green: 0.08, blue: 0.12), .black],
                               center: .top, startRadius: 0, endRadius: 1600)
                    .ignoresSafeArea()
                choice
            }
            .navigationDestination(isPresented: $steam) { SteamAddView() }
            .navigationDestination(isPresented: $roms) { RomImportView(client: model.client) }
            #if DEBUG
            .task {
                try? await Task.sleep(for: .seconds(2))
                if ProcessInfo.processInfo.arguments.contains("-openRoms") { roms = true }
            }
            #endif
        }
    }

    private var sa: SteamAccounts? { model.steamAccounts }
    private var mySteam: SteamAccount? { sa?.accounts.first { $0.mine == true } }

    private var choice: some View {
        VStack(spacing: 26) {
            Text("Ajouter des jeux").font(.system(size: 52, weight: .bold))
            Text("Chaque jeu ajouté apparaît tout de suite dans la bibliothèque, avec ses étapes.")
                .font(.title3).foregroundStyle(.secondary).multilineTextAlignment(.center)

            VStack(spacing: 18) {
                if let sa, !sa.accounts.isEmpty || sa.can_own == true {
                    Button { steam = true } label: {
                        Label("Jeux Steam", systemImage: "gamecontroller.fill").frame(width: 640)
                    }
                }
                if model.canUseCatalog {
                    Button { roms = true } label: {
                        Label("Importer des jeux rétro (ROM)", systemImage: "square.and.arrow.down.fill").frame(width: 640)
                    }
                }
                if sa?.can_own == true || mySteam != nil {
                    Button {
                        model.openSetup(path: "/Games/Me/Steam/Setup", name: "Steam")
                    } label: {
                        Label(mySteam?.logged_in == true ? "Mon compte Steam (réglages)" : "Connecter mon compte Steam",
                              systemImage: mySteam?.logged_in == true ? "gearshape.fill" : "key.fill")
                            .frame(width: 640)
                    }
                }
            }
            .buttonStyle(.glass)
            .padding(.top, 10)

        }
        .padding(80)
    }
}

/// Les jeux d'un compte Steam : on coche, puis « Installer N jeux ».
struct SteamAddView: View {
    @EnvironmentObject var model: AppModel
    @State private var accId: String?
    @State private var lib: SteamLibrary?
    @State private var picked = Set<String>()
    @State private var share = true
    @State private var msg: String?
    @State private var guide: (() -> Void)?
    @State private var tick = 0

    private static let guideText = """
    Les autres joueurs lancent tes jeux sur le serveur avec ton compte, sans jamais voir ton mot de passe.

    Réglages recommandés, une fois, dans ton Steam du serveur :
    1. Désactive Steam Cloud (Paramètres → Cloud) : sinon les sauvegardes des autres se mélangent aux tiennes.
    2. Proton pour tous les jeux (Paramètres → Compatibilité → Activer Steam Play pour tous les autres titres).
    3. À savoir : une partie à la fois par compte. Si tu joues ailleurs pendant qu'on joue à un de tes jeux, Steam coupe une des deux.
    """

    private var accounts: [SteamAccount] { model.steamAccounts?.accounts ?? [] }
    private var acc: SteamAccount? { lib?.account }
    private var personal: Bool { acc != nil && acc?.server != true }
    private let columns = [GridItem(.adaptive(minimum: 330, maximum: 340), spacing: 36)]

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 26) {
                Text("Jeux Steam").font(.system(size: 52, weight: .bold))
                Text("Choisis les jeux à installer : le serveur les télécharge, ils apparaissent tout de suite dans la bibliothèque et deviennent jouables à la fin.")
                    .foregroundStyle(.secondary)

                ScrollView(.horizontal) {
                    HStack(spacing: 16) {
                        ForEach(accounts) { a in
                            Button(a.title + (a.id == accId ? "  ✓" : "")) {
                                accId = a.id; lib = nil; picked = []
                            }
                        }
                    }
                    .padding(.vertical, 16)
                }
                .scrollClipDisabled()

                HStack(spacing: 20) {
                    Button(picked.isEmpty ? "Installer" : "Installer \(picked.count) jeu\(picked.count > 1 ? "x" : "")") {
                        if personal && share { withGuide { install() } } else { install() }
                    }
                    .disabled(picked.isEmpty)
                    if personal {
                        Button("Partager avec les autres : \(share ? "Oui" : "Non")") { share.toggle() }
                    }
                    if let a = acc {
                        Button("Configurer ce Steam") { openSteam(a) }
                    }
                }
                .buttonStyle(.glass)

                if let busy = acc?.busy {
                    Text("🎮 \(busy) joue avec ce compte : les jeux demandés se téléchargent à la fin de sa partie.")
                        .foregroundStyle(.secondary)
                }
                if let msg { Text(msg).foregroundStyle(.secondary) }

                if accId == nil {
                    Text("Connecte d'abord ton compte Steam (onglet Ajouter → « Connecter mon compte Steam »).")
                        .foregroundStyle(.secondary)
                } else if lib == nil {
                    HStack(spacing: 20) { TVSpinner().frame(width: 36, height: 36); Text("Chargement des jeux Steam…") }
                } else if let a = acc, a.logged_in == false {
                    HStack(spacing: 20) {
                        Text("Ce compte Steam n'est pas encore connecté.").foregroundStyle(.secondary)
                        Button("Me connecter (QR code ou mot de passe)") { openSteam(a) }
                    }
                } else {
                    LazyVGrid(columns: columns, alignment: .leading, spacing: 40) {
                        ForEach(lib?.games ?? []) { g in
                            Button { tap(g) } label: { card(g) }
                                .buttonStyle(.borderless)
                        }
                    }
                }
            }
            .padding(.horizontal, 80)
            .padding(.vertical, 40)
        }
        .background(Color.black.ignoresSafeArea())
        .task(id: "\(accId ?? "")-\(tick)") { await poll() }
        .onAppear { if accId == nil { accId = accounts.first?.id } }
        .alert("🤝 Avant de partager ton Steam", isPresented: Binding(get: { guide != nil }, set: { if !$0 { guide = nil } })) {
            Button("C'est réglé, partager") { let go = guide; guide = nil; go?() }
            Button("Ouvrir mon Steam") { guide = nil; model.openSetup(path: "/Games/Me/Steam/Setup", name: "Steam") }
            Button("Retour", role: .cancel) { guide = nil }
        } message: { Text(Self.guideText) }
    }

    private func card(_ g: SteamGame) -> some View {
        let sel = picked.contains(g.id)
        let status: String? = {
            switch g.state {
            case "library": return personal ? (g.shared == true ? "✔ Partagé" : "🔒 Pour moi") : "✔ Dans la bibliothèque"
            case "installed": return "Installé"
            case "queued", "downloading": return g.install?.text ?? "⬇ \(g.progress ?? 0) %"
            default: return nil
            }
        }()
        return VStack(alignment: .leading, spacing: 10) {
            Rectangle().fill(.white.opacity(0.08))
                .frame(width: 330, height: 154)
                .overlay {
                    if let h = g.header, let u = URL(string: h) {
                        CachedImage(url: u, maxPixel: 700)
                    }
                }
                .overlay { if g.state == "library" && !personal { Color.black.opacity(0.45) } }
                .overlay(alignment: .topLeading) {
                    if let b = sel ? "✓ Choisi" : (g.state != "available" ? status : nil) {
                        Text(b).font(.caption2).bold()
                            .padding(.horizontal, 10).padding(.vertical, 4)
                            .background(sel ? Color.blue : Color.black.opacity(0.7), in: Capsule())
                            .padding(10)
                    }
                }
                .clipShape(RoundedRectangle(cornerRadius: 14))
                .overlay(RoundedRectangle(cornerRadius: 14).stroke(sel ? Color.blue : .clear, lineWidth: 4))
            .hoverEffect(.highlight)
            Text(g.name ?? g.id).font(.caption).lineLimit(1).foregroundStyle(.white.opacity(0.85))
            Text(status ?? (g.size ?? 0 > 0 ? Self.size(g.size!) : "")).font(.caption2).foregroundStyle(.white.opacity(0.5))
        }
        .frame(width: 330)
    }

    private static func size(_ b: Int64) -> String {
        b >= 1_000_000_000 ? String(format: "%.1f Go", Double(b) / 1e9) : "\(max(1, b / 1_000_000)) Mo"
    }

    private func tap(_ g: SteamGame) {
        switch g.state {
        case "available", "installed":
            if picked.contains(g.id) { picked.remove(g.id) } else { picked.insert(g.id) }
        case "library":
            guard personal, let gid = g.game_id, let a = accId else { return }
            let on = g.shared != true
            let go = {
                Task {
                    try? await model.client.steamShare(a, gameId: gid, share: on)
                    tick += 1
                    await model.refresh()
                }
                return
            }
            if on { withGuide(go) } else { go() }
        case "queued":
            guard let a = accId else { return }
            Task { try? await model.client.steamCancel(a, appid: g.id); tick += 1 }
        default: break
        }
    }

    private func withGuide(_ go: @escaping () -> Void) {
        if personal && acc?.share_guide_seen != true { guide = go } else { go() }
    }

    private func install() {
        guard let a = accId else { return }
        let ids = Array(picked)
        Task {
            do {
                try await model.client.steamInstall(a, appids: ids, share: personal ? share : true)
                picked = []
                msg = "✔ C'est parti : les jeux sont dans la bibliothèque avec leur avancement."
                tick += 1
                await model.refresh()
            } catch {
                msg = "✖ \(error.localizedDescription)"
            }
        }
    }

    private func openSteam(_ a: SteamAccount) {
        model.openSetup(path: a.mine == true ? "/Games/Me/Steam/Setup" : "/Games/Admin/Recomps/\(a.id)/Setup", name: "Steam")
    }

    /// Recharge toutes les 3 s pendant un téléchargement, sinon toutes les 15 s.
    private func poll() async {
        guard let id = accId else { return }
        while !Task.isCancelled {
            do { lib = try await model.client.steamGames(id) } catch { msg = "✖ \(error.localizedDescription)" }
            let pending = lib?.games.contains { $0.state == "queued" || $0.state == "downloading" } ?? false
            try? await Task.sleep(for: .seconds(pending ? 3 : 15))
        }
    }
}
