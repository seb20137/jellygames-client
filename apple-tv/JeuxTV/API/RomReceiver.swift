import Foundation
import Network

/// Petit serveur web sur l'Apple TV pour recevoir des ROM depuis un téléphone ou un ordinateur
/// (l'Apple TV n'a pas de fichiers) : la page est à http://<ip de l'Apple TV>:<port>/<code>/.
/// Chaque fichier reçu est envoyé au serveur Jellyfin (Games/Me/Upload), puis effacé.
/// Le code aléatoire de l'adresse protège la page ; le serveur ne tourne que pendant l'écran d'import.
@MainActor
final class RomReceiver: ObservableObject {
    struct Item: Identifiable {
        let id = UUID()
        let name: String
        var state: String
        var progress: Double?       // 0…1
        var done = false
        var failed = false
    }

    @Published var address: String?
    @Published var items: [Item] = []
    @Published var error: String?

    private var listener: NWListener?
    private let code = String((0..<8).map { _ in "abcdefghjkmnpqrstuvwxyz23456789".randomElement()! })
    private let queue = DispatchQueue(label: "org.jellygames.tv.roms")
    private let client: JellyfinClient
    var onAdded: (() -> Void)?

    init(client: JellyfinClient) { self.client = client }

    func start() {
        guard listener == nil else { return }
        do {
            let l = try NWListener(using: .tcp, on: .any)
            l.newConnectionHandler = { [weak self] c in
                Task { @MainActor in self?.accept(c) }
            }
            l.stateUpdateHandler = { [weak self] st in
                Task { @MainActor in
                    guard let self else { return }
                    switch st {
                    case .ready:
                        if let port = l.port?.rawValue, let ip = Self.localIP() {
                            self.address = "http://\(ip):\(port)/\(self.code)/"
                            Log.info("Import de ROM : \(self.address!)")
                        } else {
                            self.error = "Adresse réseau de l'Apple TV introuvable."
                        }
                    case .failed(let e):
                        self.error = "Impossible d'ouvrir la page d'envoi : \(e.localizedDescription)"
                    default: break
                    }
                }
            }
            l.start(queue: queue)
            listener = l
        } catch {
            self.error = "Impossible d'ouvrir la page d'envoi : \(error.localizedDescription)"
        }
    }

    func stop() {
        listener?.cancel()
        listener = nil
        address = nil
    }

    // MARK: HTTP minimal

    private func accept(_ c: NWConnection) {
        c.start(queue: queue)
        Request.read(c) { [weak self] req in
            Task { @MainActor in self?.handle(req, on: c) }
        }
    }

    private func handle(_ req: Request?, on c: NWConnection) {
        guard let req else { c.cancel(); return }
        let parts = req.path.split(separator: "?", maxSplits: 1)
        let path = String(parts.first ?? "")
        let query = parts.count > 1 ? String(parts[1]) : ""
        guard path.hasPrefix("/\(code)") else { return Self.reply(c, 404, "text/plain", "Page introuvable") }
        let sub = path.dropFirst(code.count + 1)

        if req.method == "GET", sub.isEmpty || sub == "/" {
            return Self.reply(c, 200, "text/html; charset=utf-8", Self.page)
        }
        if req.method == "PUT", sub == "/upload" {
            let name = Self.param("name", in: query) ?? "jeu"
            return receive(req, name: name, on: c)
        }
        Self.reply(c, 404, "text/plain", "Page introuvable")
    }

    /// Reçoit le fichier dans un fichier temporaire, puis l'envoie au serveur Jellyfin.
    private func receive(_ req: Request, name: String, on c: NWConnection) {
        let safe = name.replacingOccurrences(of: "/", with: "_")
        let tmp = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString + "-" + safe)
        FileManager.default.createFile(atPath: tmp.path, contents: nil)
        guard let fh = try? FileHandle(forWritingTo: tmp) else {
            return Self.reply(c, 500, "application/json", #"{"ok":false,"message":"Stockage de l'Apple TV indisponible"}"#)
        }
        let total = req.contentLength
        let item = Item(name: safe, state: "Réception depuis ton téléphone…", progress: 0)
        items.insert(item, at: 0)
        let id = item.id

        req.readBody(c, into: fh, total: total, progress: { [weak self] got in
            Task { @MainActor in self?.mutate(id) { $0.progress = total > 0 ? Double(got) / Double(total) : nil } }
        }) { [weak self] ok in
            try? fh.close()
            Task { @MainActor in
                guard let self else { return }
                guard ok else {
                    self.mutate(id) { $0.state = "Envoi interrompu"; $0.failed = true; $0.progress = nil }
                    try? FileManager.default.removeItem(at: tmp)
                    c.cancel()
                    return
                }
                self.mutate(id) { $0.state = "Envoi au serveur…"; $0.progress = 0 }
                do {
                    let added = try await self.client.uploadRom(file: tmp, name: safe) { [weak self] p in
                        Task { @MainActor in self?.mutate(id) { $0.progress = p } }
                    }
                    self.mutate(id) { $0.state = "✔ Ajouté : \(added)"; $0.done = true; $0.progress = nil }
                    Self.reply(c, 200, "application/json", Self.json(ok: true, "Ajouté : \(added)"))
                    self.onAdded?()
                } catch {
                    let msg = error.localizedDescription
                    self.mutate(id) { $0.state = "✖ \(msg)"; $0.failed = true; $0.progress = nil }
                    Self.reply(c, 200, "application/json", Self.json(ok: false, msg))
                }
                try? FileManager.default.removeItem(at: tmp)
            }
        }
    }

