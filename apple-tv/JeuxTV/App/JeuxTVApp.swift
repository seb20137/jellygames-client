import SwiftUI

@main
struct JeuxTVApp: App {
    @StateObject private var model = AppModel()

    var body: some Scene {
        WindowGroup {
            RootView()
                .environmentObject(model)
                .preferredColorScheme(.dark)
                .onOpenURL { url in Task { await model.handle(url: url) } }
        }
    }
}

struct RootView: View {
    @EnvironmentObject var model: AppModel

    var body: some View {
        Group {
            switch model.screen {
            case .login: LoginView()
            case .library: MainTabs()
            }
        }
        #if DEBUG
        .overlay {
            // `-previewLoading <nom>` : aperçu de l'écran de chargement (tests au simulateur)
            let args = ProcessInfo.processInfo.arguments
            if let i = args.firstIndex(of: "-previewLoading"), i + 1 < args.count,
               let g = model.games.first(where: { $0.name.localizedCaseInsensitiveContains(args[i + 1]) }) {
                LoadingScreen(game: g, title: g.name, text: "Lancement du jeu…", sub: "", progress: 62)
            }
        }
        #endif
        .fullScreenCover(item: $model.playing) { p in
            LaunchView(playing: p)
                .environmentObject(model)
        }
    }
}

/// Barre d'onglets en haut (Liquid Glass sous tvOS 26) : Jeux, En direct, Réglages.
struct MainTabs: View {
    @EnvironmentObject var model: AppModel
    @State private var tab = "jeux"

    var body: some View {
        TabView(selection: $tab) {
            Tab("Jeux", systemImage: "gamecontroller.fill", value: "jeux") {
                LibraryView()
            }
            Tab(model.live.isEmpty ? "En direct" : "En direct · \(model.live.count)",
                systemImage: "dot.radiowaves.left.and.right", value: "live") {
                LiveView()
            }
            if model.canAdd {
                Tab("Ajouter", systemImage: "plus.circle.fill", value: "ajouter") {
                    AddView()
                }
            }
            Tab("Réglages", systemImage: "gearshape.fill", value: "reglages") {
                SettingsView()
            }
        }
        #if DEBUG
        .onAppear { if ProcessInfo.processInfo.arguments.contains("-openRoms") { tab = "ajouter" } }
        #endif
        .task {
            // la liste « En direct » est tenue à jour (pastille de l'onglet)
            while !Task.isCancelled {
                await model.refreshLive()
                try? await Task.sleep(for: .seconds(8))
            }
        }
    }
}
