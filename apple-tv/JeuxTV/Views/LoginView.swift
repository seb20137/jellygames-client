import SwiftUI

struct LoginView: View {
    @EnvironmentObject var model: AppModel
    @State private var server = ""
    @State private var username = ""
    @State private var password = ""
    @State private var busy = false
    @State private var message: String?
    @State private var quickCode: String?
    @State private var quickTask: Task<Void, Never>?

    var body: some View {
        HStack(alignment: .top, spacing: 80) {
            VStack(alignment: .leading, spacing: 30) {
                Text("JellyGames").font(.system(size: 76, weight: .bold))
                Text("Connecte-toi à ton serveur Jellyfin.")
                    .font(.title3).foregroundStyle(.secondary)

                TextField("Serveur (ex. http://192.168.1.10:8096 ou https://jellyfin.exemple.fr)", text: $server)
                    .textContentType(.URL)
                    .keyboardType(.URL)
                    .autocorrectionDisabled()
                TextField("Nom d'utilisateur", text: $username)
                    .textContentType(.username)
                    .autocorrectionDisabled()
                SecureField("Mot de passe", text: $password)
                    .textContentType(.password)

                HStack(spacing: 30) {
                    Button(busy ? "Connexion…" : "Se connecter") { Task { await login() } }
                        .disabled(busy || username.isEmpty)
                    Button("Connexion rapide") { startQuickConnect() }
                        .disabled(busy)
                }

                if let message {
                    Text(message).foregroundStyle(.red).font(.headline)
                }
            }
            .frame(maxWidth: 900)

            if let quickCode {
                VStack(spacing: 24) {
                    Text("Connexion rapide").font(.title2).bold()
                    Text(quickCode)
                        .font(.system(size: 110, weight: .heavy, design: .monospaced))
                        .kerning(12)
                    Text("Dans Jellyfin sur ton téléphone : Profil › Connexion rapide, puis saisis ce code.")
                        .multilineTextAlignment(.center)
                        .foregroundStyle(.secondary)
                        .frame(maxWidth: 600)
                    Button("Annuler") { quickTask?.cancel(); self.quickCode = nil }
                }
                .padding(50)
                .background(.thinMaterial, in: RoundedRectangle(cornerRadius: 30))
            }
        }
        .padding(100)
        .onAppear {
            server = model.serverString
            if let e = model.error { message = e }
            #if DEBUG
            // Tests au simulateur : `-autoQuickConnect` démarre la connexion rapide sans clavier.
            if ProcessInfo.processInfo.arguments.contains("-autoQuickConnect") { startQuickConnect() }
            #endif
        }
        .onDisappear { quickTask?.cancel() }
    }

    private func applyServer() -> Bool {
        guard model.setServer(server) else { message = model.error; return false }
        return true
    }

    private func login() async {
        guard applyServer() else { return }
        busy = true; message = nil
        defer { busy = false }
        do {
            let r = try await model.client.login(username: username, password: password)
            model.finishLogin(r)
        } catch {
            message = (error as? APIError)?.status == 401 ? "Identifiants incorrects." : error.localizedDescription
        }
    }

    private func startQuickConnect() {
        guard applyServer() else { return }
        message = nil
        quickTask?.cancel()
        quickTask = Task {
            do {
                let st = try await model.client.quickConnectInitiate()
                quickCode = st.Code
                while !Task.isCancelled {
                    try await Task.sleep(for: .seconds(3))
                    let now = try await model.client.quickConnectState(secret: st.Secret)
                    if now.Authenticated == true {
                        let r = try await model.client.quickConnectAuthenticate(secret: st.Secret)
                        quickCode = nil
                        model.finishLogin(r)
                        return
                    }
                }
            } catch is CancellationError {
            } catch {
                quickCode = nil
                message = (error as? APIError)?.status == 401
                    ? "La connexion rapide est désactivée sur ce serveur."
                    : error.localizedDescription
            }
        }
    }
}
