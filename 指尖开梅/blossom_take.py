"""一镜春来 · 原创插画演员，输出无提示的 9:16 原片。识别服务只读取编码后的视频。"""
from art import (sk, VALLEY, image, shape, draw, disk, flat, grad, oval, glow, blossom,
                 falling, sparkle, line, open_hand, col, ease, mix, sat, text)
from gesture_fixture import pinch
from math import pi, sin, cos, exp, atan2, degrees, radians, hypot
from pathlib import Path
import random
import argparse
import subprocess
import imageio_ffmpeg as ff

W, H = 960, 960 * 16 / 9
GOLD, PALE = 'eac280', 'fff5db'


def beat(t, a, b, c, d):
    return ease(a, b, t)*(1-ease(c, d, t))


def silk(c, x, y, w, h, r, p):
    c.drawRoundRect(sk.Rect.MakeXYWH(x, y, w, h), r, r, p)


def lantern(c, x, y, s, t):
    c.save()
    c.translate(x,y)
    c.scale(s,s)
    c.rotate(3.8*sin(t*1.3+x))
    line(c,0,-1390,0,-64,'6e3032',1,4)
    glow(c,0,0,158,'ffb94c',.47)
    oval(c,0,0,126,148,'822038')
    for i in range(5):
        r=57-i*10
        c.drawOval(sk.Rect.MakeXYWH(-r,-68,r*2,136),
                   grad(0,-66,0,68,['9b1831','ea4335','ff9556','c02b34','852039']))
        c.drawOval(sk.Rect.MakeXYWH(-r,-68,r*2,136),flat('ffd17b',.47,1.4))
    for y0 in [-75,61]:
        silk(c,-29,y0,58,15,5,grad(-29,0,29,0,['794135',GOLD,'915030']))
    glow(c,0,4,54,'ffc459',.74)
    blossom(c,0,0,21,-3,2)
    line(c,0,74,0,108,GOLD,1,3)
    disk(c,0,91,6,'9c2732')
    for k in range(-4,5):
        x1=k*2.3
        draw(c,shape((0,101),(x1,120,x1+6*sin(t+x),163-abs(k)*2)),flat('bb3540',1,2.3))
    c.restore()


def branch(c,x,y,scale,tilt,t):
    c.save()
    c.translate(x,y); c.rotate(tilt+sin(t*.68)*.9); c.scale(scale,abs(scale))
    for coords in [[(0,0),(93,45),(203,41),(277,92),(383,137),(490,152)],
                   [(153,42),(191,118),(241,146),(256,188)],
                   [(275,92),(319,58),(362,57),(419,24)],
                   [(55,32),(64,83),(112,111),(125,145)]]:
        for i,((a,b),(d,e)) in enumerate(zip(coords,coords[1:])):
            w=(len(coords)-i)**1.65*.96
            draw(c,shape((a,b),((a+d)/2,(b+e)/2+9-i*3,d,e)),flat('452230',1,w))
            line(c,a,b-w*.36,d,e-w*.32,'c6865e',.65,max(.6,w*.1))
    rng=random.Random(27)
    for i,(a,b) in enumerate([(46,34),(107,45),(192,44),(219,62),(254,93),(315,109),
                               (379,137),(431,140),(481,150),(196,117),(236,152),(256,186),
                               (320,64),(375,43),(422,24),(74,86),(108,111),(122,142)]):
        for j in range(3):
            u=a+rng.uniform(-26,24);v=b+rng.uniform(-28,22)
            line(c,a,b,u,v,'682e34',1,1.7)
            if j==0: disk(c,u,v,5.5,'b01635')
            else: blossom(c,u,v,rng.uniform(8,22),i*55+j*21, (i+j)%3)
    c.restore()


