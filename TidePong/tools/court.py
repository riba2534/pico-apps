#!/usr/bin/env -S uv run python3
# /// script
# dependencies = ["numpy==2.5.5", "pillow==13.0.0"]
# ///
"""以米为单位构建海湾球馆。三角形、照明、木纹与环境接触阴影均离线生成。"""
from math import cos, sin, tau, sqrt, exp
from pathlib import Path
from random import Random
from struct import pack
import numpy as np
from PIL import Image

dest = Path(__file__).resolve().parents[1] / 'app/src/main/assets'
rng = Random(2534)
noise = np.random.default_rng(2534)
X, Y, Z = (1,0,0), (0,1,0), (0,0,1)
def add(a,b): return tuple(i+j for i,j in zip(a,b))
def sub(a,b): return tuple(i-j for i,j in zip(a,b))
def mul(a,s): return tuple(i*s for i in a)
def dot(a,b): return sum(i*j for i,j in zip(a,b))
def unit(v): return mul(v,1/max(sqrt(dot(v,v)),1e-10))
def cross(a,b):
    x,y,z=a
    i,j,k=b
    return y*k-z*j,z*i-x*k,x*j-y*i
def vec(c):
    if isinstance(c,str): return tuple(int(c[i:i+2],16)/255 for i in (0,2,4))
    return c
def lit(n):
    return .77+.13*n[1]+.18*max(0,dot(n,(-.68,.59,.44)))+.045*n[2]
def save(name,a):
    if a.ndim==2: a=np.repeat(a[...,None],3,axis=2)
    Image.fromarray(a.clip(0,255).astype('uint8')).save(dest/(name+'.png'))

def textures():
    # 抗反光涂层颗粒、网影，台面条纹使用独立的几何分区。
    y,x=np.mgrid[-1.37:1.37:2048j,-.7625:.7625:1024j].astype('f')
    glint=13*np.exp(-((x+.52)**2+(y-.6)**2)*2)
    grain=noise.normal(0,3,x.shape).astype('f')+glint-24*np.exp(-abs(y)*24)
    grain-=14*np.exp(-abs(y-.032)*160)
    # 网夹压垫的接触阴影，随网架和台面一起烘焙。
    grain-=37*np.exp(-((abs(x)-.731)/.045)**4-((y-.004)/.033)**2)
    save('lacquer',np.stack([20+.58*grain,91+grain,122+grain],axis=2))
    y,x=np.mgrid[0:1:512j,0:1:512j].astype('f')
    # 微粒橡胶、模压边缘和胶面压印，随距离由纹理多级采样过滤。
    u,v=x-.5,y-.5
    r=np.hypot(u,v)
    rubber=233+noise.normal(0,7,x.shape)+12*y+8*np.sin(460*x)*np.cos(460*y)
    rubber+=17*np.exp(-((r-.472)/.008)**2)-36*np.exp(-((r-.484)/.005)**2)
    for level in (.24,.268,.296):
        line=np.hypot(np.maximum(0,abs(u)-.084),v-level-.011*np.sin(43*u))
        rubber+=13*np.exp(-((line-.007)/.002)**2)-25*np.exp(-(line/.005)**2)
    save('rubber',rubber)
    # 球印直接绘入经纬纹理，避免贴面与球壳争夺深度。
    d=np.hypot(2*u,v)
    stamp=np.clip((.007-abs(d-.042))/.004,0,1)
    stamp+=np.clip((.004-abs(v-.004*np.sin(174*u)))/.003,0,1)*(abs(u)<.012)
    save('pearl',(np.array([255,181,46])-stamp[...,None]*[96,85,0])[::2,::2])
    # 远处同节距网眼预滤波，减少亚像素线材的跳闪。近处切回真实穿孔线材。
    row,col=np.mgrid[0:128,0:2048]
    dx=abs((col+.5)*204/2048%1-.5)
    dy=abs((row+.5)*16/128%1-.5)
    rgba=np.full((128,2048,4),255,dtype='uint8')
    rgba[:,:,3]=(np.clip(1.32-dx*10,0,1)+np.clip(1.14-dy*8,0,1)).clip(0,1)*255
    Image.fromarray(rgba).save(dest/'weft.png')
    g=np.sin(78*x+1.6*np.sin(y*8+x*6)+.6*np.sin(23*y+26*x))
    save('timber',227+g*10+6*np.sin(g*22)+noise.normal(0,6,x.shape)+noise.normal(0,6,(1,512)))
    fleck=noise.normal(0,14,x.shape)
    for _ in range(4800):
        i,j=rng.randrange(510),rng.randrange(510)
        fleck[i:i+2,j:j+rng.randrange(1,8)]-=rng.randrange(10,85)
    save('cork',238+fleck)
    y,x=np.mgrid[-6:6:1536j,-5:5:1280j].astype('f')
    def band(t,w,d=.04): return np.clip((w-abs(t))/d+.5,0,1)
    def rect(x,y,w,h,d): return band(x,w,d)*band(y,h,d)
    # 实木馆板、错缝与侧窗投影。
    rows=(x+5)//.135
    s=(x+5)%.135
    base=1+.037*np.sin(rows*23)+.016*np.cos(150*x+np.sin(y*4+x*10))+.04*np.cos(42*x+y)
    base-=.30*band(s,.006,.003)+.19*band((y+rows*.77)%2.1,.009,.003)
    field=rect(x,y,2.25,3.26,.008)
    border=rect(x,y,2.29,3.30,.012)-field
    tint=(np.array([215,161,110],dtype='f')*base[...,None])*(1-field[...,None])
    tint+=field[...,None]*[50,115,126]+border[...,None]*[39,48,63]
    sun=band((y-.28*x+1.18)%2.4-1.2,1.09,.115)*band(x+2.95,1.88,.18)
    sun+=band((x+y*.12)%1.8-.9,.74,.15)*band((y+.22*x)%.51-.255,.162,.08)*band(x-2,1.48,.22)
    occl=.38*rect(x,y,.93,1.53,.6)+.32*rect(x-.29,y-.15,.78,1.39,.115)
    for i in (-1,1):
        for j in (-1,1):
            occl+=.33*np.exp(-((x-.55*i)**2+(y-1*j)**2)*130)
            occl+=.30*np.exp(-((x-.55*i)**2+(y-1*j)**2)*520)
    occl+=.26*band(abs(x)-5, .38,.66)+.21*band(abs(y)-6,.38,.55)
    occl+=.20*rect(abs(x)-4.54,abs(y)-3,.27,1.33,.33)
    occl+=.38*rect(abs(x)-4.54,abs(abs(y)-3)-1,.24,.064,.080)
    occl+=.31*rect(abs(x)-3.18,abs(y)-5.56,.97,.32,.21)
    tint*=((.86+.30*sun-occl)+noise.normal(0,.012,s.shape))[...,None]
    tint+=sun[...,None]*[26,19,8]
    save('deck',tint)
    save('plain',np.full((4,4),255))

