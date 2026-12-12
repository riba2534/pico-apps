"""Metres, right-handed Y up. Mesh records are native Spatial RawMesh streams."""
from math import sin, cos, pi, sqrt, ceil, atan2, hypot
from pathlib import Path
import random
import struct
import numpy as np
from PIL import Image

HERE=Path(__file__).resolve().parent
OUT=HERE.parent/'app/src/main/assets'
rng=random.Random(4421)
rnd=rng.uniform
pick=rng.choice
stone,paint,steel,cloth,china,wood,glass,broth,ink,bulb=range(10)
iron=0x384351
black=0x161e29
tin=0x9eafae
teak=0xc3784b
red=0xba382c
blue=0x116476
ochre=0xeca22f
ivory=0xffe7bd
amber=(3.9,1.18,.22)
gold=(3.4,2.1,.86)
ice=(.18,2.36,3.95)
pink=(3.4,.18,.41)
mint=(.11,2.8,1.8)
up=(0,1,0)
east=(1,0,0)
south=(0,0,1)
meshes={}
lights=[]
walls=[]
covers=[]

def add(a,b):return (a[0]+b[0],a[1]+b[1],a[2]+b[2])
def sub(a,b):return (a[0]-b[0],a[1]-b[1],a[2]-b[2])
def mul(a,t):return (a[0]*t,a[1]*t,a[2]*t)
def cross(a,b):return (a[1]*b[2]-a[2]*b[1],a[2]*b[0]-a[0]*b[2],a[0]*b[1]-a[1]*b[0])
def dot(a,b):return a[0]*b[0]+a[1]*b[1]+a[2]*b[2]
def unit(a):return mul(a,1/max(.000001,sqrt(dot(a,a))))
def color(c):return tuple(((c>>i&255)/255.)**2.12 for i in (16,8,0)) if type(c)==int else c
def dim(c,k):return mul(color(c),k)

class Batch:
    def __init__(self,name,shader,motion,detail):
        self.name,self.shader,self.motion,self.detail=name,shader,motion,detail
        self.v,self.i=[],[]
    def vertex(self,p,n,c,t):
        self.v.append((*p,*n,*t,*color(c),1.))
    def connect(self,a,b,c,d,flip=False):
        self.i.extend((a,c,b,c,a,d) if flip else (a,b,c,c,d,a))
    def bake(self):
        v=np.array(self.v,dtype='<f4')
        ii=np.array(self.i,dtype='<u4')
        if self.shader=='Surface':
            p,n=v[:,:3],v[:,3:6]
            x,y,z=p.T
            light=np.outer(.62+.38*n[:,1]+.21*n[:,0], [.116,.203,.343])
            if self.motion=='fixed':
                # Bake bounce and nearby lamp illumination once per vertex.
                for (a,b,d),rgb,radius,power in lights:
                    if power<=0:continue
                    area=(abs(x-a)<radius)&(abs(y-b)<radius)&(abs(z-d)<radius)
                    if not area.any():continue
                    delta=np.array([a,b,d])-p[area]
                    dist=np.sqrt((delta**2).sum(axis=1)+.003)
                    incidence=(n[area]*delta).sum(axis=1)/dist
                    gain=(np.maximum(0.,1.-dist/radius)**2)*(.097+.66*np.maximum(0,incidence))
                    light[area]+=np.outer(power*gain,rgb)
                light*=np.minimum(1.,.55+np.maximum(0,y)*2)[:,None]
            else:light+=.27
            v[:,8:11]*=np.where((v[:,6]<7.5)[:,None], light, 1.)
        if not np.isfinite(v).all() or len(ii)%3 or ii.max()>=len(v):raise ValueError(self.name)
        lo,hi=v[:,:3].min(axis=0),v[:,:3].max(axis=0)
        data=struct.pack('<4sII6f',b'NH02',len(v),len(ii),*lo,*hi)+v.tobytes()+ii.tobytes()
        (OUT/(self.name+'.nh')).write_bytes(data)
        return f'{self.name} {self.shader} {self.motion} {self.detail}',len(v),len(ii)//3

def batch(name,shader='Surface',motion='fixed',detail=0):
    global m
    m=meshes.setdefault(name,Batch(name,shader,motion,detail))
