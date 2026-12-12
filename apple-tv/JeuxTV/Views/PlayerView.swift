import SwiftUI
import GameController
import LiveKitWebRTC

struct PlayerView: View {
    let streamURL: URL
    let title: String
    let game: Game?
    let isSetup: Bool
    let onExit: () -> Void

    @StateObject private var stream: StreamSession
    @State private var showMenu = false
    @State private var exiting = false
    @Environment(\.scenePhase) private var scenePhase
    @Namespace private var takenScope

    init(streamURL: URL, title: String, game: Game?, isSetup: Bool = false, onExit: @escaping () -> Void) {
        self.streamURL = streamURL
        self.title = title
        self.game = game
        self.isSetup = isSetup
        self.onExit = onExit
        _stream = StateObject(wrappedValue: StreamSession(streamURL: streamURL, settings: .current))
    }

    var body: some View {
        ZStack {
            // erreur affichée : la télécommande et la manette reviennent à l'interface (boutons cliquables)
            VideoSurface(stream: stream, menuOpen: showMenu || stream.fatalError != nil || stream.slotTaken) { showMenu = true }
                .ignoresSafeArea()

            PlayerLoadingLayer(stream: stream, control: stream.control, game: game, title: title)

            if stream.slotTaken && stream.fatalError == nil {
                VStack(alignment: .leading, spacing: 24) {
                    Text("Ta partie est ouverte sur un autre écran").font(.title2).bold()
                    Text("Elle s'affiche déjà ailleurs (un navigateur, une autre Apple TV…). Ferme-la là-bas : JellyGames prend le relais tout seul dans quelques secondes.")
                        .font(.callout).foregroundStyle(.secondary)
                    HStack(spacing: 16) { TVSpinner().frame(width: 30, height: 30); Text("En attente de l'autre écran…").foregroundStyle(.secondary) }
                    HStack(spacing: 24) {
                        Button("Réessayer") { stream.reconnect() }
                            .prefersDefaultFocus(true, in: takenScope)
                        Button("Retour") { leave(stop: false) }
                        Button("Arrêter la partie", role: .destructive) { leave(stop: true) }
                    }
                }
                .focusScope(takenScope)
                .frame(width: 900, alignment: .leading)
                .padding(50)
                .glassEffect(.regular, in: .rect(cornerRadius: 34))
            }

            if let f = stream.fatalError {
                VStack(spacing: 30) {
                    Text(f).font(.title3).foregroundStyle(.white).multilineTextAlignment(.center)
                    HStack(spacing: 24) {
                        Button("Réessayer") { stream.reconnect() }
                        Button("Retour à la bibliothèque") { leave(stop: false) }
                    }
                }
                .padding(60)
                .glassEffect(.regular, in: .rect(cornerRadius: 34))
            }

            MenuLayer(control: stream.control, showMenu: $showMenu) {
                GameMenuView(title: title, control: stream.control, gamepads: stream.gamepads,
                             onResume: { showMenu = false },
                             onBackToLibrary: { leave(stop: false) },
                             onQuit: { vmOff in leave(stop: true, vmOff: vmOff) })
            }
        }
        .onAppear {
            stream.gamepads.onMenu = { showMenu.toggle() }
            stream.start()
            #if DEBUG
            if ProcessInfo.processInfo.arguments.contains("-openMenu") {
                DispatchQueue.main.asyncAfter(deadline: .now() + 5) { showMenu = true }
            }
            #endif
        }
        .onChange(of: showMenu) { _, open in stream.gamepads.paused = open }
        .onChange(of: scenePhase) { old, phase in
            // retour dans l'app (après l'écran d'accueil…) : les connexions ont pu être coupées
            if phase == .active, old == .background, !exiting {
                Log.info("Retour dans l'app pendant la partie")
                stream.reconnect()
            }
        }
        .onDisappear { stream.stop() }
    }

    private func leave(stop: Bool, vmOff: Bool = false) {
        guard !exiting else { return }
        exiting = true
        Task {
            if stop { await stream.quit(vmOff: vmOff) } else { stream.stop() }
            onExit()
        }
    }
}