def room(c,t):
    # Distant mountains, sun, reflected light and nearer branches have different parallax.
    c.clear(col('fce5c8'))
    dusk=beat(t,8.65,10.2,13.3,15.6)
    night=ease(17.4,20.6,t)
    drift=sin(t*.27)*16
    c.drawRect(sk.Rect.MakeWH(W,H),grad(0,0,0,1150,['df948c','f8bc99','ffefd1','a6d0c0']))
    image(c,VALLEY,-260+drift,205,1940,970)
    c.drawRect(sk.Rect.MakeXYWH(0,201,W,384),grad(0,201,0,585,['f8b99a',('ffe8b7',0)]))
    c.drawRect(sk.Rect.MakeXYWH(0,952,W,760),grad(0,952,0,1660,[('296b6a',0),'2d7376','163942']))
    c.drawRect(sk.Rect.MakeWH(W,H),grad(0,0,0,1450,['38415f','818595','485469'],.46*dusk))
    c.drawRect(sk.Rect.MakeWH(W,H),grad(0,0,0,1400,['172a49','584566','dd7675','155462'],.83*night))
    yy=374+16*sin(.24*t)
    glow(c,760,yy,216,'ffd684',.79)
    disk(c,760,yy,95,'fff4cc',.93)
    for i in range(42):
        xx=(i*123+3*t)%1030-60
        y=831+(i*127)%275
        line(c,xx,y,xx+26+24*sin(i),y,'fff3cd',.29+.23*sin(t*1.8+i),2)
    for i in range(42):
        x=(i*199+sin(i+t*.68)*18)%950
        y=(1200+i*329-t*(11+i%4*8))%1220
        glow(c,x,y,8+6*(i%3),'ffdc87',(.16+night*.35)*(.7+.3*sin(i+t)))
        disk(c,x,y,1.9,'ffe89b',.6)
    for sign in (-1,1):
        c.save()
        if sign==1:c.translate(W,0);c.scale(-1,1)
        for k in range(2):
            x0=k*32-18
            c.drawRect(sk.Rect.MakeXYWH(x0,-1,22,H+1),grad(x0,0,x0+22,0,['3c2530','73393a','502838']))
            line(c,x0+2,0,x0+2,H,'ffd18b',.62,1.4)
        for i in range(7):
            for j in (0,1):
                x0=26+j*10
                draw(c,shape((x0,945+i*139),(x0+65,1014+i*139),(x0,1085+i*139)),flat('512536',1,6))
        c.restore()
    lantern(c,98,333,.78,t)
    lantern(c,909,555,.46,t+1)
    branch(c,-42,16,.99,3,t)
    branch(c,998,18,-.86,-6,t+1)
    for i in range(22):
        f=(t*(.05+.004*(i%4))+i*.31515)%1
        x=((97*i+f*86)%1056)-48+40*sin(f*8+i)
        y=f*1400
        if y<620 and abs(x-480)<192:continue
        if dusk>.25:
            line(c,x,y,x-8,y+27,'ffeedd',dusk*.6,1.8)
        else:
            falling(c,x,y,10+(i%3)*3,95*i+360*f,10*f+i,.57)


