import Foundation
import GameController

/// Traduit les manettes GameController en messages Selkies `js,...`
/// (ordre « standard » de l'API Gamepad du W3C : 17 boutons, 4 axes).
final class GamepadBridge {
    static let buttonCount = 17
    static let axisCount = 4

    var sender: ((String) -> Void)?
    /// Appelé quand le joueur demande le menu de l'app (Home, ou Select + Start maintenus).
    var onMenu: (() -> Void)?

    var nintendoLayout: Bool
    /// Menu ouvert : plus rien ne part au jeu (les boutons tenus sont relâchés).
    var paused = false { didSet { if paused && !oldValue { releaseAll() } } }
    private let guestSlot: Int?
    private let spectator: Bool
    private var guestActivated = false

    private struct PadState {
        var index: Int          // -1 tant que la manette n'a envoyé aucun appui
        var name: String
        var buttons = [Float](repeating: 0, count: GamepadBridge.buttonCount)
        var axes = [Float](repeating: 0, count: GamepadBridge.axisCount)
        var comboStart: Date?
    }
    private var pads: [ObjectIdentifier: PadState] = [:]
    private var observers: [NSObjectProtocol] = []
    private var running = false

    init(nintendoLayout: Bool, guestSlot: Int?, spectator: Bool) {
        self.nintendoLayout = nintendoLayout
        self.guestSlot = guestSlot
        self.spectator = spectator
    }

    func start() {
        guard !running else { return }
        running = true
        let nc = NotificationCenter.default
        observers.append(nc.addObserver(forName: .GCControllerDidConnect, object: nil, queue: .main) { [weak self] n in
            if let c = n.object as? GCController { self?.attach(c) }
        })
        observers.append(nc.addObserver(forName: .GCControllerDidDisconnect, object: nil, queue: .main) { [weak self] n in
            if let c = n.object as? GCController { self?.detach(c) }
        })
        GCController.controllers().forEach(attach)
        observers.append(nc.addObserver(forName: .GCKeyboardDidConnect, object: nil, queue: .main) { [weak self] n in
            if let k = n.object as? GCKeyboard { self?.attachKeyboard(k) }
        })
        if let k = GCKeyboard.coalesced { attachKeyboard(k) }
    }

    func stop() {
        guard running else { return }
        running = false
        observers.forEach(NotificationCenter.default.removeObserver)
        observers.removeAll()
        for c in GCController.controllers() { detach(c) }
        GCKeyboard.coalesced?.keyboardInput?.keyChangedHandler = nil
        pads.removeAll()
    }

    /// Manettes branchées au jeu : (nom, n° de joueur).
    var players: [(name: String, player: Int)] {
        pads.values.filter { $0.index >= 0 }.sorted { $0.index < $1.index }.map { ($0.name, $0.index + 1) }
    }
    var detectedNames: [String] { pads.values.map(\.name).sorted() }

    /// Relâche tout ce qui est tenu (ouverture du menu).
    private func releaseAll() {
        guard !spectator else { return }
        for (k, var st) in pads where st.index >= 0 {
            for i in 0..<Self.buttonCount where st.buttons[i] != 0 { sender?("js,b,\(st.index),\(i),0") }
            for i in 0..<Self.axisCount where st.axes[i] != 0 { sender?("js,a,\(st.index),\(i),0") }
            st.buttons = .init(repeating: 0, count: Self.buttonCount)
            st.axes = .init(repeating: 0, count: Self.axisCount)
            pads[k] = st
        }
        keyboardAxisKeys.removeAll()
    }

    /// « Reconnecter la manette au jeu » : débranche puis rebranche chaque manette côté serveur.
    func reconnect() {
        guard !spectator else { return }
        for st in pads.values where st.index >= 0 {
            sender?("js,d,\(st.index)")
            sender?("js,c,\(st.index),\(Data(st.name.utf8).base64EncodedString()),\(Self.axisCount),\(Self.buttonCount)")
        }
    }

    private func nextFreeIndex() -> Int {
        let used = Set(pads.values.map(\.index))
        return (0..<4).first { !used.contains($0) } ?? 0
    }

