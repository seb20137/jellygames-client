import Foundation

/// Routes du menu en jeu de la session ({P}/__jg/...), comme `jg-overlay.js` du navigateur.
@MainActor
final class SessionControl: ObservableObject {
    struct Quality: Decodable {
        struct Defaults: Decodable { let resolution: String?; let bitrate: Int?; let framerate: Int? }
        struct Res: Decodable, Hashable { let label: String; let value: String }
        let defaults: Defaults?
        let resolutions: [Res]
        let bitrates: [Int]
        let framerates: [Int]
        let adaptive_available: Bool?
        let fixed_resolution: Bool?
        let current: String?
        let current_framerate: Int?
        let current_adaptive: Bool?
        let adaptive: Bool?
    }
    struct Player: Decodable, Hashable { let name: String; let pad: Int? }
    struct Request: Decodable, Hashable {
        let id: FlexString
        let name: String
        let pad: Int?
        let role: String?
        var wantsToPlay: Bool { role == "play" }
    }
    struct Spectate: Decodable {
        let available: Bool?
        let mode: String?
        let viewers: [String]?
        let requests: [Request]?
        let max_players: Int?
        let players: [Player]?
    }
    struct ChatMessage: Decodable, Identifiable, Hashable {
        let id: Int
        let kind: String?
        let who: String?
        let text: String?
        let dur: Double?
    }
    struct Chat: Decodable { let open: Bool?; let me: String?; let messages: [ChatMessage] }

    // État publié
    @Published var quality: Quality?
    @Published var wantedRes: String?
    @Published var wantedFps: Int?
    @Published var wantedBitrate: Int?          // 0 = auto
    @Published var spectate: Spectate?
    @Published var request: Request?            // demande à rejoindre / regarder en attente
    @Published var chatOpen = false
    @Published var chatMe: String?
    @Published var messages: [ChatMessage] = []
    @Published var toast: String?

    // Chargement (écran natif tant que le jeu n'est pas à l'écran), comme jg-overlay.js
    @Published var loadText = "Préparation de la session…"
    @Published var loadSub = ""
    @Published var loadProgress: Double = 30
    @Published var loadDone = false
    /// Jeu dans la VM de jeux : minutes pendant lesquelles elle reste prête après « Quitter ».
    @Published var vmIdleMin: Int?

    let isGuest: Bool
    private let prefix: URL
    private let send: (String) -> Void
    private var chatSince = 0
    private var pollTask: Task<Void, Never>?
    private var answered = Set<String>()

    init(prefix: URL, isGuest: Bool, send: @escaping (String) -> Void) {
        self.prefix = prefix
        self.isGuest = isGuest
        self.send = send
    }

    private func url(_ path: String) -> URL { URL(string: prefix.absoluteString + "/__jg/" + path)! }

    private func get<T: Decodable>(_ path: String, _ type: T.Type) async -> T? {
        guard let (data, resp) = try? await URLSession.shared.data(from: url(path)),
              (resp as? HTTPURLResponse)?.statusCode == 200 else { return nil }
        return try? JSONDecoder().decode(T.self, from: data)
    }

    @discardableResult
    private func post(_ path: String, json: [String: Any]? = nil) async -> Data? {
        var req = URLRequest(url: url(path))
        req.httpMethod = "POST"
        if let json {
            req.httpBody = try? JSONSerialization.data(withJSONObject: json)
            req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        }
        guard let (data, resp) = try? await URLSession.shared.data(for: req),
              (200..<300).contains((resp as? HTTPURLResponse)?.statusCode ?? 0) else { return nil }
        return data
    }

    func show(_ text: String) {
        toast = text
        Task { try? await Task.sleep(for: .seconds(3.5)); if toast == text { toast = nil } }
    }

    // MARK: Démarrage / suivi

    private struct Info: Decodable { let vm: Bool?; let vm_idle_min: Int?; let setup: Bool? }
    private struct Stage: Decodable { let stage: String?; let setup: Bool? }
    private static let stages: [String: (Double, String, String)] = [
        "session": (40, "Préparation de la session…", ""),
        "steam": (50, "Démarrage de Steam…", ""),
        "starting": (80, "Lancement du jeu…", ""),
        "proton": (70, "Préparation de Proton…", "Le jeu Windows démarre à travers Proton."),
        "install": (60, "Premier lancement : installation des composants Windows…",
                    "Ça n'arrive qu'une fois par joueur et par jeu, et peut prendre quelques minutes."),
    ]

