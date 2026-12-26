"""给服务端实测 MP4 叠加跟拍口令。画面里的照片、花和手势均由原服务生成。"""
import argparse
from pathlib import Path
import subprocess
from math import sin, cos, pi
import av
import imageio_ffmpeg as ff
from blossom_take import (sk, grad, glow, shape, draw, disk, line, flat, silk, col, text,
                          ease, blossom, branch, lantern, PALE, GOLD)
from art import oval, sparkle


def postcard(dest):
    # A square memory from the lantern festival. Made here without user media.
    s=sk.Surface(960,860)
    c=s.getCanvas()
    c.drawRect(sk.Rect.MakeWH(960,860),grad(0,0,0,860,
               ['122749','383c61','ac5364','e3976d','463359','0b3850']))
    disk(c,554,337,179,'ffde92')
    glow(c,554,337,260,'fff6be',.8)
    for x,y,scale in [(240,291,.86),(764,266,.74),(129,421,.39),(880,394,.34)]:
        for i in range(37):
            a=i*2*pi/37
            for k in range(7):
                r=(50+11*k+22*sin(i*4))*scale
                xx=x+cos(a)*r;yy=y+sin(a)*r+16*scale
                disk(c,xx,yy,3+1.1*sin(i), 'ffd384' if i%2 else 'ff98a5',.93)
                if k==6:glow(c,xx,yy,11,'ffc777',.74)
    for i in range(3):
        y=470+i*28
        p=shape((-15,y-37))
        for j in range(82):
            p.lineTo(j*12,y-35*sin(j*.245+i*2)-9*cos(j*1.3+i)-11*sin(j*.44+i))
        p.lineTo(980,640);p.lineTo(-10,640);p.close()
        draw(c,p,['a54c59','763b52','44314b'][i])
    c.drawRect(sk.Rect.MakeXYWH(0,580,960,280),grad(0,580,0,860,['934965','d37b61','2d324f']))
    for i in range(174):
        x=(i*137)%960;y=588+(i*71)%264
        line(c,x,y,x+36+18*sin(i),y,'ffe3a9' if i%3 else '963859',.52 if abs(x-520)<146 else .18,3.5)
    draw(c,shape((0,790),(364,470,615,470,960,790),(960,875),(740,875),
                 (652,597,296,597,221,875),(0,875)),grad(0,620,0,850,['361d39','161e38']))
    for i in range(13):
        x=i*80;y=535+218*((x-480)/480)**2
        line(c,x,y-123,x,y+16,'2a2037',1,11)
        disk(c,x,y-124,9,GOLD)
        if i in [1,3,9,11]:
            glow(c,x,y-86,48,'ff752a',.68)
            oval(c,x,y-86,34,48,'ff5f35');disk(c,x,y-84,10,'ffd678')
    for y in [635,686,747]:
        draw(c,shape((-5,y),(480,y-428,965,y)),flat('321b30',1,12))
        draw(c,shape((-5,y-7),(480,y-435,965,y-7)),flat(GOLD,1,2.8))
    for i,(x,h) in enumerate([(438,188),(526,165)]):
        y=543-h
        disk(c,x,y,27,'362237')
        if i:disk(c,x+8,y-24,14,'432236')
        draw(c,shape((x-33,y+47),(x,y+8,x+33,y+42),(x+44,540),(x-47,540),(x-33,y+47)),
             '872137' if i else '123543')
        draw(c,shape((x,y+42),(x-66,y+39,x-31,y+130)),flat('2d2439',1,19))
    line(c,458,403,488,487,'1a3443',1,22);line(c,504,425,487,485,'a52943',1,22)
    draw(c,shape((320,356),(461,207,664,356),(593,363,320,356)),
         grad(388,271,422,362,['ff884e','b3243a','8c1231']),GOLD,3)
    line(c,485,349,493,452,'79323f',1,5)
    branch(c,-40,25,.97,-3,2);branch(c,998,-18,-.85,-19,3)
    lantern(c,91,172,.9,2);lantern(c,895,182,.67,2)
    s.makeImageSnapshot().save(str(dest),sk.kJPEG,96)


