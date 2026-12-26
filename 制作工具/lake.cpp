#include <CoreGraphics/CoreGraphics.h>
#include <cstdint>
#include <cstdio>
#include <cmath>
#include <algorithm>
#include <array>
#include <random>

using namespace std;
static constexpr int W=720,H=900,Y=579;
static constexpr double T = M_PI*2;
using V = CGPoint;
using C = uint32_t;
CGColorSpaceRef cs;
CGContextRef ctx;
struct Bgr { uint8_t b,g,r,a; };
Bgr buffer[H][W], mirror[H][W];
mt19937 engine;
double unit(){return double(engine())/engine.max();}
double mix(double a,double b,double t){return a+(b-a)*t;}
double roll(double low,double high){return mix(low,high,unit());}
double clamp(double a){return min(1.,max(0.,a));}
int in(int a,int b){return a+int(roll(0,b-a));}
double fract(double f){return f-floor(f);}
void save(){CGContextSaveGState(ctx);}
void pop(){CGContextRestoreGState(ctx);}
void move(double x,double y){CGContextTranslateCTM(ctx,x,y);}
void scale(double x,double y){CGContextScaleCTM(ctx,x,y);}
void rotate(double theta){CGContextRotateCTM(ctx,theta);}
void alpha(double a){CGContextSetAlpha(ctx,a);}
double R(C c){return ((c >> 16)&255)/255.;}
double G(C c){return ((c >> 8)&255)/255.;}
double B(C c){return (c&255)/255.;}
void paint(C c,double a=1){CGContextSetRGBFillColor(ctx,R(c),G(c),B(c),a);}
void setOutline(C c,double w,double a=1){CGContextSetRGBStrokeColor(ctx,R(c),G(c),B(c),a);CGContextSetLineWidth(ctx,w);}
void rect(double x,double y,double w,double h,C c,double a=1){paint(c,a);CGContextFillRect(ctx,CGRectMake(x,y,w,h));}
void oval(double x,double y,double w,double h,C c,double a=1){paint(c,a);CGContextFillEllipseInRect(ctx,CGRectMake(x-w,y-h,2*w,2*h));}
void dot(double x,double y,double r,C c,double a=1){oval(x,y,r,r,c,a);}
void begin(){CGContextBeginPath(ctx);}
void m(double x,double y){CGContextMoveToPoint(ctx,x,y);}
void l(double x,double y){CGContextAddLineToPoint(ctx,x,y);}
void q(double x,double y,double a,double b){CGContextAddQuadCurveToPoint(ctx,x,y,a,b);}
void b(double x,double y,double a,double f,double d,double e){CGContextAddCurveToPoint(ctx,x,y,a,f,d,e);}
void stroke(C c,double w,double a=1){setOutline(c,w,a);CGContextStrokePath(ctx);}
void line(double x,double y,double a,double d,C c,double w=1,double opacity=1){begin();m(x,y);l(a,d);stroke(c,w,opacity);}
void fill(C c,double a=1){paint(c,a);CGContextFillPath(ctx);}
void poly(initializer_list<V> pts, C c,double a=1){begin();CGContextAddLines(ctx,pts.begin(),pts.size());fill(c,a);}
CGGradientRef grad(C a, C d, double aa=1,double ad=1) {
  double pix[8]={R(a),G(a),B(a),aa,R(d),G(d),B(d),ad};
  return CGGradientCreateWithColorComponents(cs,pix,nullptr,2);
}
void layer(double top,double bot,C a,C d,double aa=1,double ad=1){
  auto g=grad(a,d,aa,ad);
  CGContextDrawLinearGradient(ctx,g,V{0.,top},V{0.,bot},0);
  CGGradientRelease(g);
}
void halo(double x,double y,double r,C c,double brightness=1){
  auto g=grad(c,c,brightness,0);
  CGContextDrawRadialGradient(ctx,g,V{x,y},0,V{x,y},r,0);
  CGGradientRelease(g);
}
void flare(double x,double y,double r,double v){
  halo(x,y, r*4,0xffbb67,.28*v);
  dot(x,y,r*.64,0xffdf8c,.9*v);
  dot(x,y,r*.34,0xfffada,v);
}
void cloud(double x,double y,double sx,C c,double a){
  save();move(x,y);scale(sx,sx);
  for(int i=0;i<37;i++){
    double dx=roll(-110,110);
    oval(dx,roll(-8,8)*sin((dx+110)*M_PI/220)+sin(dx*.07)*1.8,roll(4,60),roll(.5,5),c,a*roll(.12,.45));
  }
  pop();
}
void sky(double t){
  layer(-1,303,0x090E32,0x245383);
  layer(302,543,0x245383,0xc29bae);
  layer(542,580,0xc29bae,0xf9bc94);
  for(int i=0;i<370;i++){
    double x=roll(-15,735),y=roll(-10,457);
    double s=roll(.32,1.39);
    double v=(.5+.5*cos(roll(0,T)+in(1,4)*t))*clamp((422-y)*.005);
    dot(x,y,s,0xfff8d6,.17+.71*v);
    if(s>1.12){
      halo(x,y,s*5,0xffbc84,.4*v);
      if(i%7==2) {
        line(x-5,y,x+5,y,0xfff3db,.8,v*.8);
        line(x,y-6,x,y+6,0xfff3db,.77,v*.9);
      }
    }
  }
  double x=397+1.6*sin(t),y=285;
  halo(x,y,360,0xffba88,.47);
  halo(x,y,248,0xffcf8e,.5);
  halo(x,y,170,0xffd58c,.8);
  dot(x,y,116.7,0xffebba,.44);
  dot(x,y,114.8,0xfff7d6);
  save();
  CGContextAddEllipseInRect(ctx,CGRectMake(x-114.,y-114.,228,228));
  CGContextClip(ctx);
  layer(y-115,y+115,0xfff7d9,0xffdba4);
  for(int i=0;i<45;i++) {
    double xx=roll(x-115,x+115),yy=roll(y-115,y+115);
    dot(xx,yy,roll(6,31),0xfffcec,roll(.01,.14));
  }
  pop();
  for(int i=0;i<13;i++) {
    double xx=roll(-60,770)+17*cos(t+i*.7),yy=roll(186,427);
    cloud(xx,yy,roll(.7,1.9),0xffecbe,roll(.025,.12));
  }
  cloud(310+14*cos(t),349,1.7,0xffdfab,.18);
  cloud(495+12*sin(t),367,.8,0xffe3b9,.3);
  for(int i=0;i<5;i++){
    double xx=403+i*19+9*sin(t+.2*i),yy=260+7*sin(i*2.+t)*1+23*abs(i-2)/2.;
    double s=(i==2?1.:.6);
    double u=cos(t*6+i)*6;
    save();move(xx,yy);scale(s,s);
    begin();m(-11,u*.85);q(-3,u-3,0,1);q(4,u-5,11,u-3);q(4,u-3,1,4);l(-1,4);q(-5,u-1,-11,u);
    fill(0x864143,.9);
    pop();
  }
}
void ridge(initializer_list<V> points,C c,C d,double drift){
  int n=int(points.size());
  save(); move(drift,0);
  auto edge=points.begin();
  begin();m(-80,630);
  for(int j=1;j<n;j++) {
    V a=edge[j-1],b=edge[j];
    int segments=max(1,int((b.x-a.x)/2));
    double jitter=0;
    for(int i=0;i<segments;i++) {
      double k=double(i)/segments,x=mix(a.x,b.x,k);
      jitter= .8*jitter+roll(-1.6,1.6);
      double z=mix(a.y,b.y,k)+3*sin(.204*x)+1.3*sin(.42*x)+jitter;
      l(x,z);
    }
  }
  l(811,640);CGContextClosePath(ctx);CGContextClip(ctx);
  rect(-200,100,1100,550,c);
  layer(405,595,c,d);
  for(auto p:points){
    poly({{p.x,p.y-13},{p.x-20,p.y+97},{p.x-93,604},{p.x-49,599},{p.x+7,p.y+69}},0xffdabb,.07);
    for(int i=0;i<35;i++){
      double x=p.x+roll(-24,32), y=p.y+roll(-16,13);
      line(x,y,x-roll(4,42),y+roll(10,88),0xfff5dd,roll(.6,2),roll(.02,.07));
    }
  }
  pop();
}
void pine(double x,double y,double h,C c){
  double s=h*.015;
  save();move(x,y);scale(s,s);rotate(roll(-.14,.14));
  poly({{-3,2},{0,-70},{3,2}},c);
  for(int i=0;i<5;i++){
    double p=i*11-64,r=7+i*2;
    for(int j=-1;j<=1;j+=2){
      poly({{0,p-7},{j*r*.7,p+3},{j*1.33*r,p+6},{0,p+4}},c);
      for(int m=0;m<9;m++){
        double dx=unit(),u=j*dx*r,dy=p-4+(dx*11);
        line(u,dy,u+j*3.5,dy-roll(-3,3),c,roll(.4,2));
      }
    }
  }
  pop();
}
void temple(double x,double y,double s,double t){
  save(); move(x,y);scale(s,s);
  const C shadow=0x101e36, tile=0x19223a;
  line(0,-142,0,0,shadow,2.7);
  for(int j=0;j<4;j++) oval(0,-139+j*5,1+j*.7,1.5,tile);
  for(int i=0;i<5;i++){
    double e=.55+(4-i)*.12;
    save();move(0,-i*24);scale(e,1);
    rect(-24,-21,48,24,0x231831);
    for(int j=0;j<8;j++) {
      rect(-22+j*6,-13,3,7,0xfca452,.66+.22*sin(i+t*3+j*2));
      line(-20+j*6,-13,-20+j*6,-10,0xfff8ba,1.2);
    }
    rect(-30,-4,60,2,shadow);
    begin();m(-43,-25);q(-28,-13,-3,-31);q(1,-35,5,-31);q(27,-13,43,-25);
    l(34,-18);q(1,-13,-34,-18);fill(tile);
    begin();m(-42,-25);q(-24,-13,-2,-31);q(1,-35,5,-31);q(27,-13,43,-25);stroke(0xa86d5e,1.2);
    for(int j : {-1,1}){flare(34*j,-15,2.7,.9);line(35*j,-21,35*j,-18,shadow);}
    pop();
  }
  halo(0,-37,58,0xe06735,.2);
  pop();
}
void mountains(double t){
  ridge({{-40,311},{12,304},{107,365},{135,349},{182,380},{238,398},{291,375},{327,410},{397,452},{461,396},{511,410},{546,383},{581,359},{627,375},{711,302},{760,317}},0x655e7e,0xd8afbb,2*sin(t));
  layer(368,571,0xffd6bb,0xffb187,0,.54);
  ridge({{-40,321},{36,367},{63,352},{101,414},{153,388},{202,444},{242,418},{278,444},{336,471},{374,508},{429,473},{476,460},{523,426},{592,423},{617,393},{660,419},{698,391},{768,345}},0x3d5374,0xb992a0,4*sin(t));
  layer(418,571,0xffddc7,0xffd1b3,0,.56);
  ridge({{-50,320},{43,431},{89,414},{131,451},{195,483},{236,512},{304,519},{362,543},{413,529},{489,516},{539,493},{608,479},{655,459},{695,469},{760,409}},0x263f5e,0x7083a1,7*sin(t));
  layer(472,572,0xffead6,0xffceb5,0,.52);
  for(int i=0;i<13;i++) cloud(roll(-25,780)+18*sin(t+i),roll(497,558),roll(.6,1.45),0xffe8d1,.11);
  double parallax=9*sin(t);
  save(); move(parallax,0);
  temple(582,512,.83,t);
  temple(123,529,.42,t);
  const C jade=0x132940;
  for(int i=0;i<155;i++){
    double x=roll(-25,757);
    if(x>250 && x<443) continue;
    double y=x<266?461+x*.4:556-(x-434)*.28;
    pine(x,y+9,roll(12,35),jade);
  }
  poly({{-50,440},{122,514},{273,571},{230,581},{-45,591}},jade);
  poly({{434,558},{701,478},{777,406},{780,595},{381,588}},jade);
  for(int j=0;j<26;j++){
    double x=roll(-9,780);
    if(x>254 && x<458) continue;
    double y=x<255?501+x*.24:570-(x-432)*.16;
    double w=roll(18,43);
    rect(x-w/2,y,w,22,0x24243b);
    poly({{x-w*.72,y+2},{x-3,y-11},{x+w*.68,y+2}},0x101a2c);
    for(int k=0;k<4;k++){
      rect(x-w*.45+w*.22*k,y+6,4,9,0xffb162,roll(.35,.95));
    }
    halo(x,y+12,26,0xff7436,.28);
  }
  for(int i=0;i<11;i++) {
    double x=roll(-22,770);
    if(x>260&&x<423) continue;
    oval(x,570,roll(56,127),roll(6,14),0x151f36);
  }
  layer(546,580,0x9acbda,0x6587a4,0,.33);
  for(int i=0;i<49;i++){
    double x=roll(-16,745);
    if(x>261&&x<453)continue;
    flare(x,roll(562,577),roll(1,4),roll(.62,.93));
  }
  pop();
  for(int i=0;i<12;i++){
    cloud(roll(0,755)+12*sin(t+i),roll(566,581),roll(.33,1.1),0xffdfce,.13);
  }
}
void lantern(double x,double y,double s,double tilt,double a,double t){
  save();move(x,y);rotate(tilt);scale(s,s);alpha(a);
  double glow= .82+.12*sin(t*3)+.04*sin(t*13);
  CGContextSetBlendMode(ctx,kCGBlendModeScreen);
  halo(0,22,142,0xff7337,.26*glow);
  halo(0,21,86,0xff5a26,.64*glow);
  CGContextSetBlendMode(ctx,kCGBlendModeNormal);
  save();begin();m(-38,-36);b(-42,-73,45,-68,39,-33);q(43,-12,24,42);
  q(0,55,-23,42);q(-39,10,-38,-36);CGContextClosePath(ctx);CGContextClip(ctx);
  layer(-72,6,0xc61727,0xfe6321);
  layer(5,56,0xfe6321,0xffeb79);
  halo(0,28,79,0xffdd35,glow*.96);
  halo(0,32,49,0xfff7a0,glow);
  poly({{-49,-60},{-19,-61},{-10,50},{-39,49}},0x98112b,.23);
  poly({{35,-60},{18,-52},{12,50},{42,41}},0xffab46,.27);
  for(int i=-3;i<=3;i++){
    double z=i*10.;
    begin();m(z,-66);q(z*1.2,-23,z*.7,47);stroke(0xffeb87,1.2,.49);
    begin();m(z+1.2,-65);q(z*1.17+1,-23,z*.72+1,47);stroke(0xc62e2a,.7,.41);
  }
  for(int i=0;i<6;i++){
    double p=-45+i*17;
    begin();m(-40,p-6);q(0,p+7,40,p-5);stroke(0xffdea1,.85,.35);
  }
  pop();
  oval(0,42,23.5,6.8,0xffd74e);
  oval(0,42,20.5,4.9,0x924039);
  oval(0,41,16,3,0xffb844);
  line(-19,44,19,41,0x703138,1.15);
  oval(0,43,7.5,4.9,0xfffee8,.98);
  halo(0,44,24,0xffeb98,.88);
  pop();
}
void lamps(double t){
  for(int i=0;i<53;i++){
    double p=fract(t/T+unit());
    double x=roll(5,747);
    if(x>291&&x<494) x-=x>377?-130:104;
    x+=sin(T*p)*23;
    double y=532-p*558;
    double k=.06+pow(unit(),2)*.29;
    lantern(x,y,k,cos(t*2+i)*.23,clamp(min(p,1-p)*10),t+i);
  }
  for(int i=0;i<48;i++){
    double p=fract(t/T+unit());
    double x=roll(0,740)+sin(T*p)*10;
    double y=546-p*339;
    double a=clamp(min(p,1-p)*5);
    flare(x,y,roll(1,4),a);
  }
  auto lift=[&](double x,double y,double s,double d){
    lantern(x+8*sin(t+d)+s*4*cos(2*t),y+19*cos(t+d)+s*6*sin(2*t+d),s,.18*sin(t+2*d)+.12*cos(2*t+4*d),1,t+d);
  };
  lift(105,227,.48,2.5);
  lift(211,308,.72,1.18);
  lift(614,125,.98,3.7);
  lift(532,236,.46,5.6);
  lift(288,89,.51,2.4);
  lift(458,131,.31,2.8);
  lift(486,390,.4,2.12);
  lift(354,445,.28,.96);
  lift(53,413,1.04,.64);
}
void lake(double t){
  CGContextFlush(ctx);
  for(int y=Y;y<H;y++){
    const double z=double(y-Y)/(H-Y);
    const double wave0= sin(y*.38+t*3.0)+.66*sin(y*.25-t*4)+.23*sin(y*1.5-t*3);
    for(int x=0;x<W;x++) {
      const double wave=wave0+sin(.04*x+.5*y-t*5)*.8+sin(.16*y+t*4-.011*x);
      int sx=std::clamp(x+int(wave*(10*z+3)+sin(y*.29+t*2)*4),0,W-1);
      int sy=std::clamp(int(Y-(y-Y)*1.14+wave*(1+5*z))-1,0,Y-1);
      auto &s=buffer[sy][sx];
      double color= .78-.42*z + .034*wave;
      auto &px=buffer[y][x];
      px.b=uint8_t(min(255.,s.b*color+45+30*z));
      px.g=uint8_t(min(255.,s.g*color+32-8*z));
      px.r=uint8_t(min(255.,s.r*color+15-8*z));
      px.a=255;
    }
  }
  for(int i=0;i<480;i++) {
    double x=roll(0,W)+sin(t+i)*7,y=roll(Y,H)+sin(3*t+i*.1)*2;
    double z=(y-Y)/(H-Y),w=roll(1,24)*(1+z);
    double glitter=.5+.5*cos(3*t+i*4);
    line(x,y,x+w,y,0x90c5d4,roll(.4,1.1)*(1+z),glitter*.36);
  }
  for(int i=0;i<188;i++) {
    double y=roll(Y,H),z=(y-Y)/(H-Y);
    double x=397+roll(-.5,.5)*(67+z*132)+sin(i-t)*10;
    double a=.5+.5*sin(t*4+i*3);
    oval(x,y+sin(4*t+i),roll(1,14)*(1+z),roll(.42,1.2),0xffce88,a*(.48+.38*z));
  }
}
void people(double x,double y,double s,double tilt,C coat){
  save();move(x,y);scale(s,s);rotate(tilt);
  oval(0,-43,9,10,0x1a1420);
  dot(-4,-51,5,0x1a1420);
  begin();m(-8,-41);q(-5,-28,-14,-20);l(-15,-5);l(21,-3);q(8,-19,6,-36);fill(coat);
  begin();m(-6,-35);q(-20,-29,-21,-5);l(-6,-3);q(-12,-18,1,-35);fill(0x1a1624);
  line(7,-39,9,-32,0xffb77b,1.4);
  begin();m(7,-34);q(15,-16,23,-15);l(8,-17);l(-1,-33);fill(0x713535);
  pop();
}
void sampan(double t){
  double x=310+8*cos(t),y=705+2*cos(3*t+.15);
  save();move(x,y);
  for(int i=0;i<11;i++){
    double z=fract(t*2/T+unit());
    oval(30*sin(i*9.)+32,19+z*69,roll(6,53),.7,0xffaf52,.4*sin(z*M_PI));
    oval(80*sin(i*7.),12+z*26,roll(20,72),1.1,0xd8e5dc,.45*sin(z*M_PI));
  }
  oval(0,17,116,10,0x111427,.45);
  for(int i=0;i<46;i++){
    double z=fract(i*.641+t/T*2);
    oval(67+sin(z*83+i*12)*11,18+z*72,roll(5,24),roll(1,2.4),0xffad42,.8*sin(z*M_PI));
  }
  rotate(.018*sin(t*3));
  // Bamboo canopy and brass hanging lamps.
  begin();m(-107,-8);b(-112,-66,-76,-77,-47,-68);l(1,-62);
  q(28,-58,21,-5);fill(0x16182c);
  begin();m(-101,-7);q(-106,-78,-45,-66);l(-10,-61);
  q(-44,-49,-41,-6);fill(0xad5736);
  for(int i=0;i<12;i++) {
    double dx=5.8*i;
    begin();m(-103+dx,-6);q(-104+dx,-57,-63+dx,-66+i*.41);
    stroke(i%3==1?0x5e2e28:0x462435,i%3==1?2:1.3);
  }
  for(int i=0;i<7;i++) {
    double v=double(i)/7;
    line(-101+v*v*28,-13-i*7,-35+32*v*v,-8-i*7,0x3f2233,2.1);
  }
  begin();m(-35,-2);q(-36,-76,4,-59);q(23,-54,19,-4);fill(0xfca142);
  halo(-10,-33,42,0xffcf71,.85);
  begin();m(-35,-2);q(-36,-76,4,-59);q(23,-54,19,-4);stroke(0x301e2c,4);
  for(int i=0;i<5;i++) line(-26+9*i,-8,-26+9*i,-44,0x3f2831,1.5);
  line(-28,-33,12,-33,0x54282a,2);line(-28,-19,12,-19,0x54282a,2);
  halo(-44,-42,115,0xff751f,.23);
  save();move(9,-8);scale(.77,.77);
  people(30,0,1,.22,0x493249);
  people(60,0,.89,-.25,0x9f2439);
  pop();
  for(int j : {-1,1}){
    double mx= j*91;
    line(mx,-11, mx+3,-71,0x111426,2.4);
    line(mx-2,-65,mx-14*j,-64,0x111426,1.9);
    line(mx-14*j,-64,mx-14*j,-44,0x3b2220,1);
    save();move(mx-14*j,-64);rotate(.18*sin(2*t+j));move(0,25);
    halo(0,0,53,0xff6633,.84);
    oval(0,0,9,12,0xff5622);
    oval(0,0,6,11,0xffb032);
    oval(0,0,3,9,0xffef7f);
    line(-4,12,4,12,0x68222c,2);
    line(-4,-11,4,-11,0x68222c,2);
    pop();
  }
  begin();m(-141,-26);q(-88,1,77,-14);q(105,-15,142,-35);l(116,2);
  q(109,18,42,20);l(-76,18);q(-126,13,-141,-26);fill(0x110f22);
  begin();m(-136,-23);q(-100,-1,79,-13);q(109,-14,138,-33);stroke(0xc77842,2.6);
  begin();m(-122,-8);q(17,25,122,-14);stroke(0x73423c,1.9);
  line(-126,-41,-18,48,0x331c25,4);
  oval(-16,48,17,2,0xfff3aa,.42);
  pop();
}
void blossom(double x,double y,double s,double a,C c=0xff95a4){
  save();move(x,y);rotate(a);scale(s,s);
  halo(0,0,19,0xef5477,.48);
  for(int j=0;j<5;j++){
    rotate(T/5);
    begin();m(.2,1);b(-5,0,-7,-10,-2,-10);q(0,-9,1,-10);b(4,-12,7,-1,.2,1);fill(0xffcec2);
    oval(0,-5,3.7,5,c,.96);
    oval(0,-2,2.6,3.8,0xbe1c42,.4);
    line(-.4,-2,-1,-7,0xffc995,.49,.75);
  }
  dot(0,0,2.6,0x98213c);
  for(int j=0;j<9;j++){
    rotate(T/9);
    double distance= j%2?3.7:4.5;
    line(0,0,0,-distance,0xffc542,.45);
    dot(0,-distance,.85,0xffec9e);
  }
  pop();
}
void blossomTwig(double x,double y,double dx,double dy,double s){
  double bx=x+.4*dx,by=y+.25*dy;
  begin();m(x,y);q(bx,by,x+dx,y+dy);stroke(0x21172a,3*s);
  for(int j=0;j<5;j++){
    double f=.3+j*.17;
    double hx=x+(2*(bx-x)*(1-f)+dx*f)*f, hy=y+(2*(by-y)*(1-f)+dy*f)*f;
    double px=hx+roll(-23,21),py=hy+roll(-27,20);
    line(hx,hy,px,py,0x311425,1.6*s);
    dot(px,py,roll(3,7)*s,0xa42450);
    dot(px-1,py-2,roll(2,4)*s,0xff697d);
    dot(px-2,py-4,1.5*s,0xffbeaf);
    if(unit()<.59) blossom(hx,hy,s*roll(.66,1.37),roll(0,T),j%3==0?0xffc9db:0xf34968);
  }
}
void branch(double t){
  save();move(-8+9*cos(t),19+6*sin(t));rotate(.018*sin(t*2));
  begin();m(-35,177);q(61,138,74,99);
  q(77,89,163,69);q(236,37,305,36);
  l(238,39);q(123,62,52,84);l(-46,133);
  fill(0x180f24);
  begin();m(-18,141);q(74,101,79,94);q(165,65,228,48);stroke(0x794249,2.8);
  for(int j=0;j<10;j++){
    double x=j*26+25,y=119-sqrt(x-20)*5.5;
    blossomTwig(x,y,roll(16,133),roll(-97,39),roll(.72,1.34));
  }
  begin();m(-32,33);q(62,58,113,132);stroke(0x161225,9);
  blossomTwig(73,83,32,71,1.03);
  blossomTwig(53,87,31,92,1.4);
  blossomTwig(109,126,77,54,.92);
  blossomTwig(143,69,70,66,1.39);
  blossomTwig(201,54,115,33,.85);
  blossom(104,110,2.3,2.5);
  blossom(72,143,1.54,.49);
  pop();
  save();move(715+16*sin(t),898+9*cos(t));rotate(T*.5+.029*cos(t));
  begin();m(-41,45);q(101,57,144,119);q(175,152,262,158);
  q(267,160,291,177);q(215,136,154,104);q(99,53,34,23);l(-29,21);
  fill(0x111224);
  begin();m(-19,35);q(100,55,165,124);stroke(0x663949,2.2);
  for(int j=0;j<7;j++) {
    double xx=26*j+34;
    blossomTwig(xx,47+(.44*xx),roll(63,117),roll(-86,46),roll(.92,1.34));
  }
  blossomTwig(211,141,116,13,.73);
  blossomTwig(228,145,78,37,.8);
  blossomTwig(116,89,11,98,1.13);
  blossomTwig(28,45,83,190,1.32);
  blossomTwig(60,105,-16,104,1.39);
  blossomTwig(-26,138,52,122,1.19);
  blossom(69,162,2.09,.4);
  blossom(85,191,1.69,.39);
  pop();
}
void petals(double t){
  for(int i=0;i<55;i++){
    double p=fract(unit()+t/T);
    double y=p*957-31,x=roll(-136,866)+125*sin(p*T*.5)+37*sin(p*T*2+i);
    double s=roll(1,5.1)*(.5+1.54*p);
    if(i%8==1)s*=1.7;
    save();move(x,y);rotate(t*in(1,4)+i*.38);
    scale(s*abs(.78+.6*sin(5*t+i)),s);alpha(roll(.48,.98));
    begin();m(0,-1);q(1,0,0,1);q(-1,.4,0,-1);fill(i%3==0?0xff6486:0xffb6bd);
    pop();
  }
  for(int i=0;i<95;i++){
    double p=fract(unit()+t/T);
    double y=945-p*511,x=roll(-38,758)+18*sin(i+t*2);
    flare(x,y,roll(.4,2.9),sin(M_PI*p));
  }
}
void frame(double t){
  engine.seed(993071);
  sky(t);
  mountains(t);
  lamps(t);
  lake(t);
  sampan(t);
  branch(t);
  petals(t);
  CGContextFlush(ctx);
}
int main(int argc,char **argv){
  cs=CGColorSpaceCreateWithName(kCGColorSpaceSRGB);
  ctx=CGBitmapContextCreate(buffer,W,H,8,W*4,cs,uint32_t(kCGImageAlphaPremultipliedFirst)|kCGBitmapByteOrder32Little);
  move(0,H);scale(1,-1);
  CGContextSetLineCap(ctx,kCGLineCapRound);
  CGContextSetLineJoin(ctx,kCGLineJoinRound);
  int start=argc>=2?atoi(argv[1]):0;
  int end=argc>=3?atoi(argv[2]):168;
  for(int i=start;i<end;i++) {
    frame(T*i/168);
    fwrite(buffer,1,sizeof(buffer),stdout);
  }
  CGContextRelease(ctx);
  CGColorSpaceRelease(cs);
}
