import SwiftUI
import GameController
import TVServices

struct SettingsView: View {
    @EnvironmentObject var model: AppModel
    @AppStorage("resolution") private var resolution = "1920x1080"
    @AppStorage("fps") private var fps = 60
    @AppStorage("bitrate") private var bitrate = 0
    @AppStorage("nintendoLayout") private var nintendoLayout = false
    @State private var showLog = false
    @State private var controllers: [String] = []
    @State private var shelfStyle = TopShelfStore.style

    private func refreshControllers() {
        controllers = GCController.controllers().map { c in
            let kind = c.extendedGamepad != nil ? "manette complète" : (c.microGamepad != nil ? "télécommande" : "autre")
            return "\(c.vendorName ?? c.productCategory) — \(kind)"
        }
    }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    // boutons qui changent la valeur à chaque appui (les listes de choix
                    // s'affichaient vides sur l'Apple TV)
                    cycle("Résolution", resolution, ["1280x720", "1920x1080", "2560x1440", "3840x2160"]) { resolution = $0 }
                    cycle("Images par seconde", fps, [30, 60, 90, 120]) { fps = $0 }
                    cycle("Débit", bitrate, [0, 4000, 8000, 12000, 20000, 30000, 50000],
                          label: { $0 == 0 ? "Automatique" : "\($0 / 1000) Mbit/s" }) { bitrate = $0 }
                } header: { Text("Stream") } footer: {
                    Text("Appuie pour changer. Réglages de départ : pendant une partie, le menu (Échap, Home ou Menu) propose les choix du serveur.")
                }
                Section {
                    Toggle("Disposition Nintendo (échange A↔B et X↔Y)", isOn: $nintendoLayout)
                } header: { Text("Manette") } footer: {
                    Text("En jeu : bouton Home, Select + Start maintenus 1 s, ou Menu sur la télécommande pour ouvrir le menu.")
                }
                Section {
                    NavigationLink {
                        TopShelfSettingsView()
                    } label: {
                        HStack {
                            Text("Bandeau de l'écran d'accueil")
                            Spacer()
                            Text(TopShelfSettingsView.title(shelfStyle)).foregroundStyle(.secondary)
                        }
                    }
                } header: { Text("Écran d'accueil") }
                Section("Manettes détectées") {
                    if controllers.isEmpty {
                        Text("Aucune manette").foregroundStyle(.secondary)
                    }
                    ForEach(controllers, id: \.self) { Text($0) }
                }
                Section("Compte") {
                    LabeledContent("Serveur", value: model.serverString)
                    LabeledContent("Utilisateur", value: model.userName ?? "—")
                    Button("Actualiser") { Task { await model.refresh() } }
                    Button("Changer d'utilisateur") { model.logout() }
                    Button("Changer de serveur", role: .destructive) { model.changeServer() }
                    Button("Journal de l'app") { showLog = true }
                }
                Section {
                    LabeledContent("Version", value: Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "?")
                }
            }
            .navigationTitle("Réglages")
            .onReceive(NotificationCenter.default.publisher(for: .GCControllerDidConnect)) { _ in refreshControllers() }
            .onReceive(NotificationCenter.default.publisher(for: .GCControllerDidDisconnect)) { _ in refreshControllers() }
            .onAppear { refreshControllers() }
            .sheet(isPresented: $showLog) {
                ScrollView { Text(Log.recent()).font(.system(.caption, design: .monospaced)).padding(40) }
            }
        }
    }

    /// Une ligne « titre : valeur » ; chaque appui passe à la valeur suivante.
    private func cycle<T: Equatable>(_ title: String, _ value: T, _ values: [T],
                                     label: @escaping (T) -> String = { "\($0)" },
                                     set: @escaping (T) -> Void) -> some View {
        Button {
            let i = values.firstIndex(of: value) ?? -1
            set(values[(i + 1) % values.count])
        } label: {
            HStack {
                Text(title)
                Spacer()
                Text(label(value)).foregroundStyle(.secondary)
            }
        }
    }
}

/// Sous-menu du bandeau : le style, et le diagnostic.
struct TopShelfSettingsView: View {
    @EnvironmentObject var model: AppModel
    @State private var style = TopShelfStore.style
    @State private var diag = TopShelfStore.diagnostic()

    static let styles = [("posters", "Jaquettes"), ("carousel", "Grand fond du jeu"), ("composite", "Grand fond + jaquette")]
    static func title(_ v: String) -> String { styles.first { $0.0 == v }?.1 ?? v }

    var body: some View {
        Form {
            Section {
                ForEach(Self.styles, id: \.0) { value, title in
                    Button {
                        style = value
                        TopShelfStore.style = value
                        if value == "composite" { model.composeShelf() }
                        TVTopShelfContentProvider.topShelfContentDidChange()
                    } label: {
                        HStack {
                            Text(title)
                            Spacer()
                            if style == value { Image(systemName: "checkmark") }
                        }
                    }
                }
            } header: { Text("Style") } footer: {
                Text("Quand JellyGames est dans la rangée du haut : « Jaquettes » affiche une rangée de boîtes ; « Grand fond » change tout l'écran avec l'image du jeu sélectionné ; « Grand fond + jaquette » ajoute la boîte du jeu sur l'image.")
            }
            Section("Diagnostic") {
                LabeledContent("Groupe utilisé", value: diag.group)
                LabeledContent("Groupes de l'app", value: TopShelfStore.appGroups.isEmpty ? "—" : TopShelfStore.appGroups.joined(separator: ", "))
                LabeledContent("Partage depuis l'app", value: diag.reachable ? "OK" : "Impossible")
                LabeledContent("Groupe du bandeau", value: extensionGroup)
                LabeledContent("Jeux préparés", value: "\(diag.entries)")
                LabeledContent("Lu par l'Apple TV", value: diag.lastRead ?? "Jamais")
                Button("Actualiser") {
                    TVTopShelfContentProvider.topShelfContentDidChange()
                    diag = TopShelfStore.diagnostic()
                }
            }
        }
        .navigationTitle("Bandeau")
        .onAppear { diag = TopShelfStore.diagnostic() }
    }

    private var extensionGroup: String {
        guard let g = TopShelfStore.extensionGroups() else { return "Extension absente" }
        if g.isEmpty { return "Aucun (signé sans groupe)" }
        return g.contains(diag.group) ? "OK (même groupe que l'app)" : g.joined(separator: ", ") + " ≠ app"
    }
}
