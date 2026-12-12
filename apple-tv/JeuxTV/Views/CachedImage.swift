import SwiftUI
import UIKit

/// Cache d'images partagé : chaque image est téléchargée une fois, réduite à la taille d'affichage
/// et décodée hors du fil principal, puis gardée en mémoire (et sur disque via URLCache).
/// Remplace AsyncImage, qui recharge tout à chaque affichage (lent pour le carrousel et les fonds).
actor ImageCache {
    static let shared = ImageCache()

    private let memory: NSCache<NSString, UIImage> = {
        let c = NSCache<NSString, UIImage>()
        c.totalCostLimit = 300 * 1024 * 1024
        return c
    }()
    private var running: [String: Task<UIImage?, Never>] = [:]
    private let session: URLSession = {
        let cfg = URLSessionConfiguration.default
        cfg.urlCache = URLCache(memoryCapacity: 32 << 20, diskCapacity: 512 << 20)
        cfg.requestCachePolicy = .returnCacheDataElseLoad
        return URLSession(configuration: cfg)
    }()

    nonisolated func cached(_ url: URL, maxPixel: CGFloat) -> UIImage? {
        memory.object(forKey: Self.key(url, maxPixel))
    }

    func image(_ url: URL, maxPixel: CGFloat) async -> UIImage? {
        let k = Self.key(url, maxPixel)
        if let img = memory.object(forKey: k) { return img }
        if let t = running[k as String] { return await t.value }
        let t = Task<UIImage?, Never> {
            guard let (data, resp) = try? await session.data(from: url),
                  (resp as? HTTPURLResponse).map({ (200..<300).contains($0.statusCode) }) ?? true,
                  let img = UIImage(data: data) else { return nil }
            // réduire à la taille utile (les fonds peuvent faire 4K) et décoder maintenant
            let scale = min(1, maxPixel / max(img.size.width * img.scale, img.size.height * img.scale))
            let target = CGSize(width: img.size.width * img.scale * scale, height: img.size.height * img.scale * scale)
            return await img.byPreparingThumbnail(ofSize: target) ?? img.preparingForDisplay() ?? img
        }
        running[k as String] = t
        let img = await t.value
        running[k as String] = nil
        if let img {
            memory.setObject(img, forKey: k, cost: Int(img.size.width * img.size.height * img.scale * img.scale * 4))
        }
        return img
    }

    /// Télécharge à l'avance (carrousel, fonds) pour que les transitions soient immédiates.
    nonisolated func prefetch(_ urls: [URL], maxPixel: CGFloat) {
        for u in urls { Task(priority: .utility) { _ = await self.image(u, maxPixel: maxPixel) } }
    }

    private static func key(_ url: URL, _ px: CGFloat) -> NSString { "\(Int(px))|\(url.absoluteString)" as NSString }
}

/// Image chargée par le cache. `maxPixel` : plus grand côté utile en pixels.
struct CachedImage<Placeholder: View>: View {
    let url: URL?
    var maxPixel: CGFloat = 1920
    var contentMode: ContentMode = .fill
    @ViewBuilder var placeholder: () -> Placeholder

    @State private var image: UIImage?

    var body: some View {
        Group {
            if let image {
                Image(uiImage: image).resizable().aspectRatio(contentMode: contentMode)
            } else {
                placeholder()
            }
        }
        .task(id: url) {
            guard let url else { image = nil; return }
            if let hit = ImageCache.shared.cached(url, maxPixel: maxPixel) { image = hit; return }
            let img = await ImageCache.shared.image(url, maxPixel: maxPixel)
            withAnimation(.easeOut(duration: 0.2)) { image = img }
        }
    }
}

extension CachedImage where Placeholder == Color {
    init(url: URL?, maxPixel: CGFloat = 1920, contentMode: ContentMode = .fill) {
        self.init(url: url, maxPixel: maxPixel, contentMode: contentMode) { Color.clear }
    }
}
