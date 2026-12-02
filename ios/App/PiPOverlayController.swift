import AVFoundation
import AVKit
import Combine
import CoreMedia
import CoreVideo
import UIKit

/// Cửa sổ nổi Picture-in-Picture (PiP) cho iOS — vẽ trực tiếp thẻ thống kê Obsidian & Royal Gold
/// đè lên màn hình Albion Online để theo dõi real-time khi chơi.
final class PiPOverlayController: NSObject, ObservableObject, AVPictureInPictureControllerDelegate, AVPictureInPictureSampleBufferPlaybackDelegate {

    @Published var isPiPActive: Bool = false

    private let displayLayer = AVSampleBufferDisplayLayer()
    private var pipController: AVPictureInPictureController?
    private var renderTimer: Timer?
    private var textProvider: (() -> (title: String, lines: [String]))?

    override init() {
        super.init()
        setupAudioSession()
        displayLayer.frame = CGRect(x: 0, y: 0, width: 480, height: 280)
        displayLayer.videoGravity = .resizeAspect

        if AVPictureInPictureController.isPictureInPictureSupported() {
            let source = AVPictureInPictureController.ContentSource(
                sampleBufferDisplayLayer: displayLayer,
                playbackDelegate: self
            )
            let controller = AVPictureInPictureController(contentSource: source)
            controller.delegate = self
            controller.canStartPictureInPictureAutomaticallyFromInline = true
            pipController = controller
        }
    }

    private func setupAudioSession() {
        try? AVAudioSession.sharedInstance().setCategory(.playback, options: [.mixWithOthers])
        try? AVAudioSession.sharedInstance().setActive(true)
    }

    func attach(to hostView: UIView) {
        if displayLayer.superlayer !== hostView.layer {
            displayLayer.removeFromSuperlayer()
            displayLayer.frame = hostView.bounds
            hostView.layer.addSublayer(displayLayer)
        }
    }

