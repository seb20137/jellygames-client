import SwiftUI

/// Menu en jeu, calqué sur celui du plugin (jg-overlay.js) : Pause, Manettes, Qualité d'image,
/// Chat, Salon, Redémarrer, Quitter le jeu. Navigation au focus tvOS.
struct GameMenuView: View {
    enum Page { case main, pads, quality, chat, salon, ask, confirmQuit }

    let title: String
    @ObservedObject var control: SessionControl
    let gamepads: GamepadBridge
    let onResume: () -> Void
    let onBackToLibrary: () -> Void
    let onQuit: (_ vmOff: Bool) -> Void

    @State private var page: Page = .main
    @State private var chatText = ""
    @AppStorage("nintendoLayout") private var nintendoLayout = false
    @Namespace private var menuScope

    var body: some View {
        VStack(alignment: .leading, spacing: 18) {
            Text(heading).font(.title2).bold().padding(.bottom, 6)
            switch page {
            case .main: mainPage
            case .pads: padsPage
            case .quality: qualityPage
            case .chat: chatPage
            case .salon: salonPage
            case .ask: askPage
            case .confirmQuit: confirmQuitPage
            }
        }
        .focusScope(menuScope)
        .frame(width: 760, alignment: .leading)
        .padding(50)
        .glassEffect(.regular, in: .rect(cornerRadius: 34))
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
        .padding(80)
        .onExitCommand { page == .main ? onResume() : (page = .main) }
        .onAppear { if control.request != nil { page = .ask } }
        .onChange(of: control.request) { _, r in if r != nil { page = .ask } else if page == .ask { page = .main } }
    }

    private var heading: String {
        switch page {
        case .main: return "Pause · \(title)"
        case .pads: return "Manettes"
        case .quality: return "Qualité d'image"
        case .chat: return "Chat"
        case .salon: return "Salon"
        case .ask: return control.request?.wantsToPlay == true ? "Joueur" : "Spectateur"
        case .confirmQuit: return control.isGuest ? "Quitter la partie ?" : "Quitter le jeu ?"
        }
    }

    // MARK: Pages

    private var mainPage: some View {
        Group {
            row("play.fill", "Reprendre") { onResume() }
                .prefersDefaultFocus(true, in: menuScope)
            row("gamecontroller.fill", "Manettes") { page = .pads }
            row("tv", "Qualité d'image") { page = .quality }
            if control.chatOpen {
                row("bubble.left.and.bubble.right.fill", "Chat") { page = .chat }
            }
            if !control.isGuest, control.spectate?.available == true {
                row("person.2.fill", "Salon", value: salonSummary) { page = .salon }
            }
            if !control.isGuest {
                row("arrow.clockwise", "Redémarrer le jeu") { control.restartGame(); onResume() }
            }
            row("chevron.backward", "Retour à la bibliothèque (la partie continue)") { onBackToLibrary() }
            row("xmark.circle.fill", control.isGuest ? "Quitter la partie" : "Quitter le jeu", danger: true) { page = .confirmQuit }
        }
    }

    private var padsPage: some View {
        Group {
            let players = gamepads.players
            if players.isEmpty {
                Text("Aucune manette branchée au jeu : appuie sur un bouton pour la brancher.")
                    .foregroundStyle(.secondary)
            }
            ForEach(players, id: \.player) { p in
                Text("🎮 Joueur \(p.player) : \(p.name)").font(.headline)
            }
            row("arrow.left.arrow.right", "Disposition Nintendo", value: nintendoLayout ? "Oui" : "Non") {
                nintendoLayout.toggle()
                gamepads.nintendoLayout = nintendoLayout
            }
            row("arrow.triangle.2.circlepath", "Reconnecter la manette au jeu") {
                gamepads.reconnect()
                control.show("🎮 Manette reconnectée")
            }
            back
        }
    }

    private var qualityPage: some View {
        Group {
            if control.quality == nil {
                Text("Chargement des réglages…").foregroundStyle(.secondary)
            } else {
                row("display", "Résolution", value: control.resLabel(control.wantedRes)) { control.cycleResolution() }
                row("antenna.radiowaves.left.and.right", "Débit", value: SessionControl.brLabel(control.wantedBitrate)) { control.cycleBitrate() }
                row("film", "Images par seconde", value: SessionControl.fpsLabel(control.wantedFps)) { control.cycleFps() }
                if control.quality?.fixed_resolution == true {
                    Text("La résolution et le débit Auto s'appliquent au prochain lancement du jeu.")
                        .font(.caption).foregroundStyle(.secondary)
                }
            }
            back
        }
    }