def robe(c,t):
    # Wing sleeves, double collar, sash and silk embroidered sprays.
    c.save()
    c.translate(480+7*sin(.73*t),654+4*sin(t*2))
    for m in (-1,1):
        c.save();c.scale(m,1)
        draw(c,shape((88,20),(157,52,251,50,278,149),(348,336,345,596,397,1030),
                     (198,1100),(164,631),(84,281),(88,20)),grad(114,210,322,190,
                     ['0d3f47','205a65','328887','16434d']),'133844',3)
        draw(c,shape((160,112),(273,130,252,653,326,1075)),flat('c0e5c7',.23,4))
        for i in range(8):
            blossom(c,259+i*9,621+i*55,11+5*(i%3),21*i,2,.34)
        c.restore()
    base=shape((-225,151),(-211,38,-114,73,-72,-21),(73,-21),
               (112,80,201,28,232,163),(231,330,183,435,175,533),
               (241,777,312,923,337,1100),(-347,1100),(-270,817,-186,660,-181,529),
               (-185,435,-240,271,-225,151))
    draw(c,base,grad(-230,0,241,0,['0b3643','186166','24817d','246d72','103648']),'183846',3)
    c.save();c.clipPath(base,True)
    for i in range(-9,10):
        draw(c,shape((18*i,145),(16*i,535,i*31+18*sin(.83*t+i),854,39*i,1088)),flat('0d3441',.29,9))
        draw(c,shape((18*i+9,145),(15*i,535,i*31+5,861,40*i,1088)),flat('f3dbac',.15,2))
    for a,b,s in [(-199,174,.68),(137,300,.85),(-135,748,.7),(104,905,.91)]:
        c.save();c.translate(a,b);c.scale(s,s)
        draw(c,shape((-15,269),(44,171,-39,117,52,0)),flat('ecc898',.68,2.6))
        for i in range(8):
            x=27+sin(i*1.8)*42;y=i*28
            line(c,3,y+30,x,y,'edcd86',.62,1.8)
            blossom(c,x,y,11+5*(i%3),33*i,2,.72)
        c.restore()
    c.restore()
    for m in (-1,1):
        c.save();c.scale(m,1)
        draw(c,shape((-75,-33),(-132,29),(-48,199,136,366),(174,346),(-42,119,-75,-33)),
             grad(-94,-12,97,342,['ebe2c2','fff7dc','b7d2be']),'916646',2)
        draw(c,shape((-124,44),(-42,209,143,361)),flat('c99855',1,5))
        draw(c,shape((-116,48),(-36,202,146,351)),flat('236360',1,6))
        c.restore()
    draw(c,shape((-76,-81),(-76,7,-65,32,0,159),(60,36,78,-2,75,-96)),
         grad(0,-72,0,135,['ba6c57','f7bda1','ffe4ba']))
    belt=shape((-189,480),(-56,506,73,512,191,466),(200,560),(7,615,-197,564),(-189,480))
    draw(c,belt,grad(-186,0,196,0,['5a1e36','bb3c47','db5650','831732']),'cf9d5a',4)
    for k in [503,546]:
        draw(c,shape((-190,k),(-8,k+35,194,k-7)),flat(GOLD,.9,3))
    for k in [-1,1]:
        draw(c,shape((0,517),(k*72,554,k*37,747,k*(62+6*sin(t)),840)),flat('a7313c',1,26))
    disk(c,0,534,43,'edc979');disk(c,0,534,38,'762037');blossom(c,0,534,37,12,2)
    c.restore()

