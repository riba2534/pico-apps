#!/usr/bin/env -S uv run python3
# /// script
# requires-python = ">=3.11"
# dependencies = ["numpy==2.5.5","pillow==13.0.0","scipy==1.18.1"]
# ///
"""离线烘焙。坐标单位为米，视线朝 -Z。每个文件对应一个可复用网格。"""
from math import pi, sin, cos, sqrt, atan2, exp
from pathlib import Path
import struct
import numpy as np
from PIL import Image
from scipy.ndimage import distance_transform_edt

ROOT = Path(__file__).resolve().parents[1] / "app/src/main"
OUT = ROOT / "assets"
RES = ROOT / "res"
RNG = np.random.default_rng(415)
tau = 2*pi
A = np.asarray
ink, night, peacock, brass = 0x0c1122, 0x202642, 0x166270, 0xc58548
amber, aqua, melon, ivory = 0xffc775, 0x62ffec, 0xff654f, 0xffeed9


def rgb(c):
    if isinstance(c, int):
        return np.array([c>>16, c>>8 & 255, c & 255],float)
    return A(c,float)


def norm(v):
    return v/np.linalg.norm(v, axis=-1, keepdims=True).clip(1e-10)


class Mesh:
    def __init__(self):
        self.v, self.i, self.size = [], [], 0

    def batch(self, p, colors, indices, n=(0,1,0), uv=(.5,.5), alpha=1):
        p = A(p).reshape(-1,3)
        v = np.empty((len(p),12),'<f4')
        v[:,:3], v[:,3:6], v[:,6:8] = p, n, uv
        c = (rgb(colors)/255).clip(0,1)
        v[:,8:11] = np.where(c<=.04045, c/12.92, ((c+.055)/1.055)**2.4)
        v[:,11] = alpha
        self.v.append(v)
        self.i.append(A(indices,dtype='<u4').ravel()+self.size)
        self.size += len(v)

    def grid(self, p, c, n=(0,1,0), uv=(.5,.5), alpha=1):
        rows, cols = p.shape[:2]
        k = np.arange(rows*cols).reshape(rows,cols)[:-1,:-1].ravel()[:,None]
        shape = (rows,cols,3)
        self.batch(p,np.broadcast_to(rgb(c),shape).reshape(-1,3),
                   k+[0,1,cols,1,cols+1,cols],np.broadcast_to(n,shape).reshape(-1,3),
                   np.broadcast_to(uv,(rows,cols,2)).reshape(-1,2),
                   np.broadcast_to(alpha,(rows,cols)).ravel())

    def quad(self, p, c, uv=(.5,.5)):
        v = A(p)
        self.batch(v,c,[0,1,2,2,3,0],norm(np.cross(v[1]-v[0], v[3]-v[0])),uv)

    def cushion(self, center, half, color):
        a,b=np.meshgrid(np.linspace(0,tau,25),np.linspace(-pi/2,pi/2,13))
        unit=np.stack([np.cos(a)*np.cos(b),np.sin(b),np.sin(a)*np.cos(b)],-1)
        rounded=np.sign(unit)*np.abs(unit.clip(-1,1))**.39
        n=norm(np.sign(unit)*np.abs(unit)**1.61/half)
        diffuse=(n@A([-.23,.72,-.64]))[...,None]
        leather=rgb(color)*(.68+.32*diffuse)+rgb(0x5e3a20)*np.exp(-((diffuse-.86)*6)**2)
        self.grid(rounded*half+center,leather,n)

    def box(self,x,y,z,w,h,d,c,luminous=False):
        points = np.array([[-1,-1,-1],[1,-1,-1],[1,1,-1],[-1,1,-1],
                           [-1,-1,1],[1,-1,1],[1,1,1],[-1,1,1]])*[w/2,h/2,d/2]+[x,y,z]
        for face,g in zip([[3,7,6,2],[4,5,6,7],[0,3,2,1],[0,4,7,3],[1,2,6,5],[0,1,5,4]],
                          [1.13,.96,.83,.78,.7,.46]):
            self.quad(points[face],rgb(c)*(1 if luminous else g))

    def pipe(self, path, r, c, sides=8, metal=False):
        path = A(path)
        d = norm(np.gradient(path,axis=0))
        base = [0,0,1] if abs(d[:,2]).max()<.99 else [1,0,0]
        u = norm(np.cross(d,base))
        v = np.cross(d,u)
        a = np.linspace(0,tau,sides+1)[None,:,None]
        n = np.cos(a)*u[:,None]+np.sin(a)*v[:,None]
        t = n @ np.array([-.47,.71,.52])
        shade = rgb(c)*(.67+.31*t[...,None]) + 132*np.exp(-((t-.84)/.13)**2)[...,None]
        self.grid(path[:,None]+r*n,shade if metal else c,n)
        for i in [0,-1]:
            self.grid(np.stack([path[i]+r*n[i],np.tile(path[i],(sides+1,1))]),rgb(c)*.7)

    def save(self,name):
        v,i = np.vstack(self.v),np.concatenate(self.i)
        assert len(i)%3==0 and max(i)<len(v) and np.all(np.isfinite(v))
        lo,hi = v[:,:3].min(axis=0),v[:,:3].max(axis=0)
        with (OUT/(name+'.llm')).open('wb') as f:
            f.write(struct.pack('<II6f',len(v),len(i),*(lo+hi)*.5,*((hi-lo)*.5+.004)))
            f.write(v.tobytes())
            f.write(i.astype('<u4').tobytes())
        print(name,len(v),len(i)//3,lo,hi)


def pearl(n, kind=0):
    x,y,z = np.moveaxis(n,-1,0)
    # 三维坐标随球旋转，所有分片的接缝共享同一个连续场。
    u=.69*x+.52*y-.37*z+.24*np.sin(3.6*z+2*y)+.12*np.sin(3.8*x-3*y)
    v=.63*y-.42*x+.22*np.sin(2.9*x+2.7*z)+.09*np.sin(4.1*y-3*z)
    f=.55*np.sin(6.6*u+1.9*v)+.34*np.cos(4.5*v-2*z)+.11*np.sin(8*z+x)
    stripe=.68*np.exp(-((u-.26-.15*v)/.097)**2)+.52*np.exp(-((u+.43+.13*v)/.074)**2)
    stripe+=.59*np.exp(-((v-.22*u+.08*np.sin(7*u))/.075)**2)*(.65+.35*z)
    base,middle,vein = [(0x121549,0x168ac0,0x72ffe3),(0x5b1238,0xe13d57,0xffcd65),
                        (0x261543,0x7945ac,0xffb8ec)][kind]
    c = rgb(base)+(rgb(middle)-rgb(base))*(f*.5+.5)[...,None]
    c += (rgb(vein)-c)*np.tanh(stripe+.23*f.clip(0,1))[...,None]
    c *= (.72+.24*y+.25*z)[...,None]
    # 多条矩形灯箱在树脂表面的高光和边缘反射
    for xx,yy,zz,w,h,light in [(-.39,.57,.72,.32,.061,ivory),(-.48,.43,.74,.26,.037,ivory),
                               (.81,.18,.54,.059,.39,aqua),(-.85,-.12,.5,.057,.32,melon)]:
        a = ((x-xx)/w)**2+((y-yy+(x-xx)*.22)/h)**2+((z-zz)/.24)**2
        c += rgb(light)*(np.exp(-a)*1.1+np.exp(-a*.26)*.22)[...,None]
    c += rgb(aqua)*(.36*(1-abs(z))**5)[...,None]
    return c


def ball(m,kind,offset,detail):
    # 立方球。正面三个区块由圆形孔壁放样到方形外沿，表面没有覆盖孔口的三角形。
    begin=len(m.v)
    def lay(q):
        n = norm(q)
        m.grid(n*.108+offset,pearl(n,kind),n)
    t = np.linspace(-1,1,detail+1)
    x,y = np.meshgrid(t,t)
    for p in [[x,y,-x**0],[x**0,x,y],[-x**0,x,y],[x,y**0,y],[x,-y**0,y]]:
        lay(np.stack(p,-1))
    for x0,x1,y0,y1,cx,cy,r in [(-1,0,0,1,-.18,.28,.108),(0,1,0,1,.18,.28,.108),
                                  (-1,1,-1,0,0,-.31,.131)]:
        corners = A([[x0,y0],[x1,y0],[x1,y1],[x0,y1],[x0,y0]])
        for p,q in zip(corners,corners[1:]):
            edge = np.linspace(p,q,round(np.linalg.norm(q-p)*detail/2)+1)
            d = norm(edge-[cx,cy])
            hole = [cx,cy]+r*d
            face = np.linspace(hole,edge,detail//2+1)
            lay(np.dstack((face,np.ones(face.shape[:2]))))
            raw = np.stack([[cx,cy]+d*r*t for t in [1,.97,.90,.86,.82,.79,.76]])
            ring = norm(np.dstack([raw,np.ones(raw.shape[:2])]))*.108
            inward = norm(A([cx,cy,1]))
            ring -= np.array([0,.0003,.0012,.0028,.008,.023,.046])[:,None,None]*inward
            bounce = (.71+.29*d[:,1])[:,None]
            rim = [pearl(ring[0]/.108,kind),rgb(0xbde9e7),bounce*rgb(0x7a9db4),
                   bounce*rgb(0x39466f),bounce*rgb(0x1d2957),rgb(0x080f25),rgb(0x030415)]
            m.grid(ring+offset,np.stack([np.broadcast_to(c,d.shape[:1]+(3,)) for c in rim]))
            m.grid(np.stack([ring[-1],np.tile(inward*.062,(len(edge),1))])+offset,0x030415)
    if kind:
        for v in m.v[begin:]:
            d=v[:,:3]-offset
            # 只有固定的两颗球可以烘焙底部遮蔽。活动球纹随旋转，不给它画固定黑斑。
            lower=(-d[:,1]/.108).clip(0,1)
            v[:,8:11]*=(1-.72*lower**3)[:,None]
            v[:,:3]=np.stack([-d[:,2],d[:,1],d[:,0]],-1)+offset


def pin(m,at=(0,0,0),segments=40):
    # 底、腹、双漆箍和冠部，模型原点在底面中心。
    profile = [(0,0),(.026,0),(.032,.007),(.042,.03),(.053,.065),(.060,.095),
               (.0605,.115),(.058,.14),(.047,.17),(.031,.208),(.025,.235),
               (.024,.245),(.024,.258),(.024,.269),(.025,.281),(.027,.292),
               (.033,.31),(.038,.328),(.038,.344),(.034,.358),(.027,.369),
               (.017,.377),(.006,.380),(0,.381)]
    a = np.linspace(0,tau,segments+1)
    x,z = np.cos(a), np.sin(a)
    for i,((r,h),(s,k)) in enumerate(zip(profile,profile[1:])):
        p = np.array([np.stack([x*r,x*0+h,z*r],-1),np.stack([x*s,x*0+k,z*s],-1)])
        # 两侧压暗，腹部保留暖白釉色和弧状灯带高光，底圈有接触暗部。
        heights=np.array([h,k])[:,None]
        shade=.44+.45*abs(z)**.78-.086*x+.026*z
        color = rgb(0xe72e38 if i in (11,13) else 0xffedd3)*shade[:,None]
        color += (np.exp(-((x+.42)/.115)**2)*28)[:,None]
        color += (x.clip(0)**6)[:,None]*[0,47,63]+((-x).clip(0)**7)[:,None]*[53,20,6]
        light = np.interp(heights,[0,.007,.065,.11,.17,.21,.292,.31,.34,.369,.381],
                          [.19,.47,.83,1,1.02,.93,.94,.81,.96,1.04,.93])
        m.grid(p+at,color*light[...,None])


def maple():
    # 板缝、油面灯影及木纤维在纹理空间预烘，所有球道复用一张图。
    h,w=4096,768
    y,x=np.mgrid[:h,:w].astype('f')
    board = (x*39/w).astype(int)
    knot = RNG.random(39)[board].astype('f')
    q = y/h*19.7 + 2*knot
    grain = x+1.3*np.sin(q*2+x*.02)+np.cos(q*4+knot*5)*.64
    f = .89+.17*knot+.044*np.sin(grain*3)+.031*np.sin(grain*7+np.sin(q*9))
    f += RNG.normal(0,.028,f.shape).astype('f')
    f[(x*39%w<46)|(q%2.17<.008)]*=.55
    c = f[...,None]*np.array([193,127,76],dtype='f')
    u=x/w
    for center,light in [(.045,aqua),(.965,melon),(.27,amber),(.68,amber)]:
        l = np.exp(-((u-center)/.14)**2)*(.26+.1*np.sin(q*2.7))
        l += np.exp(-((u-center+np.sin(grain)*.003)/.019)**2)*.19
        c += l[...,None]*np.array(rgb(light),dtype='f')
    c *= (.83+.14*np.cos(y/h*6*tau))[...,None]
    Image.fromarray(c.clip(0,255).astype('uint8')).save(OUT/'maple.png')
    m=Mesh()
    for x in (-2.22,0,2.22):
        for z0,z1 in [(.60,-19.99),(3.4,.60)]:
            m.quad([(x-.533,0,z0),(x+.533,0,z0),(x+.533,0,z1),(x-.533,0,z1)],
                   0xffffff if x==0 else 0xa2a3c0,[(0,0),(1,0),(1,1),(0,1)])
    m.save('maple')


def sign(m,x,y,z,digit,scale,facing=1):
    pattern = ['abcdef','bc','abdeg','abcdg','bcfg','acdfg','acdefg','abc','abcdefg','abcdfg'][digit]
    for j,u,v in zip('abcdefg',[0,1,1,0,-1,-1,0],[2,1,-1,-2,-1,1,0]):
        m.box(x+facing*u*scale,y+v*scale,z,(1.7 if u==0 else .28)*scale,
              (.28 if u==0 else 1.62)*scale,.008,ivory if j in pattern else 0x293048,True)


def deco(m,x,y,z,r,c):
    for a in [0,pi/2,pi/4,-pi/4]:
        l = r if a>=0 and a<=pi/2 and a!=pi/4 else r*.49
        d = A([cos(a),sin(a),0])*l
        e = A([-sin(a),cos(a),0])*r*.11
        m.quad(A([d,e,-d,-e])+[x,y,z],c)


def hall():
    m = Mesh()
    m.box(0,-.24,-6.75,10,.18,26.5,ink)
    m.box(0,-.86,-20.9,10,.12,1.81,ink)
    m.box(0,4.64,-9,10,.12,31,0x151433)
    m.box(0,2,-21.8,10,6,.2,0x0a1320)
    m.box(0,2,6.04,10,6,.2,0x342032)
    for side in [-1,1]:
        x = side*4.78
        m.box(x,2,-9,.13,6,31,night)
        for i in range(13):
            z = 4-i*2
            l = aqua if side==1 else melon
            # 侧墙渐变灯池、黄铜竖肋和斜纹墙板
            u,v = np.meshgrid(np.linspace(-1,1,7),np.linspace(0,1,8))
            light = np.exp(-3*u*u-7*(v-.64)**2)
            m.grid(np.stack([u*0+x*.981,.1+v*4.5,z+u],-1),
                   rgb(0x211931)+light[...,None]*rgb(l)*.33)
            for k in [-.94,-.84,.84,.94]:
                m.box(x*.976,2,z+k,.08,5,.032,brass)
            for k in range(3):
                m.box(x*.964,2.9,z+.10*(k-1),.08,1-.36*abs(k-1),.038,l,True)
        for h,c in [(.3,brass),(.42,amber),(1.36,brass),(1.45,brass),(3.7,amber)]:
            m.box(x*.968,h,-9,.12,.034,30,c,True)
    for j in range(9):
        z=4.25-j*3
        a=np.linspace(0,pi,53)
        for offset,r,light in [(.09,.159,brass),(.22,.087,night),(.306,.034,amber),(-.11,.034,aqua)]:
            path=np.stack([4.60*np.cos(a),1.46+2.72*np.sin(a),a*0+z+offset],-1)
            m.pipe(path,r,light,8,light==brass)
        for x in (-3,-1.5,0,1.5,3):
            y=1.46+2.72*sqrt(1-(x/4.6)**2)
            m.box(x,4.22,z,.076,(4.22-y)*2,.12,brass)
    for x in [-3.6,-2.95,-1.56,-.68,.68,1.56,2.95,3.6]:
        y=1.46+2.72*sqrt(1-(x/4.6)**2)
        m.box(x,y-.15,-9,.12,.068,29,night)
        m.box(x,y-.193,-9,.066,.012,29,amber,True)
    # 后场遮罩和日落徽章
    m.box(0,1.99,-19.48,8.4,2.64,.26,0x192442)
    for i in range(15):
        a=2.1+(i-7)*.124
        w=2*sqrt(1.02**2-(a-2.1)**2)
        m.box(0,a,-19.29,w,.06+i*.004,.025,[255,88+i*9,64+5*i],True)
    for s in [-1,1]:
        for i in range(6):
            m.box(s*2.61,1.48+i*.24,-19.29,2.8,.05,.03,brass)
        for i in range(6):
            deco(m,s*(1.47+.43*i),2.5+.48*sin(i*5),-19.22,.10+.07*(i%2),amber)
    for i,x in enumerate([-2.22,0,2.22]):
        m.box(x,.69,-18.51,2.19,.16,1.9,night)
        for k in range(-5,6):
            m.box(x+k*.175,-.02,-20.89,.156,1.58,.04,0x1e243b if k%2 else 0x171b31)
            m.box(x+k*.175,.38,-20.85,.026,.045,.015,peacock,True)
        m.box(x,.052,-20.84,2.08,.014,.02,0x448682,True)
        # 球台末端低于道面约六十厘米的收球槽，橡胶辊与两侧护板。
        for k in range(6):
            z=-20.08-k*.143
            m.pipe([(x-.99,-.69,z),(x+.99,-.69,z)],.069,0x37485a,12,True)
        for s in (-1,1):
            m.box(x+s*1.02,-.35,-20.43,.054,.74,.86,night)
            m.box(x+s*.983,-.29,-20.43,.023,.027,.85,peacock)
        m.box(x,-.051,-19.994,1.083,.092,.012,brass)
        m.box(x,.63,-17.53,2.18,.026,.04,aqua,True)
        m.box(x,.93,-18.5,2.18,.42,.16,ink)
        if x:
            sign(m,x,.93,-18.39,i+1,.067)
        m.box(x,-.06,-9.64,1.065,.11,20.7,0x4c2620)
        m.box(x,.002,.6,1.066,.004,.04,ink)
        for j in range(-3,4):
            bx=x+j*.137
            z=-4.5+abs(j)*.28
            m.quad([(bx-.026,.002,z),(bx,.002,z-.18),(bx+.026,.002,z),(bx,.002,z-.042)],0x3f201c)
            for d in [-1.93,.91]:
                m.box(bx,.002,d,.017,.002,.017,0x602c2c)
        for s in [-1,1]:
            u,v = np.meshgrid(np.linspace(0,pi,15),[.6,-20])
            m.grid(np.stack([x+s*(.662+.129*np.cos(u)),-.101*np.sin(u),v],-1),
                   rgb(0x1d1a33)+(np.cos(u*4)[...,None]+1)*rgb(0x352f40))
            m.box(x+s*.934,-.048,-9.69,.286,.15,20.6,0x7c4035)
            for a in [.81,1.045]:
                m.pipe([(x+s*a,.031,.6),(x+s*a,.031,-20)],.014,brass,8,True)
            m.box(x+s*.904,.034,-9.69,.029,.007,20.6,aqua if s==1 else melon,True)
        if x:
            for j in range(4):
                for k in range(j+1):
                    pin(m,(x+.3048*(k-j*.5),0,-18.9-j*.264),10)
    m.save('hall')
    m=Mesh()
    for i in range(10):
        m.box(0,.004,0,.212,.31,.028,0x10182c)
        sign(m,0,0,.021,i,.053)
        m.box(0,0,.03,.211,.006,.005,ink)
        m.save('tile'+str(i))
        m=Mesh()
    m.box(0,0,0,1.46,.102,.067,brass)
    m.box(0,-.041,.036,1.46,.025,.01,melon,True)
    for s in [-1,1]:
        m.box(s*.69,.24,0,.033,.49,.038,peacock)
    m.save('sweep')
    m=Mesh()
    for s in (-1,1):
        m.quad([(0,0,-.08),(.07*s,0,.05),(.049*s,0,.05),(0,0,-.027)],aqua)
    m.save('aim')


def runner(m, x, y, side, start, end, seats, alloy):
    """承轨直径 24 毫米。把球下方的局部遮蔽和灯带反射写入原有批次。"""
    a,z=np.meshgrid(np.linspace(0,tau,17),np.linspace(start,end,1+round((end-start)/.020)))
    nx,ny=side*np.cos(a),np.sin(a)
    p=np.stack([x+.012*nx,y+.012*ny,z],-1)
    color=rgb(alloy)*(.57+.34*ny)[...,None]
    color+=rgb(0x9faeac)*np.exp(-((ny-.72)/.16)**2)[...,None]
    color+=rgb(0x7d5544)*np.exp(-((ny+.12)/.17)**2)[...,None]
    # 球心在轨轴上方 92 毫米、向内 77 毫米。背光侧保留窄幅环境反射。
    inward=((.092*ny-.077*side*nx)/.12).clip(0,1)
    for seat in seats:
        u=z-seat
        shadow=(.42+.32*inward)*np.exp(-(u/.083)**2)+.21*inward*np.exp(-(u/.028)**2)
        color*=1-shadow[...,None]
    m.grid(p,color,np.stack([nx,ny,z*0],-1))
    for i in (0,-1):
        m.batch(np.vstack([p[i],[x,y,z[i,0]]]),rgb(alloy)*.51,
                [[j,j+1,len(p[i])] for j in range(len(p[i])-1)])


def walnut(m,x,side,start,end,width,seats):
    # 整块倒角木梁。沿长度生成木纹，内缘靠近备球和滚筒的部分压暗。
    rim=[(0,.626),(1,.626),(1,.64),(1,.661),(1,.673),(1,.688),(1,.71),
         (1,.724),(1,.734),(.95,.737),(.88,.738),(.71,.738),(.52,.738),
         (.29,.738),(.08,.738),(0,.736),(0,.67),(0,.626)]
    u,h=A(rim).T
    z=np.linspace(start,end,1+round((end-start)/.031))[:,None]
    p=np.stack(np.broadcast_arrays(x+side*(.157-width*(1-u)),h,z),-1)
    grain=u*17+h*483+1.54*np.sin(10*z+u*2)+.66*np.cos(14*z+42*h)
    vein=.96+.082*np.sin(grain)+.044*np.sin(3.2*grain)+.035*np.cos(21*z)
    bright=np.interp(h,[.626,.64,.71,.734,.737,.738],[.51,.68,.79,.98,1.49,1.16])
    shade=1-.52*(1-u)**2-.23*np.exp(-((z+.674)/.09)**2)
    for seat in seats:
        shade-=.39*np.exp(-((z-seat)/.099)**2)*(1-.85*u)
    m.grid(p,rgb(0x98452b)*(vein*bright*shade)[...,None])
    if width>.035:
        for i in (0,-1):
            m.batch(np.vstack([p[i],p[i].mean(0)]),0x652e21,
                    [[j,j+1,len(rim)] for j in range(len(rim)-1)])


def lounge():
    m=Mesh()
    m.box(0,-.029,2.01,9.5,.045,2.81,0x432e2a)
    # 前场木台两侧地毯，休息区锯齿地纹
    x,z=np.meshgrid(np.linspace(-4.75,4.75,151),np.linspace(3.405,6,40))
    light=np.zeros_like(z)
    shadow=np.zeros_like(z)
    for dx in [-3.53,-1.32,1.32,3.53]:
        d=(x-dx)**2+(z-4.01)**2
        light+=np.exp(-1.4*d)
        shadow+=np.exp(-18*d)
    shade=rgb(0x281d33)+light[...,None]*rgb(0x412315)-shadow[...,None]*rgb(0x423123)
    m.grid(np.stack([x,x*0-.003,z],-1),shade)
    for x in [-3.8,-1.11,1.11,3.8]:
        m.box(x,-.042,2,1.125,.062,2.8,0x423146)
    for z in (3.51,3.6,5.53,5.64):
        m.box(0,.001,z,9.4,.005,.034,brass)
    for s in [-1,1]:
        for j in range(17):
            x=s*(.12+j*.24)
            m.pipe([(x,.001,3.64),(x+s*.12,.001,3.87),(x+s*.24,.001,3.64)],.013,peacock,5)
        for j in range(4):
            x=s*(.69+j*.95)
            m.box(x,.22,4.88,.946,.39,.91,0x68293a)
            m.cushion([x,.46,4.75],[.465,.076,.385],0xb63931)
            m.cushion([x,.74,5.17],[.468,.37,.103],0x932e38)
            for k in range(6):
                m.cushion([x+(k-2.5)*.148,.79,5.06],[.071,.274,.051],0xcc533c)
            for y,z in [(.46,4.365),(1.054,5.037)]:
                m.pipe([(x-.42,y,z),(x+.42,y,z)],.007,0x712332,6)
                for k in range(24):
                    m.box(x+(k-11.5)*.034,y,z-.006,.02,.003,.004,0xeaa575)
            m.box(x,.37,4.405,.94,.025,.027,brass)
            for dx in (-.4,.4):
                m.box(x+dx,.65,4.8,.074,.39,.82,0x693124)
                m.cushion([x+dx,.85,4.8],[.044,.024,.419],0x9d5236)
            m.box(x,1.92,5.86,.85,1.14,.082,brass)
            m.box(x,1.92,5.81,.79,1.09,.04,night)
            theme=(j+(1 if s>0 else 0))%4
            if theme==0:
                for k in range(-5,6):
                    m.box(x,1.99+k*.055,5.762,2*sqrt(.316**2-(k*.055)**2),
                          .032+.001*k,.015,[254,150+14*k,85+6*k],True)
                for k in [-1,0,1]:
                    m.pipe([(x+k*.275,1.46,5.74),(x+k*.049,1.81,5.74)],.012,brass)
            elif theme==1:
                deco(m,x,2.01,5.76,.32,aqua)
                for k in [-1,1]:
                    deco(m,x+.22*k,1.66,5.76,.076,amber)
                    deco(m,x+.25*k,2.33,5.76,.058,melon)
            elif theme==2:
                for k in range(4):
                    for i in range(k+1):
                        u=x+(i-k*.5)*.168
                        y=2.23-k*.179
                        m.pipe([(u,y,5.77),(u,y,5.745)],.058,brass,12,True)
                        m.pipe([(u,y,5.74),(u,y,5.735)],.042,melon if k==0 else ivory,12)
            else:
                # 休息区朝 -Z，数字沿 X 镜像排列。
                for k,digit in enumerate([3,0,0]):
                    sign(m,x+(.23-k*.23),1.95,5.743,digit,.077,-1)
                for k in [-1,1]:
                    m.box(x,1.95+k*.276,5.76,.634,.018,.022,melon,True)
                deco(m,x,1.56,5.76,.078,amber)
        for x in [1.32,3.53]:
            m.pipe([(s*x,.04,4.01),(s*x,.66,4.01)],.076,brass,14,True)
            m.box(s*x,.68,4.01,.76,.05,.42,0x924337)
            m.box(s*x,.673,3.796,.76,.014,.012,brass)
            m.pipe([(s*x,.001,4.01),(s*x,.042,4.01)],.197,brass,20,True)
            for k in [-1,1]:
                m.pipe([(s*x+k*.15,.705,4.01),(s*x+k*.15,.83,4.01)],.043,ivory)
                m.pipe([(s*x+k*.15,.827,4.01),(s*x+k*.15,.833,4.01)],.045,melon)
                m.pipe([(s*x+k*.15,.825,4.01),(s*x+k*.15,.834,4.01)],.038,0x54231e)
            m.pipe([(s*x,4.56,4.01),(s*x,2.26,4.01)],.018,brass)
            a,b=np.meshgrid(np.linspace(0,tau,33),[0,.04,.15,.22,.27,.31,.353,.359])
            r=A([.054,.132,.205,.25,.25,.202,.091,0])[:,None]
            glow=rgb(0xf58a42)+np.exp(-((b-.255)/.16)**2)[...,None]*rgb(0x3491a2)
            m.grid(np.stack([s*x+r*np.cos(a),2.26-b,4.01+r*np.sin(a)],-1),glow)
            for i in [0,4]:
                m.pipe([(s*x+r[i,0]*cos(t),2.26-b[i,0],4.01+r[i,0]*sin(t))
                        for t in a[i]],.012,brass,6,True)
    # 镀铬拱壳，回球口内有两层滚筒，实体胡桃木承轨
    x=.83
    a,z=np.meshgrid(np.linspace(0,pi,49),[-1.28,-1.25,-1.06,-.9,-.76,-.72])
    r=A([.205,.218,.22,.22,.216,.202])[:,None]
    c=rgb(0x294358)+np.exp(-((a-2.19)/.24)**2)[...,None]*rgb(0x987970)
    c+=np.exp(-((a-.52)/.16)**2)[...,None]*rgb(0x468e8a)
    c*=A([.43,.82,1,.94,.72,.49])[:,None,None]
    c+=np.exp(-((a-2.68)/.074)**2)[...,None]*rgb(0x236865)
    p=np.stack([x+r*np.cos(a),.80+r*np.sin(a),z],-1)
    m.grid(p,c)
    m.grid(np.stack([p[0],np.tile([x,.8,-1.28],(49,1))]),night)
    for i,color in enumerate([brass,amber,0x4b7580,ink]):
        d=.202-.014*i
        m.pipe([(x+d*cos(t),.8+d*sin(t),-.716-i*.004) for t in a[0]],.009,color,10,i==0)
    m.grid(np.stack([p[-1],np.tile([x,.8,-.736],(49,1))]),ink)
    m.box(x,.408,-.991,.43,.782,.56,peacock)
    m.box(x,.41,-.702,.416,.742,.024,night)
    for i in range(11):
        m.box(x,.28+i*.021,-.687,.309,.01,.012,brass)
    for i in range(2):
        m.pipe([(x-.151,.738,-.68+i*.084),(x+.151,.738,-.68+i*.084)],.037,brass,14,True)
    seats=[-.17,-.43]
    # 两个固定球位下的内衬，避让升降槽。没有额外透明层。
    u,z=np.meshgrid(np.linspace(-1,1,7),np.linspace(-.696,-.033,22))
    occlusion=sum(np.exp(-((z-d)/.081)**2) for d in seats)
    m.grid(np.stack([x+.088*u,.664+.024*u*u,z],-1),
           rgb(0x28505b)*((1-.82*occlusion)*(.9-.56*u*u))[...,None])
    for s in [-1,1]:
        m.box(x+s*.197,.398,-.701,.022,.734,.032,brass)
        m.box(x+s*.174,.398,-.681,.008,.734,.011,aqua,True)
        for z in [-.48,.21]:
            m.pipe([(x+s*.122,.012,z),(x+s*.122,.696,z)],.024,0x9fa9aa,12,True)
            for y in (.03,.56,.6):
                m.pipe([(x+s*.122,y,z),(x+s*.122,y+.022,z)],.034,brass,12,True)
        # 升降段净宽 244 毫米，直径 216 毫米的球能从两根木轨之间升起。
        for a,b,width in [(-.701,-.031,.069),(-.031,.211,.035),(.211,.331,.069)]:
            walnut(m,x,s,a,b,width,seats)
        m.box(x+s*.158,.692,-.185,.008,.012,1.034,brass)
        m.box(x+s*.162,.694,-.185,.002,.004,1.034,amber,True)
        for z in (-.49,-.06,.245):
            m.pipe([(x+s*.156,.658,z),(x+s*.16,.658,z)],.008,brass,10,True)
            m.box(x+s*.16,.658,z,.001,.002,.009,night)
        for u,v in [(-.705,-.031),(.211,.331)]:
            runner(m,x+s*.077,.741,s,u,v,seats,0xa99d96)
    m.box(x,.688,.327,.332,.15,.05,brass)
    m.box(x,.687,.357,.302,.126,.016,night)
    deco(m,x,.687,.37,.056,amber)
    for z in [-.47,.24]:
        m.box(x,.02,z,.407,.043,.22,night)
        m.box(x,.036,z,.382,.024,.196,brass)
    m.save('club')
    m=Mesh()
    for s in [-1,1]:
        runner(m,s*.077,0,s,-.12,.12,[0],brass)
        m.box(s*.077,-.052,0,.025,.095,.146,0x104653)
        m.box(s*.077,-.016,0,.026,.013,.146,0x0c333e)
        z,h=np.meshgrid(np.linspace(-.073,.073,9),[-.093,-.084,-.052,-.032,-.022])
        glow=A([.52,.82,1.09,.86,.47])[:,None]*(1-.22*np.cos(44*z))
        m.grid(np.stack([z*0+s*.090,h,z],-1),rgb(peacock)*glow[...,None])
        for u in [-.05,.05]:
            m.pipe([(s*.089,-.055,u),(s*.094,-.055,u)],.009,brass,8,True)
            m.box(s*.094,-.055,u,.001,.002,.010,night)
    m.box(0,-.102,0,.19,.019,.146,brass)
    m.pipe([(0,-.32,0),(0,-.11,0)],.037,0xb29577,16,True)
    for h in [-.135,-.166]:
        m.pipe([(0,h,0),(0,h+.015,0)],.046,brass,16,True)
    m.save('lift')
    m=Mesh()
    for j,seat in enumerate(seats):
        ball(m,j+1,[x,.833,seat],36)
    m.save('spares')
    m=Mesh()
    ball(m,0,[0,0,0],60)
    m.save('pearl')
    m=Mesh()
    pin(m)
    m.save('pin')
    m=Mesh()
    a,r=np.meshgrid(np.linspace(0,tau,23),[0,.22,.46,.69,.92,1])
    m.grid(np.stack([r*np.cos(a),r*0,r*np.sin(a)],-1),0x10081a,alpha=.96*(1-r*r)**2)
    m.save('shade')


def icon():
    path=RES/'drawable'
    path.mkdir(exist_ok=True)
    (RES/'mipmap-xxxhdpi').mkdir(exist_ok=True)
    y,x=np.mgrid[:1024,:1024]
    d=np.hypot(x-512,y-512)
    c=rgb(0x110d35)+np.exp(-((x-500)**2+(y-370)**2)/240000)[...,None]*rgb(0x3e5272)
    for r in (405,432):
        c+=np.exp(-((d-r)/5)**2)[...,None]*rgb(amber)
        c+=np.exp(-((d-r)/28)**2)[...,None]*rgb(0x583528)
    # 倾斜的双箍球瓶与低位蓝珠光球
    for angle,px,py in [(-.39,354,470),(.34,664,449)]:
        u=cos(angle)*(x-px)+sin(angle)*(y-py)
        t=-sin(angle)*(x-px)+cos(angle)*(y-py)
        w=np.interp(t,[-281,-277,-263,-242,-221,-201,-158,-133,-97,-40,28,93,160,225],
                        [0,23,40,49,51,47,31,29,32,51,77,87,74,50])
        mask=(abs(u)<w)&(t<225)&(t>-281)
        l=(.99-.37*(u/(w+1)+.19)**2).clip(.36,1)
        color=np.where(((abs(t+118)<15)|(abs(t+78)<14))[...,None],rgb(0xff4936),rgb(ivory))
        c[mask]=(color*l[...,None]+(u/87).clip(0)[...,None]*rgb(0x174768))[mask]
    bg=Image.fromarray(c.clip(0,255).astype('uint8')).convert('RGBA')
    bg.putalpha(Image.fromarray(((504-d)*255).clip(0,255).astype('uint8')))
    bx,by=(x-500)/264,(y-630)/-264
    z=np.sqrt((1-bx*bx-by*by).clip(0))
    fg=pearl(np.stack([bx,by,z],-1))*1.24
    for a,b,r in [(-.075,.32,.106),(.26,.33,.106),(.11,-.12,.14)]:
        q=np.hypot(bx-a,by-b)/r
        fg[q<1.12]=rgb(0x9bf8ff)
        fg[q<1]=rgb(0x13224b)
        fg[q<.86]=rgb(0x05071d)
    front=Image.fromarray(fg.clip(0,255).astype('uint8')).convert('RGBA')
    front.putalpha(Image.fromarray(((1-np.hypot(bx,by))*63000).clip(0,255).astype('uint8')))
    for i,image in enumerate([bg,front]):
        image.save(path/f'icon_3d_layer_{i}.png')
        inside=A(image.getchannel('A'))>0
        distance=distance_transform_edt(inside)-distance_transform_edt(~inside)
        sdf=Image.fromarray((128+distance*21).clip(0,255).astype('uint8'))
        Image.merge('RGBA',(sdf,)*4).save(path/f'icon_3d_sdf_{i}.png')
    Image.alpha_composite(bg,front).save(RES/'mipmap-xxxhdpi/ic_spatial_launcher.png')


if __name__ == '__main__':
    OUT.mkdir(exist_ok=True)
    hall()
    lounge()
    maple()
    icon()
