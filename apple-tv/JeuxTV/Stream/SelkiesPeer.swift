import Foundation
import LiveKitWebRTC

/// Une connexion Selkies : un WebSocket de signalisation + une RTCPeerConnection.
/// Selkies en ouvre deux : peer 1 (vidéo + canal de données) et peer 3 (audio).
final class SelkiesPeer: NSObject {
    let peerId: Int
    private let signallingURL: URL
    private let iceServers: [LKRTCIceServer]
    private let factory: LKRTCPeerConnectionFactory
    private let resolution: String

    private var ws: URLSessionWebSocketTask?
    private var pc: LKRTCPeerConnection?
    private var closed = false
    private var retries = 0
    private var pendingRemoteICE: [LKRTCIceCandidate] = []
    private var remoteSet = false
    private var gotHello = false

    var onVideoTrack: ((LKRTCVideoTrack) -> Void)?
    var onDataChannel: ((LKRTCDataChannel) -> Void)?
    var onState: ((String) -> Void)?
    var onFailed: ((String) -> Void)?

    init(peerId: Int, signallingURL: URL, iceServers: [LKRTCIceServer],
         factory: LKRTCPeerConnectionFactory, resolution: String) {
        self.peerId = peerId
        self.signallingURL = signallingURL
        self.iceServers = iceServers
        self.factory = factory
        self.resolution = resolution
    }

    private func log(_ s: String) { Log.info("[peer \(peerId)] \(s)") }

    // MARK: Signalisation

    func connect() {
        guard !closed else { return }
        remoteSet = false
        gotHello = false
        pendingRemoteICE.removeAll()
        makePeerConnection()
        log("WebSocket \(signallingURL.absoluteString)")
        let task = URLSession.shared.webSocketTask(with: signallingURL)
        ws = task
        task.resume()
        let meta = try! JSONSerialization.data(withJSONObject: ["res": resolution, "scale": 1])
        send("HELLO \(peerId) \(meta.base64EncodedString())")
        receive()
    }

    private func send(_ text: String) {
        ws?.send(.string(text)) { [weak self] err in
            if let err { self?.log("envoi WS échoué : \(err.localizedDescription)") }
        }
    }

    private func receive() {
        ws?.receive { [weak self] result in
            guard let self, !self.closed else { return }
            switch result {
            case .failure(let err):
                let code = self.ws?.closeCode ?? .invalid
                let reason = self.ws?.closeReason.flatMap { String(data: $0, encoding: .utf8) } ?? ""
                self.log("WebSocket fermé (code \(code.rawValue) \(reason)) : \(err.localizedDescription)")
                // Selkies refuse un 2e écran sur la même place (« invalid peer uid ») : la connexion
                // s'ouvre puis se ferme proprement avant le HELLO (le relais remplace 1002 par 1000).
                if !self.gotHello && (code == .protocolError || code == .normalClosure || reason.contains("uid")) {
                    self.slotTaken()
                } else {
                    self.retry(reason: err.localizedDescription)
                }
            case .success(let msg):
                switch msg {
                case .string(let s): self.handle(s)
                case .data(let d): self.handle(String(data: d, encoding: .utf8) ?? "")
                @unknown default: break
                }
                self.receive()
            }
        }
    }

    /// La place de joueur est prise par un autre écran (navigateur, autre Apple TV…) :
    /// on le signale et on réessaie toutes les 5 s, pour prendre le relais dès qu'il se ferme.
    var onSlotTaken: (() -> Void)?
    var onRegistered: (() -> Void)?

    private func slotTaken() {
        guard !closed else { return }
        onSlotTaken?()
        pc?.close(); pc = nil
        failingSince = nil
        DispatchQueue.main.asyncAfter(deadline: .now() + 5) { [weak self] in self?.connect() }
    }

    /// Le serveur de stream d'une nouvelle session peut mettre un moment à écouter : on réessaie
    /// pendant 3 minutes (comme la page web), toutes les 2 à 5 s.
    private var failingSince: Date?

    private func retry(reason: String) {
        guard !closed else { return }
        retries += 1
        let since = failingSince ?? Date()
        failingSince = since
        if Date().timeIntervalSince(since) > 180 {
            onFailed?("Connexion au stream impossible (\(reason))")
            return
        }
        onState?(retries < 4 ? "Démarrage du stream…" : "Reconnexion au stream…")
        pc?.close(); pc = nil
        let delay = min(5.0, 1.5 + Double(retries) * 0.5)
        DispatchQueue.main.asyncAfter(deadline: .now() + delay) { [weak self] in self?.connect() }
    }