def wall(x,z,w,d):
    walls.append((x-w/2,z-d/2,x+w/2,z+d/2))
def cover(x,z,w,d):
    covers.append((x-w/2,z-d/2,x+w/2,z+d/2))
def quad(a,b,c,d,col,kind=stone,N=None,uv=None,gain=None):
    plane=cross(sub(b,a),sub(d,a))
    n=N or unit(plane)
    k=len(m.v)
    for i,p in enumerate((a,b,c,d)):
        m.vertex(p,n,dim(col,gain[i]) if gain else col,uv[i] if uv else (kind,0))
    m.connect(k,k+1,k+2,k+3,dot(plane,n)<0)

def block(x,y,z,w,h,d,col,kind=stone,solid=False,top=None):
    if solid:wall(x,z,w,d)
    p=(x,y,z)
    axes=[mul(east,w/2),mul(up,h/2),mul(south,d/2)]
    for i in range(3):
        for side in [-1,1]:
            a=mul(axes[i],side)
            b=axes[(i+1)%3]
            c=axes[(i+2)%3]
            o=add(p,a)
            quad(sub(sub(o,b),c),sub(add(o,b),c),add(add(o,b),c),add(sub(o,b),c),col,kind,unit(a))
            if top is not None:
                # Retain the same vertex stream. Grade lit panes and darken recessed sills.
                for j in range(-4,0):
                    v=m.v[j]
                    if v[1]>y:m.v[j]=(*v[:8],*color(top),v[-1])

def beam(a,b,r,col,kind=steel,s=8,cap=True,end=None):
    axis=unit(sub(b,a))
    X=unit(cross(axis,up if abs(axis[1])<.85 else east))
    Z=cross(axis,X)
    k=len(m.v)
    for j in range(s):
        th=2*pi*j/s
        n=add(mul(X,cos(th)),mul(Z,sin(th)))
        m.vertex(add(a,mul(n,r)),n,col,(kind,0))
        m.vertex(add(b,mul(n,r)),n,end if end is not None else col,(kind,0))
    if cap:
        m.vertex(a,mul(axis,-1),col,(kind,0))
        m.vertex(b,axis,end if end is not None else col,(kind,0))
    for j in range(s):
        q=k+j*2
        f=k+(j+1)%s*2
        m.connect(q,f,f+1,q+1)
        if cap:m.i.extend([k+s*2,f,q,k+s*2+1,q+1,f+1])

def path(points,r,c,kind=steel,s=6):
    for a,b in zip(points,points[1:]):beam(a,b,r,c,kind,s,False)

def ring(x,y,z,profile,c,kind=steel,s=16,scale=1,gain=None,seal=False):
    # Cross section in (radius, height), traversed bottom to top on the outside.
    k=len(m.v)
    for i,(r,h) in enumerate(profile):
        a,b=profile[max(0,i-1)],profile[min(len(profile)-1,i+1)]
        for j in range(s):
            t=2*pi*j/s
            n=unit(((b[1]-a[1])*cos(t),a[0]-b[0],(b[1]-a[1])*sin(t)/scale))
            m.vertex((x+r*cos(t),y+h,z+r*sin(t)*scale),n,dim(c,gain[i]) if gain else c,(kind,0))
            if i:
                u=k+i*s+j
                v=k+i*s+(j+1)%s
                m.connect(u-s,u,v,v-s)
    if seal:
        top=len(m.v)-s
        for j in range(1,s-1):
            m.i.extend([k,k+j,k+j+1,top,top+j+1,top+j])