/// Vue vidéo Metal dans un GCEventViewController : pendant la partie, les boutons de la manette
/// (B, Menu…) vont au jeu et non à la navigation tvOS.
struct VideoSurface: UIViewControllerRepresentable {
    @ObservedObject var stream: StreamSession
    let menuOpen: Bool
    let onRemoteMenu: () -> Void

    func makeUIViewController(context: Context) -> PlayerViewController {
        let vc = PlayerViewController()
        vc.onRemoteMenu = onRemoteMenu
        return vc
    }

    func updateUIViewController(_ vc: PlayerViewController, context: Context) {
        vc.onRemoteMenu = onRemoteMenu
        vc.setTrack(stream.videoTrack)
        // Menu ouvert : on rend la main à tvOS pour naviguer dans le menu.
        vc.controllerUserInteractionEnabled = menuOpen
    }
}

final class PlayerViewController: GCEventViewController {
    private let videoView = SampleBufferVideoView()
    private weak var track: LKRTCVideoTrack?
    private var observers: [NSObjectProtocol] = []
    var onRemoteMenu: (() -> Void)?

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .black
        videoView.frame = view.bounds
        videoView.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        view.addSubview(videoView)
        controllerUserInteractionEnabled = false

        let nc = NotificationCenter.default
        observers.append(nc.addObserver(forName: .GCControllerDidConnect, object: nil, queue: .main) { [weak self] n in
            if let c = n.object as? GCController { self?.hookRemote(c) }
        })
        GCController.controllers().forEach(hookRemote)
    }

    deinit { observers.forEach(NotificationCenter.default.removeObserver) }

    /// Siri Remote : le bouton Menu / Retour ouvre le menu de l'app.
    private func hookRemote(_ c: GCController) {
        guard c.extendedGamepad == nil, let micro = c.microGamepad else { return }
        micro.buttonMenu.pressedChangedHandler = { [weak self] _, _, pressed in
            if pressed { self?.onRemoteMenu?() }
        }
        micro.buttonX.pressedChangedHandler = { [weak self] _, _, pressed in   // Lecture/Pause
            if pressed { self?.onRemoteMenu?() }
        }
    }

    func setTrack(_ t: LKRTCVideoTrack?) {
        guard t !== track else { return }
        track?.remove(videoView)
        track = t
        t?.add(videoView)
    }
}

/// Écran de chargement natif (logo du jeu) par-dessus la vidéo, jusqu'à ce que le jeu soit à l'écran.
struct PlayerLoadingLayer: View {
    @ObservedObject var stream: StreamSession
    @ObservedObject var control: SessionControl
    let game: Game?
    let title: String
    @State private var hidden = false

    private var ready: Bool {
        stream.connected && stream.videoTrack != nil && (control.loadDone || control.isGuest)
    }

    var body: some View {
        Group {
            if !hidden {
                LoadingScreen(game: game, title: title,
                              text: stream.connected ? control.loadText : "Connexion au stream…",
                              sub: stream.connected ? control.loadSub : "",
                              progress: stream.connected ? control.loadProgress : 30)
                    .transition(.opacity)
            }
        }
        .onChange(of: ready) { _, r in
            if r { withAnimation(.easeOut(duration: 0.5)) { hidden = true } }
        }
    }
}

/// Couche menu + bulles (chat, notifications) ; ouvre le menu tout seul quand un ami demande à rejoindre.
struct MenuLayer<Menu: View>: View {
    @ObservedObject var control: SessionControl
    @Binding var showMenu: Bool
    @ViewBuilder let menu: () -> Menu

    var body: some View {
        ZStack(alignment: .top) {
            if showMenu { menu() }
            if let t = control.toast {
                Text(t)
                    .font(.headline)
                    .padding(.horizontal, 30).padding(.vertical, 16)
                    .glassEffect(.regular, in: .capsule)
                    .padding(.top, 50)
                    .transition(.move(edge: .top).combined(with: .opacity))
            }
        }
        .animation(.easeOut(duration: 0.25), value: control.toast)
        .onChange(of: control.request) { _, r in if r != nil { showMenu = true } }
    }
}