    private func handle(_ text: String) {
        if text == "HELLO" { gotHello = true; log("enregistré"); retries = 0; failingSince = nil; onRegistered?(); onState?("En attente du flux…"); return }
        if text.hasPrefix("ERROR") { log("erreur serveur : \(text)"); onState?(text); return }
        guard let data = text.data(using: .utf8),
              let obj = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else {
            log("message inconnu : \(text.prefix(120))"); return
        }
        if let sdp = obj["sdp"] as? [String: Any], let type = sdp["type"] as? String, let body = sdp["sdp"] as? String {
            guard type == "offer" else { log("SDP non-offre ignoré"); return }
            onOffer(body)
        } else if let ice = obj["ice"] as? [String: Any], let cand = ice["candidate"] as? String {
            let idx = (ice["sdpMLineIndex"] as? NSNumber)?.int32Value ?? 0
            let mid = ice["sdpMid"] as? String
            let c = LKRTCIceCandidate(sdp: cand, sdpMLineIndex: idx, sdpMid: mid)
            if remoteSet { pc?.add(c) { _ in } } else { pendingRemoteICE.append(c) }
        }
    }

    // MARK: WebRTC

    private func makePeerConnection() {
        let config = LKRTCConfiguration()
        config.iceServers = iceServers
        config.sdpSemantics = .unifiedPlan
        config.bundlePolicy = .maxBundle
        config.rtcpMuxPolicy = .require
        config.continualGatheringPolicy = .gatherContinually
        let constraints = LKRTCMediaConstraints(mandatoryConstraints: nil, optionalConstraints: nil)
        pc = factory.peerConnection(with: config, constraints: constraints, delegate: self)
    }

    private func onOffer(_ sdp: String) {
        guard let pc else { return }
        log("offre reçue")
        let offer = LKRTCSessionDescription(type: .offer, sdp: sdp)
        pc.setRemoteDescription(offer) { [weak self] err in
            guard let self else { return }
            if let err { self.log("setRemote : \(err.localizedDescription)"); return }
            self.remoteSet = true
            for c in self.pendingRemoteICE { pc.add(c) { _ in } }
            self.pendingRemoteICE.removeAll()
            let constraints = LKRTCMediaConstraints(mandatoryConstraints: nil, optionalConstraints: nil)
            pc.answer(for: constraints) { answer, err in
                guard let answer else { self.log("answer : \(err?.localizedDescription ?? "?")"); return }
                let munged = LKRTCSessionDescription(type: .answer, sdp: Self.mungeAnswer(answer.sdp))
                pc.setLocalDescription(munged) { err in
                    if let err { self.log("setLocal : \(err.localizedDescription)"); return }
                    let msg: [String: Any] = ["sdp": ["type": "answer", "sdp": munged.sdp]]
                    if let d = try? JSONSerialization.data(withJSONObject: msg) {
                        self.send(String(data: d, encoding: .utf8)!)
                        self.log("réponse envoyée")
                    }
                }
            }
        }
    }

    /// Mêmes retouches de SDP que le client web de Selkies (webrtc.js).
    static func mungeAnswer(_ sdp: String) -> String {
        var s = sdp
        if !s.contains("sps-pps-idr-in-keyframe=1"), s.contains("packetization-mode=") {
            if s.range(of: "sps-pps-idr-in-keyframe=\\d+", options: .regularExpression) != nil {
                s = s.replacingOccurrences(of: "sps-pps-idr-in-keyframe=\\d+", with: "sps-pps-idr-in-keyframe=1", options: .regularExpression)
            } else {
                s = s.replacingOccurrences(of: "packetization-mode=", with: "sps-pps-idr-in-keyframe=1;packetization-mode=")
            }
        }
        if !s.contains("multiopus"), s.contains("useinbandfec=") {
            if !s.contains("stereo=1") {
                if s.range(of: "stereo=\\d+", options: .regularExpression) != nil {
                    s = s.replacingOccurrences(of: "stereo=\\d+", with: "stereo=1", options: .regularExpression)
                } else {
                    s = s.replacingOccurrences(of: "useinbandfec=", with: "stereo=1;useinbandfec=")
                }
            }
            if !s.contains("minptime=10") {
                if s.range(of: "minptime=\\d+", options: .regularExpression) != nil {
                    s = s.replacingOccurrences(of: "minptime=\\d+", with: "minptime=10", options: .regularExpression)
                } else {
                    s = s.replacingOccurrences(of: "useinbandfec=", with: "minptime=10;useinbandfec=")
                }
            }
        }
        return s
    }

    // MARK: Statistiques (diagnostic)

    private var statsTimer: Timer?

    func startStats() {
        statsTimer?.invalidate()
        statsTimer = Timer.scheduledTimer(withTimeInterval: 3, repeats: true) { [weak self] _ in
            self?.logStats()
        }
    }

