import AVFoundation
import AVKit
import Combine
import CoreMedia
import CoreVideo
import UIKit

/// Cửa sổ nổi Picture-in-Picture (PiP) cho iOS — vẽ trực tiếp thẻ thống kê Obsidian & Royal Gold
/// đè lên màn hình Albion Online trên iPhone & iPad.
final class PiPOverlayController: NSObject, ObservableObject, AVPictureInPictureControllerDelegate, AVPictureInPictureSampleBufferPlaybackDelegate {

    @Published var isPiPActive: Bool = false
    @Published var pipStatusNote: String = ""

    var onSkipTab: ((Int) -> Void)?

    private let displayLayer = AVSampleBufferDisplayLayer()
    private var pipController: AVPictureInPictureController?
    private var renderTimer: Timer?
    private var textProvider: (() -> (String, [String], Int))?
    private let shortTabNames = ["DPS", "Farm", "Gath", "Flip", "Map", "Check"]
    private let iconLock = NSLock()
    private var iconCache: [String: UIImage] = [:]
    private var iconInFlight: Set<String> = []
    private lazy var iconSession: URLSession = {
        let cfg = URLSessionConfiguration.default
        cfg.httpMaximumConnectionsPerHost = 12
        cfg.requestCachePolicy = .returnCacheDataElseLoad
        cfg.urlCache = URLCache(memoryCapacity: 24 * 1024 * 1024, diskCapacity: 60 * 1024 * 1024, diskPath: "albion_icons_cache")
        cfg.timeoutIntervalForRequest = 4.0
        return URLSession(configuration: cfg)
    }()

    func prefetchIcons(for checks: [CheckEntrySnapshot]) {
        for c in checks.prefix(5) {
            for uid in c.equipmentUniqueNames { _ = getCachedIcon(uid, isSpell: false) }
            if let spells = c.activeSpellUniqueNames {
                for raw in spells {
                    let parts = raw.split(separator: "|", maxSplits: 1).map(String.init)
                    let spUid = parts.count == 2 ? parts[1] : raw
                    _ = getCachedIcon(spUid, isSpell: true)
                }
            }
        }
    }

    private func getCachedIcon(_ uniqueName: String, isSpell: Bool = false) -> UIImage? {
        guard !uniqueName.isEmpty else { return nil }
        let cacheKey = isSpell ? "SPELL_\(uniqueName)" : uniqueName
        iconLock.lock()
        if let img = iconCache[cacheKey] {
            iconLock.unlock()
            return img
        }
        let shouldFetch = !iconInFlight.contains(cacheKey)
        if shouldFetch { iconInFlight.insert(cacheKey) }
        iconLock.unlock()

        let urlStr = isSpell
            ? "https://render.albiononline.com/v1/spell/\(uniqueName).png?size=64"
            : "https://render.albiononline.com/v1/item/\(uniqueName).png?size=64"
        if shouldFetch, let url = URL(string: urlStr) {
            iconSession.dataTask(with: url) { [weak self] data, _, _ in
                guard let self = self else { return }
                let loaded = data.flatMap { UIImage(data: $0) }
                self.iconLock.lock()
                self.iconInFlight.remove(cacheKey)
                if let img = loaded {
                    if self.iconCache.count > 400 { self.iconCache.removeAll() }
                    self.iconCache[cacheKey] = img
                }
                self.iconLock.unlock()
                if loaded != nil {
                    DispatchQueue.main.async { self.renderFrameNow() }
                }
            }.resume()
        }
        return nil
    }

    override init() {
        super.init()
        setupAudioSession()
        displayLayer.frame = CGRect(x: 0, y: 0, width: 320, height: 180)
        displayLayer.videoGravity = .resizeAspect

        if AVPictureInPictureController.isPictureInPictureSupported() {
            let source = AVPictureInPictureController.ContentSource(
                sampleBufferDisplayLayer: displayLayer,
                playbackDelegate: self
            )
            let controller = AVPictureInPictureController(contentSource: source)
            controller.delegate = self
            controller.canStartPictureInPictureAutomaticallyFromInline = true
            controller.requiresLinearPlayback = false
            pipController = controller
        } else {
            pipStatusNote = "Thiết bị này không hỗ trợ Picture-in-Picture."
        }
    }

