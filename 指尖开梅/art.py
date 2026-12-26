"""梅间概念样片的二维绘图素材。坐标以画面左上角为原点。"""
import math
import os
from functools import lru_cache
from pathlib import Path
from math import sin, cos, radians, pi, hypot
import skia as sk

BASE = Path(__file__).resolve().parent
OUT = BASE / '样片'
OUT.mkdir(exist_ok=True)
W, H = 960, 1200
VALLEY = sk.Image.open(str(BASE.parent / 'android/app/src/main/res/drawable-nodpi/valley.jpg'))
MEMORY = sk.Image.open(str(BASE.parent / 'backend/demo.jpg'))
sample = sk.SamplingOptions(sk.FilterMode.kLinear)
ink = '582933'
gold = 'ffcb76'
cream = 'fff4d9'

def sat(t):
    return min(1, max(0, t))

def mix(a,b,u):
    return a+(b-a)*u

def ease(a,b,t):
    u=sat((t-a)/(b-a))
    return u*u*(3-2*u)

def col(h,alpha=1):
    return (round(255*sat(alpha))<<24) | int(h,16)

def flat(h,a=1,wd=0):
    p=sk.Paint(AntiAlias=True, Color=col(h,a))
    if wd:
        p.setStyle(sk.Paint.kStroke_Style)
        p.setStrokeCap(sk.Paint.kRound_Cap)
        p.setStrokeJoin(sk.Paint.kRound_Join)
        p.setStrokeWidth(wd)
    return p

def grad(x,y,x1,y1,colors,a=1):
    p=sk.Paint(AntiAlias=True)
    p.setShader(sk.GradientShader.MakeLinear([(x,y),(x1,y1)],
      [col(*v) if isinstance(v,tuple) else col(v) for v in colors]))
    p.setAlphaf(sat(a))
    return p

def glow(c,x,y,r,h,a):
    if a<=0 or r<0.1: return
    p=sk.Paint(AntiAlias=True)
    p.setShader(sk.GradientShader.MakeRadial((x,y),r,[col(h,a),col(h,a*.38),col(h,0)]))
    c.drawCircle(x,y,r,p)

def shape(start,*segments):
    p=sk.Path().moveTo(*start)
    for coords in segments:
        {2:p.lineTo,4:p.quadTo,6:p.cubicTo}[len(coords)](*coords)
    return p

def draw(c,path,paint,edge=None,width=1):
    if paint:
        c.drawPath(path,flat(paint) if isinstance(paint,str) else paint)
    if edge:
        c.drawPath(path,flat(edge,1,width))

def disk(c,x,y,r,h,a=1):
    if r>0 and a>0: c.drawCircle(x,y,r,flat(h,a))

def line(c,x,y,u,v,h,a=1,w=1):
    c.drawLine(x,y,u,v,flat(h,a,w))

def oval(c,x,y,w,h,color,a=1):
    c.drawOval(sk.Rect.MakeXYWH(x-w/2,y-h/2,w,h), flat(color,a))

def image(c,im,x,y,w,h,alpha=1):
    if alpha<=0:return
    p=sk.Paint(AntiAlias=True)
    p.setAlphaf(sat(alpha))
    c.drawImageRect(im,sk.Rect.MakeXYWH(x,y,w,h),sample,p)

@lru_cache(None)
def font(size,sans=False):
    name=os.getenv('PLUM_SANS' if sans else 'PLUM_SERIF',
                   'PingFang SC' if sans else 'Songti SC')
    face=sk.Typeface.MakeFromName(name,sk.FontStyle.Normal())
    f=sk.Font(face,size)
    if not f.unicharToGlyph(ord('梅')):
        raise RuntimeError('请通过 PLUM_SANS 和 PLUM_SERIF 配置含中文的字体')
    f.setSubpixel(True)
    return f

def text(c,txt,x,y,size,color,a=1,tracking=0,sans=False):
    if a<.002: return
    f=font(size,sans)
    paint=flat(color,a)
    widths=[f.measureText(ch) for ch in txt]
    x-=(sum(widths)+(len(txt)-1)*tracking)/2
    for ch,w in zip(txt,widths):
        c.drawString(ch,x,y,f,paint)
        x+=w+tracking

def sparkle(c,x,y,r,a=1):
    if r<=0 or a<=0: return
    c.save();c.translate(x,y);c.scale(r,r)
    p=shape((0,-1),(.08,-.12,.49,0),(.08,.09,0,1),(-.08,.13,-.49,0),(-.1,-.14,0,-1))
    draw(c,p,flat('fff9cc',a));c.restore()

