"""独立的端到端检测实验。只有这一段视频的食指落点来自模型。"""
import argparse, json, hashlib, tempfile
import numpy as np
import cv2
import mediapipe as mp
from art import *

FPS, SAMPLE, SECONDS = 60, 15, 6
HASH = 'fbc2a30080c3c557093b5ddfc334698132eb341044ccee322ccf8bcf3607cde1'
EDGES = [(0,1),(1,2),(2,3),(3,4),(0,5),(5,6),(6,7),(7,8),(5,9),
         (9,10),(10,11),(11,12),(9,13),(13,14),(14,15),(15,16),
         (13,17),(17,18),(18,19),(19,20),(17,0)]

def motion(t):
    return (475+141*sin(t*1.39),858+52*sin(t*2.38),18*sin(t*2.24+.18),1.11+.065*sin(t*1.6))

def ref_tip(t):
    # 已知插画顶端，仅用于测量误差，不参与模型推理或特效绘制。
    x,y,ang,scale=motion(t)
    a=radians(ang)
    return x+scale*(-69*cos(a)+322*sin(a)), y+scale*(-69*sin(a)-322*cos(a))

def source(c,t):
    stage(c,t)
    open_hand(c,*motion(t))

def detect(video,model):
    if hashlib.sha256(model.read_bytes()).hexdigest()!=HASH: raise ValueError('模型校验不通过')
    v=mp.tasks.vision
    opt=v.HandLandmarkerOptions(base_options=mp.tasks.BaseOptions(
        model_asset_path=str(model),delegate=mp.tasks.BaseOptions.Delegate.CPU),
        running_mode=v.RunningMode.VIDEO,num_hands=1)
    cap=cv2.VideoCapture(str(video),cv2.CAP_FFMPEG)
    result=[]
    # 本脚本生成固定 30 fps、无旋转的测试视频。真实上传请按 README 处理 PTS。
    if not cap.isOpened() or cap.get(cv2.CAP_PROP_FPS)!=30:raise ValueError('需 30 fps 测试片')
    with v.HandLandmarker.create_from_options(opt) as detector:
        for i in range(SECONDS*30):
            ok,bgr=cap.read()
            if not ok: raise ValueError('输入提前结束')
            if i%2: continue
            image=mp.Image(image_format=mp.ImageFormat.SRGB,data=cv2.cvtColor(bgr,cv2.COLOR_BGR2RGB))
            response=detector.detect_for_video(image,round(i*1000/30))
            result.append([[round(p.x*W,3),round(p.y*H,3)] for p in response.hand_landmarks[0]]
                          if response.hand_landmarks else None)
    cap.release()
    return result

def report(track):
    distances=[]
    for i,pose in enumerate(track):
        if pose:
            true_x,true_y=ref_tip(i/SAMPLE)
            distances.append(hypot(pose[8][0]-true_x,pose[8][1]-true_y))
    if not distances:raise RuntimeError('所有采样均无手部结果')
    return dict(samples=len(track),detected=len(distances),misses=len(track)-len(distances),
                median_px=round(float(np.median(distances)),2),
                p95_px=round(float(np.percentile(distances,95)),2),
                reference_canvas=[W,H])

def sample(track,t):
    u=t*SAMPLE
    i=int(u)
    left=track[i]
    if left is None:return None
    if i+1>=len(track) or not track[i+1]:return left
    return [[mix(a,b,u-i) for a,b in zip(p,q)] for p,q in zip(left,track[i+1])]

def overlay(track,c,t):
    source(c,t);title_mark(c)
    text(c,'食指追踪',480,147,69,ink,1,9)
    text(c,'插画输入   /   MediaPipe 实测',480,218,29,'773a3b',1,2,True)
    pts=sample(track,t)
    if pts:
        for a,b in EDGES:line(c,*pts[a],*pts[b],'674052',.54,3)
        for x,y in pts:
            disk(c,x,y,6,'723448');disk(c,x,y,3.5,'fff2c7')
        # 只访问已识别坐标。两次检测之间线性插值，漏检不补画。
        last=None
        for k in range(int(t*SAMPLE)+1):
            if track[k] is None:
                last=None
                continue
            x,y=track[k][8]
            if last and hypot(x-last[0],y-last[1])<30:continue
            last=(x,y)
            age=t-k/SAMPLE
            if 0<age<1.2:
                blossom(c,x+age*16,y+age*age*62,17*ease(0,.15,age),70*age,k%2,1-ease(.36,1.2,age))
        x,y=pts[8]
        glow(c,x,y,74,'ffe19b',1);blossom(c,x,y,32,55*t,0)
    ribbon(c)
    text(c,'每秒识别 15 次    ·    每秒输出 60 帧',480,1072,33,cream,1,1,True)
    text(c,'21 个关键点   /   食指尖 08' if pts else '本次采样未检测到手',480,1138,25,'f7d499',1,2,True)

if __name__=='__main__':
    ap=argparse.ArgumentParser()
    ap.add_argument('model',type=Path)
    args=ap.parse_args()
    with tempfile.TemporaryDirectory() as d:
        raw=Path(d)/'open-hand.mp4'
        export(raw,source,SECONDS,30,480,600)
        track=detect(raw,args.model)
    stats=report(track)
    print(stats,flush=True)
    (OUT/'probe.json').write_text(json.dumps(dict(model=HASH,mediapipe=mp.__version__,
        source_fps=30,detection_hz=SAMPLE,render_fps=FPS,**stats),indent=2)+'\n')
    export(OUT/'手部识别实测.mp4',lambda c,t:overlay(track,c,t),SECONDS,FPS)

