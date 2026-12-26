import Foundation
import CoreGraphics
import CoreText
import ImageIO

let width = 720
let height = 1280
let fps = 24
let rgb = CGColorSpace(name: CGColorSpace.sRGB)!
let bgra = CGBitmapInfo.byteOrder32Little.rawValue | CGImageAlphaInfo.premultipliedFirst.rawValue
let screen = CGRect(x: 0, y: 0, width: width, height: height)
let ink = colour(0x1C3C35)
let cinnabar = colour(0xAC313B)
let gold = colour(0xAA713E)
let paper = colour(0xFFEFDA)
let brush = "MaShanZheng-Regular"
let song = "Songti SC"
let gothic = "PingFangSC-Regular"

enum FilmError: Error {
    case input, asset, encode
}

func colour(_ hex: Int, _ a: CGFloat = 1) -> CGColor {
    CGColor(
        red: CGFloat((hex >> 16) & 255) / 255,
        green: CGFloat((hex >> 8) & 255) / 255,
        blue: CGFloat(hex & 255) / 255, alpha: a
    )
}

// Layout positions use a top origin. Quartz's image and text axes stay upright.
func area(_ x: CGFloat, _ top: CGFloat, _ w: CGFloat, _ h: CGFloat) -> CGRect {
    CGRect(x: x, y: CGFloat(height) - top - h, width: w, height: h)
}

func image(_ file: URL, maxSide: Int = 1600) throws -> CGImage {
    guard let source = CGImageSourceCreateWithURL(file as CFURL, nil) else { throw FilmError.asset }
    let opts: [CFString: Any] = [
        kCGImageSourceCreateThumbnailFromImageAlways: true,
        kCGImageSourceCreateThumbnailWithTransform: true,
        kCGImageSourceShouldCacheImmediately: true,
        kCGImageSourceThumbnailMaxPixelSize: maxSide,
    ]
    guard let bitmap = CGImageSourceCreateThumbnailAtIndex(source, 0, opts as CFDictionary)
    else { throw FilmError.asset }
    return bitmap
}

func raster(_ draw: (CGContext) -> Void) throws -> CGImage {
    guard let c = CGContext(data: nil, width: width, height: height, bitsPerComponent: 8,
                            bytesPerRow: width * 4, space: rgb, bitmapInfo: bgra)
    else { throw FilmError.encode }
    c.interpolationQuality = .high
    draw(c)
    guard let result = c.makeImage() else { throw FilmError.encode }
    return result
}

extension CGContext {
    func fill(_ rect: CGRect, _ color: CGColor, radius: CGFloat = 0) {
        setFillColor(color)
        addPath(CGPath(roundedRect: rect, cornerWidth: radius, cornerHeight: radius, transform: nil))
        fillPath()
    }

    func cover(_ bitmap: CGImage, in rect: CGRect, zoom: CGFloat = 1,
               x: CGFloat = 0.5, y: CGFloat = 0.5) {
        let iw = CGFloat(bitmap.width), ih = CGFloat(bitmap.height)
        let scale = max(rect.width / iw, rect.height / ih) * zoom
        let w = iw * scale, h = ih * scale
        saveGState()
        clip(to: rect)
        draw(bitmap, in: CGRect(x: rect.minX - x * (w - rect.width),
                                y: rect.minY - y * (h - rect.height), width: w, height: h))
        restoreGState()
    }

    func rule(_ x0: CGFloat, _ x1: CGFloat, top: CGFloat, color: CGColor) {
        fill(area(x0, top, x1 - x0, 1.25), color)
    }

    func blossom(x: CGFloat, top: CGFloat, size: CGFloat, color: CGColor) {
        saveGState()
        translateBy(x: x, y: CGFloat(height) - top)
        setFillColor(color)
        for _ in 0..<5 {
            fillEllipse(in: CGRect(x: -size * 0.235, y: 0, width: size * 0.47, height: size * 0.5))
            rotate(by: .pi * 0.4)
        }
        setFillColor(paper)
        fillEllipse(in: CGRect(x: -size * 0.09, y: -size * 0.09, width: size * 0.18, height: size * 0.18))
        restoreGState()
    }
}

struct Lettering {
    let font: String
    let size: CGFloat
    let color: CGColor
    let spacing: CGFloat

    init(_ font: String, _ size: CGFloat, _ color: CGColor, _ spacing: CGFloat = 0) {
        self.font = font
        self.size = size
        self.color = color
        self.spacing = spacing
    }

    func attributed(_ text: String) -> NSAttributedString {
        let face = CTFontCreateWithName(font as CFString, size, nil)
        return NSAttributedString(string: text, attributes: [
            NSAttributedString.Key(kCTFontAttributeName as String): face,
            NSAttributedString.Key(kCTForegroundColorAttributeName as String): color,
            NSAttributedString.Key(kCTKernAttributeName as String): spacing,
        ])
    }

    func draw(_ c: CGContext, _ text: String, x: CGFloat = 360,
              top: CGFloat, anchor: CGFloat = 0.5) {
        let line = CTLineCreateWithAttributedString(attributed(text))
        let width = CGFloat(CTLineGetTypographicBounds(line, nil, nil, nil)) - spacing
        c.saveGState()
        c.textMatrix = .identity
        c.textPosition = CGPoint(x: x - width * anchor, y: CGFloat(height) - top)
        CTLineDraw(line, c)
        c.restoreGState()
    }

    /// Core Text handles Chinese punctuation, emoji clusters and mixed Latin copy.
    func block(_ c: CGContext, _ text: String, center: CGFloat, width: CGFloat = 586,
               maxLines: Int, leading: CGFloat) {
        let words = text.split(whereSeparator: { $0.isNewline }).joined(separator: "  ")
        guard !words.isEmpty else { return }
        let string = attributed(words)
        let typesetter = CTTypesetterCreateWithAttributedString(string)
        var lines: [CTLine] = []
        var start = 0
        while start < string.length && lines.count < maxLines {
            let length = CTTypesetterSuggestLineBreak(typesetter, start, Double(width))
            if length == 0 { break }
            if lines.count == maxLines - 1 && start + length < string.length {
                let remaining = CTTypesetterCreateLine(typesetter, CFRange(location: start, length: 0))
                let dots = CTLineCreateWithAttributedString(attributed("…"))
                if let line = CTLineCreateTruncatedLine(remaining, Double(width), .end, dots) {
                    lines.append(line)
                }
                break
            }
            lines.append(CTTypesetterCreateLine(typesetter, CFRange(location: start, length: length)))
            start += length
        }
        let y = center - CGFloat(lines.count - 1) * leading / 2 + size * 0.34
        c.saveGState()
        c.textMatrix = .identity
        for (index, line) in lines.enumerated() {
            let span = CGFloat(CTLineGetTypographicBounds(line, nil, nil, nil)) - spacing
            c.textPosition = CGPoint(x: screen.midX - span / 2,
                                     y: screen.height - y - CGFloat(index) * leading)
            CTLineDraw(line, c)
        }
        c.restoreGState()
    }
}
