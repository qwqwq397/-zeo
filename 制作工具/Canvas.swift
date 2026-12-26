import Foundation
import CoreGraphics
import CoreText
import ImageIO

let W = 1920, H = 1080
let full = CGRect(x: 0, y: 0, width: W, height: H)
let srgb = CGColorSpace(name: CGColorSpace.sRGB)!
let format = CGBitmapInfo.byteOrder32Little.rawValue | CGImageAlphaInfo.premultipliedFirst.rawValue
let fps = 30, N = 2968
let brush = "MaShanZheng-Regular"
let ink = hex(0x1A3936), textInk = hex(0x313B37), red = hex(0xA23639), gold = hex(0xAF8156)
let ivory = hex(0xFFF3DB), pale = hex(0xE3EFEC), softGold = hex(0xFBD8A0)
let bevel = CGGradient(colorsSpace: srgb, colors: [
    hex(0x101616), hex(0x786F66), hex(0xD6C9B6), hex(0x60584C),
    hex(0x292E28), hex(0x837D74), hex(0x121817), hex(0x252B2A), hex(0xCCC4B5), hex(0x3A3A39)
] as CFArray, locations: [0, 0.012, 0.035, 0.056, 0.14, 0.32, 0.55, 0.94, 0.969, 1])!

func hex(_ rgb: Int, _ alpha: CGFloat = 1) -> CGColor {
    CGColor(red: CGFloat((rgb >> 16) & 255) / 255, green: CGFloat((rgb >> 8) & 255) / 255,
            blue: CGFloat(rgb & 255) / 255, alpha: alpha)
}

func xy(_ x: CGFloat, _ y: CGFloat) -> CGPoint {
    CGPoint(x: x, y: CGFloat(H) - y)
}
func box(_ x: CGFloat, _ y: CGFloat, _ w: CGFloat, _ h: CGFloat) -> CGRect {
    CGRect(x: x, y: CGFloat(H) - y - h, width: w, height: h)
}

func canvas() -> CGContext {
    let c = CGContext(data: nil, width: W, height: H, bitsPerComponent: 8, bytesPerRow: W*4,
                      space: srgb, bitmapInfo: format)!
    c.interpolationQuality = .high
    c.setAllowsAntialiasing(true)
    c.setAllowsFontSmoothing(true)
    c.setShouldSmoothFonts(true)
    return c
}
func image(_ file: String) -> CGImage {
    let url = URL(fileURLWithPath: file)
    let src = CGImageSourceCreateWithURL(url as CFURL, nil)!
    return CGImageSourceCreateImageAtIndex(src, 0, [kCGImageSourceShouldCacheImmediately:true] as CFDictionary)!
}
func built(_ draw: (CGContext) -> Void) -> CGImage {
    let c = canvas()
    draw(c)
    return c.makeImage()!
}
func ease(_ x: CGFloat) -> CGFloat {
    let t = max(0, min(1, x))
    return t*t*(3-2*t)
}

extension CGContext {
    func color(_ color:CGColor, _ rect:CGRect = full, radius: CGFloat = 0) {
        setFillColor(color)
        addPath(CGPath(roundedRect: rect, cornerWidth: radius, cornerHeight: radius, transform: nil))
        fillPath()
    }

    func line(_ x1:CGFloat, _ x2:CGFloat, y:CGFloat, weight:CGFloat, color:CGColor) {
        self.color(color,box(x1, y - weight/2, x2-x1, weight),radius:weight*0.5)
    }

    func gradient(_ colors:[CGColor], _ locations:[CGFloat], _ start:CGPoint, _ end:CGPoint, extend:Bool = true) {
        let gradient = CGGradient(colorsSpace:srgb,colors: colors as CFArray,locations:locations)!
        drawLinearGradient(gradient,start:start,end:end,options:extend ? [.drawsBeforeStartLocation,.drawsAfterEndLocation] : [])
    }

    func glow(_ color: CGColor, _ x: CGFloat, _ y:CGFloat, radius:CGFloat) {
        let clear = color.copy(alpha:0)!
        let colors = [color, clear] as CFArray
        let gradient = CGGradient(colorsSpace:srgb,colors:colors,locations:[0,1])!
        drawRadialGradient(gradient, startCenter: xy(x,y), startRadius:0, endCenter:xy(x,y), endRadius:radius, options:[])
    }