def face(c,t):
    low=beat(t,9.35,10.35,12.1,13.95)
    joy=beat(t,5.15,6.9,8.5,9.8)+beat(t,13.2,15.6,17.3,18.6)+ease(19.7,22.1,t)
    shy=beat(t,.3,1.44,2.7,4.1)
    down=beat(t,.68,2,21.8,23.65)
    look=-shy+.86*beat(t,5.7,6.9,8.15,9.6)-.66*low+.7*beat(t,14.4,15.17,17,18.6)+.47*beat(t,19.0,20,21,22)
    blink=max(exp(-((t-at)/dur)**2) for at,dur in
              [(1.22,.072),(4.1,.06),(7.52,.09),(10.74,.19),(12.49,.085),(15.1,.064),
               (18.26,.079),(20.19,.135),(22.78,.098),(24.1,.16)])
    tilt=4*sin(.96*t)+5.4*look+3.8*joy-3.2*low
    c.save()
    c.translate(480+6*sin(.8*t)+14*look,444+11*down+19*low+5*sin(t*2.15))
    c.rotate(tilt)
    # swept bun, gold hair stick and double pendant
    hair=grad(-224,-304,162,163,['5b3642','36202e','211a29','472a35'])
    for k in range(2):
        c.drawOval(sk.Rect.MakeXYWH(-139+91*k,-297+12*k,181,171),hair)
        draw(c,shape((-103+88*k,-229),(-92+100*k,-284,5+94*k,-299,31+89*k,-246)),
             flat('aa7262',.45,5))
    line(c,-183,-173,191,-257,'693d2b',1,10)
    line(c,-183,-174,191,-257,GOLD,1,6)
    disk(c,193,-256,14,'f4d898')
    hairline=shape((-175,136),(-224,26,-201,-172,-94,-201),
                   (-27,-250,137,-229,173,-126),(218,-55,203,115,153,174),
                   (134,144,99,124,61,111),(-71,104),(-136,137,-165,139,-175,136))
    draw(c,hairline,hair,'432132',3)
    for d in (-1,1):
        c.save();c.scale(d,1)
        draw(c,shape((139,-5),(178,-41,196,22,157,62),(136,72,126,46,139,-5)),
             grad(147,-5,164,54,['f7b290','ea977f']),'af6052',2)
        draw(c,shape((158,29),(169,4,153,1)),flat('b8574e',.62,3))
        c.restore()
    # Jaw and highlights follow the face turn. Brows and eyelids move independently.
    c.save();c.translate(8*look,0)
    chin=165-6*low
    mask=shape((-151,-58),(-154,-160,-100,-189,0,-192),(123,-189,166,-132,152,-46),
               (143,49,136,98,58,142),(19,chin+10,-9,chin+13,-49,144),
               (-138,99,-145,47,-151,-58))
    draw(c,mask,grad(-124,-104,105,152,['e99079','ffdbbd','ffe9ce','ffd1ae','ef9678']),'a4544e',2.4)
    c.save();c.clipPath(mask,True)
    glow(c,-31,9,133,'fff7e1',.65)
    c.translate(look*8,10*down+6*low)
    for d in (-1,1):
        c.save();c.scale(d,1)
        glow(c,97,42,55,'f25158',.19+.12*joy)
        for i in range(3):
            line(c,87+i*10,38,83+i*10,43,'de806b',.39,1.5)
        brow=shape((31,-49-9*low),(56,-58-10*low,87,-70+6*low,116,-49),
                   (83,-58,59,-52,37,-43-9*low),(31,-49-9*low))
        draw(c,brow,flat('502733',.94))
        c.save();c.translate(0,3*low-3*joy)
        lid=(1-blink)*(.98-.22*joy-.24*low)
        corner=-3+5*low
        eye=shape((31,6),(41,4-41*lid,85,-15-34*lid,109,corner),
                  (85,24*lid+9,55,21*lid+10,31,6))
        if lid>.08:
            draw(c,eye,flat('fff9e8'))
            c.save();c.clipPath(eye,True)
            x=68+6.3*look*d;y=-3+5*down
            disk(c,x,y,23,'442032')
            c.drawCircle(x,y,20,grad(x,y-14,x,y+20,['21182a','602b37','b96132','ee9f48']))
            disk(c,x,y-3,11,'271526')
            disk(c,x-6*d,y-7,6,'fff8ed')
            disk(c,x+8*d,y+6,2.8,'ffdb96',.85)
            c.restore()
            draw(c,shape((33,8),(54,21*lid+7,80,22*lid+8,105,corner+2)),flat('7c3a41',.7,1.9))
        draw(c,shape((30,6),(46,4-41*lid,84,-15-34*lid,107,corner),
                     (115,corner+2,120,corner-7),(113,corner+7,106,corner+6),
                     (82,-7-34*lid,46,8-41*lid,30,6)),flat('381828'))
        draw(c,shape((89,-4-14*lid),(104,1-8*lid,114,corner-12)),flat('45182a',1,2.5))
        c.restore();c.restore()
    draw(c,shape((-3,23),(-9,47,-6,51,5,49)),flat('c3665d',.71,2.8))
    line(c,-2,28,0,37,'fff9df',.76,3)
    sy=84+3*low;smile=8+13*joy-14*low
    oval(c,0,sy+4,53,15,'f0897f',.78)
    draw(c,shape((-34,sy-smile*.51),(-12,sy+smile*.55,15,sy+smile*.55,34,sy-smile*.51),
                 (21,sy+1+16*joy,-22,sy+1+16*joy,-34,sy-smile*.51)),flat('a93845',.92))
    draw(c,shape((-35,sy-smile*.51),(-12,sy+smile*.65,15,sy+smile*.65,35,sy-smile*.51)),
         flat('933342',1,3))
    draw(c,shape((-9,sy+10+6*joy),(1,sy+13+5*joy,10,sy+9+6*joy)),flat('ffdbc1',.8,2))
    c.restore();c.restore()
    for d in (-1,1):
        c.save();c.scale(d,1)
        hairp=shape((-9,-173),(95,-246,195,-135,174,-17),(161,44,146,57,147,104),
                     (130,56,155,-41,113,-72),(59,-87,17,-110,-9,-173))
        draw(c,hairp,hair)
        for j in range(5):
            draw(c,shape((5,-163-j*5),(37+j*19,-101,140+j*9,-135,150+j*5,-36)),
                 flat('edb083',.14+j*.04,1+j*.5))
        draw(c,shape((148,-67),(137,59,122,121,184+15*sin(t+d),192)),
             flat('492333',.8,3.4))
        x=161
        c.save();c.translate(x,52);c.rotate(-tilt*d+3*sin(t*3+d))
        disk(c,0,0,9,GOLD);disk(c,-2,-2,4,PALE)
        line(c,0,6,0,63,GOLD,1,2.6);disk(c,0,29,4,'fbdf98')
        draw(c,shape((0,50),(39,108,-39,108,0,50)),grad(0,49,0,94,['ffe599','55b5a0','176971']),GOLD,2)
        c.restore();c.restore()
    draw(c,shape((-86,-160),(-51,-215,34,-211,66,-157),(11,-131,-68,-142,-86,-160)),hair)
    draw(c,shape((-40,-179),(-81,-114,-95,-116,-134,-76),
                 (-55,-95,-4,-123,20,-168)),hair)
    blossom(c,0,-73,14,3,0)
    for j,(x,y,r) in enumerate([(-164,-133,39),(-126,-178,33),(-192,-167,19),(-122,-119,19),(-92,-186,15)]):
        blossom(c,x,y,r,j*40,j%3)
    for j in range(3):
        x=-181-j*13
        y=-117-j*8
        xx=x+5*sin(t*1.7+j)+tilt
        yy=y+66+j*22
        line(c,x,y,xx,yy,GOLD,1,2.1)
        disk(c,xx,yy,6,'fff0c9')
        disk(c,xx,yy+14,4.6,'c93446')
    c.restore()