    private var chatPage: some View {
        Group {
            ScrollView {
                VStack(alignment: .leading, spacing: 6) {
                    ForEach(control.messages.suffix(8)) { m in
                        if m.kind == "sys" {
                            Text(m.text ?? "").font(.caption).foregroundStyle(.secondary)
                        } else {
                            Text("\(Text(m.who ?? "?").bold()) \(m.kind == "voice" ? "🎤 message vocal" : (m.text ?? ""))")
                                .font(.callout)
                        }
                    }
                }
            }
            .frame(maxHeight: 260)
            ScrollView(.horizontal) {
                HStack(spacing: 14) {
                    ForEach(SessionControl.quick, id: \.self) { q in
                        Button(q) { control.say(q) }
                    }
                }
                .padding(.vertical, 12)
            }
            TextField("Écrire dans le chat…", text: $chatText)
                .onSubmit { control.say(chatText); chatText = "" }
            back
        }
    }

    private var salonSummary: String {
        let s = control.spectate
        let n = (s?.players?.count ?? 0) + (s?.viewers?.filter { v in !(s?.players ?? []).contains { $0.name == v } }.count ?? 0)
        return n == 0 ? "" : "\(n)"
    }

    private var salonPage: some View {
        Group {
            let s = control.spectate
            let players = s?.players ?? []
            let watchers = (s?.viewers ?? []).filter { v in !players.contains { $0.name == v } }
            if (s?.max_players ?? 1) > 1 {
                Text("🎮 Joueur 1 : toi" + players.map { " · Joueur \(($0.pad ?? 0) + 1) : \($0.name)" }.joined())
                    .font(.callout).foregroundStyle(.secondary)
            }
            ForEach(players, id: \.self) { p in
                row("xmark", "Retirer \(p.name) (joueur \((p.pad ?? 0) + 1))", danger: true) { control.kick(p.name) }
            }
            ForEach(watchers, id: \.self) { n in
                row("xmark", "Retirer \(n) (spectateur)", danger: true) { control.kick(n) }
            }
            row("eye", "Qui peut rejoindre ou regarder", value: SessionControl.modeLabel(s?.mode)) { control.cycleSpectateMode() }
            if !players.isEmpty || !watchers.isEmpty {
                row("nosign", "Tout le monde dehors", danger: true) { control.stopSpectators() }
            }
            back
        }
    }

    private var askPage: some View {
        Group {
            if let r = control.request {
                Text(r.wantsToPlay ? "🎮 \(r.name) veut jouer avec toi (joueur \(r.pad.map(String.init) ?? "?"))"
                                   : "👀 \(r.name) veut regarder ta partie")
                    .font(.title3)
                Text(r.wantsToPlay ? "Il jouera avec sa manette et pourra écrire dans le chat."
                                   : "Il verra ta partie et pourra écrire dans le chat, sans rien contrôler.")
                    .font(.callout).foregroundStyle(.secondary)
                row("checkmark", "Accepter") { control.answer(true); page = .main }
                row("xmark", "Refuser", danger: true) { control.answer(false); page = .main }
            }
        }
    }

    private var confirmQuitPage: some View {
        Group {
            if let idle = control.vmIdleMin, !control.isGuest {
                // jeu dans la VM de jeux : comme le menu « Quitter le jeu » du plugin
                Text("Ce jeu tourne dans la VM de jeux. Pour appliquer des réglages du jeu, redémarre-le : la VM reste allumée. "
                     + "Si tu quittes, elle reste prête \(idle) min pour relancer vite, puis s'éteint et rend la carte graphique au serveur.")
                    .font(.callout).foregroundStyle(.secondary)
                row("arrow.clockwise", "Redémarrer le jeu (la VM reste allumée)") { control.restartGame(); onResume() }
                row("xmark", "Quitter, la VM reste prête") { onQuit(false) }
                row("power", "Quitter et éteindre la VM", danger: true) { onQuit(true) }
                row("chevron.backward", "Retour") { page = .main }
                    .prefersDefaultFocus(true, in: menuScope)
            } else {
                Text(control.isGuest ? "Tu quittes le salon, la partie continue pour l'hôte."
                                     : "La partie s'arrête (pense à sauvegarder dans le jeu).")
                    .font(.callout).foregroundStyle(.secondary)
                row("xmark.circle.fill", control.isGuest ? "Oui, quitter" : "Oui, quitter le jeu", danger: true) { onQuit(false) }
                row("chevron.backward", "Non, revenir") { page = .main }
                    .prefersDefaultFocus(true, in: menuScope)
            }
        }
    }

    // MARK: Éléments

    private var back: some View {
        row("arrow.left", "Retour") { page = .main }
    }

    private func row(_ icon: String, _ title: String, value: String = "", danger: Bool = false,
                     action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack {
                Label(title, systemImage: icon)
                Spacer()
                if !value.isEmpty { Text(value).foregroundStyle(.secondary) }
            }
            .foregroundStyle(danger ? .red : .primary)
        }
    }
}