    private func attach(_ c: GCController) {
        guard let pad = c.extendedGamepad else { return } // la Siri Remote est gérée par la vue
        let key = ObjectIdentifier(c)
        guard pads[key] == nil else { return }
        let name = c.vendorName ?? c.productCategory
        pads[key] = PadState(index: -1, name: name)
        Log.info("Manette détectée : \(name) (branchée au premier appui)")
        // Le bouton Home de la manette est réservé à tvOS sur beaucoup de modèles :
        // on prend la main dessus quand le système le permet.
        pad.buttonHome?.preferredSystemGestureState = .disabled
        pad.valueChangedHandler = { [weak self] gp, _ in self?.update(key: key, pad: gp) }
    }

    private func detach(_ c: GCController) {
        let key = ObjectIdentifier(c)
        c.extendedGamepad?.valueChangedHandler = nil
        if let st = pads.removeValue(forKey: key), st.index >= 0, !spectator {
            sender?("js,d,\(st.index)")
        }
    }

    private var debugEvents = 0

    /// Branche la manette côté serveur au premier appui (numéro de joueur attribué à ce moment).
    private func plugIfNeeded(_ st: inout PadState) {
        guard st.index < 0 else { return }
        st.index = nextFreeIndex()
        Log.info("\(st.name) → joueur \(st.index + 1)")
        if !spectator {
            sender?("js,c,\(st.index),\(Data(st.name.utf8).base64EncodedString()),\(Self.axisCount),\(Self.buttonCount)")
        }
    }

    // MARK: Clavier comme manette (simulateur, clavier Bluetooth)
    // Touches physiques (mêmes positions en AZERTY) : ZQSD = stick gauche, flèches = croix,
    // Entrée/Espace/J = A, K/Retour arrière = B, U = X, I = Y, A = LB, E = RB, Tab = Start, Maj = Select.

    private var keyboardAxisKeys = Set<GCKeyCode>()

    private func attachKeyboard(_ kb: GCKeyboard) {
        guard let input = kb.keyboardInput else { return }
        let key = ObjectIdentifier(kb)
        guard pads[key] == nil else { return }
        pads[key] = PadState(index: -1, name: "Clavier")
        Log.info("Clavier détecté (branché au premier appui)")
        input.keyChangedHandler = { [weak self] _, _, code, pressed in
            self?.keyboard(key: key, code: code, pressed: pressed)
        }
    }

    private static let keyButtons: [GCKeyCode: Int] = [
        .returnOrEnter: 0, .spacebar: 0, .keyJ: 0,
        .keyK: 1, .deleteOrBackspace: 1,
        .keyU: 2, .keyI: 3,
        .keyQ: 4, .keyE: 5,          // AZERTY : A et E
        .tab: 9, .leftShift: 8,
        .upArrow: 12, .downArrow: 13, .leftArrow: 14, .rightArrow: 15,
    ]

    private func keyboard(key: ObjectIdentifier, code: GCKeyCode, pressed: Bool) {
        // Échap ou M : menu du stream.
        if pressed, code == .escape || code == .keyM {
            // menu ouvert : Échap est géré par tvOS (retour / fermeture du menu)
            if !paused { DispatchQueue.main.async { self.onMenu?() } }
            return
        }
        guard var st = pads[key], !spectator, !paused else { return }
        if pressed { plugIfNeeded(&st) }
        guard st.index >= 0 else { return }
        if let b = Self.keyButtons[code] {
            let v: Float = pressed ? 1 : 0
            if st.buttons[b] != v {
                st.buttons[b] = v
                sender?("js,b,\(st.index),\(b),\(Self.fmt(v))")
                if debugEvents < 40 { debugEvents += 1; Log.info("clavier → js,b,\(st.index),\(b),\(Self.fmt(v))") }
            }
        } else if [GCKeyCode.keyW, .keyA, .keyS, .keyD].contains(code) {   // AZERTY : Z Q S D
            if pressed { keyboardAxisKeys.insert(code) } else { keyboardAxisKeys.remove(code) }
            let x: Float = (keyboardAxisKeys.contains(.keyD) ? 1 : 0) - (keyboardAxisKeys.contains(.keyA) ? 1 : 0)
            let y: Float = (keyboardAxisKeys.contains(.keyS) ? 1 : 0) - (keyboardAxisKeys.contains(.keyW) ? 1 : 0)
            for (i, v) in [(0, x), (1, y)] where st.axes[i] != v {
                st.axes[i] = v
                sender?("js,a,\(st.index),\(i),\(Self.fmt(v))")
            }
        }
        pads[key] = st
    }