# 独立花瓣轮廓，逐瓣旋转，花丝及花萼放在前景。
petal=shape((0,0),(-17,-7,-17,-29,-1,-26),(13,-31,19,-10,0,0))
def blossom(c,x,y,r,angle,variant=0,a=1):
    if r<.4 or a<.005:return
    c.save();c.translate(x,y);c.rotate(angle);c.scale(r/26,r/26)
    first,second,core=(('f95758','ba0b33','990128'),('ffb7a8','eb5263','b42640'),
                       ('fffae9','f0958d','c72545'))[variant%3]
    petals=grad(0,-26,0,-1,[first,second,core],a)
    for i in range(5):
        c.rotate(72)
        c.drawPath(petal,petals)
        draw(c,shape((-10,-16),(-9,-25,-4,-24)),flat('fff4da',a*.69,.95))
        line(c,0,-3,2,-16,'fff4d0',a*.29,.65)
    disk(c,0,0,7,core,a*.88)
    for i in range(11):
        c.rotate(360/11)
        end=-8.3-i%3*2
        line(c,0,0,0,end,'ffe598',a*.92,.85)
        disk(c,0,end,1.35,'ffe8a7',a)
    disk(c,0,0,2,'ffcc6a',a)
    c.restore()

def falling(c,x,y,r,angle,phase,a):
    if r<.1 or a<=0:return
    c.save();c.translate(x,y);c.rotate(angle)
    c.scale((.23+.77*abs(cos(phase)))*r/26,r/26)
    draw(c,petal,grad(0,-26,2,0,['ffb49a','ed4657','b7133b'],a))
    c.restore()

def sleeve(c):
    # 原点在腕部，手向上。织纹、金边和刺绣随手腕同步旋转。
    p=shape((-77,0),(77,0),(115,106,170,347,193,720),(-196,720),(-150,206,-115,95,-77,0))
    draw(c,p,grad(-120,0,125,50,['204f54','3a7977','58a19a','2b6767','154c51']),'163f43',2)
    c.save();c.clipPath(p,True)
    for k in range(-5,6):
        draw(c,shape((k*20,33),(21*k,136,40*k,232,41*k,580)),flat('ffdaa2',.16,1.1))
    for x,y,r in [(-72,112,15),(-23,139,26),(-42,192,12),(-101,208,23),(-62,268,21),(42,93,14)]:
        for j in range(5):
            c.save();c.translate(x,y);c.rotate(72*j+x);c.scale(r/26,r/26)
            draw(c,petal,flat('f0d090',.18),None)
            c.restore()
        disk(c,x,y,r/5,'f8c989',.68)
    c.restore()
    cuff=shape((-84,-15),(0,6,84,-15),(102,47),(0,74,-102,47),(-84,-15))
    draw(c,cuff,grad(-96,0,98,0,['123a40','286765','144041']),'15383a',2)
    for y,d in [(-9,84),(-3,86),(34,95),(42,98)]:
        draw(c,shape((-d,y),(0,y+21,d,y)),flat('f4ce8d',1,1.8))
    for x in (-64,-36,36,64):
        disk(c,x,24-x*x*.0014,2.8,'e4bd76')
    blossom(c,0,25,17,9,2)

def nail(c,x,y,deg=0,scale=1):
    c.save();c.translate(x,y);c.rotate(deg);c.scale(scale,scale)
    draw(c,shape((-10,7),(-12,-9,-8,-14,1,-14),(12,-14,11,-3,10,7),(8,14,-9,14,-10,7)),
        grad(-10,-10,10,10,['ffe4d1','eda394','f8b6a2']),'cb816f',.8)
    draw(c,shape((-6,2),(-7,-8,-3,-9)),flat('fff7ee',.86,2.5))
    c.restore()