    private func watchStage() async {
        let started = Date()
        while !Task.isCancelled && !loadDone {
            if let st = await get("stage", Stage.self) {
                if st.setup == true || st.stage == "game" {
                    loadText = "C'est parti !"; loadSub = ""; loadProgress = 100
                    try? await Task.sleep(for: .milliseconds(400))
                    loadDone = true
                    return
                }
                let stage = st.stage ?? "session"
                if stage.hasPrefix("shaders:") {
                    let p = Double(stage.split(separator: ":").last ?? "0") ?? 0
                    loadText = "Steam prépare les shaders du jeu… \(Int(p)) %"
                    loadSub = "Une seule fois par jeu (et après une mise à jour). Peut être long pour les gros jeux."
                    loadProgress = 40 + p * 0.25
                } else {
                    let (pct, text, sub) = Self.stages[stage] ?? Self.stages["session"]!
                    let extra = min(12, Date().timeIntervalSince(started) / 20)
                    loadText = text; loadSub = sub; loadProgress = min(95, pct + extra)
                }
            }
            if Date().timeIntervalSince(started) > 12 * 60 { loadDone = true; return }   // ne jamais bloquer
            try? await Task.sleep(for: .seconds(1.5))
        }
    }

    func start() {
        Task { await loadQuality() }
        if isGuest {
            loadText = "Connexion à la partie…"
        } else {
            Task { await watchStage() }
            Task {
                if let i = await get("info", Info.self), i.vm == true { vmIdleMin = i.vm_idle_min ?? 10 }
            }
        }
        pollTask = Task { [weak self] in
            while !Task.isCancelled {
                await self?.poll()
                try? await Task.sleep(for: .seconds(2))
            }
        }
    }

    func stop() { pollTask?.cancel(); pollTask = nil }

    private func poll() async {
        if !isGuest, let s = await get("spectate", Spectate.self) {
            spectate = s
            let pending = (s.requests ?? []).filter { !answered.contains($0.id.value) }
            if let cur = request, !pending.contains(cur) { request = nil }   // demande expirée
            if request == nil { request = pending.first }
        }
        if let c = await get("chat?since=\(chatSince)", Chat.self) {
            chatMe = c.me
            if (c.open ?? false) != chatOpen {
                chatOpen = c.open ?? false
                if !chatOpen { messages = []; chatSince = 0 }
            }
            if !c.messages.isEmpty {
                let fresh = chatSince > 0
                messages = Array((messages + c.messages).suffix(30))
                chatSince = c.messages.last!.id
                if fresh, let m = c.messages.last(where: { $0.kind != "sys" && $0.who != c.me }) {
                    show("💬 \(m.who ?? "?") : \(m.kind == "voice" ? "🎤 message vocal" : (m.text ?? ""))")
                }
            }
        }
    }

    // MARK: Qualité d'image

    func loadQuality() async {
        guard let q = await get("quality", Quality.self) else { return }
        quality = q
        let d = UserDefaults.standard
        wantedRes = q.fixed_resolution == true ? q.current : (d.string(forKey: "resolution") ?? q.defaults?.resolution)
        wantedFps = q.fixed_resolution == true ? q.current_framerate : (d.object(forKey: "fps") as? Int ?? q.defaults?.framerate)
        wantedBitrate = (q.adaptive ?? false) ? 0 : (d.object(forKey: "bitrate") as? Int ?? q.defaults?.bitrate)
    }

    func resLabel(_ v: String?) -> String {
        guard let v else { return "—" }
        return quality?.resolutions.first { $0.value == v }?.label ?? v
    }
    static func fpsLabel(_ f: Int?) -> String { f == nil ? "—" : (f == 0 ? "Illimité" : "\(f!) images/s") }
    static func brLabel(_ b: Int?) -> String { b == nil ? "—" : (b == 0 ? "Auto" : "\(b! / 1000) Mb/s") }

    private func next<T: Equatable>(_ list: [T], after cur: T?) -> T? {
        guard !list.isEmpty else { return nil }
        guard let cur, let i = list.firstIndex(of: cur) else { return list.first }
        return list[(i + 1) % list.count]
    }

