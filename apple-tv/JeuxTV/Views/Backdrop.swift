import SwiftUI

/// Image de fond plein écran qui ne déborde jamais : sa taille vient de l'écran,
/// pas de l'image (une image en scaledToFill élargirait sinon toute la vue).
struct Backdrop: View {
    let url: URL?
    var opacity: Double = 1

    var body: some View {
        Color.black
            .overlay {
                if let url {
                    CachedImage(url: url, maxPixel: 1920) { Color.black }.opacity(opacity)
                }
            }
            .clipped()
            .ignoresSafeArea()
    }
}
