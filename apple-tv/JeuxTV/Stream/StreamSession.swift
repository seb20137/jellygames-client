import Foundation
import LiveKitWebRTC
import AVFoundation
import UIKit

/// Orchestration d'une partie : TURN, deux connexions Selkies, canal de données, manettes.
@MainActor
final class StreamSession: NSObject, ObservableObject {
    @Published var status = "Connexion au stream…"
    @Published var videoTrack: LKRTCVideoTrack?
    @Published var connected = false
    @Published var fatalError: String?
    /// La partie est déjà affichée sur un autre écran (place de joueur prise).
    @Published var slotTaken = false

    let streamURL: URL          // https://hôte/s/<jeton>/   (éventuellement ?guest=N)
    let gamepads: GamepadBridge
    private(set) var control: SessionControl!
    private var video: SelkiesPeer?
    private var audio: SelkiesPeer?
    private var channel: LKRTCDataChannel?
    private let settings: StreamSettings

    private static let factory: LKRTCPeerConnectionFactory = {
        LKRTCInitializeSSL()
        let dec = LKRTCDefaultVideoDecoderFactory()
        let enc = LKRTCDefaultVideoEncoderFactory()
        // Moteur audio AVAudioEngine sans traitement de la voix : l'Apple TV n'a pas de micro,
        // on ne fait que de la lecture.
        return LKRTCPeerConnectionFactory(audioDeviceModuleType: .audioEngine,
                                          bypassVoiceProcessing: true,
                                          encoderFactory: enc,
                                          decoderFactory: dec,
                                          audioProcessingModule: nil)
    }()

    init(streamURL: URL, settings: StreamSettings) {
        self.streamURL = streamURL
        self.settings = settings
        let q = URLComponents(url: streamURL, resolvingAgainstBaseURL: false)?.queryItems ?? []
        let guest = q.first(where: { $0.name == "guest" })?.value.flatMap(Int.init)
        let spectator = q.first(where: { $0.name == "spectator" })?.value == "1"
        self.gamepads = GamepadBridge(nintendoLayout: settings.nintendoLayout, guestSlot: guest, spectator: spectator)
        super.init()
        control = SessionControl(prefix: prefix, isGuest: guest != nil || spectator) { [weak self] msg in self?.send(msg) }
    }

    /// Préfixe P = https://hôte/s/<jeton> (sans / final, sans paramètres).
    private var prefix: URL {
        var c = URLComponents(url: streamURL, resolvingAgainstBaseURL: false)!
        c.query = nil
        if c.path.hasSuffix("/") { c.path.removeLast() }
        return c.url!
    }

    private func sub(_ path: String) -> URL { prefix.appendingPathComponent(path) }

    private var signallingURL: URL {
        var c = URLComponents(url: sub("webrtc/signalling/"), resolvingAgainstBaseURL: false)!
        c.scheme = (c.scheme == "https") ? "wss" : "ws"
        if !c.path.hasSuffix("/") { c.path += "/" }
        return c.url!
    }

    func start() {
        control.start()
        Log.info("Stream : \(prefix.absoluteString)")
        configureAudioSession()
        Task {
            do {
                let ice = try await fetchIceServers()
                startPeers(ice: ice)
            } catch {
                Log.error("TURN : \(error)")
                status = "Configuration TURN indisponible, tentative en direct…"
                startPeers(ice: [LKRTCIceServer(urlStrings: ["stun:stun.l.google.com:19302"])])
            }
        }
    }

    private func configureAudioSession() {
        let s = LKRTCAudioSession.sharedInstance()
        s.lockForConfiguration()
        try? s.setCategory(.playback, with: [])
        try? s.setMode(.default)
        try? s.setActive(true)
        s.unlockForConfiguration()
    }

    private func fetchIceServers() async throws -> [LKRTCIceServer] {
        let (data, resp) = try await URLSession.shared.data(from: sub("turn"))
        guard (resp as? HTTPURLResponse)?.statusCode == 200,
              let obj = try JSONSerialization.jsonObject(with: data) as? [String: Any],
              let servers = obj["iceServers"] as? [[String: Any]] else {
            throw APIError(status: (resp as? HTTPURLResponse)?.statusCode ?? 0, text: "Réponse TURN invalide")
        }
        var out: [LKRTCIceServer] = []
        for s in servers {
            let urls: [String] = (s["urls"] as? [String]) ?? ((s["urls"] as? String).map { [$0] } ?? [])
            guard !urls.isEmpty else { continue }
            if let u = s["username"] as? String, let c = s["credential"] as? String {
                out.append(LKRTCIceServer(urlStrings: urls, username: u, credential: c))
            } else {
                out.append(LKRTCIceServer(urlStrings: urls))
            }
        }
        Log.info("TURN : \(out.count) serveur(s) ICE")
        return out
    }

    private var iceServers: [LKRTCIceServer] = []

    /// « Réessayer » ou retour dans l'app : nouvelles connexions vidéo et audio, même session.
    func reconnect() {
        Log.info("Reconnexion du stream")
        video?.close(); audio?.close()
        video = nil; audio = nil
        channel?.close(); channel = nil
        channelReady = false
        fatalError = nil
        connected = false
        status = "Reconnexion au stream…"
        if iceServers.isEmpty { start() } else { startPeers(ice: iceServers) }
    }