def open_hand(c,x,y,deg=0,s=1,mirror=False,cuff=sleeve):
    """张开的五指。此插画也作为模型独立检测的输入。"""
    c.save();c.translate(x,y);c.rotate(deg);c.scale(-s if mirror else s,s)
    draw(c,shape((-53,70),(-55,22,-52,-6,-68,-43),(-91,-81,-94,-115,-121,-144),
        (-139,-163,-166,-191,-156,-204),(-145,-218,-124,-205,-103,-180),
        (-85,-169,-77,-152,-68,-160),(-60,-170,-65,-198,-72,-244),
        (-74,-269,-87,-316,-69,-322),(-46,-332,-43,-284,-39,-258),
        (-32,-228,-26,-194,-20,-192),(-14,-191,-13,-239,-13,-276),
        (-12,-313,-16,-358,5,-358),(26,-358,21,-321,21,-286),
        (21,-243,20,-200,26,-196),(32,-190,40,-237,45,-266),
        (50,-291,54,-333,73,-327),(92,-323,78,-274,75,-256),
        (68,-218,58,-172,65,-169),(73,-164,95,-227,105,-247),
        (111,-265,124,-281,137,-272),(150,-265,135,-233,130,-221),
        (120,-193,102,-159,95,-125),(90,-74,78,-47,62,-14),(50,12,58,38,61,70),
        (-53,70)),grad(-124,-260,108,-132,['ffc0a2','ffe0c6','ffdec5','eda788']),'9a5849',1.75)
    for tx,ty,ang,sc in [(-66,-305,-12,.95),(5,-340,2,1),(69,-310,9,.93),(129,-256,21,.76),(-141,-194,-38,.92)]:
        nail(c,tx,ty,ang,sc)
    for xx,yy,angle in [(-56,-256,-11),(4,-271,0),(58,-254,11),(109,-213,23)]:
        c.save();c.translate(xx,yy);c.rotate(angle)
        for j in (0,4):
            draw(c,shape((-9,j),(0,j-3,9,j)),flat('b6775d',.44,1.5))
        c.restore()
    for i in range(4):
        draw(c,shape((-48+41*i,-151+i*5),(-35+36*i,-95,-16+14*i,-27)),flat('bf7a6e',.18,3))
    cuff(c)
    c.restore()

def stage(c,t):
    c.clear(col('ffe2c5'))
    c.drawRect(sk.Rect.MakeWH(W,H),grad(0,0,0,H,['f1bfa9','ffedd2','fff1d4','91c4af','357675']))
    yy=234;hh=732;ww=hh*2
    image(c, VALLEY, -54, yy, ww, hh)
    c.drawRect(sk.Rect.MakeXYWH(0,yy,W,235),grad(0,yy,0,yy+235,['ffdfc7',('ffdfc7',0)]))
    c.drawRect(sk.Rect.MakeWH(W,yy),grad(0,0,0,yy,['f3bfaa','ffdfc7']))
    c.drawRect(sk.Rect.MakeXYWH(0,832,W,134),grad(0,832,0,966,[('69ad9f',0),'69ad9f']))
    c.drawRect(sk.Rect.MakeXYWH(0,966,W,H-966),grad(0,966,0,H,['69ad9f','124951']))
    glow(c,707,350,196,'ffe8a9',.73);disk(c,707,350,77,'fff7de',.65)
    for i in range(38):
        x=82+(i*229)%885+17*sin(t*.65+i)
        y=735+(i*113)%239
        line(c,x,y,x+32+i%5*10,y,'fff6d6',.34+.17*sin(t*1.6+i),1.4+i%2)
    for i in range(23):
        u=(i*.618+t*(.063+i%3*.009))%1
        falling(c,((i*147+44)%1070)-54+77*sin(u*5+i),u*1300-40,
                12+i%4*2,60+i*79+u*325,7*u+i,.34+.29*(i%2))

def title_mark(c):
    # 印章
    c.drawRoundRect(sk.Rect.MakeXYWH(50,54,48,84),7,7,flat('ae2634'))
    c.drawRoundRect(sk.Rect.MakeXYWH(54,58,40,76),5,5,flat('ffdbb0',.87,1.1))
    for i,ch in enumerate('梅间'):text(c,ch,74,89+i*35,30,'ffebc9')


def export(destination, render, seconds, fps=60, width=W, height=H):
    """依次编码，不在内存堆积全片。"""
    import imageio_ffmpeg as ff
    import subprocess
    args=[ff.get_ffmpeg_exe(),'-hide_banner','-loglevel','error','-y',
          '-f','rawvideo','-pix_fmt','rgba','-s',f'{width}x{height}',
          '-r',str(fps),'-i','pipe:0','-an','-c:v','libx264','-threads','4',
          '-crf','17','-preset','veryfast','-pix_fmt','yuv420p',
          '-movflags','+faststart',str(destination)]
    with subprocess.Popen(args,stdin=subprocess.PIPE) as enc:
        surface=sk.Surface(width,height)
        for frame in range(round(seconds*fps)):
            c=surface.getCanvas()
            c.save();c.scale(width/W,height/H)
            render(c,frame/fps)
            c.restore()
            enc.stdin.write(surface.toarray(colorType=sk.kRGBA_8888_ColorType).tobytes())
        enc.stdin.close()
        if enc.wait():raise RuntimeError('视频编码失败')
    print(destination,round(seconds*fps),'frames')

def ribbon(c):
    c.drawRect(sk.Rect.MakeXYWH(0,911,W,289),grad(0,911,0,1198,[('10363e',0),('0e333c',.84),('0d3039',.98)]))


