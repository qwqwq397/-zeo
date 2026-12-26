import AVFoundation
import CoreGraphics
import VideoToolbox

/// Decode only a few seconds of the selected local track, in presentation order.
/// The first and last available frames also cover very short clips.
final class Clip {
    private let reader: AVAssetReader
    private let output: AVAssetReaderTrackOutput
    private let start: Double
    private var pending: CMSampleBuffer?
    private var current: CGImage?
    let rotation: CGAffineTransform

    init(_ url: URL, offset: Double, length: Double) throws {
        let asset = AVURLAsset(url: url, options: [
            AVURLAssetReferenceRestrictionsKey: AVAssetReferenceRestrictions.forbidAll.rawValue
        ])
        guard let track = asset.tracks(withMediaType: .video).first,
              asset.duration.isNumeric, asset.duration.seconds > 0,
              track.naturalSize.width > 0, track.naturalSize.height > 0,
              track.naturalSize.width * track.naturalSize.height <= 4096 * 2304
        else { throw FilmError.asset }
        rotation = track.preferredTransform
        start = min(max(0, offset), max(0, asset.duration.seconds - length))
        reader = try AVAssetReader(asset: asset)
        reader.timeRange = CMTimeRange(
            start: CMTime(seconds: start, preferredTimescale: 600),
            duration: CMTime(seconds: length, preferredTimescale: 600))
        output = AVAssetReaderTrackOutput(track: track, outputSettings: [
            kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_32BGRA,
        ])
        output.alwaysCopiesSampleData = false
        guard reader.canAdd(output) else { throw FilmError.asset }
        reader.add(output)
        guard reader.startReading() else { throw FilmError.asset }
        pending = output.copyNextSampleBuffer()
    }

    func frame(_ seconds: Double) throws -> CGImage {
        var chosen: CMSampleBuffer?
        while let sample = pending {
            let time = CMSampleBufferGetPresentationTimeStamp(sample).seconds
            if (current != nil || chosen != nil) && time > start + seconds + 0.001 { break }
            chosen = sample
            pending = output.copyNextSampleBuffer()
        }
        if let sample = chosen, let pixels = CMSampleBufferGetImageBuffer(sample) {
            var bitmap: CGImage?
            guard VTCreateCGImageFromCVPixelBuffer(pixels, options: nil, imageOut: &bitmap) == noErr
            else { throw FilmError.asset }
            current = bitmap
        }
        guard let result = current, reader.status != .failed else { throw FilmError.asset }
        return result
    }

    deinit { reader.cancelReading() }
}

final class Encoder {
    private let writer: AVAssetWriter
    private let track: AVAssetWriterInput
    private let adaptor: AVAssetWriterInputPixelBufferAdaptor

    init(_ url: URL) throws {
        writer = try AVAssetWriter(outputURL: url, fileType: .mp4)
        writer.shouldOptimizeForNetworkUse = true
        track = AVAssetWriterInput(mediaType: .video, outputSettings: [
            AVVideoCodecKey: AVVideoCodecType.h264,
            AVVideoWidthKey: width,
            AVVideoHeightKey: height,
            AVVideoCompressionPropertiesKey: [
                AVVideoAverageBitRateKey: 4_000_000,
                AVVideoMaxKeyFrameIntervalKey: fps * 2,
                AVVideoExpectedSourceFrameRateKey: fps,
                AVVideoProfileLevelKey: AVVideoProfileLevelH264HighAutoLevel,
            ],
        ])
        adaptor = AVAssetWriterInputPixelBufferAdaptor(
            assetWriterInput: track, sourcePixelBufferAttributes: [
                kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_32BGRA,
                kCVPixelBufferWidthKey as String: width,
                kCVPixelBufferHeightKey as String: height,
                kCVPixelBufferCGImageCompatibilityKey as String: true,
                kCVPixelBufferCGBitmapContextCompatibilityKey as String: true,
            ])
        guard writer.canAdd(track) else { throw FilmError.encode }
        writer.add(track)
        guard writer.startWriting() else { throw FilmError.encode }
        writer.startSession(atSourceTime: .zero)
    }

    func append(_ number: Int, draw: (CGContext) throws -> Void) throws {
        let deadline = Date().addingTimeInterval(3)
        while !track.isReadyForMoreMediaData {
            guard writer.status == .writing && Date() < deadline else { throw FilmError.encode }
            Thread.sleep(forTimeInterval: 0.002)
        }
        var frame: CVPixelBuffer?
        guard let pool = adaptor.pixelBufferPool,
              CVPixelBufferPoolCreatePixelBuffer(nil, pool, &frame) == kCVReturnSuccess,
              let buffer = frame else { throw FilmError.encode }
        do {
            CVPixelBufferLockBaseAddress(buffer, [])
            defer { CVPixelBufferUnlockBaseAddress(buffer, []) }
            guard let bitmap = CGContext(
                data: CVPixelBufferGetBaseAddress(buffer), width: width, height: height,
                bitsPerComponent: 8, bytesPerRow: CVPixelBufferGetBytesPerRow(buffer),
                space: rgb, bitmapInfo: bgra
            ) else { throw FilmError.encode }
            bitmap.interpolationQuality = .medium
            try draw(bitmap)
        }
        let stamp = CMTime(value: Int64(number), timescale: Int32(fps))
        guard adaptor.append(buffer, withPresentationTime: stamp) else { throw FilmError.encode }
    }

    func finish() throws {
        track.markAsFinished()
        let done = DispatchSemaphore(value: 0)
        writer.finishWriting { done.signal() }
        guard done.wait(timeout: .now() + 5) == .success, writer.status == .completed
        else { throw FilmError.encode }
    }
}