    private func mutate(_ id: UUID, _ change: (inout Item) -> Void) {
        guard let i = items.firstIndex(where: { $0.id == id }) else { return }
        change(&items[i])
    }

    // MARK: Outils

    nonisolated static func reply(_ c: NWConnection, _ status: Int, _ type: String, _ body: String) {
        let data = Data(body.utf8)
        let reason = status == 200 ? "OK" : (status == 404 ? "Not Found" : "Error")
        let head = "HTTP/1.1 \(status) \(reason)\r\nContent-Type: \(type)\r\nContent-Length: \(data.count)\r\n"
            + "Cache-Control: no-store\r\nConnection: close\r\n\r\n"
        c.send(content: Data(head.utf8) + data, completion: .contentProcessed { _ in c.cancel() })
    }

    nonisolated static func json(ok: Bool, _ message: String) -> String {
        let obj: [String: Any] = ["ok": ok, "message": message]
        return String(data: try! JSONSerialization.data(withJSONObject: obj), encoding: .utf8)!
    }

    nonisolated static func param(_ key: String, in query: String) -> String? {
        for pair in query.split(separator: "&") {
            let kv = pair.split(separator: "=", maxSplits: 1)
            if kv.first == Substring(key), kv.count == 2 {
                return String(kv[1]).replacingOccurrences(of: "+", with: " ").removingPercentEncoding
            }
        }
        return nil
    }

    /// Adresse IPv4 de l'Apple TV sur le réseau local (Ethernet ou Wi-Fi).
    nonisolated static func localIP() -> String? {
        var ifaddr: UnsafeMutablePointer<ifaddrs>?
        guard getifaddrs(&ifaddr) == 0, let first = ifaddr else { return nil }
        defer { freeifaddrs(ifaddr) }
        var best: String?
        for p in sequence(first: first, next: { $0.pointee.ifa_next }) {
            let a = p.pointee
            guard let sa = a.ifa_addr, sa.pointee.sa_family == UInt8(AF_INET) else { continue }
            let name = String(cString: a.ifa_name)
            guard name.hasPrefix("en") else { continue }
            var host = [CChar](repeating: 0, count: Int(NI_MAXHOST))
            getnameinfo(sa, socklen_t(sa.pointee.sa_len), &host, socklen_t(host.count), nil, 0, NI_NUMERICHOST)
            let ip = String(cString: host)
            if name == "en0" { return ip }      // Ethernet d'abord
            if best == nil { best = ip }
        }
        return best
    }