# Cues start just ahead of the hand. Directions refer to the recorded image.
CUES=[
    (0, '起笔', '看镜头，轻轻抬手', '捏住一朵花，手腕也要入镜'),
    (1.12, '画梅', '单手划一道弧', '眼神跟着指尖走'),
    (2.86, '蓄势', '双手捏合，向中间靠', '在下巴下方停一拍'),
    (4.13, '拉幕', '拉到一半，停一下', '两手都要向外移动'),
    (5.32, '拉幕', '继续拉开，微笑', '让第一张照片完整展开'),
    (6.76, '初见', '放下双手，看看照片', '留出读图的时间'),
    (7.91, '翻页', '张开一只手掌', '移到画面右边，预备向左挥'),
    (8.66, '翻页', '向画面左边横挥', '一次划过，再把手放下'),
    (9.78, '遗憾', '低头，收住笑容', '停两秒，让文字留下来'),
    (12.04, '再会', '双手回来，捏合停稳', '先靠近，再向外拉'),
    (13.31, '再会', '慢慢拉开，稍停', '让眼神亮起来'),
    (14.55, '再会', '拉到底，抬眼笑', '看着湖边的那一刻'),
    (16.08, '赏景', '把手放下，留白', '等下一次横挥'),
    (17.63, '翻页', '张开手掌，预备', '手先到画面右边'),
    (18.55, '翻页', '再向左挥一次', '让最后一张回忆出现'),
    (19.76, '花灯', '微笑，轻轻歪头', '目光落在灯火里'),
    (21.05, '收笔', '捏起一朵花，轻轻划过', '手沿胸前的一小段弧线移动'),
    (23.35, '收笔', '放下手，看镜头', '保持微笑，等花签落下')
]


def instruct(c,t):
    i=max(i for i,row in enumerate(CUES) if row[0]<=t)
    start, chapter, title, sub=CUES[i]
    until=CUES[i+1][0] if i+1<len(CUES) else 25
    # Timing and directions occupy the bottom of the costume, away from the eyes.
    c.drawRect(sk.Rect.MakeXYWH(0,1022,720,258),grad(0,1022,0,1160,
        [('102328',0),('102328',.82),('102328',.98),'081f24']))
    c.drawRect(sk.Rect.MakeXYWH(0,0,720,124),grad(0,0,0,123,[('241321',.61),('241321',0)]))
    text(c,'梅 间  /  跟 拍',120,55,24,PALE,1,1,True)
    text(c,f'00:{int(t):02d}  /  00:25',589,55,24,PALE,1,.4,True)
    silk(c,39,1063,96,43,20,flat('b83444'))
    text(c,chapter,87,1094,25,PALE,1,2,True)
    text(c,title,388,1099,39 if len(title)<=10 else 35,PALE,1,0)
    text(c,sub,360,1160,27,'f0d6aa',1,1.8,True)
    y=1219
    line(c,49,y,671,y,PALE,.26,4)
    x=49+622*t/25
    line(c,49,y,x,y,'ffcc7c',1,4)
    for sec in (4.26,9.49,13.53,19.43):
        u=49+622*sec/25
        disk(c,u,y,6,PALE if x>=u else 'a88065')
    blossom(c,x,y,16,16*t,1)
    if chapter in ('翻页','拉幕','再会') and ('挥' in title or '拉' in title):
        amount=ease(start,until,t)
        for direction in ([-1] if '挥' in title else [-1,1]):
            x=360+direction*(38+amount*59)
            y=1017 if t < 6.7 or 12.6 < t < 15.5 else 1046
            line(c,360,y,x,y,GOLD,1,3)
            line(c,x-direction*13,y-10,x,y,GOLD,1,3);line(c,x-direction*13,y+10,x,y,GOLD,1,3)


def guide(file,dest):
    args=[ff.get_ffmpeg_exe(),'-v','error','-n','-f','rawvideo','-pix_fmt','rgba','-s','720x1280',
          '-r','30','-i','pipe:0','-i',str(file),'-map','0:v','-map','1:a?','-c:a','copy',
          '-c:v','libx264','-threads','3','-preset','veryfast','-crf','17',
          '-pix_fmt','yuv420p','-movflags','+faststart',str(dest)]
    with av.open(str(file)) as movie,subprocess.Popen(args,stdin=subprocess.PIPE) as p:
        for i,f in enumerate(movie.decode(video=0)):
            assert (f.width,f.height)==(720,1280)
            data=f.to_ndarray(format='rgba')
            c=sk.Canvas(data,colorType=sk.ColorType.kRGBA_8888_ColorType)
            instruct(c,i/30);c.flush()
            p.stdin.write(data.tobytes())
        p.stdin.close()
        if p.wait() or i!=749:raise RuntimeError('请提供 25 秒、30 fps 的导出文件')


if __name__=='__main__':
    parser=argparse.ArgumentParser()
    parser.add_argument('dest',type=Path)
    parser.add_argument('--input',type=Path)
    args=parser.parse_args()
    if args.dest.exists():parser.error('请指定新文件')
    if args.input:guide(args.input,args.dest)
    else:postcard(args.dest)

