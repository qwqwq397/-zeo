"""双手拉幕的独立规则原型，输入为两条已分配稳定 ID 的像素坐标轨迹。
无 Android、模型或绘制依赖。所有阈值均为试拍起点。
"""
from dataclasses import dataclass
from math import dist, isfinite
from typing import Optional, Tuple

XY = Tuple[float, float]

@dataclass(frozen=True)
class Hand:
    anchor: XY
    palm: float
    pinch: float

def measure(points):
    """points 是同一手的 21 个 (x,y) 显示像素坐标，坐标系已统一。"""
    if len(points) != 21 or not all(isfinite(x) and isfinite(y) for x,y in points):
        return None
    palm=dist(points[5],points[17])
    if palm<8:
        return None
    a,b=points[4],points[8]
    return Hand(((a[0]+b[0])/2,(a[1]+b[1])/2),palm,dist(a,b)/palm)

class Curtain:
    """step 只返回一次性事件。每个视频或连续镜头新建一个实例。"""
    def __init__(self):
        self.state='idle'
        self.t=-1
        self.last_valid=-1
        self.since=None
        self.until=-1
        self.start_width=0
        self.scale=1

    def _drop(self,t):
        active=self.state in ('armed','visible')
        self.state='locked' if active or self.state=='locked' else 'idle'
        self.since=None
        if active:
            self.until=t+600
            return 'cancel'

    def step(self,t:int,left:Optional[Hand],right:Optional[Hand]):
        """t 是源视频毫秒。left/right 按入场时画面左右固定，不能每帧重新排序。"""
        if t<=self.t:raise ValueError('时间应严格递增')
        self.t=t
        if self.last_valid>=0 and t-self.last_valid>150:
            self.last_valid=-1
            event=self._drop(t)
            if event:return event
        if left is None or right is None:
            self.since=None
            return
        self.last_valid=t
        dx=right.anchor[0]-left.anchor[0]
        dy=right.anchor[1]-left.anchor[1]
        palm=(left.palm+right.palm)*.5
        if dx<=0 or abs(dy)>max(palm,dx):
            return self._drop(t)
        near=max(left.pinch,right.pinch)<.28
        released=max(left.pinch,right.pinch)>.42
        if self.state=='locked':
            if t>=self.until and min(left.pinch,right.pinch)>.42:
                self.state='idle'
            return
        if self.state=='idle':
            if not near or dx>3*palm:
                self.since=None
            elif self.since is None:
                self.since=t
            elif t-self.since>=120:
                self.start_width=dx
                self.scale=palm
                self.state='armed'
                self.since=None
                return 'arm'
            return
        if released:
            if self.since is None:self.since=t
            elif t-self.since>=100:
                event='release' if self.state=='visible' else 'cancel'
                self.state='locked'
                self.until=t+600
                self.since=None
                return event
            return
        self.since=None
        if self.state=='armed' and dx-self.start_width>=.8*self.scale:
            self.state='visible'
            return 'reveal'

