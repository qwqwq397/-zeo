"""《指尖开梅》分镜概念片。动作来自确定的关键帧，不调用识别模型。"""
from art import *
import random
import argparse

DURATION=20
def heart(u):
    a=pi+2*pi*u
    return (480+236*sin(a)**3,
            535-14*(13*cos(a)-5*cos(2*a)-2*cos(3*a)-cos(4*a)))

def choreograph(t):
    tx,ty=heart(ease(.9,4.9,t))
    start=ease(-.4,.86,t)
    x=mix(-128,tx,start);y=mix(1040,ty,start)
    close=ease(4.96,6.04,t)
    pinch=ease(5.86,6.38,t)
    pull=ease(6.48,8.26,t)
    letgo=ease(10.46,11,t)
    escape=ease(10.65,11.89,t)
    sw=sin(t*2.32)*pull
    mid=480+10*sw
    half=32+263*pull
    top=542-177*pull
    yy=top+10*sin(t*1.9)*pull
    # 设定的是手势锚点。双手捏合时用两个锚点作为照片的上角。
    left=(mix(x+36,mid-half,close)-escape*375,
          mix(y+58,yy-11*sw,close)+escape*464)
    right=(mix(1210,mid+half,ease(4.63,6.03,t))+escape*375,
           mix(1025,yy+11*sw,ease(4.63,6.03,t))+escape*464)
    return (*left,*right,1-pinch+letgo,-32*(1-close))

tracks=[choreograph(k/15) for k in range(15*DURATION+1)]
def pose(t):
    u=t*15;i=int(u)
    return tuple(mix(a,b,u-i) for a,b in zip(tracks[i],tracks[min(i+1,len(tracks)-1)]))

def heart_trail(c,t):
    if t<.9 or t>6.41:return
    u=ease(.9,4.9,t)
    a=1-ease(4.95,6.35,t)
    pts=sk.Path().moveTo(*heart(0))
    for i in range(1,int(u*120)+1):
        pts.lineTo(*heart(i/120))
    for w,h,b in [(16,'fff098',.23),(8,'fff5cf',.61),(3.2,'cb573f',.87)]:
        draw(c,pts,flat(h,b*a,w))
    for i in range(42):
        k=(i+.5)/42
        if k>u:break
        x,y=heart(k)
        r=(16+i*11%5+7*sin(i*57))*ease(0,.026,u-k)
        v=ease(4.99,6.44,t)
        glow(c,x,y,r*1.7,'ffce82',a*.9)
        blossom(c,mix(x,480,v),mix(y,538,v),r,26*t+78*i,(i*13%7)%3,a)
        sparkle(c,x+21*sin(i),y-21*cos(i),8+5*sin(5*t+i),a)

def photo(c,t):
    if t<6.25 or t>=12:return
    ax,ay,bx,by,*_=pose(min(10.5,t))
    u=ease(6.29,7.84,t);fade=ease(10.99,11.97,t)
    w=hypot(bx-ax,by-ay)
    height=486*(.32+u*.68)
    angle=math.degrees(math.atan2(by-ay,bx-ax))
    c.save();c.translate((ax+bx)*.5,(ay+by)*.5+fade*48);c.rotate(angle)
    a=(1-fade)*ease(6.25,6.74,t)
    if a>0:
        for i in range(10,0,-1):
            c.drawRoundRect(sk.Rect.MakeXYWH(-w/2-i*1.2,8-i,w+i*2.4,height+2*i),18,18,flat('6c3026',.031*a))
        c.save()
        c.clipRRect(sk.RRect.MakeRectXY(sk.Rect.MakeXYWH(-w/2,0,w,height),11,11),True)
        # 固定相框比例，开幕时只改变裁剪区域。离场时统一淡出。
        c.saveLayer(None,flat('ffffff',a))
        c.drawRect(sk.Rect.MakeXYWH(-295,0,590,486),flat('fff1d4'))
        image(c,MEMORY,-283,12,566,424.5)
        text(c,'那天的梅花酥，我们一人一半。',0,469,23,ink,1,3)
        c.restore()
        for side in [-1,1]:
            xx=side*w/2
            p=grad(xx,0,xx-side*80,0,['ffe895',('ffed9b',0)],(.83-.72*u)*a)
            c.drawRect(sk.Rect.MakeXYWH(xx-80 if side>0 else xx,0,80,height),p)
        c.restore()
    for j in range(105):
        dt=t-10.85-.64*((j*19)%107)/107
        if 0<dt<1.1:
            v=dt/1.1
            x=(j*89%593)-290+sin(j*5)*117*v
            y=(j*228%487)-144*v+197*v*v
            falling(c,x,y,17+j%14,j*59+320*v,j+v*4,sin(v*pi))
    c.restore()

