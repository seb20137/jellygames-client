import SwiftUI
import CoreImage.CIFilterBuiltins

/// « Importer des jeux rétro (ROM) » : un QR code ouvre, sur le téléphone, la page d'envoi servie
/// par l'Apple TV. L'avancement de chaque fichier s'affiche ici.
struct RomImportView: View {
    @EnvironmentObject var model: AppModel
    @StateObject private var receiver: RomReceiver

    init(client: JellyfinClient) {
        _receiver = StateObject(wrappedValue: RomReceiver(client: client))
    }

    var body: some View {
        HStack(alignment: .top, spacing: 80) {
            VStack(alignment: .leading, spacing: 24) {
                Text("Importer des jeux rétro").font(.system(size: 52, weight: .bold))
                Text("Scanne le code avec ton téléphone (ou ouvre l'adresse sur un ordinateur du même réseau), puis choisis tes ROM. JellyGames reconnaît la console, l'installe si besoin et ajoute le jeu à la bibliothèque.")
                    .font(.title3).foregroundStyle(.secondary)

                if let a = receiver.address {
                    Text(a).font(.system(.title3, design: .monospaced)).foregroundStyle(.white.opacity(0.85))
                }
                if let e = receiver.error { Text(e).foregroundStyle(.red) }

                VStack(alignment: .leading, spacing: 16) {
                    ForEach(receiver.items.prefix(6)) { it in
                        VStack(alignment: .leading, spacing: 8) {
                            Text(it.name).font(.headline).lineLimit(1)
                            Text(it.state).font(.callout)
                                .foregroundStyle(it.failed ? .red : (it.done ? .green : .secondary))
                            if let p = it.progress {
                                ProgressCapsule(value: p * 100).frame(width: 700, height: 6)
                            }
                        }
                        .padding(22)
                        .frame(width: 760, alignment: .leading)
                        .glassEffect(.regular, in: .rect(cornerRadius: 24))
                    }
                }
                .padding(.top, 10)

                Text("NES, Super Nintendo, N64, GameCube, Wii, Game Boy, DS, 3DS, PS1, PS2, PSP, Xbox, Dreamcast…")
                    .font(.callout).foregroundStyle(.white.opacity(0.45))
                // un élément sélectionnable, pour que la page réponde à la télécommande
                Button("Terminé") { dismiss() }.padding(.top, 10)
            }
            .frame(maxWidth: 900, alignment: .leading)

            VStack(spacing: 20) {
                if let a = receiver.address, let qr = Self.qr(a) {
                    Image(uiImage: qr).interpolation(.none).resizable().scaledToFit()
                        .frame(width: 420, height: 420)
                        .padding(26)
                        .background(.white, in: RoundedRectangle(cornerRadius: 30))
                } else {
                    TVSpinner().frame(width: 64, height: 64).frame(width: 472, height: 472)
                }
                Text("Garde cet écran ouvert pendant l'envoi.").font(.callout).foregroundStyle(.secondary)
            }
        }
        .padding(80)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .background(Color.black.ignoresSafeArea())
        .onAppear {
            receiver.onAdded = { Task { await model.refresh() } }
            receiver.start()
        }
        .onDisappear { receiver.stop() }
    }

    @Environment(\.dismiss) private var dismiss

    static func qr(_ text: String) -> UIImage? {
        let f = CIFilter.qrCodeGenerator()
        f.message = Data(text.utf8)
        f.correctionLevel = "M"
        guard let img = f.outputImage,
              let cg = CIContext().createCGImage(img, from: img.extent) else { return nil }
        return UIImage(cgImage: cg)
    }
}
