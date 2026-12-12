// Génère l'icône tvOS de JellyGames (calques Fond + Manette) et les images Top Shelf,
// d'après logo.png : dégradé violet → bleu, manette blanche.
// Usage : swift scripts/make-icon.swift <dossier .brandassets>
import AppKit

let out = URL(fileURLWithPath: CommandLine.arguments[1])
let violet = NSColor(srgbRed: 0.62, green: 0.38, blue: 0.86, alpha: 1)
let blue = NSColor(srgbRed: 0.33, green: 0.47, blue: 0.93, alpha: 1)
let cyan = NSColor(srgbRed: 0.05, green: 0.66, blue: 0.88, alpha: 1)

func png(_ w: Int, _ h: Int, _ draw: (CGRect) -> Void) -> Data {
    let rep = NSBitmapImageRep(bitmapDataPlanes: nil, pixelsWide: w, pixelsHigh: h, bitsPerSample: 8,
                               samplesPerPixel: 4, hasAlpha: true, isPlanar: false,
                               colorSpaceName: .deviceRGB, bytesPerRow: 0, bitsPerPixel: 0)!
    NSGraphicsContext.saveGraphicsState()
    NSGraphicsContext.current = NSGraphicsContext(bitmapImageRep: rep)
    draw(CGRect(x: 0, y: 0, width: w, height: h))
    NSGraphicsContext.restoreGraphicsState()
    return rep.representation(using: .png, properties: [:])!
}

func gradient(_ r: CGRect) {
    NSGradient(colors: [violet, blue, cyan])!.draw(in: r, angle: -32)
}

/// La manette blanche (symbole SF « gamecontroller.fill »), centrée, à `scale` de la hauteur.
func controller(_ r: CGRect, scale: CGFloat, center: CGPoint? = nil) {
    let cfg = NSImage.SymbolConfiguration(pointSize: r.height * scale, weight: .regular)
    guard let sym = NSImage(systemSymbolName: "gamecontroller.fill", accessibilityDescription: nil)?
        .withSymbolConfiguration(cfg) else { fatalError("symbole introuvable") }
    let s = sym.size
    let c = center ?? CGPoint(x: r.midX, y: r.midY)
    let rect = CGRect(x: c.x - s.width / 2, y: c.y - s.height / 2, width: s.width, height: s.height)
    // teinte blanche + légère ombre
    let tinted = NSImage(size: s, flipped: false) { b in
        sym.draw(in: b)
        NSColor.white.set()
        b.fill(using: .sourceAtop)
        return true
    }
    NSGraphicsContext.current?.saveGraphicsState()
    let sh = NSShadow()
    sh.shadowColor = NSColor.black.withAlphaComponent(0.25)
    sh.shadowBlurRadius = r.height * 0.03
    sh.shadowOffset = NSSize(width: 0, height: -r.height * 0.012)
    sh.set()
    tinted.draw(in: rect)
    NSGraphicsContext.current?.restoreGraphicsState()
}

func write(_ data: Data, _ path: String) {
    let u = out.appendingPathComponent(path)
    try! FileManager.default.createDirectory(at: u.deletingLastPathComponent(), withIntermediateDirectories: true)
    try! data.write(to: u)
}

func json(_ obj: Any, _ path: String) {
    write(try! JSONSerialization.data(withJSONObject: obj, options: [.prettyPrinted, .sortedKeys]), path)
}

let info = ["author": "xcode", "version": 1] as [String: Any]

// Calques d'icône : (dossier, taille 1x, échelles)
func imagestack(_ name: String, _ w: Int, _ h: Int, scales: [Int]) {
    json(["layers": [["filename": "Front.imagestacklayer"], ["filename": "Back.imagestacklayer"]], "info": info],
         "\(name).imagestack/Contents.json")
    for layer in ["Front", "Back"] {
        json(["info": info], "\(name).imagestack/\(layer).imagestacklayer/Contents.json")
        var images: [[String: String]] = []
        for sc in scales {
            let file = "\(layer.lowercased())\(sc > 1 ? "@\(sc)x" : "").png"
            images.append(["filename": file, "idiom": "tv", "scale": "\(sc)x"])
            let data = png(w * sc, h * sc) { r in
                if layer == "Back" { gradient(r) } else { controller(r, scale: 0.62) }
            }
            write(data, "\(name).imagestack/\(layer).imagestacklayer/Content.imageset/\(file)")
        }
        json(["images": images, "info": info], "\(name).imagestack/\(layer).imagestacklayer/Content.imageset/Contents.json")
    }
}

imagestack("App Icon", 400, 240, scales: [1, 2])
imagestack("App Icon - App Store", 1280, 768, scales: [1])

// Top Shelf : dégradé, manette et « JellyGames »
func topShelf(_ name: String, _ w: Int, _ h: Int) {
    var images: [[String: String]] = []
    for sc in [1, 2] {
        let file = "topshelf\(sc > 1 ? "@\(sc)x" : "").png"
        images.append(["filename": file, "idiom": "tv", "scale": "\(sc)x"])
        let data = png(w * sc, h * sc) { r in
            gradient(r)
            controller(r, scale: 0.42, center: CGPoint(x: r.midX - r.height * 0.62, y: r.midY))
            let font = NSFont.systemFont(ofSize: r.height * 0.17, weight: .bold)
            let text = NSAttributedString(string: "JellyGames", attributes: [.font: font, .foregroundColor: NSColor.white])
            let ts = text.size()
            text.draw(at: CGPoint(x: r.midX - r.height * 0.12, y: r.midY - ts.height / 2))
        }
        write(data, "\(name).imageset/\(file)")
    }
    json(["images": images, "info": info], "\(name).imageset/Contents.json")
}

topShelf("Top Shelf Image", 1920, 720)
topShelf("Top Shelf Image Wide", 2320, 720)

json(["assets": [
    ["filename": "App Icon - App Store.imagestack", "idiom": "tv", "role": "primary-app-icon", "size": "1280x768"],
    ["filename": "App Icon.imagestack", "idiom": "tv", "role": "primary-app-icon", "size": "400x240"],
    ["filename": "Top Shelf Image Wide.imageset", "idiom": "tv", "role": "top-shelf-image-wide", "size": "2320x720"],
    ["filename": "Top Shelf Image.imageset", "idiom": "tv", "role": "top-shelf-image", "size": "1920x720"],
], "info": info], "Contents.json")
print("Icône générée dans \(out.path)")