    private func setupAudioSession() {
        try? AVAudioSession.sharedInstance().setCategory(.playback, mode: .moviePlayback, options: [.mixWithOthers])
        try? AVAudioSession.sharedInstance().setActive(true)
    }

    func attach(to hostView: UIView, provider: @escaping () -> (String, [String], Int)) {
        textProvider = provider
        if displayLayer.superlayer !== hostView.layer {
            displayLayer.removeFromSuperlayer()
            hostView.layer.addSublayer(displayLayer)
        }
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        displayLayer.frame = hostView.bounds
        CATransaction.commit()

        if renderTimer == nil {
            renderFrameNow()
            renderTimer = Timer.scheduledTimer(withTimeInterval: 0.35, repeats: true) { [weak self] _ in
                self?.renderFrameNow()
            }
        }
    }

    func startPiP(provider: @escaping () -> (String, [String], Int)) {
        textProvider = provider
        setupAudioSession()
        pipStatusNote = ""
        renderFrameNow()

        guard let pip = pipController else {
            pipStatusNote = "Không khởi tạo được PiP. Hãy bật Cài đặt → Cài đặt chung → Hình trong hình."
            return
        }

        if pip.isPictureInPicturePossible {
            pip.startPictureInPicture()
        } else {
            // Đợi 0.35s cho AVSampleBufferDisplayLayer sẵn sàng rồi tự bật
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.35) { [weak self] in
                guard let self = self, let p = self.pipController else { return }
                self.renderFrameNow()
                if p.isPictureInPicturePossible {
                    p.startPictureInPicture()
                } else {
                    self.pipStatusNote = "Hãy bật 'Cài đặt → Cài đặt chung → Hình trong hình → Tự động bắt đầu' rồi bấm lại Bật PiP!"
                }
            }
        }
    }

    func stopPiP() {
        pipController?.stopPictureInPicture()
        isPiPActive = false
    }

    func renderFrameNow() {
        let content = textProvider?() ?? ("🟢 JS ALBION SCAN", ["Đang chờ dữ liệu từ PC..."], 0)
        guard let sampleBuffer = createSampleBuffer(title: content.0, lines: content.1, activeTab: content.2) else { return }
        if displayLayer.status == .failed {
            displayLayer.flush()
        }
        displayLayer.enqueue(sampleBuffer)
    }

    private func createSampleBuffer(title: String, lines: [String], activeTab: Int) -> CMSampleBuffer? {
        let width = 640
        let height = 440
        var pixelBuffer: CVPixelBuffer?
        let attrs: [CFString: Any] = [
            kCVPixelBufferCGImageCompatibilityKey: true,
            kCVPixelBufferCGBitmapContextCompatibilityKey: true,
            kCVPixelBufferIOSurfacePropertiesKey: [:] as CFDictionary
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

            let borderPath = UIBezierPath(roundedRect: CGRect(x: 4, y: 4, width: width - 8, height: height - 8), cornerRadius: 18)
            UIColor(red: 0.831, green: 0.686, blue: 0.216, alpha: 1.0).setStroke()
            borderPath.lineWidth = 3.0
            borderPath.stroke()

            let titleAttrs: [NSAttributedString.Key: Any] = [
                .font: UIFont.boldSystemFont(ofSize: 20),
                .foregroundColor: UIColor(red: 0.831, green: 0.686, blue: 0.216, alpha: 1.0)
            ]
            (title as NSString).draw(in: CGRect(x: CGFloat(18), y: CGFloat(14), width: CGFloat(width - 36), height: CGFloat(28)), withAttributes: titleAttrs)

            // Đường kẻ phân cách nhẹ
            UIColor(red: 0.141, green: 0.196, blue: 0.302, alpha: 1.0).setFill()
            UIRectFill(CGRect(x: 16, y: 44, width: width - 32, height: 1))

            let pStyle = NSMutableParagraphStyle()
            pStyle.lineBreakMode = .byWordWrapping
            pStyle.lineSpacing = 2

            let headerAttrs: [NSAttributedString.Key: Any] = [
                .font: UIFont.boldSystemFont(ofSize: 14.5),
                .foregroundColor: UIColor(red: 0.953, green: 0.843, blue: 0.490, alpha: 1.0),
                .paragraphStyle: pStyle
            ]
            let bodyAttrs: [NSAttributedString.Key: Any] = [
                .font: UIFont.systemFont(ofSize: 14, weight: .medium),
                .foregroundColor: UIColor(red: 0.945, green: 0.961, blue: 0.976, alpha: 1.0),
                .paragraphStyle: pStyle
            ]

            let maxY: CGFloat = CGFloat(height - 46)
            var y: CGFloat = 52
            let contentWidth = CGFloat(width - 36)

            for rawLine in lines {
                if y >= maxY - 14 { break }
                if rawLine.isEmpty {
                    y += 6
                    continue
                }
                if rawLine.hasPrefix("@@ICONS@@") || rawLine.hasPrefix("@@SPELLS@@") {
                    let isSpell = rawLine.hasPrefix("@@SPELLS@@")
                    let prefixLen = isSpell ? "@@SPELLS@@".count : "@@ICONS@@".count
                    let entries = rawLine.dropFirst(prefixLen).split(separator: ",").map(String.init)
                    let iconSz: CGFloat = isSpell ? 24 : 32
                    let gap: CGFloat = 4
                    var ix: CGFloat = 18
                    var prevTag = ""
                    for rawEntry in entries.prefix(14) {
                        var uid = rawEntry
                        if isSpell {
                            let parts = rawEntry.split(separator: "|", maxSplits: 1).map(String.init)
                            let tag = parts.count == 2 ? parts[0] : "⚡"
                            uid = parts.count == 2 ? parts[1] : rawEntry
                            if tag != prevTag {
                                if !prevTag.isEmpty { ix += 5 }
                                if ix + 20 > CGFloat(width - 18) { break }
                                (tag as NSString).draw(at: CGPoint(x: ix, y: y + 3), withAttributes: headerAttrs)
                                ix += 20
                                prevTag = tag
                            }
                        }
                        if ix + iconSz > CGFloat(width - 18) { break }
                        let rect = CGRect(x: ix, y: y, width: iconSz, height: iconSz)
                        let bg = UIBezierPath(roundedRect: rect, cornerRadius: 5)
                        UIColor(red: 0.086, green: 0.125, blue: 0.20, alpha: 1.0).setFill()
                        bg.fill()
                        if isSpell {
                            UIColor(red: 0.22, green: 0.74, blue: 0.97, alpha: 0.7).setStroke()
                            bg.lineWidth = 1.2
                            bg.stroke()
                        }
                        if let img = getCachedIcon(uid, isSpell: isSpell) {
                            img.draw(in: rect.insetBy(dx: 1, dy: 1))
                        }
                        ix += iconSz + gap
                    }
                    y += iconSz + 5
                    continue
                }
                let isSectionHeader = rawLine.hasPrefix("🛡️") || rawLine.hasPrefix("✨") || rawLine.hasPrefix("📋") || rawLine.hasPrefix("👥") || rawLine.hasPrefix("👤") || rawLine.hasPrefix("🎒 Tôi") || rawLine.hasPrefix("🟣 THÔNG TIN") || rawLine.hasPrefix("📅") || rawLine.hasPrefix("🔍") || rawLine.hasPrefix("🏰") || rawLine.hasPrefix("📜")
                let attrsToUse = isSectionHeader ? headerAttrs : bodyAttrs
                let ns = rawLine as NSString
                let measured = ns.boundingRect(
                    with: CGSize(width: contentWidth, height: maxY - y),
                    options: [.usesLineFragmentOrigin, .usesFontLeading],
                    attributes: attrsToUse,
                    context: nil
                )
                let drawH = min(ceil(measured.height) + 2, maxY - y)
                ns.draw(in: CGRect(x: CGFloat(18), y: y, width: contentWidth, height: drawH), withAttributes: attrsToUse)
                y += drawH + 3
            }

            // Thanh chỉ báo 7 tab ở đáy khung PiP (dùng ⏪ / ⏩ để chuyển tab ngay trong game)
            let tabY: CGFloat = CGFloat(height - 38)
            let tabW: CGFloat = CGFloat(width - 28) / CGFloat(shortTabNames.count)
            for (idx, name) in shortTabNames.enumerated() {
                let rect = CGRect(x: CGFloat(14) + CGFloat(idx) * tabW, y: tabY, width: tabW - 5, height: 26)
                let isSel = (idx == activeTab)
                let pill = UIBezierPath(roundedRect: rect, cornerRadius: 7)
                (isSel ? UIColor(red: 0.831, green: 0.686, blue: 0.216, alpha: 1.0) : UIColor(red: 0.086, green: 0.125, blue: 0.20, alpha: 1.0)).setFill()
                pill.fill()
                let tAttrs: [NSAttributedString.Key: Any] = [
                    .font: UIFont.boldSystemFont(ofSize: 13.5),
                    .foregroundColor: isSel ? UIColor(red: 0.035, green: 0.051, blue: 0.086, alpha: 1.0) : UIColor(red: 0.796, green: 0.835, blue: 0.882, alpha: 1.0)
                ]
                let ns = name as NSString
                let sz = ns.size(withAttributes: tAttrs)
                ns.draw(at: CGPoint(x: rect.midX - sz.width / 2, y: rect.midY - sz.height / 2), withAttributes: tAttrs)
            }

            UIGraphicsPopContext()
        }
        CVPixelBufferUnlockBaseAddress(pb, [])

        var formatDesc: CMVideoFormatDescription?
        CMVideoFormatDescriptionCreateForImageBuffer(allocator: kCFAllocatorDefault, imageBuffer: pb, formatDescriptionOut: &formatDesc)
        guard let fd = formatDesc else { return nil }

        var timing = CMSampleTimingInfo(
            duration: CMTime(value: 1, timescale: 1),
            presentationTimeStamp: .zero,
            decodeTimeStamp: .invalid
        )
        var sampleBuffer: CMSampleBuffer?
        CMSampleBufferCreateReadyWithImageBuffer(allocator: kCFAllocatorDefault, imageBuffer: pb, formatDescription: fd, sampleTiming: &timing, sampleBufferOut: &sampleBuffer)
        if let sb = sampleBuffer,
           let attachments = CMSampleBufferGetSampleAttachmentsArray(sb, createIfNecessary: true) {
            let dict = unsafeBitCast(CFArrayGetValueAtIndex(attachments, 0), to: CFMutableDictionary.self)
            CFDictionarySetValue(
                dict,
                Unmanaged.passUnretained(kCMSampleAttachmentKey_DisplayImmediately).toOpaque(),
                Unmanaged.passUnretained(kCFBooleanTrue).toOpaque()
            )
        }
        return sampleBuffer
    }

    // MARK: - Delegates
    func pictureInPictureControllerDidStartPictureInPicture(_ pictureInPictureController: AVPictureInPictureController) {
        DispatchQueue.main.async {
            self.isPiPActive = true
            self.pipStatusNote = ""
        }
    }

    func pictureInPictureControllerDidStopPictureInPicture(_ pictureInPictureController: AVPictureInPictureController) {
        DispatchQueue.main.async { self.isPiPActive = false }
    }

    func pictureInPictureController(_ pictureInPictureController: AVPictureInPictureController, failedToStartPictureInPictureWithError error: Error) {
        DispatchQueue.main.async {
            self.isPiPActive = false
            self.pipStatusNote = "Lỗi bật PiP: \(error.localizedDescription)"
        }
    }

    func pictureInPictureController(_ pictureInPictureController: AVPictureInPictureController, setPlaying playing: Bool) {}
    func pictureInPictureControllerTimeRangeForPlayback(_ pictureInPictureController: AVPictureInPictureController) -> CMTimeRange {
        CMTimeRange(start: .zero, duration: CMTime(seconds: 3600, preferredTimescale: 600))
    }
    func pictureInPictureControllerIsPlaybackPaused(_ pictureInPictureController: AVPictureInPictureController) -> Bool { false }
    func pictureInPictureController(_ pictureInPictureController: AVPictureInPictureController, didTransitionToRenderSize newRenderSize: CMVideoDimensions) {}
    func pictureInPictureController(_ pictureInPictureController: AVPictureInPictureController, skipByInterval skipInterval: CMTime, completion completionHandler: @escaping () -> Void) {
        let delta = skipInterval.seconds >= 0 ? 1 : -1
        DispatchQueue.main.async {
            self.onSkipTab?(delta)
            self.renderFrameNow()
            completionHandler()
        }
    }
}