    private func logStats() {
        pc?.statistics { [weak self] report in
            guard let self else { return }
            let all = report.statistics
            for (_, s) in all where s.type == "candidate-pair" {
                let v = s.values
                guard (v["nominated"] as? NSNumber)?.boolValue == true, v["state"] as? String == "succeeded" else { continue }
                let rtt = ((v["currentRoundTripTime"] as? NSNumber)?.doubleValue ?? -1) * 1000
                func ctype(_ idKey: String) -> String {
                    guard let id = v[idKey] as? String, let c = all[id] else { return "?" }
                    return "\(c.values["candidateType"] as? String ?? "?") \(c.values["address"] as? String ?? c.values["ip"] as? String ?? "")"
                }
                self.log(String(format: "réseau : aller-retour %.0f ms, local %@ ⇄ serveur %@", rtt, ctype("localCandidateId"), ctype("remoteCandidateId")))
            }
            for (_, s) in all where s.type == "inbound-rtp" {
                let v = s.values
                let kind = v["kind"] as? String ?? "?"
                func n(_ k: String) -> String { (v[k] as? NSNumber)?.stringValue ?? "-" }
                if kind == "video" {
                    self.log("vidéo : reçues \(n("framesReceived")) décodées \(n("framesDecoded")) perdues \(n("framesDropped")) "
                             + "\(n("frameWidth"))x\(n("frameHeight")) \(n("framesPerSecond")) i/s, "
                             + "octets \(n("bytesReceived")), décodeur \(v["decoderImplementation"] as? String ?? "-"), "
                             + "PLI \(n("pliCount")) NACK \(n("nackCount"))")
                    let jb = (v["jitterBufferDelay"] as? NSNumber)?.doubleValue ?? 0
                    let jbn = (v["jitterBufferEmittedCount"] as? NSNumber)?.doubleValue ?? 0
                    let dec = (v["totalDecodeTime"] as? NSNumber)?.doubleValue ?? 0
                    let fd = (v["framesDecoded"] as? NSNumber)?.doubleValue ?? 0
                    self.log(String(format: "latence : tampon de gigue %.0f ms, décodage %.1f ms par image",
                                    jbn > 0 ? jb / jbn * 1000 : -1, fd > 0 ? dec / fd * 1000 : -1))
                } else {
                    self.log("audio : octets \(n("bytesReceived")), paquets \(n("packetsReceived"))")
                }
            }
        }
    }

    func close() {
        statsTimer?.invalidate(); statsTimer = nil
        closed = true
        ws?.cancel(with: .goingAway, reason: nil); ws = nil
        pc?.close(); pc = nil
    }
}

extension SelkiesPeer: LKRTCPeerConnectionDelegate {
    func peerConnection(_ pc: LKRTCPeerConnection, didChange stateChanged: LKRTCSignalingState) {}
    func peerConnection(_ pc: LKRTCPeerConnection, didAdd stream: LKRTCMediaStream) {
        if let v = stream.videoTracks.first { DispatchQueue.main.async { self.onVideoTrack?(v) } }
    }
    func peerConnection(_ pc: LKRTCPeerConnection, didRemove stream: LKRTCMediaStream) {}
    func peerConnectionShouldNegotiate(_ pc: LKRTCPeerConnection) {}
    func peerConnection(_ pc: LKRTCPeerConnection, didChange newState: LKRTCIceConnectionState) {
        log("ICE état \(newState.rawValue)")
        switch newState {
        case .connected, .completed:
            onState?("Connecté")
            DispatchQueue.main.async { self.startStats() }
        case .failed: retry(reason: "ICE en échec")
        case .disconnected: onState?("Connexion instable…")
        default: break
        }
    }
    func peerConnection(_ pc: LKRTCPeerConnection, didChange newState: LKRTCIceGatheringState) {}
    func peerConnection(_ pc: LKRTCPeerConnection, didGenerate candidate: LKRTCIceCandidate) {
        var ice: [String: Any] = ["candidate": candidate.sdp, "sdpMLineIndex": candidate.sdpMLineIndex]
        if let mid = candidate.sdpMid { ice["sdpMid"] = mid }
        if let d = try? JSONSerialization.data(withJSONObject: ["ice": ice]) {
            send(String(data: d, encoding: .utf8)!)
        }
    }
    func peerConnection(_ pc: LKRTCPeerConnection, didRemove candidates: [LKRTCIceCandidate]) {}
    func peerConnection(_ pc: LKRTCPeerConnection, didOpen dataChannel: LKRTCDataChannel) {
        log("canal de données « \(dataChannel.label) »")
        onDataChannel?(dataChannel)
    }
    func peerConnection(_ pc: LKRTCPeerConnection, didAdd rtpReceiver: LKRTCRtpReceiver, streams: [LKRTCMediaStream]) {
        if let v = rtpReceiver.track as? LKRTCVideoTrack {
            log("piste vidéo reçue")
            DispatchQueue.main.async { self.onVideoTrack?(v) }
        } else if rtpReceiver.track is LKRTCAudioTrack {
            log("piste audio reçue")
        }
    }
}
