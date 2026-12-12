import SwiftUI

/// Page d'un jeu : grand fond, logo, infos, description, et Jouer / Reprendre / Indisponible /
/// Pas encore prêt, plus « Arrêter la partie » quand elle tourne.
struct GameDetailView: View {
    @EnvironmentObject var model: AppModel
    let game: Game
    @State private var stopping = false

    /// Le jeu à jour (disponibilité toutes les 10 s, installation…).
    private var g: Game { model.game(id: game.id) ?? game }
    private var running: Bool { model.currentSession?.recomp_id == game.id }

    var body: some View {
        VStack(alignment: .leading, spacing: 28) {
            if let logo = model.client.artURL(g, kind: "logo") {
                CachedImage(url: logo, maxPixel: 1400, contentMode: .fit) { title }
                    .frame(maxWidth: 700, maxHeight: 260, alignment: .leading)
            } else {
                title
            }

            Text([g.group, g.yearText, g.genre, g.developer].compactMap { $0 }.joined(separator: " · "))
                .font(.headline).foregroundStyle(.white.opacity(0.75))

            if let d = g.description, !d.isEmpty {
                Text(d).font(.body).lineLimit(5).frame(maxWidth: 1100, alignment: .leading)
                    .foregroundStyle(.white.opacity(0.9))
            }
            if let o = g.origin {
                Text(o).font(.callout).foregroundStyle(.white.opacity(0.55))
            }

            HStack(spacing: 30) {
                primaryButton
                if running {
                    Button(role: .destructive) {
                        stopping = true
                        Task { await model.stopSession(); stopping = false }
                    } label: {
                        Label(stopping ? "Arrêt…" : "Arrêter la partie", systemImage: "stop.fill")
                            .font(.title3).padding(.horizontal, 20)
                    }
                    .disabled(stopping)
                }
            }

            if let reason = blockedReason {
                Text(reason).font(.callout).foregroundStyle(.white.opacity(0.7))
            }
        }
        .padding(80)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottomLeading)
        .background {
            ZStack {
                Backdrop(url: model.client.artURL(g, kind: "background") ?? model.client.artURL(g, kind: "cover"))
                LinearGradient(colors: [.black.opacity(0.95), .black.opacity(0.55), .clear],
                               startPoint: .bottomLeading, endPoint: .topTrailing)
                    .ignoresSafeArea()
            }
        }
        .task { await model.client.prepare(game) }   // le serveur prépare à l'avance (VM, cache)
    }

    @ViewBuilder private var primaryButton: some View {
        if running {
            Button { model.resumeCurrent() } label: {
                Label("Reprendre", systemImage: "play.fill").font(.title3).padding(.horizontal, 30)
            }
        } else if let i = g.install {
            Button {} label: { Label(i.text, systemImage: "arrow.down.circle").font(.title3) }.disabled(true)
        } else if !g.isReady {
            Button {} label: { Label("Pas encore prêt", systemImage: "hourglass").font(.title3) }.disabled(true)
        } else if g.unavailable != nil {
            Button {} label: { Label("Indisponible", systemImage: "nosign").font(.title3) }.disabled(true)
        } else {
            Button { model.play(g) } label: {
                Label("Jouer", systemImage: "play.fill").font(.title3).padding(.horizontal, 30)
            }
        }
    }

    private var blockedReason: String? {
        guard !running else { return nil }
        if let u = g.unavailable { return u }
        if !g.isReady && g.install == nil { return "Un administrateur doit encore le configurer." }
        return nil
    }

    private var title: some View {
        Text(g.name).font(.system(size: 70, weight: .bold))
    }
}
