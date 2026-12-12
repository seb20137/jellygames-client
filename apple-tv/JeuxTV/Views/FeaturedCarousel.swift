import SwiftUI

/// Carrousel en haut de l'accueil : grandes vignettes (image du jeu, logo, bouton Jouer) qui
/// défilent toutes seules, avec des points de pagination. Sélectionner une vignette ouvre le jeu.
struct FeaturedCarousel: View {
    @EnvironmentObject var model: AppModel
    let games: [Game]
    @Binding var current: String?
    let focused: FocusState<String?>.Binding
    let onOpen: (Game) -> Void

    private let cardW: CGFloat = 1480
    private let cardH: CGFloat = 540

    var body: some View {
        VStack(spacing: 22) {
            ScrollView(.horizontal) {
                LazyHStack(spacing: 44) {
                    ForEach(games) { g in
                        Button { onOpen(g) } label: { card(g) }
                            .buttonStyle(.borderless)
                            .focused(focused, equals: "hero:" + g.id)
                            .id(g.id)
                    }
                }
                .scrollTargetLayout()
                .padding(.horizontal, 80)
            }
            .scrollTargetBehavior(.viewAligned)
            .scrollPosition(id: $current, anchor: .leading)
            .scrollClipDisabled()
            .focusSection()

            dots
        }
        .task(id: games.map(\.id)) { await autoAdvance() }
        .onChange(of: focused.wrappedValue) { _, _ in lastMove = Date() }
    }

    /// Dernier mouvement de l'utilisateur (le défilement automatique attend 7 s de calme).
    @State private var lastMove = Date()

    /// Une vignette : image en grand, dégradé, logo et bouton.
    private func card(_ g: Game) -> some View {
        let running = model.currentSession?.recomp_id == g.id
        return Color.black
            .frame(width: cardW, height: cardH)
            .overlay {
                if let u = model.client.artURL(g, kind: "background") ?? model.client.artURL(g, kind: "cover") {
                    CachedImage(url: u, maxPixel: 1920) { Color.white.opacity(0.06) }
                }
            }
            .overlay {
                LinearGradient(colors: [.black.opacity(0.75), .black.opacity(0.15), .clear],
                               startPoint: .bottomLeading, endPoint: .topTrailing)
            }
            .overlay(alignment: .bottomLeading) {
                VStack(alignment: .leading, spacing: 24) {
                    if let logo = model.client.artURL(g, kind: "logo") {
                        CachedImage(url: logo, maxPixel: 1100, contentMode: .fit) { title(g) }
                            .frame(maxWidth: 560, maxHeight: 210, alignment: .bottomLeading)
                    } else {
                        title(g)
                    }
                    Label(running ? "Reprendre" : "Jouer", systemImage: "play.fill")
                        .font(.headline)
                        .padding(.horizontal, 26).padding(.vertical, 12)
                        .glassEffect(.regular, in: .capsule)
                }
                .padding(50)
            }
            .overlay(alignment: .topLeading) {
                if running {
                    Text("En cours").font(.caption).bold()
                        .padding(.horizontal, 14).padding(.vertical, 6)
                        .background(.green.opacity(0.9), in: Capsule())
                        .padding(30)
                }
            }
            .clipShape(RoundedRectangle(cornerRadius: 36))
            .hoverEffect(.highlight)
    }

    private func title(_ g: Game) -> some View {
        Text(g.name).font(.system(size: 60, weight: .bold)).foregroundStyle(.white).lineLimit(2)
    }

    private var dots: some View {
        HStack(spacing: 12) {
            ForEach(games) { g in
                Capsule()
                    .fill(.white.opacity(g.id == current ? 0.95 : 0.3))
                    .frame(width: g.id == current ? 30 : 10, height: 10)
            }
        }
        .animation(.easeInOut(duration: 0.3), value: current)
    }

    /// Défile toutes les 7 s quand personne ne touche à rien. Si une vignette du carrousel est
    /// sélectionnée, la sélection suit (comme l'app TV d'Apple) ; ailleurs, seul le carrousel bouge.
    private func autoAdvance() async {
        if current == nil { current = games.first?.id }
        while !Task.isCancelled {
            try? await Task.sleep(for: .seconds(1))
            guard games.count > 1, Date().timeIntervalSince(lastMove) >= 7 else { continue }
            let i = games.firstIndex { $0.id == current } ?? -1
            let next = games[(i + 1) % games.count].id
            let inCarousel = focused.wrappedValue?.hasPrefix("hero:") ?? false
            withAnimation(.easeInOut(duration: 0.55)) {
                current = next
                if inCarousel { focused.wrappedValue = "hero:" + next }
            }
            lastMove = Date()
        }
    }
}
