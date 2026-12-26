import Foundation
import CoreGraphics
import CoreText

struct Entry: Decodable {
    let date: String
    let mood: String
    let text: String
    let repair: String
    let file: String?
    let isVideo: Bool
    let offset: Double
}

struct Reel: Decodable {
    let title: String
    let entries: [Entry]
}

struct Book {
    let cover: CGImage
    let paperPage: CGImage
    let letterPage: CGImage
    let bird: CGImage

    init(resources: URL) throws {
        let font = resources.appendingPathComponent("font/mashanzheng.ttf")
        guard CTFontManagerRegisterFontsForURL(font as CFURL, .process, nil) else {
            throw FilmError.asset
        }
        let art = resources.appendingPathComponent("drawable-nodpi")
        let cover = try image(art.appendingPathComponent("plum_cover.jpg"))
        self.cover = cover
        bird = try image(art.appendingPathComponent("buddy.png"), maxSide: 360)
        let valley = try image(art.appendingPathComponent("valley.jpg"))
        let page = try raster { c in
            c.fill(screen, paper)
            c.cover(valley, in: area(0, 616, 720, 664), x: 0.01)
            let fade = CGGradient(colorsSpace: rgb,
                                  colors: [paper, colour(0xFFEFDA, 0)] as CFArray,
                                  locations: [0, 1])!
            c.drawLinearGradient(fade, start: CGPoint(x: 0, y: 664),
                                 end: CGPoint(x: 0, y: 205), options: [])
            // Carry the original paper grain into the caption margin.
            c.setAlpha(0.26)
            c.cover(cover, in: screen, zoom: 3.7, x: 0.49, y: 0.47)
        }
        paperPage = page
        letterPage = try raster { c in
            c.draw(page, in: screen)
            c.saveGState()
            c.clip(to: area(0, 0, 720, 340))
            c.draw(cover, in: area(0, -88, 720, 1280))
            let fade = CGGradient(colorsSpace: rgb,
                                  colors: [colour(0xFFEFDA, 0), paper] as CFArray,
                                  locations: [0, 1])!
            c.drawLinearGradient(fade, start: CGPoint(x: 0, y: 1040),
                                 end: CGPoint(x: 0, y: 940), options: [])
            c.restoreGState()
        }
    }
}

func ease(_ x: CGFloat) -> CGFloat {
    let t = min(1, max(0, x))
    return t * t * (3 - 2 * t)
}

func titlePage(_ c: CGContext, book: Book, title: String, t: CGFloat, closing: Bool) {
    c.cover(book.cover, in: screen, zoom: 1 + (closing ? 1 - t : t) * 0.045)
    let rise = 22 * (1 - ease(t * 2.1))
    c.saveGState()
    c.setAlpha(0.35 + 0.65 * ease(t * 2.4))
    if closing {
        c.draw(book.bird, in: area(296, 468 + rise - 9 * sin(t * .pi), 128, 128))
        Lettering(brush, 109, ink, 8).draw(c, "我爱你", top: 718 + rise)
        Lettering(song, 29, cinnabar, 7).draw(c, "梅间", top: 813 + rise)
        c.rule(214, 290, top: 803 + rise, color: gold)
        c.rule(430, 506, top: 803 + rise, color: gold)
    } else {
        let size: CGFloat = title.count < 7 ? 92 : (title.count < 15 ? 72 : 48)
        c.blossom(x: 360, top: 496 + rise, size: 42, color: cinnabar)
        let label = title == "梅间小影" ? "我爱你" : "梅间小影"
        Lettering(gothic, 24, cinnabar, 9).draw(c, label, top: 568 + rise)
        Lettering(brush, size, ink, 1).block(c, title, center: 707 + rise, width: 624,
                                            maxLines: 2, leading: size + 16)
        c.rule(310, 410, top: 842 + rise, color: gold)
    }
    c.restoreGState()
}

private func heading(_ c: CGContext, entry: Entry, top: CGFloat, index: Int, count: Int) {
    Lettering("Baskerville", 42, ink, 1).draw(c, entry.date, x: 48, top: top, anchor: 0)
    c.blossom(x: 483, top: top - 14, size: 25, color: cinnabar)
    Lettering(brush, 32, cinnabar, 1).draw(c, entry.mood, x: 538, top: top - 3)
    Lettering("Baskerville", 25, ink, 2).draw(c, "\(index) / \(count)", x: 669, top: top - 6, anchor: 1)
    c.rule(48, 672, top: top + 26, color: gold)
}

private func letter(_ c: CGContext, entry: Entry, index: Int, count: Int) {
    heading(c, entry: entry, top: 382, index: index, count: count)
    if entry.text.isEmpty {
        Lettering(brush, 96, ink).draw(c, entry.mood, top: 700)
    } else if entry.repair.isEmpty {
        Lettering(brush, 49, ink, 1).block(c, entry.text, center: 657,
                                        width: 590, maxLines: 6, leading: 76)
    } else {
        Lettering(brush, 40, ink).block(c, entry.text, center: 548, maxLines: 3, leading: 61)
        Lettering(brush, 32, cinnabar, 4).draw(c, "后来", top: 698)
        c.rule(246, 300, top: 686, color: gold)
        c.rule(420, 474, top: 686, color: gold)
        Lettering(song, 34, ink).block(c, entry.repair, center: 806, maxLines: 3, leading: 51)
    }
}

