import SwiftUI

/// Lancement : démarre (ou reprend) la partie, attend `ready`, puis passe au lecteur.
/// Sert aussi à rejoindre / regarder un ami, et aux sessions de configuration Steam.
struct LaunchView: View {
    @EnvironmentObject var model: AppModel
    let playing: PlayingGame

    @State private var status = "Démarrage…"
    @State private var progress: Double = 5
    @State private var error: String?
    @State private var streamURL: URL?

    var body: some View {
        Group {
            if let streamURL {
                PlayerView(streamURL: streamURL, title: playing.name, game: playing.game,
                           isSetup: playing.setupPath != nil) {
                    model.playing = nil
                    Task { await model.refresh() }
                }
            } else {
                LoadingScreen(game: playing.game, title: playing.name, text: status,
                              sub: playing.live.map { "Partie de \($0.user_name ?? "?")" } ?? "",
                              progress: error == nil ? progress : nil, error: error,
                              actions: AnyView(buttons))
            }
        }
        .task { await launch() }
    }

    private var buttons: some View {
        Group {
            if error != nil {
                Button("Retour") { model.playing = nil }
            } else {
                Button("Annuler") {
                    if playing.live != nil { model.playing = nil; return }
                    Task { await model.client.stopSession(); model.playing = nil }
                }
            }
        }
    }

    private func launch() async {
        if let l = playing.live { await joinLive(l); return }
        do {
            var s: GameSession
            if let path = playing.setupPath {
                s = try await model.client.setup(path: path)
            } else if let g = playing.game, model.currentSession?.recomp_id != g.id {
                s = try await model.client.play(g)
            } else if let cur = try await model.client.currentSession() {
                s = cur
            } else if let g = playing.game {
                s = try await model.client.play(g)
            } else {
                error = "Aucune partie en cours."; return
            }
            Log.info("Session \(s.id ?? "?") : \(s.status ?? "?")")

            let start = Date()
            let deadline = start.addingTimeInterval(300)     // 5 min au plus
            while !s.isReady {
                if let m = s.message, !m.isEmpty { status = m }
                // la barre avance doucement pendant l'attente (comme sur l'Android TV)
                progress = min(30, 5 + Date().timeIntervalSince(start) / 4)
                if s.status == "error" || s.status == "failed" {
                    error = s.message ?? "La partie n'a pas pu démarrer."; return
                }
                if Date() > deadline { error = "Le jeu met trop de temps à démarrer."; return }
                try await Task.sleep(for: .seconds(1))
                guard let next = try await model.client.currentSession() else {
                    error = "La partie s'est arrêtée."; return
                }
                s = next
            }
            guard let u = model.client.streamURL(s) else { error = "Adresse du stream manquante."; return }
            status = "Connexion…"
            progress = 30
            streamURL = u
        } catch is CancellationError {
        } catch {
            self.error = error.localizedDescription
        }
    }

    /// Rejoindre / regarder : l'hôte accepte dans son jeu, on réinterroge toutes les 2 s.
    private func joinLive(_ l: LiveGame) async {
        let who = l.user_name ?? "l'hôte"
        status = "Connexion à la partie de \(who)…"
        let deadline = Date().addingTimeInterval(75)
        do {
            var r = try await model.client.watch(l, role: playing.role)
            while r.pending {
                status = playing.role == "play" ? "\(who) doit accepter que tu rejoignes la partie…"
                                                : "En attente de l'accord de \(who)…"
                if Date() > deadline { error = "\(who) n'a pas répondu."; return }
                try await Task.sleep(for: .seconds(2))
                r = try await model.client.watch(l, role: playing.role)
            }
            guard let u = model.client.streamURL(raw: r.url) else { error = "\(who) a refusé ou la partie est terminée."; return }
            Log.info("Rejoint la partie de \(who) (\(playing.role))")
            streamURL = u
        } catch is CancellationError {
        } catch {
            self.error = error.localizedDescription
        }
    }
}
