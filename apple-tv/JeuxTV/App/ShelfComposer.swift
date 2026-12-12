import UIKit

/// Style de bandeau « Grand fond + jaquette » : l'app dessine, pour chaque jeu, une image plein
/// écran (1920×1080) avec la grande image du jeu en fond et sa jaquette à droite. Le système
/// affiche le titre et les boutons en bas à gauche : la jaquette reste à droite pour ne pas les gêner.
/// Les images sont rangées dans le conteneur du groupe d'apps, lisible par l'extension.
enum ShelfComposer {
    static let size = CGSize(width: 1920, height: 1080)

    struct Job: Sendable {
        let id: String
        let background: URL?
        let poster: URL?
        /// Change quand une image du jeu change (numéros de version) : sinon on réutilise le fichier.
        let key: String
    }

    static var folder: URL? {
        guard let base = FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: TopShelfStore.groupID)
        else { return nil }
        let dir = base.appendingPathComponent("Shelf", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        return dir
    }

    /// Fabrique les images manquantes ; renvoie id du jeu → URL du fichier. Efface les anciennes.
    static func compose(_ jobs: [Job]) async -> [String: URL] {
        guard let dir = folder else { return [:] }
        var out: [String: URL] = [:]
        for j in jobs {
            let safeKey = j.key.unicodeScalars.filter { CharacterSet.alphanumerics.contains($0) }.map(String.init).joined()
            let file = dir.appendingPathComponent("\(j.id)-\(safeKey.prefix(40)).jpg")
            if FileManager.default.fileExists(atPath: file.path) { out[j.id] = file; continue }
            async let bg = load(j.background)
            async let poster = load(j.poster)
            guard let data = render(background: await bg, poster: await poster) else { continue }
            do { try data.write(to: file, options: .atomic); out[j.id] = file } catch {
                Log.error("Bandeau : écriture de l'image de \(j.id) impossible")
            }
        }
        // ménage : les images qui ne servent plus
        let keep = Set(out.values.map(\.lastPathComponent))
        for f in (try? FileManager.default.contentsOfDirectory(at: dir, includingPropertiesForKeys: nil)) ?? []
        where !keep.contains(f.lastPathComponent) {
            try? FileManager.default.removeItem(at: f)
        }
        return out
    }

    private static func load(_ url: URL?) async -> UIImage? {
        guard let url, let (data, resp) = try? await URLSession.shared.data(from: url),
              (resp as? HTTPURLResponse)?.statusCode == 200 else { return nil }
        return UIImage(data: data)
    }

    private static func render(background: UIImage?, poster: UIImage?) -> Data? {
        guard background != nil || poster != nil else { return nil }
        let fmt = UIGraphicsImageRendererFormat()
        fmt.scale = 1
        fmt.opaque = true
        let img = UIGraphicsImageRenderer(size: size, format: fmt).image { ctx in
            let cg = ctx.cgContext
            UIColor.black.setFill()
            cg.fill(CGRect(origin: .zero, size: size))

            // fond : l'image du jeu en plein écran (remplissage), sinon la jaquette floue agrandie
            if let bg = background ?? poster {
                draw(bg, filling: CGRect(origin: .zero, size: size))
            }
            // assombrir en bas à gauche (titre et boutons du système) et un peu partout
            let space = CGColorSpaceCreateDeviceRGB()
            let left = CGGradient(colorsSpace: space, colors: [UIColor(white: 0, alpha: 0.65).cgColor,
                                                              UIColor(white: 0, alpha: 0.0).cgColor] as CFArray,
                                  locations: [0, 1])!
            cg.drawLinearGradient(left, start: CGPoint(x: 0, y: size.height), end: CGPoint(x: size.width * 0.7, y: size.height * 0.3), options: [])
            UIColor(white: 0, alpha: 0.12).setFill()
            cg.fill(CGRect(origin: .zero, size: size))

            // la jaquette à droite, coins arrondis et ombre
            if let p = poster {
                let maxW: CGFloat = 470, maxH: CGFloat = 700
                let r = p.size.width / max(1, p.size.height)
                var w = maxW, h = maxW / r
                if h > maxH { h = maxH; w = maxH * r }
                let rect = CGRect(x: size.width - 170 - w, y: (size.height - h) / 2 - 30, width: w, height: h)
                let path = UIBezierPath(roundedRect: rect, cornerRadius: 22)
                cg.saveGState()
                cg.setShadow(offset: CGSize(width: 0, height: 24), blur: 60, color: UIColor(white: 0, alpha: 0.7).cgColor)
                UIColor.black.setFill()
                path.fill()
                cg.restoreGState()
                cg.saveGState()
                path.addClip()
                p.draw(in: rect)
                cg.restoreGState()
                UIColor(white: 1, alpha: 0.25).setStroke()
                path.lineWidth = 2
                path.stroke()
            }
        }
        return img.jpegData(compressionQuality: 0.85)
    }

    /// Dessine en remplissant le cadre (rogne ce qui dépasse), comme scaledToFill.
    private static func draw(_ image: UIImage, filling rect: CGRect) {
        let s = max(rect.width / image.size.width, rect.height / image.size.height)
        let w = image.size.width * s, h = image.size.height * s
        image.draw(in: CGRect(x: rect.midX - w / 2, y: rect.midY - h / 2, width: w, height: h))
    }
}
