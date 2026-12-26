import AVFoundation
import CoreGraphics
import Foundation

let hold = 96
let dissolve = 12

/// Cache only the active shot and its successor during a crossfade.
final class Film {
    let book: Book
    let reel: Reel
    var cards: [Int: Postcard] = [:]

    init(_ request: Reel, _ resources: URL) throws {
        book = try Book(resources: resources)
        reel = request
    }

    func paint(_ c: CGContext, index: Int, frame: Int, length: Int) throws {
        let t = CGFloat(frame) / CGFloat(length - 1)
        if index == 0 || index > reel.entries.count {
            titlePage(c, book: book, title: reel.title, t: t, closing: index != 0)
        } else {
            if cards[index] == nil {
                cards[index] = try Postcard(book, entry: reel.entries[index - 1],
                                            index: index, count: reel.entries.count,
                                            duration: Double(length) / Double(fps))
            }
            try cards[index]?.paint(c, t: t, time: Double(frame) / Double(fps))
        }
    }

    func assemble() throws {
        let encoder = try Encoder(URL(fileURLWithPath: "film.mp4"))
        let lengths = [54] + Array(repeating: hold, count: reel.entries.count) + [45]
        var number = 0
        for (index, length) in lengths.enumerated() {
            let first = index == 0 ? 0 : dissolve
            for frame in first..<length {
                try autoreleasepool {
                    try encoder.append(number) { c in
                        try paint(c, index: index, frame: frame, length: length)
                        let into = frame - (length - dissolve)
                        if into >= 0 && index + 1 < lengths.count {
                            c.saveGState()
                            c.setAlpha(ease(CGFloat(into + 1) / CGFloat(dissolve)))
                            c.beginTransparencyLayer(auxiliaryInfo: nil)
                            try paint(c, index: index + 1, frame: into, length: lengths[index + 1])
                            c.endTransparencyLayer()
                            c.restoreGState()
                        }
                        petals(c, seconds: CGFloat(number) / CGFloat(fps))
                    }
                }
                number += 1
            }
            cards.removeValue(forKey: index)
        }
        try encoder.finish()
    }
}

do {
    guard CommandLine.arguments.count == 2 else { throw FilmError.input }
    let project = try JSONDecoder().decode(Reel.self, from: FileHandle.standardInput.readDataToEndOfFile())
    guard (1...5).contains(project.entries.count) else { throw FilmError.input }
    try Film(project, URL(fileURLWithPath: CommandLine.arguments[1])).assemble()
} catch FilmError.asset {
    exit(2)
} catch {
    exit(1)
}