private func frameBounds(aspect: CGFloat, hasText: Bool) -> CGRect {
    let cap: CGFloat = hasText ? 682 : 812
    let h = min(cap, max(427, 635 / aspect))
    let w = min(635, max(439, h * aspect))
    return area((720 - w) / 2, 169 + 0.27 * (cap - h), w, h)
}

private func framedPage(_ c: CGContext, rect: CGRect, entry: Entry, index: Int, count: Int) {
    let top = screen.height - rect.maxY
    heading(c, entry: entry, top: 104 + min(32, top - 169), index: index, count: count)
    c.saveGState()
    c.setShadow(offset: CGSize(width: 0, height: -9), blur: 26, color: colour(0x533621, 0.24))
    c.fill(rect.insetBy(dx: -10, dy: -10), colour(0xFFFCF6), radius: 4)
    c.restoreGState()
    if !entry.text.isEmpty {
        let center = screen.height - rect.minY + 125
        Lettering(song, 32, ink, 0.6).block(c, entry.text, center: center,
                                           width: 608, maxLines: 3, leading: 50)
    }
}

final class Postcard {
    private let page: CGImage
    private let frame: CGRect
    private let clip: Clip?
    private let still: CGImage?
    private let index: Int

    init(_ book: Book, entry: Entry, index: Int, count: Int, duration: Double) throws {
        self.index = index
        guard let file = entry.file else {
            frame = .zero
            still = nil
            clip = nil
            page = try raster { c in
                c.draw(book.letterPage, in: screen)
                letter(c, entry: entry, index: index, count: count)
            }
            return
        }
        let url = URL(fileURLWithPath: file)
        let bitmap: CGImage
        if entry.isVideo {
            let movie = try Clip(url, offset: entry.offset, length: duration)
            clip = movie
            still = nil
            bitmap = try movie.frame(0)
        } else {
            bitmap = try image(url)
            clip = nil
            still = bitmap
        }
        let extent = CGRect(x: 0, y: 0, width: bitmap.width, height: bitmap.height)
            .applying(clip?.rotation ?? .identity)
        guard extent.width > 0 && extent.width.isFinite,
              extent.height > 0 && extent.height.isFinite else { throw FilmError.asset }
        let rect = frameBounds(aspect: extent.width / extent.height, hasText: !entry.text.isEmpty)
        frame = rect
        page = try raster { c in
            c.draw(book.paperPage, in: screen)
            framedPage(c, rect: rect, entry: entry, index: index, count: count)
        }
    }

    func paint(_ c: CGContext, t: CGFloat, time: Double) throws {
        c.draw(page, in: screen)
        if let photo = still {
            let drift = index.isMultiple(of: 2) ? 1 - t : t
            c.cover(photo, in: frame, zoom: 1 + 0.09 * drift, x: 0.24 + 0.52 * t)
        } else if let clip {
            let image = try clip.frame(time)
            let source = CGRect(x: 0, y: 0, width: image.width, height: image.height)
            let rotated = source.applying(clip.rotation)
            let scale = max(frame.width / rotated.width, frame.height / rotated.height)
            c.saveGState()
            c.clip(to: frame)
            c.translateBy(x: frame.midX, y: frame.midY)
            c.scaleBy(x: scale, y: -scale)
            c.translateBy(x: -rotated.midX, y: -rotated.midY)
            c.concatenate(clip.rotation)
            c.translateBy(x: 0, y: source.height)
            c.scaleBy(x: 1, y: -1)
            c.draw(image, in: source)
            c.restoreGState()
        }
    }
}

/// One continuous breeze across all entries, including the dissolves.
func petals(_ c: CGContext, seconds: CGFloat) {
    for n in 0..<15 {
        let seed = CGFloat(n)
        let progress = (seconds * (0.064 + 0.008 * (seed.truncatingRemainder(dividingBy: 5))) + seed * 0.363)
            .truncatingRemainder(dividingBy: 1)
        let x = (seed * 173).truncatingRemainder(dividingBy: 750)
              + 39 * sin(progress * 7.5 + seed) - 18
        let y = 1310 - progress * 1340
        let size = CGFloat(6 + n % 5)
        c.saveGState()
        c.translateBy(x: x, y: y)
        c.rotate(by: seed + progress * 9)
        c.scaleBy(x: size, y: size * (0.47 + 0.33 * sin(seconds * 2.2 + seed)))
        c.move(to: CGPoint(x: -1.25, y: 0))
        c.addCurve(to: CGPoint(x: 0.85, y: 0.05), control1: CGPoint(x: -0.3, y: 1.15),
                   control2: CGPoint(x: 1, y: 1.2))
        c.addCurve(to: CGPoint(x: -1.25, y: 0), control1: CGPoint(x: 1.52, y: -1.1),
                   control2: CGPoint(x: -0.48, y: -0.8))
        c.setFillColor(n.isMultiple(of: 3) ? colour(0xC33145, 0.7) : colour(0xF88681, 0.72))
        c.fillPath()
        c.restoreGState()
    }
}
