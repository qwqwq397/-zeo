import CoreGraphics
import CoreText
import Foundation

struct Book {
    let day:CGImage
    let night:CGImage

    init(_ folder:String) {
        let font = URL(fileURLWithPath: folder+"/font/mashanzheng.ttf")
        precondition(CTFontManagerRegisterFontsForURL(font as CFURL, .process, nil))
        let artwork = folder+"/drawable-nodpi/"
        let valley = image(artwork+"valley.jpg")
        let cover = image(artwork+"plum_cover.jpg")
        let paper = cover.cropping(to:CGRect(x:220,y:578,width:500,height:367))!
        func buildScene(night:Bool)->CGImage {
            built { c in
                c.color(hex(0xFFF7E8))
                c.draw(valley,in:box(-36,-22,2380,1190))
                c.saveGState()
                c.translateBy(x:100,y:CGFloat(H)-298)
                c.scaleBy(x:1.9,y:1)
                let wash = CGGradient(colorsSpace:srgb,colors:[
                   hex(0xFFF6E4),hex(0xFFF6E4,0.99),hex(0xFFF6E4,0.94),hex(0xFFF6E4,0.08),hex(0xFFF6E4,0)
                ] as CFArray,locations:[0,0.45,0.62,0.86,1])!
                c.drawRadialGradient(wash,startCenter:.zero,startRadius:0,endCenter:.zero,endRadius:633,options:[])
                c.restoreGState()
                c.saveGState()
                c.setBlendMode(.multiply)
                c.setAlpha(0.22)
                c.draw(paper,in:full)
                c.restoreGState()

                if night {
                    c.saveGState()
                    c.setBlendMode(.multiply)
                    c.gradient([hex(0x202645),hex(0x384D72),hex(0x44878E)],[0,0.65,1],xy(0,0),xy(0,1080))
                    c.restoreGState()
                    c.color(hex(0x081B2C,0.18))
                    c.glow(hex(0xF7CB8C,0.21),1032,178,radius:249)
                    c.saveGState()
                    c.addEllipse(in:box(969,115,126,126))
                    c.clip()
                    c.gradient([hex(0xFFF0D5,1),hex(0xFFE4B6,0.95),hex(0xFFCD8E,0.4)], [0,0.4,1],xy(0,115),xy(0,241))
                    c.setAlpha(0.18)
                    c.setBlendMode(.multiply)
                    c.draw(paper,in:box(952,100,160,160))
                    c.restoreGState()
                    for i in 0..<233 {
                        let a = CGFloat(i)
                        let x = (a*7225.1+1000*sin(a*2.1)).truncatingRemainder(dividingBy:1915)
                        let y = (a*813.3+190*cos(a*1.5)).truncatingRemainder(dividingBy:690)
                        if (x>77 && x<1015 && y>248) || (x<385 && y<180) || hypot(x-1032,y-178)<68 {continue}
                        let r = CGFloat(i%3)*0.6 + 0.8
                        c.setFillColor(hex(0xFFF1C4,0.32 + 0.25*sin(a*4)))
                        c.fillEllipse(in:box(x,y,r,r))
                    }
                }

                c.words("我爱你",brush,55,night ? ivory:ink,x:139,y:140,tracking:4)
                c.color(night ? hex(0xBF4C4C):hex(0xB13239),box(324,92,35,58),radius:6)
                c.setStrokeColor(hex(0xFFE4CA,0.78))
                c.setLineWidth(1)
                c.addPath(CGPath(roundedRect:box(327,95,29,52),cornerWidth:4,cornerHeight:4,transform:nil))
                c.strokePath()
                c.words("梅",brush,22,ivory,x:341.5,y:117,align:0.5)
                c.words("间",brush,22,ivory,x:341.5,y:140,align:0.5)
                device(c)
            }
        }
        day=buildScene(night:false)
        night=buildScene(night:true)
    }