def plate(x,y,z,w,h,d,r,col,kind=steel,solid=False,worn=False,tray=None):
    # Rounded vertical corners plus a lip chamfer on both faces.
    if solid:wall(x,z,w,d)
    e=min(r*.37,h*.32)
    k=len(m.v)
    for j,(y0,dr,dy) in enumerate([(-h/2,-e,-1),(-h/2+e,0,0),(h/2-e,0,0),(h/2,-e,1)]):
        for i in range(16):
            a=i//4*pi*.5+i%4*pi/6
            u,v=cos(a),sin(a)
            px=x+(w/2-r)*(1 if i//4 in [0,3] else -1)+u*(r+dr)
            pz=z+(d/2-r)*(1 if i//4<2 else -1)+v*(r+dr)
            coat=col
            if worn:
                # Painted rims catch light on the high chamfer. Soot collects underneath.
                wear=.5+.5*sin(39*px+24*pz+17*y)
                coat=dim(col,(.39,.67,1.,.82)[j])
                if j==2:coat=add(coat,dim(tin,.037+.39*wear**5))
            py=y+y0
            if tray and j==0:py=tray[0]
            m.vertex((px,py,pz),unit((u,dy,v)),coat,(kind,0))
            q=k+j*16+i
            f=k+j*16+(i+1)%16
            if j:m.connect(q-16,q,f,f-16)
            if (j==0 or (j==3 and not tray)) and i in range(1,15):
                m.i.extend([k,q,f] if j==0 else [k+48,f,q])
    if tray:
        # The bevel keeps its curved normals. The lacquer surface is flat and
        # carries metric offsets from the bowl foot in a reserved timber UV range.
        _,cx,cz=tray
        start=len(m.v)
        for i in range(16):
            p=m.v[k+48+i][:3]
            m.vertex(p,up,col,(wood+p[0]-cx,2+p[2]-cz))
        for i in range(1,15):m.i.extend([start,start+i+1,start+i])

def lamp(x,y,z,rgb,r=4,power=1.6,halo=.7):
    lights.append(((x,y,z),rgb,r,power))
    if halo:
        old=m
        batch('bloom','Mist')
        for dx,dz in ((halo,0),(0,halo)):
            quad((x-dx,y-halo,z-dz),(x+dx,y-halo,z+dz),(x+dx,y+halo,z+dz),(x-dx,y+halo,z-dz),
                 mul(rgb,.105),uv=((0,0),(1,0),(1,1),(0,1)))
        batch(old.name)

def maps():
    noise=np.random.default_rng(571)
    g=np.zeros((512,512),np.float32)
    for freq,k in ((4,.045),(12,.053),(38,.063),(128,.068),(512,.089)):
        src=noise.normal(0,k,(freq,freq)).astype(np.float32)
        g+=np.asarray(Image.fromarray(np.tile(src,(3,3))).resize((1536,1536)))[512:1024,512:1024]
    def save(name,pixels):
        Image.fromarray(np.clip(pixels*255,0,255).astype('uint8')).save(OUT/(name+'.png'))
    save('grain',np.stack((np.roll(g,1,0)-g,np.roll(g,1,1)-g,g),axis=2)+.5)
    a=np.zeros((512,512,3),np.float32)+(.027,.054,.083)
    b=np.zeros((2048,1024,3),np.float32)
    yy,xx=np.mgrid[:512,:512]/16.
    x,z=xx-16,yy-23
    for (u,y,v),rgb,r,power in lights:
        if power:
            fall=np.maximum(0,1.-np.sqrt((x-u)**2+(z-v)**2)/r)**2
            a+=fall[:,:,None]*np.array(rgb)*(.051*power)
        i,j=int((u+48)*1024/96),int((v+58)*1024/96)
        rad=int(8+min(19,3*r))
        if not (rad<i<1024-rad and rad<j<1024-rad):continue
        dz,dx=np.mgrid[-rad:rad,-rad:rad]/rad
        attr=np.exp(-16*(dx*dx+dz*dz))+.14*np.exp(-4*(dx*dx+dz*dz))
        if y>5:j+=1024
        b[j-rad:j+rad,i-rad:i+rad]+=np.outer(attr,np.array(rgb)*.37).reshape(rad*2,rad*2,3)
    ao=np.ones_like(x)
    for x1,z1,x2,z2 in walls:
        dist=np.maximum(0.,np.maximum(x1-x,x-x2))**2+np.maximum(0.,np.maximum(z1-z,z-z2))**2
        ao=np.minimum(ao,.32+.68*np.minimum(1.,np.sqrt(dist)*2.4))
    save('occlusion',a*ao[:,:,None])
    save('shine',b)

def finish():
    maps()
    lines=[]
    for chunk in meshes.values():
        desc,v,t=chunk.bake()
        lines.append(desc)
        print(desc,v,t)
    (OUT/'city.txt').write_text('\n'.join(lines)+'\n')
    (OUT/'walls.txt').write_text(''.join(' '.join(f'{n:.4f}' for n in row)+'\n' for row in walls))