def pinch_hand(c,x,y,opening,side,scale=1,tilt=0):
    # 锚定食指尖与拇指尖之间。opening 为两指间的动画开度。
    c.save();c.translate(x,y);c.scale(-scale if side else scale,scale);c.rotate(tilt)
    gap=17+58*opening
    dx=-8-42*opening
    d=-gap
    skin=grad(-207,-10,-93,155,['ffe1c5','ffd3b4','efac90'])
    contour='985547'
    silhouette=shape((-248,103),(-209,69,-193,21,-167,8+d*.4),
       (-129,-11+d*.87,-76,-9+d,-21,-15+d),
       (7,-19+d,13,10+d,-12,15+d),(-47,23+d,-75,22+d,-102,34+d),
       (-122,49+d,-112,69,-96,74),(-53,75,dx-39,gap+6,dx-18,gap-8),
       (dx+2,gap-24,dx+17,gap+2,dx-5,gap+18),
       (dx-32,gap+46,-51,114,-103,133),(-141,150,-169,185,-180,199),(-248,103))
    draw(c,silhouette,skin,contour,2)
    c.save();c.translate(-210,152);c.rotate(43);sleeve(c);c.restore()
    # 三根屈指的掌指关节、指节和甲面
    for k in (2,1,0):
        c.save();c.translate(-151-k*24,23+k*28);c.rotate(14+k*9)
        size=1-k*.112;c.scale(size,size)
        p=shape((-14,3),(-5,-16,20,-14,35,-10),(61,-5,67,1,67,22),
            (68,38,66,64,53,62),(37,62,37,43,34,27),(21,26,12,30,4,37))
        draw(c,p,grad(-7,4,26,51,['ffe0c1','ffcba7','eea688']),contour,1.85)
        draw(c,shape((42,18),(50,11,60,15)),flat('aa6257',.75,1.4))
        nail(c,52,45,172,.78)
        c.restore()
    nail(c,-15,d+1,81,.82)
    nail(c,dx-11,gap+6,43,.83)
    draw(c,shape((-77,d-4),(-72,d+6,-71,d+15)),flat('c9896b',.65,1.3))
    c.restore()

def cupped(c,side,y):
    c.save();c.translate(480,y);c.scale(-1 if side else 1,1)
    # 拇指在后、指腹朝上，四指并拢托住梅树。
    contour='984d44'
    draw(c,shape((-280,54),(-233,32,-203,-63,-153,-61),
        (-122,-58,-147,-32,-165,-2),(-180,25,-160,38),(-242,85)),
        grad(-204,-69,-202,66,['ffddbe','e8a186']),contour,1.9)
    for j in range(3):
        y0=-15+12*j
        draw(c,shape((-141,46),(-89,28,-53,y0,-21-6*j,y0),(-7-5*j,y0+3,-11,y0+21,-32,y0+39),(-88,82,-136,84)),
            grad(-33,y0,-33,54,['ffe0be','f3b69c']),contour,1.75)
    draw(c,shape((-303,74),(-248,37,-213,-1,-163,8),
        (-92,22,-68,56,-36,44),(-22,39,-8,25,1,35),
        (15,58,-35,102,-89,117),(-145,139,-175,124,-221,177),(-303,74)),
        grad(-190,12,-160,149,['ffe0c4','ffd1ac','ee9e85']),contour,2)
    draw(c,shape((-199,47),(-154,16,-94,86,-51,62)),flat('b95d54',.54,1.5))
    draw(c,shape((-181,86),(-147,56,-110,97,-90,88)),flat('b95d54',.37,1.5))
    c.translate(-257,119);c.rotate(49);sleeve(c)
    c.restore()

def twig(c):
    for p,w in [(shape((974,43),(897,107,833,61,747,143),(706,177,647,172,609,185)),7),
                (shape((939,65),(890,29,844,58,807,37)),4),
                (shape((852,92),(803,79,758,35,710,52)),3),
                (shape((872,85),(812,138,840,181,748,230)),4),
                (shape((782,208),(737,214,716,204)),2)]:
        draw(c,p,flat('592f2b',1,w))
    for i,(x,y,r) in enumerate([(926,77,37),(872,51,22),(806,41,11),(859,100,18),(806,131,24),
             (755,146,24),(689,168,11),(765,222,18),(821,186,11),(724,54,14),(784,76,23),(963,50,16)]):
        blossom(c,x,y,r,159*i,i%3)
    for x,y in [(720,204),(840,146),(640,178),(605,185),(892,96),(701,51)]:
        disk(c,x,y,6,'d92940');disk(c,x-2,y-2,2,'ffa580')