    /// La page d'envoi, servie au téléphone.
    nonisolated static let page = """
    <!doctype html><html lang="fr"><head><meta charset="utf-8">
    <meta name="viewport" content="width=device-width,initial-scale=1">
    <title>JellyGames · Envoyer des ROM</title>
    <style>
      :root{color-scheme:dark}
      body{margin:0;font:16px/1.45 -apple-system,system-ui,sans-serif;color:#fff;
        background:radial-gradient(circle at 20% 0,#3b2a6e,#141320 60%,#000);min-height:100vh}
      main{max-width:560px;margin:0 auto;padding:32px 20px}
      h1{font-size:28px;margin:0 0 8px}
      p{color:#bbb;margin:0 0 22px}
      label.pick{display:block;text-align:center;padding:16px;border-radius:999px;background:#fff;color:#000;
        font-weight:600;cursor:pointer}
      input{display:none}
      .it{margin-top:16px;padding:14px 16px;border-radius:18px;background:rgba(255,255,255,.1);
        border:1px solid rgba(255,255,255,.18)}
      .n{font-weight:600;word-break:break-all}
      .s{color:#bbb;font-size:14px;margin-top:4px}
      .bar{height:6px;border-radius:9px;background:rgba(255,255,255,.2);margin-top:10px;overflow:hidden}
      .bar i{display:block;height:100%;width:0;background:#fff;transition:width .2s}
      .ok{color:#7ee787}.ko{color:#ff7b72}
    </style></head><body><main>
    <h1>🎮 Envoyer des ROM</h1>
    <p>Choisis un ou plusieurs fichiers : JellyGames reconnaît la console, l'installe si besoin et ajoute le jeu
    à la bibliothèque. Garde cette page ouverte pendant l'envoi.</p>
    <label class="pick">📂 Choisir mes ROM<input id="f" type="file" multiple></label>
    <div id="list"></div>
    </main><script>
    const list = document.getElementById('list');
    document.getElementById('f').addEventListener('change', async (e) => {
      for (const f of Array.from(e.target.files)) await send(f);
      e.target.value = '';
    });
    function send(f) {
      return new Promise((done) => {
        const el = document.createElement('div');
        el.className = 'it';
        el.innerHTML = '<div class="n"></div><div class="s">Envoi vers l\\'Apple TV…</div><div class="bar"><i></i></div>';
        el.querySelector('.n').textContent = f.name;
        list.prepend(el);
        const s = el.querySelector('.s'), bar = el.querySelector('.bar i');
        const x = new XMLHttpRequest();
        x.open('PUT', 'upload?name=' + encodeURIComponent(f.name));
        x.upload.onprogress = (ev) => {
          if (!ev.lengthComputable) return;
          const p = Math.round(ev.loaded / ev.total * 100);
          bar.style.width = p + '%';
          s.textContent = p < 100 ? 'Envoi vers l\\'Apple TV… ' + p + ' %' : 'L\\'Apple TV l\\'envoie au serveur…';
        };
        x.onload = () => {
          let r = {}; try { r = JSON.parse(x.responseText); } catch (e) {}
          el.querySelector('.bar').remove();
          s.className = 's ' + (r.ok ? 'ok' : 'ko');
          s.textContent = (r.ok ? '✔ ' : '✖ ') + (r.message || ('Erreur ' + x.status));
          done();
        };
        x.onerror = () => { s.className = 's ko'; s.textContent = '✖ Connexion à l\\'Apple TV perdue'; done(); };
        x.send(f);
      });
    }
    </script></body></html>
    """
}

/// Une requête HTTP lue sur une connexion : ligne de requête, en-têtes, début du corps.
struct Request: Sendable {
    let method: String
    let path: String
    let contentLength: Int64
    let leftover: Data

    /// Lit les en-têtes (jusqu'à 64 Ko).
    static func read(_ c: NWConnection, buffer: Data = Data(), done: @escaping @Sendable (Request?) -> Void) {
        c.receive(minimumIncompleteLength: 1, maximumLength: 65536) { data, _, end, err in
            var buf = buffer
            if let data { buf.append(data) }
            if let r = buf.range(of: Data("\r\n\r\n".utf8)) {
                let head = String(decoding: buf[..<r.lowerBound], as: UTF8.self)
                let lines = head.components(separatedBy: "\r\n")
                let first = lines.first?.split(separator: " ") ?? []
                guard first.count >= 2 else { return done(nil) }
                var len: Int64 = 0
                for l in lines.dropFirst() {
                    let kv = l.split(separator: ":", maxSplits: 1)
                    if kv.count == 2, kv[0].lowercased() == "content-length" {
                        len = Int64(kv[1].trimmingCharacters(in: .whitespaces)) ?? 0
                    }
                }
                done(Request(method: String(first[0]), path: String(first[1]), contentLength: len,
                             leftover: Data(buf[r.upperBound...])))
            } else if err != nil || end || buf.count > 65536 {
                done(nil)
            } else {
                read(c, buffer: buf, done: done)
            }
        }
    }

    /// Copie le corps (Content-Length octets) dans un fichier, morceau par morceau.
    func readBody(_ c: NWConnection, into fh: FileHandle, total: Int64,
                  progress: @escaping @Sendable (Int64) -> Void, done: @escaping @Sendable (Bool) -> Void) {
        final class Counter: @unchecked Sendable { var got: Int64 = 0 }   // n'est touché que sur la file de la connexion
        let n = Counter()
        n.got = Int64(leftover.count)
        if !leftover.isEmpty { fh.write(leftover) }
        @Sendable func next() {
            if n.got >= total { return done(true) }
            c.receive(minimumIncompleteLength: 1, maximumLength: 1 << 20) { data, _, end, err in
                if let data, !data.isEmpty {
                    fh.write(data)
                    n.got += Int64(data.count)
                    progress(n.got)
                }
                if n.got >= total { return done(true) }
                if err != nil || end { return done(false) }
                next()
            }
        }
        progress(n.got)
        next()
    }
}