def cuff(c):
    # Cloth below the cuff is drawn with the bent forearm, separately from this rigid bangle.
    shape1=shape((-77,-13),(4,12,77,-13),(84,83),(2,109,-84,83),(-77,-13))
    draw(c,shape1,grad(-80,0,81,0,['103843','248481','113444']),'123b44',2)
    for y in [-8,-1,63,72]:
        draw(c,shape((-77,y),(4,y+25,77,y)),flat(GOLD,.95,2))
    blossom(c,0,35,24,15,2)
    for m in (-1,1):
        disk(c,45*m,36,4,GOLD)


def arm(c,side,x,y,deg,s=1):
    # The elbow stays near the hip while the forearm sweeps. The cuff follows the wrist.
    across=sat((side*(480-x)+64)/251)
    ex=480+side*(286+24*sin(y*.008)-89*across)
    ey=max(1170,min(1510,y+256))+across*39
    dx,dy=ex-x,ey-y
    a=radians(90+deg)
    px,py=cos(a),sin(a)
    qx,qy=sin(a),-cos(a)
    w=s*75
    x1,y1=x+px*18,y+py*18
    bx,by=x+px*107,y+py*107
    # The elbow end turns with the forearm, so a horizontal sweep retains its volume.
    length=max(1,hypot(dx,dy))
    ux,uy=dx/length,dy/length
    nx,ny=uy,-ux
    def elbow(k,extension):
        return ex+nx*k+ux*extension,ey+ny*k+uy*extension
    path=shape((x1-w*qx,y1-w*qy),(bx-w*qx,by-w*qy,*elbow(-128,-156),*elbow(-124,0)),
               (*elbow(-120,140),*elbow(116,140),*elbow(124,0)),
               (*elbow(132,-157),bx+w*qx,by+w*qy,x1+w*qx,y1+w*qy),
               (x1-w*qx,y1-w*qy))
    draw(c,path,grad(ex-121,ey,ex+126,ey,['0b3845','26706c','318b7b','184652']),'163946',3)
    c.save();c.clipPath(path,True)
    for j in range(-3,4):
        k=j/4
        draw(c,shape((x1+w*qx*k,y1+w*qy*k),(bx+w*qx*k,by+w*qy*k,*elbow(148*k,-122),*elbow(133*k,95))),
             flat('e1c992',.29,2.3))
    for j in range(8):
        u=.22+j*.076
        px0=mix(x,ex,u)+sin(j*2.3)*42
        py0=mix(y,ey,u)+j%2*21
        blossom(c,px0,py0,12+j%3*5,53*j,2,.35)
    c.restore()


def grasp(c,side,x,y,gap,s):
    arm(c,side,x+side*196.84*s, y+128.18*s, -32*side,s)
    c.save();c.translate(x,y);c.scale(s,s);c.translate(0,-606)
    pinch(c,0,side<0,gap,cuff=cuff)
    c.restore()