    func startPiP(provider: @escaping () -> (title: String, lines: [String])) {
        textProvider = provider
        renderFrameNow()
        renderTimer?.invalidate()
        renderTimer = Timer.scheduledTimer(withTimeInterval: 1.0, repeats: true) { [weak self] _ in
            self?.renderFrameNow()
        }
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.15) { [weak self] in
            self?.pipController?.startPictureInPicture()
        }
    }

    func stopPiP() {
        pipController?.stopPictureInPicture()
        renderTimer?.invalidate()
        renderTimer = nil
        isPiPActive = false
    }

    private func renderFrameNow() {
        let content = textProvider?() ?? ("JS ALBION SCAN", ["Đang chờ dữ liệu..."])
        guard let sampleBuffer = createSampleBuffer(title: content.0, lines: content.1) else { return }
        if displayLayer.status == .failed {
            displayLayer.flush()
        }
        displayLayer.enqueue(sampleBuffer)
    }

    private func createSampleBuffer(title: String, lines: [String]) -> CMSampleBuffer? {
        let width = 480
        let height = 280
        var pixelBuffer: CVPixelBuffer?
        let attrs: [CFString: Any] = [
            kCVPixelBufferCGImageCompatibilityKey: true,
            kCVPixelBufferCGBitmapContextCompatibilityKey: true
        ]
        guard CVPixelBufferCreate(kCFAllocatorDefault, width, height, kCVPixelFormatType_32BGRA, attrs as CFDictionary, &pixelBuffer) == kCVReturnSuccess,
              let pb = pixelBuffer else { return nil }

        CVPixelBufferLockBaseAddress(pb, [])
        if let ctx = CGContext(
            data: CVPixelBufferGetBaseAddress(pb),
            width: width,
            height: height,
            bitsPerComponent: 8,
            bytesPerRow: CVPixelBufferGetBytesPerRow(pb),
            space: CGColorSpaceCreateDeviceRGB(),
            bitmapInfo: CGImageAlphaInfo.premultipliedFirst.rawValue | CGBitmapInfo.byteOrder32Little.rawValue
        ) {
            UIGraphicsPushContext(ctx)
            ctx.translateBy(x: 0, y: CGFloat(height))
            ctx.scaleBy(x: 1, y: -1)

            // Nền Obsidian + viền Royal Gold
            UIColor(red: 0.035, green: 0.051, blue: 0.086, alpha: 1.0).setFill()
            UIRectFill(CGRect(x: 0, y: 0, width: width, height: height))

            let borderPath = UIBezierPath(roundedRect: CGRect(x: 4, y: 4, width: width - 8, height: height - 8), cornerRadius: 16)
            UIColor(red: 0.831, green: 0.686, blue: 0.216, alpha: 1.0).setStroke()
            borderPath.lineWidth = 2.5
            borderPath.stroke()

            let titleAttrs: [NSAttributedString.Key: Any] = [
                .font: UIFont.boldSystemFont(ofSize: 18),
                .foregroundColor: UIColor(red: 0.831, green: 0.686, blue: 0.216, alpha: 1.0)
            ]
            (title as NSString).draw(in: CGRect(x: 18, y: 14, width: width - 36, height: 26), withAttributes: titleAttrs)

            let bodyAttrs: [NSAttributedString.Key: Any] = [
                .font: UIFont.systemFont(ofSize: 15, weight: .medium),
                .foregroundColor: UIColor(red: 0.945, green: 0.961, blue: 0.976, alpha: 1.0)
            ]
            var y: CGFloat = 48
            for line in lines.prefix(9) {
                (line as NSString).draw(in: CGRect(x: CGFloat(18), y: y, width: CGFloat(width - 36), height: CGFloat(22)), withAttributes: bodyAttrs)
                y += 23
            }

            UIGraphicsPopContext()
        }
        CVPixelBufferUnlockBaseAddress(pb, [])

        var formatDesc: CMVideoFormatDescription?
        CMVideoFormatDescriptionCreateForImageBuffer(allocator: kCFAllocatorDefault, imageBuffer: pb, formatDescriptionOut: &formatDesc)
        guard let fd = formatDesc else { return nil }

        var timing = CMSampleTimingInfo(
            duration: CMTime(value: 1, timescale: 1),
            presentationTimeStamp: CMTime(seconds: CACurrentMediaTime(), preferredTimescale: 600),
            decodeTimeStamp: .invalid
        )
        var sampleBuffer: CMSampleBuffer?
        CMSampleBufferCreateReadyWithImageBuffer(allocator: kCFAllocatorDefault, imageBuffer: pb, formatDescription: fd, sampleTiming: &timing, sampleBufferOut: &sampleBuffer)
        return sampleBuffer
    }

    // MARK: - Delegates
    func pictureInPictureControllerDidStartPictureInPicture(_ pictureInPictureController: AVPictureInPictureController) {
        DispatchQueue.main.async { self.isPiPActive = true }
    }

    func pictureInPictureControllerDidStopPictureInPicture(_ pictureInPictureController: AVPictureInPictureController) {
        DispatchQueue.main.async { self.isPiPActive = false }
    }

    func pictureInPictureController(_ pictureInPictureController: AVPictureInPictureController, setPlaying playing: Bool) {}
    func pictureInPictureControllerTimeRangeForPlayback(_ pictureInPictureController: AVPictureInPictureController) -> CMTimeRange {
        CMTimeRange(start: .zero, duration: .positiveInfinity)
    }
    func pictureInPictureControllerIsPlaybackPaused(_ pictureInPictureController: AVPictureInPictureController) -> Bool { false }
    func pictureInPictureController(_ pictureInPictureController: AVPictureInPictureController, didTransitionToRenderSize newRenderSize: CMVideoDimensions) {}
    func pictureInPictureController(_ pictureInPictureController: AVPictureInPictureController, skipByInterval skipInterval: CMTime, completion completionHandler: @escaping () -> Void) {
        completionHandler()
    }
}
