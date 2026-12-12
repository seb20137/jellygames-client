import UIKit
import AVFoundation
import CoreMedia
import LiveKitWebRTC

/// Affichage vidéo par AVSampleBufferDisplayLayer : les images décodées par VideoToolbox
/// (CVPixelBuffer) sont affichées telles quelles, immédiatement, sans copie ni rendu Metal.
/// Latence minimale, et fonctionne aussi dans le simulateur.
final class SampleBufferVideoView: UIView, LKRTCVideoRenderer {
    override class var layerClass: AnyClass { AVSampleBufferDisplayLayer.self }
    private var displayLayer: AVSampleBufferDisplayLayer { layer as! AVSampleBufferDisplayLayer }

    private var format: CMVideoFormatDescription?
    private var formatW = 0, formatH = 0
    private(set) var framesShown = 0

    override init(frame: CGRect) {
        super.init(frame: frame)
        backgroundColor = .black
        displayLayer.videoGravity = .resizeAspect
    }
    required init?(coder: NSCoder) { fatalError() }

    func setSize(_ size: CGSize) {}

    func renderFrame(_ frame: LKRTCVideoFrame?) {
        guard let frame else { return }
        let pixelBuffer: CVPixelBuffer
        if let cv = frame.buffer as? LKRTCCVPixelBuffer {
            pixelBuffer = cv.pixelBuffer
        } else {
            // Décodeur logiciel (I420) : rare, on ne l'affiche pas pour l'instant.
            if framesShown == 0 { Log.error("Image vidéo non CVPixelBuffer : \(type(of: frame.buffer))") }
            return
        }

        let w = CVPixelBufferGetWidth(pixelBuffer), h = CVPixelBufferGetHeight(pixelBuffer)
        if format == nil || w != formatW || h != formatH
            || !CMVideoFormatDescriptionMatchesImageBuffer(format!, imageBuffer: pixelBuffer) {
            var f: CMVideoFormatDescription?
            CMVideoFormatDescriptionCreateForImageBuffer(allocator: nil, imageBuffer: pixelBuffer, formatDescriptionOut: &f)
            format = f; formatW = w; formatH = h
            Log.info("Affichage vidéo : \(w)x\(h)")
        }
        guard let format else { return }

        var timing = CMSampleTimingInfo(duration: .invalid,
                                        presentationTimeStamp: CMTime(value: frame.timeStampNs, timescale: 1_000_000_000),
                                        decodeTimeStamp: .invalid)
        var sample: CMSampleBuffer?
        CMSampleBufferCreateReadyWithImageBuffer(allocator: nil, imageBuffer: pixelBuffer,
                                                 formatDescription: format, sampleTiming: &timing,
                                                 sampleBufferOut: &sample)
        guard let sample else { return }
        if let atts = CMSampleBufferGetSampleAttachmentsArray(sample, createIfNecessary: true) as? [NSMutableDictionary],
           let first = atts.first {
            first[kCMSampleAttachmentKey_DisplayImmediately] = true
        }

        DispatchQueue.main.async { [weak self] in
            guard let self else { return }
            let renderer = self.displayLayer.sampleBufferRenderer
            if renderer.status == .failed {
                Log.error("Affichage vidéo en échec : \(renderer.error?.localizedDescription ?? "?"), réinitialisation")
                renderer.flush()
            }
            renderer.enqueue(sample)
            self.framesShown += 1
        }
    }
}