class Batch:
    def __init__(self,name,tex='plain'):
        self.name,self.tex=name,tex
        self.vertices=[]
        self.indices=[]
    def face(self,points,c,uv=None,colors=None,fac=1,alpha=1,light=True,convex=False):
        normal=unit(cross(sub(points[1],points[0]),sub(points[2],points[0])))
        if self.name=='air' and convex:
            # 只裁远景凸体在整座球馆及其外沿都不可见的背面，保留帆、旗和天空内壁。
            if dot(normal,points[0])>sum(abs(v)*r for v,r in zip(normal,(7,6,8))): return
        shade=lit(normal) if light else 1
        start=len(self.vertices)
        if uv is None: uv=((0,0),(1,0),(1,1),(0,1))
        for i,p in enumerate(points):
            col=vec(c if colors is None else colors[i])
            self.vertices.append((*p,*normal,*uv[i],*(min(1,x*fac*shade)**2.2 for x in col),alpha))
        for i in range(2,len(points)):
            self.indices.extend((start,start+i-1,start+i))
    def write(self):
        a=np.asarray(self.vertices,dtype='<f')
        b=np.asarray(self.indices,dtype='<u4')
        low=a[:,:3].min(0)
        high=a[:,:3].max(0)
        print(self.name,len(a),len(b)//3,low,high)
        with (dest/(self.name+'.bay')).open('wb') as f:
            f.write(pack('<4s12sII6f', b'BAY1', self.tex.encode(),len(a),len(b),*low,*high))
            f.write(a.tobytes())
            f.write(b.tobytes())
    def box(self,p,size,c,axes=(X,Y,Z),fac=1):
        h=[mul(v,s/2) for v,s in zip(axes,size)]
        for i in range(3):
            for side in (-1,1):
                center=add(p,mul(h[i],side))
                a,b=mul(h[(i+1)%3],side),h[(i+2)%3]
                self.face([sub(sub(center,a),b),sub(add(center,a),b),add(add(center,a),b),add(sub(center,a),b)],c,fac=fac,convex=True)
    def beam(self,p,q,w,d,c):
        v=unit(sub(q,p))
        u=unit(cross(v,X if abs(v[2])>.9 else Z))
        self.box(mul(add(p,q),.5),(w,sqrt(dot(sub(q,p),sub(q,p))),d),c,(u,v,cross(u,v)))
    def bevel(self,p,size,r,c,axes=(X,Y,Z),seat=None):
        # 八棱截面和两端斜切面，长方向取局部 Z。
        w,h,d=(s/2 for s in size)
        def ring(z,b):
            a=w-b; e=h-b; k=r-b*.5
            return [add(p,add(mul(axes[2],z),add(mul(axes[0],x),mul(axes[1],y))))
                    for x,y in ((a-k,e),(-a+k,e),(-a,e-k),(-a,-e+k),(-a+k,-e),(a-k,-e),(a,-e+k),(a,e-k))]
        f=min(r*.65,d*.55)
        ends=[ring(-d,f),ring(-d+f,0),ring(d-f,0),ring(d,f)]
        self.face(ends[0][::-1],c,[(.5,.5)]*8)
        self.face(ends[-1],c,[(.5,.5)]*8)
        for j in range(3):
            a,b=ends[j:j+2]
            for i in range(8):
                if j==1 and i==1 and seat is not None:
                    # 只细分凳面，沿用原木纹坐标，在顶点烘入壶底和织物阴影。
                    def tint(v):
                        x,z=abs(v[0]),v[2]-p[2]
                        dark=.54*exp(-((x-4.56)**2+(z-.68)**2)/.005)
                        cx,cz,dx,dz=seat
                        dark+=.46*exp(-(max(0,abs(x-cx)-dx)**2+max(0,abs(z-cz)-dz)**2)/.003)
                        return mul(vec(c),1-dark)
                    cuts=(-d+f,-.85,-.73,-.64,-.27,-.22,-.11,.53,.62,.68,.74,.83,d-f)
                    for l,u in zip(cuts,cuts[1:]):
                        uv=[(x,.5+z/(2*(d-f))) for x,z in ((0,l),(1,l),(1,u),(0,u))]
                        pts=[add(a[x],mul(Z,v*2*(d-f))) for x,v in uv]
                        self.face(pts,c,uv,[tint(v) for v in pts])
                    continue
                self.face((a[i-1],a[i],b[i],b[i-1]),c,fac=1 if j==1 else 1.09)
    def tube(self,a,b,r,c,n=12,top=None,rx=1,cap=True,fac=1):
        k=unit(sub(b,a))
        u=unit(cross(Y if abs(k[1])<.96 else X,k))
        v=cross(k,u)
        def ring(o,r):
            return [add(o,add(mul(u,r*cos(i*tau/n)), mul(v,rx*r*sin(i*tau/n)))) for i in range(n)]
        p,q=ring(a,r),ring(b,r if top is None else top)
        for i in range(n):
            self.face((p[i-1],p[i],q[i],q[i-1]),c,fac=fac,convex=True)
        if cap:
            # 纯色端盖共享圆周顶点，避免逐片复制扇心和两条半径。
            self.face(p[::-1],c,[(.5,.5)]*n,fac=fac,convex=True)
            self.face(q,c,[(.5,.5)]*n,fac=fac,convex=True)
    def ball(self,p,r,c,n=12,scale=(1,1,1)):
        def point(i,j):
            a=i*tau/n
            b=j*tau/n-tau/4
            return add(p,tuple(v*r*s for v,s in zip((cos(b)*cos(a),sin(b),cos(b)*sin(a)),scale)))
        for j in range(n//2):
            for i in range(n):
                poly=[point(i,j),point(i,j+1),point(i+1,j+1),point(i+1,j)]
                if j==0: poly.pop()
                if j==n//2-1: poly.pop(1)
                self.face(poly,c,convex=True)
    def ring(self,o,r,w,c,n=32,up=Z,alpha=1):
        a,b=(X,Z) if up==Y else (X,Y)
        def point(i,r): return add(o,add(mul(a,r*cos(i*tau/n)),mul(b,r*sin(i*tau/n))))
        for i in range(n):
            self.face([point(i-1,r-w),point(i-1,r),point(i,r),point(i,r-w)],c,alpha=alpha,light=False)

navy,ink,teal,aqua,ice,gold,red='234056','132c40','178283','79d5bf','fff9e2','ffc062','ee6748'
metal,wood,sand='aababe','b67543','f9d19b'
O=(0,0,0)

def table():
    t=Batch('table')
    top=Batch('surface','lacquer')
    # 四周 20 mm 白边，中央 3 mm 中线，网高 152.5 mm。
    for x1,x2 in [(-.7625,-.7425),(-.7425,-.0015),(-.0015,.0015),(.0015,.7425),(.7425,.7625)]:
        for z1,z2 in [(-1.37,-1.35),(-1.35,1.35),(1.35,1.37)]:
            xz=((x1,z2),(x2,z2),(x2,z1),(x1,z1))
            points=[(x,.76,z) for x,z in xz]
            if x2-x1<.1 or z2-z1<.1: t.face(points,'eefff9',light=False)
            else: top.face(points,ice,[(.5+x/1.525,.5+z/2.74) for x,z in xz],light=False)
    t.box((0,.7457,0),(1.525,.0274,2.74),'29587a')
    t.box((0,.729,0),(1.523,.006,2.735),aqua)
    t.box((0,.696,0),(1.49,.06,2.695),ink)
    for i in (-1,1):
        t.box((0,.684,1.349*i),(1.48,.004,.002),teal)
        t.box((i*.746,.684,0),(.002,.004,2.69),teal)
        for j in (-1,1):
            x,z=.55*i,j*1.0
            t.box((x,.38,z),(.063,.60,.063),navy)
            t.box((x,.122,z),(.068,.035,.068),aqua)
            t.box((x,.421,0),(.036,.049,2.05),navy)
            t.beam((x,.19,z),(x,.67,.59*j),.038,.044,metal)
            t.box((x,.073,z),(.069,.064,.069),ink)
            for l in [-1,1]:
                t.tube((x+l*.032,.038,z),(x+l*.047,.038,z),.038,ink,16)
                t.tube((x+l*.047,.038,z),(x+l*.049,.038,z),.022,metal,16)
            for z1 in (.55,.98,1.27):
                t.tube((i*.744,.707,j*z1),(i*.749,.707,j*z1),.006,metal)
            t.tube((.675*i,.707,j*1.346),(.675*i,.707,j*1.353),.006,metal)
            for k in range(3):
                t.beam((.53*i+.021*k,.696,1.35*j),(.53*i+.021*k+.014,.72,1.35*j),.01,.002,aqua if k<2 else gold)
        t.box((0,.32,i), (1.11,.06,.043),teal)
        # 不锈钢夹具与带防滑齿的调节螺帽。
        x=.90*i
        t.bevel((i*.814,.768,0),(.222,.014,.049),.004,navy)
        t.bevel((i*.79,.639,0),(.106,.016,.057),.005,navy)
        t.bevel((i*.831,.705,0),(.022,.131,.049),.005,navy)
        t.box((i*.73,.7605,0),(.055,.002,.045),ink)
        for sign in (-1,1):
            t.beam((i*.827,.65,sign*.020),(i*.804,.648,sign*.020),.008,.006,teal)
            for h in (.661,.746):
                t.tube((i*.831,h,sign*.024),(i*.831,h,sign*.028),.006,metal,8)
                t.tube((i*.831,h,sign*.028),(i*.831,h,sign*.0285),.003,ink,6)
        a=i*.755
        t.tube((a,.582,0),(a,.72,0),.0055,metal)
        t.tube((a,.706,0),(a,.721,0),.012,metal,16,.021)
        t.tube((a,.721,0),(a,.730,0),.021,ink,16)
        t.tube((a,.62,0),(a,.654,0),.011,'496879',6)
        for k in range(21):
            y=.591+.0055*k
            if not .615<y<.652:
                t.tube((a,y,0),(a,y+.0024,0),.0066,'e3ecdc',10,.0054,cap=False)
        t.tube((a,.568,0),(a,.59,0),.024,teal,24)
        for k in range(18):
            dx,dz=.023*cos(k*tau/18),.023*sin(k*tau/18)
            t.tube((a+dx,.57,dz),(a+dx,.588,dz),.0025,aqua,5)
        t.tube((x,.759,0),(x,.915,0),.011,navy,24)
        t.tube((x,.774,0),(x,.783,0),.018,teal,16,.014)
        t.tube((x,.789,0),(x,.89,0),.0113,'41647a',16,cap=False)
        for y in (.79,.887):
            t.tube((x,y,0),(x,y+.002,0),.0118,metal,16,cap=False)
        for h in (.778,.824,.869,.898):
            for side in (-1,1):
                t.beam((i*.877,h,.002*side),(x,h+.004,.012*side),.002,.002,ice)
        for h in [.78,.893,.911]:
            t.tube((x,h,0),(x,h+.006,0),.0135,gold,24)
        t.tube((x,.917,0),(x,.921,0),.009,metal,18)
        for h in [.78,.90]:
            t.tube((x,h,0),(x+i*.032,h,0),.004,'d5dcd5')
            t.tube((x+i*.022,h,0),(x+i*.028,h,0),.007,metal,8)
            t.tube((x+i*.028,h,0),(x+i*.038,h,0),.009,ink,8)
            t.tube((x+i*.038,h,0),(x+i*.039,h,0),.005,gold,6)
        t.box((i*.884,.84,0),(.009,.145,.005),teal)
    t.box((0,.9055,0),(1.797,.014,.003),ice)
    for side in (-1,1):
        t.box((0,.901,side*.0017),(1.77,.0008,.0006),'d7c798')
        for j in range(30):
            x=(j-14.5)*.059
            t.face([(x+u,v,side*.00185) for u,v in
                ((-.006,.902),(.006,.902),(.006,.903),(-.006,.903))],'d8d2bd',light=False)
    t.box((0,.763,0),(1.793,.006,.0025),aqua)
    net=Batch('weave')
    distant=Batch('gauze','weft')
    distant.face([(-.88,.764,0),(.88,.764,0),(.88,.899,0),(-.88,.899,0)],'193743',light=False)
    for j in range(205):
        x=(j-102)*.0086
        net.tube((x,.763,0),(x,.901,0),.00065,'192f3c',4,cap=False)
    for j in range(16):
        y=.767+j*.0085
        net.tube((-.89,y,.00065),(.89,y,.00065),.00072,'214054',4,cap=False)
    net.write()
    distant.write()
    t.write()
    top.write()

def equipment():
    p=Batch('blade','rubber')
    g=Batch('grip','cork')
    # 圆拍半径 79 mm，含夹板与双胶皮共厚 14 mm。
    for lo,hi,c,r in [(-7,-4,'162535',.079),(-4,-3,'d39b45',.079),(-3,-2,'7c4126',.079),
                      (-2,2,'ffdf9c',.079),(2,3,'7c4126',.079),(3,4,'ffb339',.079),(4,7,'fb3d3c',.079)]:
        p.tube((0,0,lo*.001),(0,0,hi*.001),r,c,72,cap=False)
    for side,c in [(1,'fb4340'),(-1,'1e3043')]:
        for i in range(72):
            def rim(k): return (.079*cos(k*tau/72),.079*sin(k*tau/72),.007*side)
            pts=[(0,0,.007*side),rim(i),rim(i+1)]
            colors=[mul(vec(c),.92+x*.95+y*1.38) for x,y,_ in pts]
            p.face(pts,c,[(x/.16+.5,y/.16+.5) for x,y,_ in pts],colors,light=False)
    # 扩口软木握柄，中央深色镶条与三道浪花标记。
    for j,(y,r,d,c) in enumerate([(-.182,.014,.010,navy),(-.181,.0155,.0115,teal),(-.18,.016,.012,navy),(-.177,.016,.012,sand),(-.168,.015,.011,wood),
            (-.099,.012,.010,sand),(-.079,.014,.012,sand),(-.065,.019,.012,wood),(-.059,.021,.008,navy)]):
        pts=[(r*cos(i*tau/28),y,d*sin(i*tau/28)) for i in range(28)]
        if j:
            for i in range(28):
                tint=navy if i%14 in (7,8) else gold if i%14==6 else teal if i%14==9 else c
                poly=(prev[i-1],prev[i],pts[i],pts[i-1])
                uv=[(u,(pt[1]+.182)/.123) for pt,u in zip(poly,(i/28,(i+1)/28,(i+1)/28,i/28))]
                g.face(poly,tint,uv,light=False,fac=.73+.27*abs(sin((i-.5)*tau/28)))
        if j==8:
            for i in range(28): g.face(((0,y,0),pts[i],pts[i-1]),navy)
        if j==0:
            inset=[(.008*cos(i*tau/28),y,.007*sin(i*tau/28)) for i in range(28)]
            for i in range(28):
                g.face((pts[i-1],pts[i],inset[i],inset[i-1]),navy)
                g.face(((0,y,0),inset[i],inset[i-1]),teal if i%14>2 else sand)
        prev=pts
    for s in (-1,1):
        for k in range(3):
            g.beam((-.006+k*.004,-.051,s*.0071),(-.003+k*.004,-.045,s*.0071),.0018,.00018,ice if k<2 else gold)
    p.write()
    g.write()
    b=Batch('ball','pearl')
    # 单一球壳，极点合并。低对比度顶点渐变保留圆度，快速旋转时不出现亮暗棱面。
    for j in range(16):
        for i in range(32):
            uv=[(i/32,j/16),(i/32,(j+1)/16),((i+1)/32,(j+1)/16),((i+1)/32,j/16)]
            if j==0: uv.pop()
            if j==15: uv.pop(1)
            pts=[];colors=[]
            for u,v in uv:
                a=(u-.5)*tau; h=(v-.5)*tau/2
                pts.append((.02*sin(a)*cos(h),.02*sin(h),.02*cos(a)*cos(h)))
                colors.append((.985+.015*sin(h),.93+.07*sin(h),.82+.18*sin(h)))
            b.face(pts,ice,uv,colors,light=False)
    b.write()
    for name in ('shadow','target','splash'):
        m=Batch(name)
        if name=='shadow':
            for i in range(1,9):
                m.ring(O,.008*i,.008 if i>1 else .00799,'06172a',32,Y,.53*exp(-.067*i*i))
        if name=='target':
            for radius in (.065,.156,.184):
                m.ring(O,radius,.008,gold if radius<.17 else ice,52,Y)
        if name=='splash': m.ring(O,.097,.009,'ffca69',36,Y)
        m.write()
    m=Batch('spark')
    m.ball(O,.01,'ffe790',8)
    m.write()

def hall():
    d=Batch('floor','deck')
    d.face([(-5,0,6),(5,0,6),(5,0,-6),(-5,0,-6)],ice,light=False)
    d.write()
    w=Batch('truss','timber')
    a=Batch('hall')
    # 通透的三角屋架、顶窗、百叶与灯具。
    for s in (-1,1):
        for x,width in [(.69,1.38),(3.78,2.84)]:
            w.beam((s*(x-width/2),5.2-(x-width/2)*.4,0),
                   (s*(x+width/2),5.2-(x+width/2)*.4,0),.085,12.6,'f4ce97')
        for j in range(46):
            z=j*.27-6.1
            w.beam((s*1.36,4.66,z),(s*2.4,4.24,z+.04),.052,.13,sand)
        for x in (1.34,2.44,3.8,4.96):
            w.box((s*x,5.09-.40*x,0),(.15,.18,12.46),wood)
        w.box((s*4.98,.31,0),(.16,.62,12),sand)
        w.box((0,.31,s*6),(10,.62,.16),sand)
        for y,width,c in ((.1,.2,navy),(.61,.082,teal),(.68,.042,ice),(2.88,.085,'d5eff0')):
            a.box((s*4.98,y,0),(.22,width,12),c)
            a.box((0,y,s*6),(10,width,.21),c)
        for i in range(-4,5):
            x=i*1.14
            a.box((x,1.93,s*6),(.06,2.5,.11),'8ca6a1')
            w.box((x,4.15-abs(x)*.2,s*6),(.1,1.92-abs(x)*.4,.12),wood)
        for z in range(-6,7):
            if z%2: a.box((s*4.99,1.79,z),(.06,2.18,.046),metal)
        for z in (-6,-4,-2,0,2,4,6):
            w.box((s*4.89,1.6,z),(.22,3.2,.2),wood)
            a.box((s*4.89,.27,z),(.25,.54,.235),teal)
            w.beam((0,5.07,z),(s*5.17,3.02,z),.2,.18,wood)
            w.beam((s*3.52,3.14,z),(s*4.88,2.06,z),.135,.14,sand)
            w.beam((s*.08,3.15,z),(s*2.27,4.08,z),.115,.13,sand)
            w.beam((s*2.27,4.08,z),(s*3.78,3.14,z),.115,.13,sand)
            a.box((s*2.27,3.65,z),(.045,1.02,.045),teal)
            for x,h in [(3.72,3.12),(2.27,4.04)]:
                a.box((s*x,h,z),(.19,.16,.2),navy)
                a.tube((s*x,h,z-.11),(s*x,h,z+.11),.036,gold,8)
            if z%4==0:
                x=2.74*s
                a.tube((x,2.73,z),(x,3.14,z),.012,navy,6)
                a.tube((x,2.64,z),(x,2.83,z),.21,teal,20,.063)
                a.tube((x,2.62,z),(x,2.64,z),.218,ice,20)
        # 长凳、水壶与救生圈。
        for z in (-3,3):
            seat=(4.52,-.49,.195,.25) if z*s<0 else (4.55,-.44,.165,.215)
            for j in range(4):
                w.bevel((s*(4.38+.106*j),.458,z),(.095,.052,2.65),.009,sand,seat=seat)
            for j in (-1,1):
                a.box((s*4.54,.391,z+j),(.438,.082,.085),navy)
                a.box((s*4.54,.032,z+j),(.455,.064,.097),ink)
                for k in (-1,1):
                    a.beam((s*(4.54+.176*k),.058,z+j),(s*(4.54+.13*k),.385,z+j),.047,.058,navy)
                    a.tube((s*4.72,.84+.07*k,z+j),(s*4.655,.84+.07*k,z+j),.013,wood,8)
                a.tube((s*4.32,.391,z+j),(s*4.309,.391,z+j),.017,metal,8)
                w.box((s*4.72,.59,z+j),(.052,.78,.075),wood)
            w.box((s*4.54,.25,z),(.052,.068,2.07),wood)
            for j in range(2): w.bevel((s*4.72,.77+.14*j,z),(.08,.115,2.65),.014,sand)
            bottle=teal if z*s>0 else 'c45842'
            a.tube((s*4.56,.484,z+.68),(s*4.56,.497,z+.68),.043,ink,16,.047,cap=False)
            a.tube((s*4.56,.497,z+.68),(s*4.56,.74,z+.68),.047,bottle,16)
            a.tube((s*4.56,.74,z+.68),(s*4.56,.788,z+.68),.038,ice)
            a.tube((s*4.56,.712,z+.68),(s*4.56,.725,z+.68),.049,metal,10,cap=False)
            a.tube((s*4.56,.751,z+.68),(s*4.56,.76,z+.68),.039,teal,12,cap=False)
            a.tube((s*4.56,.786,z+.68),(s*4.56,.806,z+.68),.022,navy,10)
            loop=[(s*4.56,h,z+v) for h,v in ((.769,.71),(.779,.748),(.809,.737),(.797,.695))]
            for p,q in zip(loop,loop[1:]): a.beam(p,q,.012,.008,navy)
            if z*s<0:
                # 三层卷边浴巾，缝线沿折边压入，色织条直接分段建模。
                for idx,color in enumerate(('c5d6cc','78b1bb',ice)):
                    height=.503+.038*idx
                    x=s*(4.52+.009*(idx%2))
                    at=z-.49+.009*(idx-1)
                    for l,u,c in ((-.255,-.209,color),(-.209,-.181,teal),(-.181,.255,color)):
                        a.bevel((x,height,at+(l+u)*.5),(.395,.038,u-l),.012,c)
                    a.tube((x-s*.195,height,at-.238),(x-s*.195,height,at+.237),.003,teal,5,cap=False)
                    for k in range(6):
                        a.box((x-s*.198,height+.006,at+.12+.018*k),(.003,.003,.010),ice)
            else:
                a.box((s*4.55,.564,z-.44),(.33,.16,.43),teal)
                for j in range(21):
                    a.ball((s*4.55+.041*(j%5-2),.652+.018*sin(j),z-.44+j//5*.053),.02,ice,6)
            for j in range(32):
                def point(i): return (4.69*s,1.66+.25*sin(tau*i/32),z+.25*cos(tau*i/32))
                a.tube(point(j),point(j+1),.073,ice if j%8<2 else red,9,cap=False)
        # 两端矮柜、球筐、陶盆阔叶植物。
        for j in (-1,1):
            x,z=j*3.18,s*5.56
            a.box((x,.425,z),(1.84,.81,.54),teal)
            a.box((x,.05,z),(1.865,.093,.555),ink)
            a.box((x,.784,z-s*.275),(1.824,.078,.026),'23535e')
            w.bevel((x,.856,z),(1.96,.066,.62),.012,sand)
            for k in range(6):
                xx=x-.754+k*.301
                face=z-s*.291
                a.bevel((xx,.44,z-s*.277),(.286,.715,.028),.011,aqua if k%3 else '98decd')
                # 凹槽百叶、拉手、嵌入式门牌与暗铰链。
                for p in range(3):
                    y=.64+.031*p
                    a.box((xx,y,face),(.171,.015,.004),navy)
                    a.box((xx,y+.007,face-s*.005),(.177,.007,.013),'b3edcf')
                for h in (.198,.69):a.box((xx-.137,h,face),(.012,.067,.012),teal)
                a.box((xx+.067,.46,face),(.085,.055,.006),teal)
                for off in (-.029,.029):
                    a.box((xx+.067+off,.46,face-s*.015),(.009,.021,.031),ink)
                a.box((xx+.067,.46,face-s*.03),(.079,.018,.012),metal)
                a.box((xx-.048,.55,face-s*.002),(.11,.052,.008),navy)
                a.box((xx-.048,.55,face-s*.006),(.083,.029,.004),gold if k==2 else ice)
                a.box((xx-.05,.55,face-s*.009),(.044,.006,.004),teal)
            a.tube((x,.89,z),(x,1.15,z),.119,'f7af79',12,.169)
            for m in range(23):
                angle=rng.random()*tau
                u=(cos(angle),0,sin(angle))
                v=(-sin(angle),0,cos(angle))
                tip=add((x,rng.uniform(1.27,1.78),z),mul(u,rng.uniform(.2,.58)))
                heart=mul(add((x,1.12,z),tip),.5)
                heart=add(heart,(0,.166,0))
                for i in (-1,1):
                    side=add(add(heart,mul(v,.069*i)),(0,-.051,0))
                    for end in ((x,1.11,z),tip):
                        a.face((heart,side,end),'4caa75' if i==1 else '80c77e',light=False,fac=rng.uniform(.74,1.19))
        for j in range(-8,9):
            x=j*.54
            y=2.58+.019*(j%7-3)**2
            a.face(((x-.19,y,5.78*s),(x+.19,y,5.78*s),(x,y-.31,5.78*s)),[red,gold,teal,ice][j%4],light=False)
            a.beam((x-.27,y,5.78*s),(x+.27,y,5.78*s),.012,.012,navy)
        # 深色挡球板，避开亮天空和球体重叠的主要区域。
        for x in (-.78,.78):
            a.box((x,.94,s*4.83),(1.56,1.74,.05),'23566b')
            a.box((x,1.81,s*4.83),(1.56,.028,.064),aqua)
            for sign in (-1,1):
                a.box((x+sign*.756,.91,s*4.83),(.035,1.82,.068),'23566b')
                a.box((x+sign*.718,.027,s*4.83),(.1,.054,.34),ink)
            for k in range(27):
                xx=x-.708+k*.051
                for p in range(2):
                    def wave(x): return .49+.114*sin(x*6)+p*.083
                    a.beam((xx,wave(xx),s*4.799),(xx+.051,wave(xx+.051),s*4.799),.03,.007,teal if p else aqua)
    for z in range(-6,7,2):
        w.box((0,3.11,z),(10,.16,.16),wood)
        w.box((0,4.06,z),(.13,1.95,.15),sand)
        a.box((0,3.15,z),(.34,.23,.22),navy)
    w.write()
    a.write()

def sea():
    sky=Batch('air')
    for i in range(48):
        def point(j,y): return (76*cos(j*tau/48),y,76*sin(j*tau/48))
        for lo,hi,c,d in [(-30,0,'efffe4','fffbd6'),(0,11,'fffbd6','9cdef2'),(11,40,'9cdef2','478fc4'),(40,85,'478fc4','2671b2')]:
            sky.face((point(i,lo),point(i+1,lo),point(i+1,hi),point(i,hi)),c,colors=(c,c,d,d),light=False)
        sky.face((point(i,85),point(i+1,85),(0,85,0)),'2671b2',light=False)
    for j in range(29):
        angle=rng.random()*tau
        y=rng.uniform(4,18)
        for i in range(5):
            sky.ball((55*cos(angle)+rng.uniform(-5,5),y,55*sin(angle)+rng.uniform(-3,3)),rng.uniform(.75,2.45),(1.33,1.38,1.43),8,(2.25,.62,1.89))
    for i in range(105):
        angle=tau*i/105
        sky.ball((46*cos(angle),-1.2,46*sin(angle)),rng.uniform(1.4,6),'81b3b0' if i%4 else '77abb3',8,(1.8,1,1.65))
    # 港口、白帆、信标与沙洲。
    for s in [-1,1]:
        x,z=s*12,s*30
        sky.ball((x,-1.33,z),4,'699888',12,(1.68,.68,1))
        sky.tube((x,.7,z),(x,1.54,z),1.04,navy,16,.89)
        sky.tube((x,1.48,z),(x,1.65,z),.915,sand,16)
        for h,end,c in [(1.65,2.05,ice),(2.05,2.62,red),(2.62,3.72,ice),(3.72,4.29,red),(4.29,4.87,ice)]:
            sky.tube((x,h,z),(x,end,z),.7-(h-1)*.064,c,16,.7-(end-1)*.064,cap=False)
        for h in (1.81,3.15,4.52):
            sky.box((x,h,z-s*(.69-(h-1)*.064)),(.156,.29,.07),navy)
        sky.tube((x,4.63,z),(x,4.88,z),.465,teal,12,.72)
        sky.tube((x,4.85,z),(x,5.08,z),.72,navy)
        sky.tube((x,5.08,z),(x,5.94,z),.39,'ffe989')
        for j in range(10):
            dx,dz=cos(j*tau/10),sin(j*tau/10)
            sky.box((x+.39*dx,5.51,z+.39*dz),(.052,.84,.052),navy)
            sky.box((x+.68*dx,5.23,z+.68*dz),(.041,.36,.041),metal)
        sky.tube((x,5.389,z),(x,5.44,z),.72,navy,20,cap=False)
        sky.tube((x,5.88,z),(x,5.95,z),.62,navy)
        sky.tube((x,5.94,z),(x,6.5,z),.68,red,12,.05)
        sky.tube((x,6.46,z),(x,6.86,z),.032,ink,6)
        sky.ball((x,6.89,z),.068,gold,8)
        for j in (0,1,4,5,9,10,11):
            x=-25+j*4.45
            z=s*rng.uniform(32,36)
            h=rng.uniform(.08,1.24)
            sky.box((x,h-1,z),(2.92,2,3.2),sand if j%3 else '89cbc4')
            sky.tube((x,h,z),(x,h+.72,z),2.55,[red,'368899','6a9691',ice][j%4],4,.41)
            for k in (-1,1):
                sky.box((x+.68*k,h-.53,z),(.46,.61,3.22),navy)
        for x in (6,-9):
            z=s*13
            sky.box((x,-.89,z),(2.38,.37,1.11),teal if x>0 else 'b76339')
            sky.box((x,-.68,z),(2.42,.06,1.13),ice)
            sky.tube((x,-.7,z),(x,1.53,z),.031,navy,6)
            sky.face(((x,1.47,z),(x+.64,1.32,z),(x,1.19,z)),red,light=False)
        for i in range(6):
            x,z=rng.uniform(-22,22),s*rng.uniform(16,25)
            sky.box((x,-.85,z),(1.35,.24,.64),ink)
            sky.face(((x-.92,-.65,z),(x,-.65,z),(x,1.24,z)),ice,light=False)
            sky.face(((x+.66,-.65,z),(x+.05,-.65,z),(x+.05,.84,z)),gold if i%2 else ice,light=False)
    sky.write()
    water=Batch('tide')
    for j in range(48):
        def corner(i,r): return (r*cos(i*tau/48),-1,r*sin(i*tau/48))
        for r,t,c,d in [(0,12,'0b848b','17adae'),(12,30,'17adae','65cace'),(30,76,'65cace','bce2db')]:
            poly=[corner(j,r),corner(j,t),corner(j+1,t),corner(j+1,r)]
            colors=[c,d,d,c]
            water.face(poly if r else poly[:3],c,colors=colors,light=False)
    for _ in range(2500):
        x,z=rng.uniform(-35,35),rng.uniform(-35,35)
        w=rng.uniform(.09,1.45)
        water.face(((x,-.99,z),(x+w,-.99,z-.08),(x+w*.3,-.99,z+.08)),rng.choice(('65d4ca','a0ede1','f2fcda','238e9e')),light=False)
    water.write()
    f=Batch('ferry')
    # 向龙骨收束的折角船壳，船首抬高。甲板和舷窗保持左右对称。
    hull=[(-3,-.78),(-2.59,-.99),(1.91,-.99),(2.58,-.81),(3.02,-.51),(3.41,0),
          (3.02,.51),(2.58,.81),(1.91,.99),(-2.59,.99),(-3,.78)]
    def belt(y,scale):
        return [(x*scale,y+max(0,x-2.26)*.146,z*scale) for x,z in hull]
    prev=belt(-.17,.81)
    for y,r,c in [(.18,.91,'1b4258'),(.48,.974,navy),(.625,.993,red),(.67,1,ink),(.812,1,ice)]:
        pts=belt(y,r)
        for i in range(len(hull)):
            f.face((prev[i-1],pts[i-1],pts[i],prev[i]),c)
        prev=pts
    for i in range(len(hull)):
        f.face((prev[i-1],(0,.812,0),prev[i]),sand)
    for i in (0,1):
        f.box((-.25,.98+i*.62,0),(4.97-.51*i,.58,1.68),ice)
        f.box((-.25,1.33+i*.62,0),(5.25-.51*i,.14,1.89),teal)
        for j in range(9-i):
            x=-2.39+.53*j+i*.25
            f.box((x,1.06+i*.62,0),(.39,.29,1.71),navy)
            f.box((x,1.148+i*.62,0),(.372,.094,1.716),'337387')
            f.box((x,1.06+i*.62,0),(.018,.29,1.72),metal)
        for sign in (-1,1):
            f.box((-.25+sign*(2.49-.255*i),1.07+i*.62,0),(.028,.288,1.44),navy)
            f.box((-.25+sign*(2.51-.255*i),1.07+i*.62,0),(.025,.32,.059),ice)
    f.box((.98,2.2,0),(1.435,.398,1.38),ice)
    f.box((.98,2.25,0),(1.46,.21,1.405),navy)
    f.box((.98,2.446,0),(1.63,.10,1.58),teal)
    for x in (-1.78,-.72):
        f.tube((x,1.99,0),(x,2.74,0),.243,red)
        f.tube((x,2.68,0),(x,2.82,0),.26,ink)
    f.tube((1,1.99,0),(1,3.18,0),.034,navy)
    f.face(((1,2.76,0),(.29,3.03,0),(1,3.18,0)),gold)
    for s in [-1,1]:
        for i in range(6):
            f.ball((-3-i*.83,.07,s*(.73+.22*i)),.4,'d4ffea',8,(1.55,.29,.6))
        for x in (-2.1,0,1.68):
            f.ring((x,.62,s*1.018),.235,.094,ink,16)
            f.ring((x,.62,s*1.03),.176,.019,'44606b',16)
        for x in (-1.62,-1.04,-.46,.48,1.04):
            f.tube((x,.34,s*.936),(x,.34,s*.957),.082,ice,10)
            f.tube((x,.34,s*.957),(x,.34,s*.965),.058,ink,10)
        for y in (.91,1.12):
            f.box((-.36,y,s*.928),(4.56,.03,.035),metal)
            f.beam((1.92,y,s*.928),(3.2,y+.143,0),.032,.032,ice)
        for j in range(10): f.box((-2.63+j*.5,.96,s*.928),(.032,.32,.037),metal)
    f.write()

if __name__=='__main__':
    textures()
    table()
    equipment()
    hall()
    sea()
