import Foundation

let args=CommandLine.arguments
let book=Book(args[1])
let output=FileHandle.standardOutput
let context=canvas()
let payload=Data(bytesNoCopy:context.data!, count:H*W*4, deallocator:.none)
let moment = args.count>2 ? Double(args[2]) : nil
for frame in 0..<(moment == nil ? N:1) {
    try autoreleasepool {
        let t=moment ?? Double(frame)/Double(fps)
        book.draw(at:t,on:context)
        context.flush()
        try output.write(contentsOf:payload)
    }
    if frame%450==0 && moment==nil {fputs("Frame \(frame) / \(N)\n",stderr)}
}