def hands(c,t):
    if t>=11.95:return
    ax,ay,bx,by,g,tilt=pose(t)
    for side,(x,y) in enumerate(((ax,ay),(bx,by))):
        if x<-140 or x>1100:continue
        scale=.91
        tilt=tilt if not side else 0
        pinch_hand(c,x,y,g,side,scale,tilt)
        dist=75*g*scale
        u=x+(-1 if side else 1)*sin(radians(tilt))*dist
        v=y-cos(radians(tilt))*dist
        k=1-ease(10.82,11.94,t)
        glow(c,u,v,83,'ffe68a',k)
        blossom(c,u,v,(28+9*(1-g)+2*sin(7*t))*k,t*50+20*side,side)
        for j in range(9):
            r=41+16*sin(2*t+j*10);a=2*pi*j/9+.6*t
            sparkle(c,u+r*cos(a),v+r*sin(a),8+4*sin(j+t*4),k)

# 各级枝条均按长度生长，子枝从主干上已经长出的节点开始。
rng=random.Random(125)
branches=[];buds=[];leaves=[]
def branch(knots,w,birth,speed):
    pts=[]
    for n,((x1,y1),(x2,y2)) in enumerate(zip(knots,knots[1:])):
        for k in range(7):
            u=k/7
            noise=sin(pi*u)
            pts.append((mix(x1,x2,u)+noise*rng.uniform(-2,2),mix(y1,y2,u)+noise*rng.uniform(-1.6,1.6)))
    pts.append(knots[-1])
    path=[]
    for j,(x,y) in enumerate(pts):
        v=j/(len(pts)-1);current=birth+speed*v
        path.append((x,y,w*(1-v*.87),current))
        if (j>2 and j%6==0 or j==len(pts)-1) and w<=14:
            z=rng.choice([-1,1])
            leaves.append((x,y,rng.randint(12,37)*z,current+.07))
            buds.append((x+rng.uniform(-9,9),y+rng.uniform(-8,3),rng.uniform(10,27),
                         rng.randint(0,359),rng.choice([0,0,0,1,1,2]),current+rng.uniform(.18,1.03)))
    branches.append(path)

branch([(0,0),(-21,-53),(-25,-107),(21,-168),(35,-218),(5,-271),(-5,-307),(38,-372),(32,-407)],34,0,2.2)
branch([(-25,-107),(-88,-153),(-119,-210),(-201,-235),(-246,-276)],14,.57,1.35)
branch([(-121,-210),(-113,-283),(-143,-332),(-128,-387)],9,1.35,1.04)
branch([(-180,-229),(-222,-208),(-275,-222),(-317,-204)],7,1.57,1.18)
branch([(-113,-283),(-179,-322),(-192,-370)],6,1.67,1.04)
branch([(-245,-275),(-243,-327),(-271,-355)],6,1.9,.98)
branch([(-119,-205),(-93,-217),(-63,-252)],5,1.46,.85)
branch([(34,-217),(88,-246),(159,-244),(198,-295),(274,-322),(307,-365)],14,1.14,1.46)
branch([(159,-244),(204,-215),(272,-216),(320,-176)],8,1.81,1.17)
branch([(198,-295),(183,-351),(227,-400)],8,2.08,1.09)
branch([(88,-245),(139,-332),(141,-384),(177,-452)],9,1.78,1.5)
branch([(-5,-307),(-55,-366),(-69,-437),(-117,-461)],8,1.71,1.36)
branch([(32,-405),(21,-457),(54,-503),(115,-525)],9,2.22,1.08)
branch([(34,-372),(84,-388),(102,-425)],6,2.04,1.02)
branch([(-56,-365),(-16,-418),(-28,-499)],6,2.25,1.27)
branch([(48,-496),(43,-546),(0,-571)],6,3.17,.71)
branch([(21,-168),(85,-122),(154,-161),(212,-144)],10,.98,1.9)