    private func update(key: ObjectIdentifier, pad p: GCExtendedGamepad) {
        if debugEvents < 15 { debugEvents += 1; Log.info("Manette : événement reçu (\(debugEvents))") }
        guard var st = pads[key] else { return }

        var b = [Float](repeating: 0, count: Self.buttonCount)
        b[0] = p.buttonA.value
        b[1] = p.buttonB.value
        b[2] = p.buttonX.value
        b[3] = p.buttonY.value
        if nintendoLayout { b.swapAt(0, 1); b.swapAt(2, 3) }
        b[4] = p.leftShoulder.value
        b[5] = p.rightShoulder.value
        b[6] = p.leftTrigger.value
        b[7] = p.rightTrigger.value
        b[8] = p.buttonOptions?.value ?? 0
        b[9] = p.buttonMenu.value
        b[10] = p.leftThumbstickButton?.value ?? 0
        b[11] = p.rightThumbstickButton?.value ?? 0
        b[12] = p.dpad.up.value
        b[13] = p.dpad.down.value
        b[14] = p.dpad.left.value
        b[15] = p.dpad.right.value
        let home = p.buttonHome?.value ?? 0
        b[16] = home
        // Les boutons numériques partent en 0/1, les gâchettes restent analogiques.
        for i in 0..<Self.buttonCount where i != 6 && i != 7 { b[i] = b[i] > 0.5 ? 1 : 0 }

        let a: [Float] = [p.leftThumbstick.xAxis.value, -p.leftThumbstick.yAxis.value,
                          p.rightThumbstick.xAxis.value, -p.rightThumbstick.yAxis.value]

        if st.index < 0 {
            guard b.contains(where: { $0 > 0 }) || a.contains(where: { abs($0) > 0.5 }) else { return }
            plugIfNeeded(&st)
        }

        // Menu de l'app : Home, ou Select + Start maintenus 1 s.
        let wantsMenu: Bool
        if home > 0.5 && st.buttons[16] < 0.5 {
            wantsMenu = true
        } else if b[8] > 0 && b[9] > 0 {
            if st.comboStart == nil { st.comboStart = Date() }
            wantsMenu = Date().timeIntervalSince(st.comboStart!) > 1
            if wantsMenu { st.comboStart = .distantFuture }
        } else {
            st.comboStart = nil
            wantsMenu = false
        }

        if paused {
            // menu ouvert : on garde l'état à zéro, rien ne part au jeu
            pads[key] = st
            if wantsMenu { DispatchQueue.main.async { self.onMenu?() } }
            return
        }
        if !spectator {
            for i in 0..<Self.buttonCount where b[i] != st.buttons[i] {
                if i == 16 {
                    // Home ne part au jeu qu'une fois, pour activer la manette d'un invité de salon.
                    guard guestSlot != nil, !guestActivated else { continue }
                }
                sender?("js,b,\(st.index),\(i),\(Self.fmt(b[i]))")
                if debugEvents < 40 { debugEvents += 1; Log.info("→ js,b,\(st.index),\(i),\(Self.fmt(b[i]))") }
                if guestSlot != nil, b[i] > 0 { guestActivated = true }
            }
            for i in 0..<Self.axisCount where abs(a[i] - st.axes[i]) > 0.004 {
                sender?("js,a,\(st.index),\(i),\(Self.fmt(a[i]))")
            }
        }
        st.buttons = b
        for i in 0..<Self.axisCount where abs(a[i] - st.axes[i]) > 0.004 { st.axes[i] = a[i] }
        pads[key] = st

        if wantsMenu { DispatchQueue.main.async { self.onMenu?() } }
    }

    private static func fmt(_ v: Float) -> String {
        if v == 0 { return "0" }
        if v == 1 { return "1" }
        return String(format: "%.4f", v)
    }
}