    func cycleResolution() {
        guard let q = quality, let r = next(q.resolutions.map(\.value), after: wantedRes) else { return }
        wantedRes = r
        UserDefaults.standard.set(r, forKey: "resolution")
        if q.fixed_resolution == true {
            Task { await post("quality", json: ["resolution": r]) }
            if r != q.current { show("🖥 \(resLabel(r)) : appliquée au prochain lancement du jeu") }
        } else {
            send("_arg_resize,true,\(r)")
            DispatchQueue.main.asyncAfter(deadline: .now() + 1.5) { [send] in send("_arg_resize,false,\(r)") }
        }
    }

    func cycleFps() {
        guard let q = quality, let f = next(q.framerates, after: wantedFps) else { return }
        wantedFps = f
        UserDefaults.standard.set(f, forKey: "fps")
        if q.fixed_resolution == true {
            Task { await post("quality", json: ["framerate": f, "adaptive": wantedBitrate == 0]) }
            show("🎞 \(Self.fpsLabel(f)) : l'image revient dans un instant…")
        } else {
            send("_arg_fps,\(f)")
        }
    }

    func cycleBitrate() {
        guard let q = quality else { return }
        let list = (q.adaptive_available == true ? [0] : []) + q.bitrates
        guard let b = next(list, after: wantedBitrate) else { return }
        let wasAuto = wantedBitrate == 0
        wantedBitrate = b
        UserDefaults.standard.set(b, forKey: "bitrate")
        if b != 0 { send("vb,\(b)") }
        if q.fixed_resolution == true, (b == 0) != wasAuto {
            Task { await post("quality", json: ["framerate": wantedFps ?? 60, "adaptive": b == 0]) }
            show("📶 Débit \(b == 0 ? "Auto" : "fixe") : appliqué au prochain lancement du jeu")
        }
    }

    // MARK: Salon

    static let modes = ["ask", "always", "never"]
    static func modeLabel(_ m: String?) -> String {
        switch m {
        case "always": return "Tout le monde, sans demander"
        case "never": return "Personne"
        default: return "On me demande"
        }
    }

    private func specPost(_ body: [String: Any], _ msg: String?) {
        Task {
            if let d = await post("spectate", json: body), let s = try? JSONDecoder().decode(Spectate.self, from: d) {
                spectate = s
                if let msg { show(msg) }
            } else {
                show("Impossible de changer ce réglage")
            }
        }
    }

    func cycleSpectateMode() {
        let cur = spectate?.mode ?? "ask"
        let n = Self.modes[((Self.modes.firstIndex(of: cur) ?? 0) + 1) % Self.modes.count]
        specPost(["mode": n], ["ask": "👀 On te demandera avant que quelqu'un regarde",
                               "always": "👀 Tout le monde peut regarder sans demander",
                               "never": "🔒 Personne ne peut regarder ta partie"][n])
    }
    func kick(_ name: String) { specPost(["kick": name], "\(name) a quitté le salon") }
    func stopSpectators() { specPost(["stop": true], "🚫 Les spectateurs ont été arrêtés") }

    func answer(_ accept: Bool) {
        guard let r = request else { return }
        answered.insert(r.id.value)
        request = nil
        let id: Any = Int(r.id.value) ?? r.id.value
        specPost(["answer": id, "accept": accept],
                 accept ? (r.wantsToPlay ? "🎮 \(r.name) rejoint la partie" : "👀 \(r.name) va regarder ta partie")
                        : "\(r.name) ne \(r.wantsToPlay ? "jouera" : "regardera") pas")
    }

    // MARK: Chat

    static let quick = ["👍", "😂", "🔥", "❤️", "😮", "👏", "💀", "🎉", "GG ! 🎉", "Bien joué ! 👏", "Merci ! 🙏",
                        "Regarde ça ! 👀", "Aide-moi ! 🆘", "Je reviens ⏳", "Trop fort 😎", "Bonne nuit 😴"]

    func say(_ text: String) {
        let t = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !t.isEmpty else { return }
        Task { _ = await post("chat", json: ["text": t]); await poll() }
    }

    // MARK: Partie

    func restartGame() {
        show("🔄 Redémarrage du jeu…")
        Task { await post("restart") }
    }

    /// Quitter : l'hôte arrête la partie, un invité quitte seulement le salon.
    /// `vmOff` : jeu dans la VM, l'éteindre tout de suite (sinon elle reste prête quelques minutes).
    func quit(vmOff: Bool = false) async {
        stop()
        await post(isGuest ? "leave" : (vmOff ? "quit?vm=off" : "quit"))
    }
}