def tree(c,t):
    if t<11.4:return
    y=875+375*(1-ease(11.45,12.79,t))+5*sin(2*t)
    cupped(c,0,y);cupped(c,1,y)
    if t<12.36:return
    age=t-12.95
    c.save();c.translate(480,y-11)
    glow(c,0,0,148,'ffe28d',.94*ease(-.6,0,age))
    c.scale(1+.012*sin(t*1.9),1)
    for path in branches:
        for (x,y,w,d),(x2,y2,ww,d2) in zip(path,path[1:]):
            f=sat((age-d)/(d2-d))
            if f<=0:break
            px=mix(x,x2,f);py=mix(y,y2,f)
            line(c,x,y,px,py,'512a2a',1,w)
            line(c,x-w*.16,y,px-ww*.16,py,'a46041',.78,max(1,w*.27))
    for x,y,ang,d in leaves:
        k=ease(d,d+.34,age)
        if not k:continue
        c.save();c.translate(x,y);c.rotate(ang*2+4*sin(t*3+x));c.scale(k,k)
        draw(c,shape((0,0),(-13,-9,-7,-18,0,-32),(11,-19,9,-8,0,0)),grad(0,-32,0,0,['81a478','145954']))
        line(c,0,0,0,-24,'d7c579',.67,1)
        c.restore()
    for j,(x,y,r,a,style,d) in enumerate(buds):
        u=ease(d-.2,d+.42,age)
        if not u:continue
        x+=sin(t*2+j)*1.5;y+=cos(t*2.5+j)*1.2
        blossom(c,x,y,r*(u+.1*sin(u*pi)),a+u*26,style)
        if j%3==0:sparkle(c,x+r*.8,y-r*.8,r*.67*(.53+.47*sin(j+t*3)),u)
    glow(c,0,0,97,'ffe591',.82)
    blossom(c,0,-5,36*ease(-.59,-.03,age),50*t,1)
    c.restore()
    for j in range(29):
        u=(j*.39+t*.3)%1
        sparkle(c,480+sin(j)*u*332,866-540*u,5+j%7,sin(pi*u)*ease(0,3,age))

def render(c,t):
    stage(c,t)
    heart_trail(c,t)
    photo(c,t)
    hands(c,t)
    if 11.03<t<13.05:
        v=ease(11.03,12.78,t)
        x=480+78*sin(2*pi*v)
        y=501+361*v
        a=ease(11.03,11.45,t)*(1-ease(12.55,13.05,t))
        for j in range(15):
            k=max(0,v-.006*j)
            sparkle(c,480+78*sin(2*pi*k),501+361*k,11-j*.6,a)
        glow(c,x,y,93,'ffe49c',a)
        blossom(c,x,y,31,400*v,1,a)
    tree(c,t)
    ribbon(c)
    title_mark(c)
    c.save();c.translate(250,0);c.scale(.74,.86);twig(c);c.restore()
    chapters=[
        (0,1.95,'指尖开梅','我把想说的话，藏在花里。'),
        (1.95,5.27,'画一颗心','食指划过，沿途开梅'),
        (5.27,6.94,'拈一朵梅','双手各自捏住一朵花'),
        (6.94,10.68,'展开那天','向两侧拉开，重见那一刻'),
        (10.68,12.7,'花落成种','松开手，让花瓣落回掌心'),
        (12.7,17.25,'掌心生梅','双手托起，一树梅花慢慢长大'),
        (17.25,20.01,'我爱你 · 梅间','把相爱的日子，养成一树花。')]
    for i,(a,b,title,caption) in enumerate(chapters):
        if a<=t<b:
            k=ease(a,a+.25,t) if i>0 else 1
            k*=1-ease(b-.22,b,t) if i<6 else 1
            text(c,title,480,171+(1-k)*10,73 if i<6 else 63,ink,k,10 if i<6 else 4)
            text(c,caption,480,1073-(1-k)*9,39,cream,k,3)
            break
    text(c,'日 常 点 滴     /     手 势 概 念 片',480,1139,23,'f6d393',.94,1,True)
    for j in range(7):
        disk(c,480+(j-3)*30,231,4.5 if i==j else 3.2,'a6313f',1 if j==i else .32)
    if t>19.5:c.drawRect(sk.Rect.MakeWH(W,H),flat('361725',.19*ease(19.5,20,t)))

if __name__=='__main__':
    p=argparse.ArgumentParser()
    p.add_argument('--frames',type=float,nargs='+')
    args=p.parse_args()
    if args.frames:
        for t in args.frames:
            if not 0<=t<DURATION:raise ValueError('超出时间范围')
            s=sk.Surface(480,600);c=s.getCanvas();c.scale(.5,.5);render(c,t)
            s.makeImageSnapshot().save(f'preview-{t:g}.png',sk.kPNG)
    else:
        export(OUT/'指尖开梅.mp4',render,DURATION)

