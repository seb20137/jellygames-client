import SwiftUI

/// « En direct » : les parties des autres, pour les rejoindre comme joueur ou les regarder.
struct LiveView: View {
    @EnvironmentObject var model: AppModel
    @State private var choice: LiveGame?
    @FocusState private var focused: String?
    @State private var hero: LiveGame?

    private let columns = [GridItem(.adaptive(minimum: 440, maximum: 460), spacing: 44)]

    var body: some View {
        ScrollViewReader { proxy in
            ScrollView {
                VStack(alignment: .leading, spacing: 30) {
                    Color.clear.frame(height: 1).id("top")
                    Text("En direct").font(.system(size: 56, weight: .bold))
                        .padding(.top, 30)

                    if model.live.isEmpty {
                        VStack(alignment: .leading, spacing: 12) {
                            Text("Personne ne joue en ce moment.").font(.title3)
                            Text("Les parties de tes amis apparaissent ici : tu pourras les rejoindre avec ta manette ou les regarder.")
                                .foregroundStyle(.secondary)
                        }
                        .padding(40)
                        .glassEffect(.regular, in: .rect(cornerRadius: 30))
                    } else {
                        LazyVGrid(columns: columns, alignment: .leading, spacing: 50) {
                            ForEach(Array(model.live.enumerated()), id: \.element.id) { i, l in
                                let g = model.game(id: l.recomp_id)
                                Button { open(l) } label: {
                                    Poster(game: g, title: "\(l.user_name ?? "?") joue à \(l.recomp_name ?? g?.name ?? "un jeu")",
                                           subtitle: subtitle(l),
                                           badge: l.full == true ? "Complet" : "● EN DIRECT",
                                           badgeColor: l.full == true ? .gray : .red, off: l.full == true)
                                }
                                .buttonStyle(.borderless)
                                .focused($focused, equals: l.id)
                                .onChange(of: focused) { _, id in
                                    // première ligne : remonter en haut pour retrouver la barre d'onglets
                                    if id == l.id, i < 4 { withAnimation { proxy.scrollTo("top", anchor: .top) } }
                                }
                            }
                        }
                    }
                }
                .padding(.horizontal, 80)
                .padding(.bottom, 60)
            }
            .scrollClipDisabled()
        }
        .background { backdrop }
        .onChange(of: focused) { _, id in
            if let l = model.live.first(where: { $0.id == id }) { withAnimation(.easeInOut(duration: 0.6)) { hero = l } }
        }
        .task { await model.refreshLive() }
        .liveChoice($choice)
    }

    private func subtitle(_ l: LiveGame) -> String {
        var parts = [l.free_pad != nil ? "Rejoindre ou regarder" : "Demander à regarder"]
        if let p = l.players, let m = l.max_players, m > 1 { parts.append("\(p)/\(m) joueurs") }
        if let v = l.viewers, v > 0 { parts.append("\(v) spectateur\(v > 1 ? "s" : "")") }
        return parts.joined(separator: " · ")
    }

    private func open(_ l: LiveGame) {
        if l.full == true { return }
        if l.free_pad != nil { choice = l } else { model.join(l, role: "watch") }
    }

    private var backdrop: some View {
        ZStack {
            Color.black.ignoresSafeArea()
            if let l = hero, let g = model.game(id: l.recomp_id) {
                Backdrop(url: model.client.artURL(g, kind: "background") ?? model.client.artURL(g, kind: "cover"))
                    .id(l.id)
                    .transition(.opacity)
            }
            LinearGradient(colors: [.black.opacity(0.4), .black.opacity(0.9)], startPoint: .top, endPoint: .bottom)
                .ignoresSafeArea()
        }
    }
}