    @discardableResult func words(_ text:String, _ font:String, _ size:CGFloat, _ color:CGColor,
               x:CGFloat, y:CGFloat, tracking:CGFloat = 0, align:CGFloat = 0, max:CGFloat = 1030) -> CGFloat {
        let face = CTFontCreateWithName(font as CFString, size, nil)
        let string = NSAttributedString(string:text,attributes:[
             NSAttributedString.Key(kCTFontAttributeName as String):face,
             NSAttributedString.Key(kCTForegroundColorAttributeName as String):color,
             NSAttributedString.Key(kCTKernAttributeName as String):tracking])
        let line = CTLineCreateWithAttributedString(string)
        let width = CGFloat(CTLineGetTypographicBounds(line,nil,nil,nil)) - tracking
        if width > max {
            let ratio = max/width
            return words(text,font,size*ratio*0.999,color,x:x,y:y,tracking:tracking*ratio,align:align,max:max)
        }
        saveGState()
        textMatrix = .identity
        textPosition = xy(x-width*align,y)
        CTLineDraw(line,self)
        restoreGState()
        return width
    }
}

func plum(_ c:CGContext,x:CGFloat,y:CGFloat,size:CGFloat,night:Bool=false) {
    c.saveGState()
    c.translateBy(x:x, y:CGFloat(H)-y)
    c.scaleBy(x:size/34,y:size/34)
    c.rotate(by:0.25)
    c.setFillColor(night ? softGold:red)
    for _ in 0..<5 {
        c.move(to:CGPoint(x:0,y:-2))
        c.addCurve(to:CGPoint(x:0,y:17),control1:CGPoint(x:-7,y:4),control2:CGPoint(x:-11,y:17))
        c.addCurve(to:CGPoint(x:0,y:-2),control1:CGPoint(x:11,y:17),control2:CGPoint(x:7,y:4))
        c.fillPath()
        c.rotate(by: .pi*0.4)
    }
    c.setFillColor(night ? red : ivory)
    c.fillEllipse(in:CGRect(x:-2,y:-2,width:4,height:4))
    for _ in 0..<5 {
        c.fillEllipse(in:CGRect(x:-1.15,y:4,width:2.3,height:2.3))
        c.rotate(by:.pi*0.4)
    }
    c.restoreGState()
}

func device(_ c:CGContext) {
    // The screen stays rectangular and matches the 900x2000 source exactly at 1/2.
    let frame = box(1200,21,478,1038)
    c.saveGState()
    c.setShadow(offset:CGSize(width:15,height:-17),blur:50,color:hex(0x121718,0.39))
    c.color(hex(0x161B18),frame,radius:33)
    c.restoreGState()
    c.saveGState()
    c.setShadow(offset:CGSize(width:3,height:-5),blur:10,color:hex(0x050A09,0.55))
    c.color(hex(0x111614),frame,radius:33)
    c.restoreGState()
    for b in [box(1196,225,7,69),box(1196,308,7,69),box(1676,284,6,91)] {
        c.color(hex(0x202521),b,radius:2)
        c.color(hex(0x7B7B74),b.insetBy(dx:1.2,dy:2),radius:2)
    }
    c.saveGState()
    c.addPath(CGPath(roundedRect:frame,cornerWidth:33,cornerHeight:33,transform:nil))
    c.clip()
    c.drawLinearGradient(bevel,start:xy(1439,21),end:xy(1439,1059),options:[])
    c.restoreGState()
    c.color(hex(0x121615),frame.insetBy(dx:2.5,dy:2.5),radius:30)
    c.color(hex(0x7A7C77),frame.insetBy(dx:4,dy:4),radius:29)
    c.color(hex(0x090D0F),frame.insetBy(dx:4.9,dy:4.9),radius:28)
    c.color(hex(0x303434),box(1406,29,66,3),radius:1.5)
    c.color(hex(0x181B1E),box(1407,30,64,2),radius:1)
    c.color(hex(0x42413F),box(1213.3,39.3,451.4,1001.4))
}
