import SwiftUI

/// Écran de chargement au style Apple TV : image du jeu floutée et assombrie, logo du jeu,
/// roue tvOS à 12 barres, texte du serveur et barre de progression.
struct LoadingScreen: View {
    @EnvironmentObject var model: AppModel
    let game: Game?
    let title: String
    var text: String
    var sub: String = ""
    var progress: Double? = nil         // 0…100, nil = indéterminé
    var error: String? = nil
    var actions: AnyView? = nil

    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()
            if let g = game, let bg = model.client.artURL(g, kind: "background") ?? model.client.artURL(g, kind: "cover") {
                CachedImage(url: bg, maxPixel: 960) { Color.black }
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .blur(radius: 40)
                    .overlay(Color.black.opacity(0.55))
                    .clipped()
                    .ignoresSafeArea()
            }

            VStack(spacing: 44) {
                logo
                    .frame(maxWidth: 760, maxHeight: 260)

                if let error {
                    Text(error).font(.title3).foregroundStyle(.white)
                        .multilineTextAlignment(.center).frame(maxWidth: 1000)
                } else {
                    TVSpinner().frame(width: 64, height: 64)
                    VStack(spacing: 14) {
                        Text(text).font(.title3).foregroundStyle(.white)
                            .multilineTextAlignment(.center)
                        if !sub.isEmpty {
                            Text(sub).font(.callout).foregroundStyle(.white.opacity(0.65))
                                .multilineTextAlignment(.center).frame(maxWidth: 1000)
                        }
                        if let progress {
                            ProgressCapsule(value: progress).frame(width: 520, height: 8).padding(.top, 8)
                        }
                    }
                }
                if let actions { actions }
            }
            .padding(100)
            .animation(.easeInOut(duration: 0.4), value: progress)
        }
    }

    @ViewBuilder private var logo: some View {
        if let g = game, let u = model.client.artURL(g, kind: "logo") {
            CachedImage(url: u, maxPixel: 1500, contentMode: .fit) { titleText }
        } else if game == nil {
            // pas de jeu (configuration Steam…) : le logo JellyGames
            CachedImage(url: model.client.url("/Games/Logo"), maxPixel: 400, contentMode: .fit) { titleText }
                .frame(maxHeight: 180)
        } else {
            titleText
        }
    }

    private var titleText: some View {
        Text(title).font(.system(size: 64, weight: .bold)).foregroundStyle(.white)
            .multilineTextAlignment(.center).lineLimit(2)
    }
}

/// La roue de chargement de tvOS : 12 barres qui s'estompent en tournant.
struct TVSpinner: View {
    var body: some View {
        TimelineView(.animation) { ctx in
            let t = ctx.date.timeIntervalSinceReferenceDate
            let head = Int(t * 12) % 12
            GeometryReader { geo in
                let s = min(geo.size.width, geo.size.height)
                ZStack {
                    ForEach(0..<12, id: \.self) { i in
                        let age = (head - i + 12) % 12
                        Capsule()
                            .fill(.white.opacity(1 - Double(age) / 13))
                            .frame(width: s * 0.09, height: s * 0.28)
                            .offset(y: -s * 0.32)
                            .rotationEffect(.degrees(Double(i) * 30))
                    }
                }
                .frame(width: s, height: s)
            }
        }
    }
}

/// Barre de progression fine : piste translucide, remplissage blanc.
struct ProgressCapsule: View {
    let value: Double
    var body: some View {
        GeometryReader { geo in
            ZStack(alignment: .leading) {
                Capsule().fill(.white.opacity(0.2))
                Capsule().fill(.white).frame(width: geo.size.width * min(1, max(0, value / 100)))
            }
        }
    }
}