    private func startPeers(ice: [LKRTCIceServer]) {
        iceServers = ice
        let res = settings.resolution
        let v = SelkiesPeer(peerId: 1, signallingURL: signallingURL, iceServers: ice, factory: Self.factory, resolution: res)
        v.onVideoTrack = { [weak self] track in
            guard let self, self.videoTrack !== track else { return }
            self.videoTrack = track
        }
        v.onDataChannel = { [weak self] ch in
            DispatchQueue.main.async { self?.attach(channel: ch) }
        }
        v.onState = { [weak self] s in DispatchQueue.main.async {
            self?.status = s
            if s == "Connecté" { self?.connected = true }
        } }
        v.onFailed = { [weak self] s in DispatchQueue.main.async { self?.fatalError = s } }
        v.onSlotTaken = { [weak self] in DispatchQueue.main.async {
            if self?.slotTaken == false { Log.info("Place de joueur prise par un autre écran") }
            self?.slotTaken = true
        } }
        v.onRegistered = { [weak self] in DispatchQueue.main.async { self?.slotTaken = false } }

        let a = SelkiesPeer(peerId: 3, signallingURL: signallingURL, iceServers: ice, factory: Self.factory, resolution: res)
        a.onFailed = { msg in Log.error("audio : \(msg)") }

        video = v; audio = a
        v.connect()
        a.connect()
    }

    // MARK: Canal de données

    private func attach(channel ch: LKRTCDataChannel) {
        channel = ch
        ch.delegate = self
        if ch.readyState == .open { channelOpened() }
    }

    private var channelReady = false

    private func channelOpened() {
        guard !channelReady else { return }
        channelReady = true
        Log.info("Canal de données ouvert")
        let res = settings.resolution
        send("r,\(res)")
        send("s,1")
        if settings.fps > 0 { send("_arg_fps,\(settings.fps)") }
        if settings.bitrateKbps > 0 { send("vb,\(settings.bitrateKbps)") }
        gamepads.sender = { [weak self] msg in self?.send(msg) }
        gamepads.start()
        gamepads.reconnect()   // après une reconnexion : rebranche les manettes déjà attribuées
    }

    nonisolated func send(_ text: String) {
        Task { @MainActor in
            guard let ch = self.channel, ch.readyState == .open else { return }
            ch.sendData(LKRTCDataBuffer(data: Data(text.utf8), isBinary: false))
        }
    }

    private func onChannelMessage(_ text: String) {
        guard let data = text.data(using: .utf8),
              let obj = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let type = obj["type"] as? String else { return }
        switch type {
        case "ping": send("pong,\(Date().timeIntervalSince1970)")
        case "system":
            if let d = obj["data"] as? [String: Any], let action = d["action"] as? String {
                Log.info("système : \(action)")
            }
        default: break
        }
    }

    // MARK: Réglages en cours de partie

    func apply(fps: Int) { send("_arg_fps,\(fps)") }
    func apply(bitrateKbps: Int) { send("vb,\(bitrateKbps)") }
    func apply(resolution: String) {
        send("_arg_resize,true,\(resolution)")
        send("_arg_resize,false,\(resolution)")
    }

    // MARK: Fin

    /// Quitter : arrête la session côté serveur.
    func quit(vmOff: Bool = false) async {
        await control.quit(vmOff: vmOff)
        stop()
    }

    func stop() {
        control.stop()
        gamepads.stop()
        channel?.close(); channel = nil
        video?.close(); audio?.close()
        video = nil; audio = nil
        videoTrack = nil
        let s = LKRTCAudioSession.sharedInstance()
        s.lockForConfiguration(); try? s.setActive(false); s.unlockForConfiguration()
    }
}

extension StreamSession: LKRTCDataChannelDelegate {
    nonisolated func dataChannelDidChangeState(_ dataChannel: LKRTCDataChannel) {
        let state = dataChannel.readyState
        Task { @MainActor in
            if state == .open { self.channelOpened() }
            if state == .closed { Log.info("Canal de données fermé"); self.gamepads.stop() }
        }
    }
    nonisolated func dataChannel(_ dataChannel: LKRTCDataChannel, didReceiveMessageWith buffer: LKRTCDataBuffer) {
        guard !buffer.isBinary, let s = String(data: buffer.data, encoding: .utf8) else { return }
        Task { @MainActor in self.onChannelMessage(s) }
    }
}

struct StreamSettings {
    var resolution: String
    var fps: Int
    var bitrateKbps: Int
    var nintendoLayout: Bool

    static var current: StreamSettings {
        let d = UserDefaults.standard
        return StreamSettings(resolution: d.string(forKey: "resolution") ?? "1920x1080",
                              fps: d.object(forKey: "fps") as? Int ?? 60,
                              bitrateKbps: d.object(forKey: "bitrate") as? Int ?? 0,
                              nintendoLayout: d.bool(forKey: "nintendoLayout"))
    }
}