    func page(_ c:CGContext,_ p:Page, index:Int, since:Double, before:Double, night:Bool) {
        func motion(_ lag:Double, paint:()->Void) {
            let start = index==0 ? 1:ease((since+0.04-lag)/0.48)
            let end = ease((before-0.01)/0.35)
            if start*end<=0 {return}
            c.saveGState()
            c.setAlpha(start*end)
            c.translateBy(x:0,y:round((start-1)*16 + (1-end)*7))
            paint()
            c.restoreGState()
        }
        motion(0) {
            plum(c,x:159,y:284,size:32,night:night)
            let span = c.words(p.section,"PingFangSC-Medium",29,night ? softGold:red,x:192,y:294,tracking:3.2)
            c.line(215+span,305+span,y:283,weight:1.55,color:night ? softGold:gold)
        }
        motion(0.04) {
            c.words(p.title,brush,110,night ? ivory:ink,x:130,y:438,tracking:2,max:965)
        }
        let face = index==11 ? "Songti SC" : "PingFangSC-Regular"
        let size:CGFloat = index==11 ? 47 : 40
        motion(0.095) {
            c.words(p.first,face,size,night ? pale:textInk,x:141,y:546,tracking:1.4,max:990)
        }
        motion(0.136) {
            c.words(p.next,face,size,night ? pale:textInk,x:141,y:614,tracking:1.4,max:990)
        }
        motion(0) {
            c.words(String(format:"%02d",index+1),"Baskerville",39,night ? softGold:red,x:140,y:698,tracking:1.8)
            c.words("/","Baskerville-Italic",27,night ? softGold:gold,x:200,y:694)
            c.words("15","Baskerville",28,night ? pale:ink,x:225,y:696,tracking:1)
        }
    }

    func draw(at time:Double,on c:CGContext) {
        let dusk = ease((time-90.6)/1.84)
        c.draw(dusk==1 ? night:day,in:full)
        if dusk>0 && dusk<1 {
            c.saveGState()
            c.setAlpha(dusk)
            c.draw(night,in:full)
            c.restoreGState()
        }
        drift(c,time:time,dusk:dusk)
        let n = pages.lastIndex(where:{$0.since<=time}) ?? 0
        let p = pages[n]
        let before = n+1 == pages.count ? 10:pages[n+1].since-time
        page(c,p,index:n,since:time-p.since,before:before,night:n+1==pages.count)
        let progress = min(time*Double(fps)/Double(N-1),1)
        let length:CGFloat = 316
        let start:CGFloat = 284
        c.line(start,start+length,y:685,weight:1.8,color:dusk<0.45 ? hex(0x866749,0.39):hex(0xCECEAC,0.45))
        c.line(start,start+length*progress,y:685,weight:2.8,color:dusk<0.45 ? red:softGold)
        c.setFillColor(dusk<0.45 ? red : softGold)
        c.fillEllipse(in:box(start+length*progress-4,681,8,8))
    }
}

func drift(_ c:CGContext,time:Double,dusk:Double) {
    for n in 0..<17 {
        let a = Double(n)
        let phase = (time*(0.045+0.008*Double(n%4))+a*0.3957).truncatingRemainder(dividingBy:1)
        let x = (a*327.7).truncatingRemainder(dividingBy:2020)+62*cos(phase*6.4+a)+45*(1-phase)-10
        let y = 1150*phase-30
        if x>1181 && x<1699 {continue}
        let opacity = (1-ease((x-66)/100)*ease((1120-x)/146)*ease((y-13)/60)*ease((732-y)/85)*0.93)*ease((abs(x-1440)-259)/70)
        if opacity<0.04 {continue}
        let size = 6.6 + 1.15*Double(n%6)
        c.saveGState()
        c.translateBy(x:x,y:Double(H)-y)
        c.rotate(by:a+time*0.65+sin(time*0.95+a)*0.7)
        c.scaleBy(x:size,y:size*(0.49+0.29*sin(time*1.89+a)))
        c.move(to:CGPoint(x:-1.18,y:0))
        c.addCurve(to:CGPoint(x:0.89,y:0.2),control1:CGPoint(x:0.1,y:1.34),control2:CGPoint(x:1.2,y:0.98))
        c.addCurve(to:CGPoint(x:-1.18,y:0),control1:CGPoint(x:1.13,y:-0.92),control2:CGPoint(x:0.25,y:-1.0))
        c.setFillColor(hex(n%3==0 ? 0xC02C44:0xF1766D,opacity*0.7))
        c.fillPath()
        c.restoreGState()
    }
    let brightness = 0.5+0.5*sin(time*2.9)
    c.glow(hex(0xFFBB57,0.28+0.35*dusk+0.11*brightness),213,776,radius:42+6*brightness)
    c.glow(hex(0xFFF19F,0.74+0.2*brightness),213,776,radius:16)
    shimmer(c,time,dusk)
}
