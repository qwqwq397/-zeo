import CoreGraphics
import Foundation

func shimmer(_ c:CGContext,_ time:Double,_ dusk:Double) {
    // A scattering of ripples in the reflection. Keep clear of the phone.
    for n in 0..<117 {
        let a=Double(n)
        let depth = (a*0.5631).truncatingRemainder(dividingBy:1)
        let progress = (a*0.79216+time*0.117).truncatingRemainder(dividingBy:1)
        let x=1030+(165+depth*212)*sin(a*125+3.4)*(0.22+0.37*sin(a*8))+24*progress
        let y=753+328*depth + progress*9
        if x>1191 || (x>1134 && y<1029) {continue}
        let energy = pow(sin(progress*Double.pi),2)
        let w=(4+18*depth)*(1+sin(a*5.38)*0.78)
        c.line(x,x+w,y:y,weight:0.65+0.84*depth,color:hex(0xFFF2CE,energy*(0.29+0.47*dusk)))
    }
    if dusk < 0.002 {return}
    for i in 0..<20 {
        let t=Double(i)
        let x=211+20*sin(t*3.78+0.24*time)
        let y=976+t*6.1+sin(0.72*time+t)*2
        c.line(x-5,x+9,y:y,weight:1.3,color:hex(0xFFBA75,dusk*(0.34+0.18*sin(t*0.32+time*2))))
    }
    for n in 0..<10 {
        let a = Double(n)
        let x=399+(a*2224.3+100*sin(a*60)).truncatingRemainder(dividingBy:554)
        let y=25+(a*627.631+48.92*cos(a*32.5)).truncatingRemainder(dividingBy:151)
        let bright = (0.29+0.21*sin(time*1.55+a*4.35))*dusk
        c.glow(hex(0xFFF9D0,bright),x,y,radius:4)
    }
}