def hands(c,t):
    # Lift, pinch, move halfway, hold, finish. The fingers remain visible through the whole move.
    for i,(a,b) in enumerate([(3.23,4.24),(12.35,13.45)]):
        p=t-b
        reach=beat(t,a-.3,a+.6,b+2.56,b+3.89)
        if i==0 and t<a+.53:
            # One moving hand traces a shallow S. The second hand joins it from below.
            for side in [1,-1]:
                if side<0:
                    u=ease(.65,2.91,t)
                    x=235+256*u+95*sin(2*pi*u)
                    y=817-73*sin(pi*u)+44*sin(2*pi*u)+1230*(1-ease(.15,1.03,t))
                    e=ease(2.91,3.76,t)
                    grasp(c,side,mix(x,407,e),mix(y,794,e),.12+.75*(1-ease(.53,.99,t)),.74)
                else:
                    e=ease(2.92,3.76,t)
                    grasp(c,side,553+53*(1-e),794+1210*(1-e),.72*(1-e),.74)
            return
        if reach<=0:continue
        u=.48*ease(0,.74,p)+.52*ease(1.17,2.03,p)
        dx=73+155*u
        for side in [-1,1]:
            grasp(c,side,480+side*(dx+42*(1-reach)),794+1220*(1-reach)-21*u+
                  side*6*sin(pi*u),.025+.76*max(1-ease(-.84,-.27,p),ease(2.38,2.82,p)),.74)
    for a in (8.72,18.65):
        dt=t-a
        k=beat(dt,-1.02,-.22,.93,1.91)
        if k<=0:continue
        u=ease(0,.76,dt)
        x=724-431*u; y=944-29*sin(u*pi)+1110*(1-k)
        s=.84;angle=6-24*u
        arm(c,1,x,y,angle,s)
        open_hand(c,x,y,angle,s,False,cuff)
    if t>=20.8:
        u=ease(21.45,23.38,t)
        k=beat(t,20.83,21.65,23.63,24.79)
        x=310-84*sin(1.6*pi*u)
        y=854+77*sin(pi*u*1.65)+1210*(1-k)
        grasp(c,-1,x,y,.085,.71)


def shot(c,t):
    room(c,t)
    # Loose strands swing behind the shoulders.
    for m in [-1,1]:
        x=480+137*m+6*sin(t*.8)
        d=44*sin(1.4*t+m*.3)
        draw(c,shape((x,347),(x+102*m,489,x+23*m,803,x+120*m+d,922),
                     (x-64*m+d,807,x-76*m,635,x,347)),
             grad(x,470,x,880,['231c2d','4b2936','673944']))
    robe(c,t)
    face(c,t)
    hands(c,t)
    for i in range(7):
        u=(t*.163+i*.261)%1
        x=(103*i+65*sin(i+4*u))%195
        if i%2:x=960-x
        falling(c,x,u*1840-60,27+i%3*9,i*89+u*366,9*u+i,.52)


def frame(t,w=720,h=1280):
    s=sk.Surface(w,h)
    c=s.getCanvas()
    c.scale(w/W,h/H)
    shot(c,t)
    return s


def encode(file, seconds=25, fps=30):
    args=[ff.get_ffmpeg_exe(),'-hide_banner','-loglevel','error','-n',
          '-f','rawvideo','-pix_fmt','rgba','-s','720x1280','-r',str(fps),'-i','pipe:0',
          '-an','-c:v','libx264','-threads','3','-crf','16','-g','30','-preset','veryfast',
          '-pix_fmt','yuv420p','-movflags','+faststart',str(file)]
    with subprocess.Popen(args,stdin=subprocess.PIPE) as enc:
        for i in range(seconds*fps):
            enc.stdin.write(frame(i/fps).toarray(colorType=sk.kRGBA_8888_ColorType).tobytes())
        enc.stdin.close()
        if enc.wait():raise RuntimeError('无法输出原片')


if __name__=='__main__':
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('dest',type=Path)
    p.add_argument('--proof',action='store_true')
    p.add_argument('--seconds',type=int,choices=(25,30),default=25)
    args=p.parse_args()
    if args.proof:
        for time in [0,2,4,6,9,11,14,17,22,24]:
            frame(time,360,640).makeImageSnapshot().save(str(args.dest/f'f{time}.png'),sk.kPNG)
    else:
        encode(args.dest,args.seconds)

