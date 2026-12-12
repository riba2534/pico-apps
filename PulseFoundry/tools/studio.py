#!/usr/bin/env -S uv run python3
# /// script
# dependencies = ["numpy==2.5.5", "pillow==13.0.0"]
# ///
"""星港鼓房工坊。米制坐标，右手系。顶点中存线性光照，纹理中存表面细节。"""
import gzip
from math import cos, sin, tau, pi, exp
from pathlib import Path
import struct
import random
import numpy as np
from PIL import Image, ImageDraw, ImageFilter

assets = Path(__file__).resolve().parents[1] / "app/src/main/assets"
pads = [(-.444,-.321,-.449,.145,.115),(-.16,-.492,-.393,.151,.075),
        (0,-.374,-.698,.128,.25),(.173,-.49,-.402,.150,.06),(.423,-.276,-.636,.181,.17)]
tones = ["fcb657","50ebc7","ffa290","84bbff","ffdb77"]
tripod_angles=(.0,.4,-.46,.64,1.6)
chrome, rubber, brass, ivory = "bed6e4","252333","ffc36c","fff3d5"
rng = random.Random(250)
parts = {}
runway_lights = [(x,(-1.414 if abs(x)==2 else -1.435)+.068,-(5.15 if abs(x)==3 else 4.1)-i*.88)
                 for x in (-7,-3,-2,2,3,7) for i in range(19)]
center_lights = [(0,-1.398,-6.1-j*1.62-.571) for j in range(11)]


def atlas():
    rand = np.random.default_rng(570)
    y,x = np.mgrid[-512:512,-512:512].astype(float) / 512
    r = np.hypot(x,y)
    grain = lambda s: rand.normal(0,s,r.shape)
    def cloud(w,h):
        v=rand.normal(128,35,(h,w)).clip(0,255).astype('uint8')
        return (np.asarray(Image.fromarray(v).resize((1024,1024),Image.Resampling.BICUBIC),float)-128)/35

    # Powder coat with a worn oval, feathered graphite transfers and a darker collar.
    wear=np.exp(-((x-.052)**2*9+(y+.048)**2*14))
    skin=231+grain(7)+2.6*cloud(247,247)+1.8*cloud(35,35)
    skin-=wear*(20+5*cloud(42,51)+3*cloud(12,16))
    skin-=38*np.clip((r-.80)*5.9,0,1)**2
    hits=Image.new("L",(1024,1024))
    d=ImageDraw.Draw(hits)
    for i in range(525):
        a,b=rand.normal([533,488],[117,91])
        w,h=rand.uniform(4,17),rand.uniform(3,11)
        angle=int(rand.integers(0,360))
        rect=a-w,b-h,a+w,b+h
        if i%4==0:
            d.ellipse(rect,fill=int(rand.integers(4,18)))
        d.arc(rect,angle,angle+int(rand.integers(18,118)),int(rand.integers(14,54)),int(rand.integers(1,4)))
    skin-=np.asarray(hits.filter(ImageFilter.GaussianBlur(1.45)))

    # Broad, irregular turning bands. Keep even the fine grooves > 8 texels
    # apart and attenuate the bell. No two-dimensional repeating screen.
    rad=r+.00085*cloud(7,7)
    groove=219+3.7*cloud(16,17)+grain(3.4)+5*np.sin(rad*64)
    groove+=np.minimum(1,r*5)*(6*np.sin(rad*178+np.sin(rad*21))+4*np.sin(rad*333))
    for _ in range(940):
        i,j=rand.integers(0,990,2)
        a,b=np.arange(-17,17)/rand.uniform(6,11),np.arange(-17,17)/rand.uniform(6,11)
        groove[i:i+34,j:j+34]+=a[:,None]*rand.uniform(11,34)*np.exp(-a[:,None]**2-b**2)

    fibres=x+.017*cloud(6,4)+.035*np.sin(y*2.3+x*4)
    wood=217+grain(4)+8*cloud(65,7)+4*cloud(151,17)+6*np.sin(112*fibres)
    wood+=4*np.sin(fibres*353+np.sin(fibres*78+y)*3)
    weave=220+grain(6)+10*np.sin(x*147)*np.cos(y*130)+3*cloud(75,84)
    # Centre both radial materials at v=.5. Either texture origin then
    # samples the same material. The outer two bands are mirror copies.
    strip=np.hstack([wood[::2],weave[::2]])
    strip[:128,-128:]=255
    pix=np.vstack([strip,np.hstack([skin,groove]),strip[::-1]])
    Image.fromarray(pix.clip(0,255).astype('uint8')).convert('RGB').save(assets/"surfaces.png")


def part(name):
    global vertices, indices
    vertices,indices = parts[name] = ([],[])


def color(c,scale=1):
    v = bytes.fromhex(c) if isinstance(c,str) else c
    return tuple(min(255,max(1,n*scale)) for n in v)


def vertex(p,c,tex=4,u=.5,v=.5):
    if tex==4:
        a,b=.96875,.03125
    elif tex<=1:
        a,b=(tex+.016+.968*u)*.5,.258+.484*v
    else:
        a,b=(tex%2+.022+(.84 if tex==3 else .956)*u)*.5,.008+.234*v
    vertices.append((*p,a,b,*color(c)))
    return len(vertices)-1


def quad(a,b,c,d):
    indices.extend((a,b,c,c,d,a))


def box(p,s,c,tex=4):
    # Full extents. Each face keeps its own light level and edge shading.
    for axis in range(3):
        for side in (-1,1):
            for u,v in ((0,0),(1,0),(1,1),(0,1)):
                xyz = [2*u-1,2*v-1,side]
                xyz = xyz[axis+1:]+xyz[:axis+1]
                if axis==0:
                    xyz = [side,2*v-1,2*u-1]
                elif axis==1:
                    xyz = [2*u-1,side,2*v-1]
                q = tuple(x+y*d*.5 for x,y,d in zip(p,s,xyz))
                l = [.74,1.13,1][axis] if side>0 else [.52,.4,.79][axis]
                i = vertex(q,color(c,l*(1 if xyz[1]>0 else .78)),tex,u,v)
            quad(i-3,i-2,i-1,i)


def norm(a):
    return a/np.linalg.norm(a)


def reflection(t):
    return .22+.26*(1+sin(t*4))+.85*max(0,cos(7*t+.5))**8+.41*max(0,sin(t*2-1))**5


def lathe(p,profile,c=chrome,n=48,axis=(0,1,0),style="chrome",tex=4,radius=1,pads_turn=0):
    # Profile (height, radius, brightness). Axis also handles horizontal rods.
    up = norm(np.array(axis))
    right = norm(np.cross(up,[0,0,1] if abs(up[2])<.95 else [0,-1,0]))
    back = np.cross(right,up)
    base = len(vertices)
    for j,(h,r,l) in enumerate(profile):
        for k in range(n+1):
            t = tau*k/n
            ct,st = cos(t),sin(t)
            v = p+up*h+r*(ct*right+st*back)
            if style=="chrome":
                f = reflection(t)
            elif style=="lacquer":
                f = .57+.29*sin(2*t-.9)+.38*max(0,cos(5*t+.4))**8
            elif style=="gold":
                f = .76+.35*sin(t*2+.4)**8+.30*max(0,cos(5*t-.5))**6+.054*cos(t*8)
            elif style=="coat":
                f = .975+.025*sin(t+.8)*r/radius
                ct,st=cos(t+pads_turn),sin(t+pads_turn)
            else:
                f = .89+.11*sin(t+.8)
            uv = (.5+.5*ct*r/radius,.5+.5*st*r/radius) if tex<=1 else (k/n,j/(len(profile)-1))
            i = vertex(v,color(c,l*f),tex,*uv)
            if j and k:
                quad(i-n-2,i-n-1,i,i-1)
    assert len(vertices)==base+(n+1)*len(profile)


def rod(a,b,r,c=chrome,n=12,style=None,tex=4):
    d = np.subtract(b,a)
    l = np.linalg.norm(d)
    lathe(a,[(0,0,.4),(0,r,.8),(l,r,1),(l,0,1.25)],c,n,d,style or ("chrome" if c==chrome else "matte"),tex)


def ring(h,r,w,c,p=(0,0,0),n=80,style="matte"):
    lathe(p,[(h,r-w,1),(h,r,1),(h-.001,r,.45)],c,n,style=style)


def cable(points,r=.005):
    for a,b in zip(points,points[1:]):
        rod(a,b,r,"353245",8,"lacquer",3)


def footboard(x,y,z,kick=False):
    # Heel plate, hinge, grooved toe board, two posts and cam with a short pull chain.
    box((x,y+.004,z+.132),(.094,.01,.286),"201e29")
    box((x,y+.012,z+.245),(.087,.012,.056),"524e5a")
    rod((x-.048,y+.017,z+.214),(x+.048,y+.017,z+.214),.008)
    for side in (-1,1):
        a=x+side*.037
        rod((a,y+.012,z+.21),(a,y+.046,z+.026),.006)
        rod((a,y+.007,z),(a,y+.139,z),.008,"494254",8)
        rod((a,y+.123,z),(a,y+.145,z),.011)
    for i in range(13):
        h,d=y+.018+.00255*i,z+.203-.014*i
        box((x,h,d),(.072,.009,.013),"494654" if i%3 else "a08f78")
    rod((x-.054,y+.136,z),(x+.054,y+.136,z),.006)
    rod((x-.012,y+.136,z),(x+.012,y+.136,z),.023,rubber,16)
    for i in range(8):
        box((x,y+.058+.01*i,z+.024),(.013,.008,.01),"9f968e")
    if kick:
        rod((x,y+.136,z),(x,y+.246,z-.083),.004)
        rod((x,y+.246,z-.095),(x,y+.246,z-.063),.019,"e0c498",16,tex=3)


def kit():
    # Tripods with collars, braces and rubber ferrules.
    floor = -1.148
    for k,(x,y,z,r,pitch) in enumerate(pads):
        part("stand"+str(k))
        cym = k in (0,4)
        top = y if cym else y-.128
        rod((x,floor+.03,z),(x,top,z),.009)
        for h in (floor+.15,top-.21,top-.05):
            rod((x,h,z),(x,h+.027,z),.016,rubber)
            rod((x,h+.019,z),(x,h+.024,z),.017)
            rod((x,h+.01,z),(x+.028,h+.01,z),.004)
        for a in range(3):
            # Open the tripod toward the bass pedal rather than bracing across its tread.
            t = tau*a/3+tripod_angles[k]
            foot = (x+.165*cos(t),floor+.012,z+.165*sin(t))
            rod((x,floor+.23,z),foot,.007)
            rod((x,floor+.065,z),(x+.10*cos(t),floor+.1,z+.10*sin(t)),.004)
            lathe((foot[0],floor,foot[2]),[(-.002,.021,.43),(.004,.021,.57),
                  (.023,.017,1.05),(.026,0,1.2)],rubber,12,style="matte")
        if k==0:
            footboard(x,floor,z)
        if cym:
            rod((x,y-.05,z),(x,y+.03,z),.005)
        path = [(x+.021*cos(i*.9),top-.05-(top-floor-.06)*i/21,z+.021*sin(i*.9)) for i in range(22)]
        path += [(x+.12*sin(i*.48),floor+.017,z-i*.066) for i in range(15)]
        path += [(x+.1,-1.157,-1.63),(1.36*(-1 if x<0 else 1),-1.157,-1.54)]
        cable(path)
    # Horizontal bass shell behind the toms.
    part("rack")
    footboard(.091,floor,-.727,True)
    p=(0,-.93,-.99)
    lathe(p,[(-.17,0,1),(-.17,.226,.9),(.17,.226,1),(.17,0,.5)],"165867",72,(0,0,1),"lacquer",2)
    for b in (-.17,.17):
        lathe(p,[(b-.009,.231,.7),(b+.009,.231,1),(b+.01,.214,.9)],chrome,72,(0,0,1))
    for a in range(10):
        x,y=.232*cos(a*tau/10),-.93+.232*sin(a*tau/10)
        rod((x,y,-1.16),(x,y,-.82),.005)
    for k,(x,y,z,r,pitch) in enumerate(pads):
        part("body"+str(k))
        if k in (0,4):
            lathe((0,0,0),[(.025,.021,.4),(.041,.02,1),(.042,0,1.2)],rubber,40,tex=3,style="matte")
            lathe((0,0,0),[(.041,.015,.6),(.045,.015,1.2),(.046,.006,.8),(.058,.006,1),(.06,0,1.1)],chrome,32)
            for f in [-1,1]:
                rod((0,.052,0),(.018*f,.06,0),.004)
            if k==0:
                lathe((0,0,0),[(-.02,.012,.5),(-.013,r,.85),(-.016,r,.5),(-.04,0,.45)],brass,80,style="gold",tex=1,radius=r)
            part("face"+str(k))
            lathe((0,0,0),[(.031,0,.2),(.03,.02,.6),(.028,.03,1.25),(.02,.045,.8),
                  (.012,.057,.72),(.01,.065,1.15),(.004,.10,.88),(.0,r-.005,1.07),
                  (-.001,r,1.27),(-.003,r,.5),(-.005,r-.014,.56),(.012,.04,.51),
                  (.02,0,.33)],brass,128,style="gold",tex=1,radius=r)
            for d in (.068,.07,r-.014,r-.015):
                h = .0105-(d-.065)*.17 if d<.08 else .0016
                ring(h,d,.0008,"b88947",n=128,style="gold")
        else:
            depth = [.0,.139,.18,.205][k]
            lathe((0,0,0),[(-depth,0,.55),(-depth,r,.6),(-depth+.012,r,.93),
                  (-depth*.5,r,1.3),(-.016,r,.9),(-.01,r,.55)],
                  ["","148886","d95533","236ba2"][k],96,style="lacquer",tex=2)
            for h in (-depth,-.008):
                lathe((0,0,0),[(h-.005,r-.004,.45),(h-.004,r+.006,.88),(h,r+.009,1.4),
                      (h+.003,r+.006,.59),(h+.012,r+.005,1.14),(h+.014,r+.003,1.45),
                      (h+.014,r,.92),(h+.011,r-.001,.55),(h-.004,r-.002,.45)],chrome,96)
            ring(-.019,r+.002,.003,tones[k])
            for a in range(10):
                t = a*tau/10
                dx,dz=(r+.011)*cos(t),(r+.011)*sin(t)
                lathe((dx,0,dz),[(-depth,.004,1),(-.095,.004,.9),(-.09,.01,1.05),
                      (-.048,.01,.8),(-.045,.006,1.15),(-.04,.004,.74),(-.008,.004,.9),
                      (-.007,.012,.5),(.0,.011,1.2),(.002,.007,.78),(.007,.006,1.05),(.008,0,1.22)],chrome,12)
                rod((dx,.008,dz),(dx,.010,dz),.003,rubber,6)
            part("face"+str(k))
            lathe((0,0,0),[(0,0,1.08),(0,r*.6,1.06),(0,r*.88,1),(.0001,r,.72)],ivory,96,
                  style="coat",tex=0,radius=r,pads_turn=k*2.4)
            ring(.0004,r-.007,.00085,"afa18b",n=96)
            ring(.0006,r-.010,.00045,"b7ac96",n=96)
            # Printed flight chevron and registration stripes
            for offset in [-1,1]:
                rod((0,.0006,-r*.80),(.016*offset,.0006,-r*.72),.0016,"354655",6)
                rod((0,.0006,-r*.75),(.009*offset,.0006,-r*.705),.0009,"354655",6)
        part("beacon"+str(k))
        ring(.006,r+.018,.005,tones[k])
        for j in (-1,1):
            rod((0,.006,r+.019),(.014*j,.006,r+.031),.0028,tones[k],8)
        part("cue"+str(k))
        ring(-.0018,.05,.018,"2b2030",n=32)
        ring(0,.047,.009,tones[k],n=32)
        ring(.0005,.036,.002,ivory,n=32)
        for j in (-1,1):
            rod((0,0,.018),(.018*j,.0,-.005),.003,tones[k],8)
    for k in range(2):
        part("stick"+str(k))
        lathe((0,0,0),[(-.105,0,.6),(-.104,.006,.8),(-.100,.009,1),(.06,.009,1.1),(.185,.0085,1.15),
              (.249,.005,1),(.262,.004,.97),(.268,.008,1.18),(.277,.009,1.12),(.284,.006,1),(.286,0,.96)],
              "ffca87",24,(0,0,-1),"lacquer",2)
        for j in range(14):
            a = -.087+.009*j
            rod((0,0,-a),(0,0,-a-.0085),.0097,["27514c","304267"][k],16,"lacquer",3)
        for j in (-.09,.04,.043,.20):
            rod((0,0,-j),(0,0,-j-.002),.0098,tones[1+k*2],18)
        for j in range(43):
            a = rng.uniform(.15,.236)
            t = rng.random()*tau
            e = .0086-.0035*max(0,(a-.185)/.064)
            rod((e*cos(t),e*sin(t),-a),(e*cos(t+.48),e*sin(t+.48),-a-.002),.00045,"9b5a36",5)


def face(q,c):
    """Four shaded corners, shared with the containing mesh batch."""
    base=len(vertices)
    for p,light in zip(q,c if isinstance(c,list) else [c]*4):
        vertex(p,light)
    quad(base,base+1,base+2,base+3)


def pool(x,y,z,rx,rz,core,rim,n=12):
    # Opaque radial interpolation directly into the colour of the receiving surface.
    center=vertex((x,y,z),core)
    for j in range(n+1):
        a=j*tau/n
        v=vertex((x+rx*cos(a),y,z+rz*sin(a)),rim)
        if j:
            indices.extend((center,v-1,v))


def parquet():
    grain=random.Random(297)
    top=-1.1735
    box((0,top-.025,0),(6.15,.037,6.51),"301921")
    def light(x,z):
        # Warm edge strips, cool sill spill and baked occlusion at each weighted base.
        dx=abs(x)-1.36
        stand=exp(-((dx/.36)**2+((z+1.48)/.43)**2))
        wall=max(0,abs(x)-2.23)
        return (1-.52*stand-.46*wall**2-.40*exp(-((z+2.94)/.12)**2)
                +.13*exp(-((z+2.66)/.27)**2)+.18*exp(-((abs(x)-2.46)/.21)**2))
    for i in range(34):
        x=(i-16.5)*.18
        front=-3.25
        end=front+grain.uniform(.38,1.24)
        while front<3.25:
            end=min(end,3.25)
            c=color(grain.choice(["a06145","98573c","9b5d40","99573b"]),grain.uniform(.9,1.1))
            l,r,a,b=x-.089,x+.089,front+.0009,end-.0009
            offset=grain.random()*.21
            count=max(1,round((b-a)/.24))
            for j in range(count+1):
                z=a+(b-a)*j/count
                for u,g in [(0,.76),(.028,1.05),(.96,1), (1,.78)]:
                    xx=l+(r-l)*u
                    k=vertex((xx,top,z),color(c,light(xx,z)*g),2,offset+.78*u,j/count)
                    if j and u:quad(k-5,k-4,k,k-1)
            # Half-millimetre glints at the end grain.
            for z,sign,amount in [(a,1,1.08),(b,-1,.67)]:
                face([(l,top,z),(r,top,z),(r,top+.00045,z+.0025*sign),
                      (l,top+.00045,z+.0025*sign)],color(c,amount*light(x,z)))
            front=end
            end+=grain.uniform(1.05,1.85)


def monitor(x):
    # Decoupling feet and supported, vented half-rack. The post runs behind it.
    for dx in (-.154,.154):
        for dz in (-.135,.135):
            box((x+dx,-1.154,-1.53+dz),(.058,.04,.05),"171627")
    box((x,-1.12,-1.53),(.411,.033,.406),"282736")
    box((x,-1.104,-1.53),(.40,.005,.39),"596077")
    rod((x,-1.104,-1.65),(x,-.312,-1.65),.034,"43455b",16,"chrome")
    for h in (-1.10,-.657,-.402):
        rod((x,h,-1.65),(x,h+.025,-1.65),.048,rubber,16)
        rod((x,h+.022,-1.65),(x,h+.026,-1.65),.049,chrome,16)
    box((x,-.324,-1.54),(.376,.025,.356),"151b28")
    box((x,-.978,-1.405),(.475,.023,.415),"3e3949")
    box((x,-1.04,-1.461),(.383,.136,.25),"1e1d2d")
    for j in range(8):
        box((x-.148+.042*j,-1.039,-1.331),(.018,.079,.012),"111023")
    box((x,-.858,-1.406),(.446,.20,.358),"262637",2)
    for j in range(12):
        box((x,-.757,-1.553+j*.019),(.307,.003,.009),"101422")
    for dx in (-.211,.211):
        box((x+dx,-.862,-1.401),(.019,.202,.365),"54556b")
        box((x+dx,-.86,-1.21),(.024,.204,.018),"6c6570")
        for h in (-.783,-.937):
            rod((x+dx,h,-1.204),(x+dx,h,-1.198),.006,rubber,8)
    box((x,-.858,-1.219),(.402,.198,.019),"424257")
    box((x,-.857,-1.208),(.393,.189,.004),"24283a")
    for dx in (-.085,.085):
        u=x+dx
        box((u,-.806,-1.204),(.138,.072,.009),"111526")
        box((u,-.806,-1.198),(.126,.058,.005),"e7994c")
        box((u,-.803,-1.194),(.117,.046,.004),"ffdc96")
        for j in range(-4,5):
            t=j*.206
            xx=u+.058*sin(t)
            box((xx,-.850+.059*cos(t),-1.191),(.003,.006,.003),"8c4528" if j>2 else "553f33")
        rod((u,-.825,-1.19),(u+dx*.28,-.791,-1.19),.0017,"451b1f",5)
    for j in range(7):
        u=x+(j-3)*.053
        r=.021 if j in (0,6) else .014
        lathe((u,-.898,-1.206),[(0,r*1.16,.45),(.005,r,.55),(.022,r,1),
              (.024,r*.82,1.12),(.024,0,.78)],chrome,12,(0,0,1))
        angle=sin(3.77*j)*1.6
        rod((u,-.898,-1.181),(u+r*.81*sin(angle),-.898+r*.81*cos(angle),-1.181),.0018,rubber,5)
        box((u,-.855,-1.204),(.008,.005,.007),"66ffcd" if j<5 else "fa9449")
    for j in range(2):
        h=-.725+j*.142
        cable([(x+.07,-.826,-1.591),(x+.21,h-.15,-1.637),(x+.22,h,-1.744),
               (x+.081,-.314,-1.735)],.006)

    box((x,0,-1.54),(.39,.62,.35),"373340",2)
    box((x,0,-1.36),(.382,.613,.018),"191b2a")
    box((x,0,-1.35),(.371,.599,.014),"303042",3)
    for side in (-1,1):
        box((x+side*.191,0,-1.536),(.009,.617,.34),"433b47",2)
        for h in (-.279,.278):
            rod((x+side*.167,h,-1.345),(x+side*.167,h,-1.339),.005,chrome,8)
    for y,r in [(-.069,.147),(.174,.063)]:
        p=(x,y,-1.34)
        axis=(0,0,1)
        lathe(p,[(0,r*1.09,.51),(.008,r*1.07,1),(.009,r*.96,1)],"59586c",40,axis,"chrome")
        lathe(p,[(.009,r*.975,.81),(.012,r*.92,1),(.013,r*.87,.68)],brass,48,axis,"gold")
        lathe(p,[(.012,.89*r,.48),(.022,.82*r,1),(.012,.74*r,.38),(.008,.71*r,.62)],
              "424155",48,axis,"matte")
        lathe(p,[(.008,.72*r,1.18),(.004,.33*r,.67),(.013,.29*r,.39),(.021,.21*r,.66),
              (.023,0,.8)],"524e64",48,axis,"matte",3)
        for j in range(8):
            a=tau*j/8+pi/8
            u,v=x+1.012*r*cos(a),y+1.012*r*sin(a)
            rod((u,v,-1.332),(u,v,-1.328),min(.004,r*.035),"181828",6)
    box((x,-.263,-1.342),(.222,.037,.008),"50546c")
    box((x,-.262,-1.336),(.215,.031,.008),"0f1122")
    box((x+.14,-.263,-1.337),(.024,.009,.014),"73ffd7")


def airliner(x,y,z,yaw,scale=1,parked=True):
    # Build along local +Z. The distant apron is a single forced-perspective set.
    start=len(vertices)
    axis=(0,0,1)
    hull=[(-1.56,.009,.62),(-1.44,.052,.85),(-.94,.142,.95),(-.73,.165,1),
          (.82,.165,1),(.982,.16,1),(1.115,.137,.99),(1.22,.096,.98),
          (1.285,.051,.9),(1.303,0,.82)]
    tint="2f7c8e" if x>0 else "a84c36"
    n=24 if parked else 12
    for j,(d,r,f) in enumerate(hull):
        for k in range(n+1):
            t=k*tau/n
            u,v=r*cos(t),r*sin(t)
            v+=max(0,-d-.94)*.107-max(0,d-1.04)*.164
            paint="a6c1d8" if v>-.085 else "647b9a"
            light=.66+.34*(.5+.5*sin(t))+.18*max(0,cos(t-.79))**7
            if d>1.2:light+=.18
            i=vertex((u,v,d),color(paint,light*f))
            if j*k:quad(i-n-2,i-n-1,i,i-1)
    for sign in (-1,1):
        # Segmented, sloping flight deck glazing. Leave a painted centre post.
        for a,b in [(.038,.51),(.57,.92),(.99,1.34)]:
            def glass(t,station):
                d=[1.047,1.115,1.203][station]-.088*t*t
                # Sample the actual turned nose before offsetting the panes.
                _,r,_=hull[4]
                for (s,lo,_),(e,hi,_) in zip(hull[4:],hull[5:]):
                    if s<=d<=e:r=lo+(hi-lo)*(d-s)/(e-s)
                r+=.008
                return (sign*r*sin(t),r*cos(t)-max(0,d-1.04)*.164,d)
            for k in range(2):
                face([glass(a,k),glass(b,k),glass(b,k+1),glass(a,k+1)],
                     ["294763","33557c","0f1931","12253c"] if not k
                     else ["12253c","0f1931","151e38","17283f"])
        # Window belt, doorway, painted lower cheatline.
        face([(.165*sign,-.015,-.87),(.165*sign,-.015,.91),
              (.147*sign,-.084,.91),(.147*sign,-.084,-.87)],tint)
        for k in range(13):
            d=.727-k*.123
            u=.165*sign
            face([(u,.021,d),(u,.021,d+.054),(u,.064,d+.054),(u,.064,d)],
                 ["ffe6a3","e4ae6e","9f795b","ce9952"] if k%5 else "29405c")
        box((sign*.159,.016,.89),(.016,.182,.09),"7e93a9")
        box((sign*.163,.016,.89),(.016,.168,.077),"abc2d9")
        # Swept, tapered wing with dihedral, light leading edge and a winglet.
        a=(.105*sign,-.032,.312)
        b=(1.44*sign,.061,-.337)
        c=(1.44*sign,.062,-.473)
        d=(.12*sign,-.038,-.338)
        face([a,b,c,d],["4d6080","cad7e2","8395b2","667796"])
        drop=lambda p,h:(p[0],p[1]-h,p[2])
        face([a,drop(a,.053),drop(b,.019),b],["a8bdd4","465579","65779e","d8e2ec"])
        face([drop(a,.053),drop(b,.019),c,d],"4b5873")
        face([b,(1.48*sign,.199,-.391),(1.48*sign,.197,-.49),c],tint)
        face([(.06*sign,.068,-1),(sign*.523,.126,-1.271),
              (sign*.523,.127,-1.362),(.04*sign,.08,-1.325)],"8695b3")
        box((1.437*sign,.07,-.33),(.039,.033,.034),"ff6451" if sign<0 else "7cf5ce")
        # Pylon, stepped nacelle lip, recessed front fan and dark exhaust.
        u=.531*sign
        box((u,-.063,.025),(.069,.142,.241),"5e7695")
        lathe((u,-.146,.173),[(-.219,0,.28),(-.216,.077,.43),(-.149,.089,.57),
              (-.103,.112,.86),(.138,.125,1.15),(.161,.115,1.22),
              (.165,.098,.94),(.138,.093,.17),(.108,0,.1)],"95aec8",16,axis,"matte")
        if parked:
            for k in range(10):
                t=tau*k/10
                def blade(r,phase):
                    return (u+r*cos(t+phase),-.146+r*sin(t+phase),.313)
                face([blade(.018,0),blade(.088,.37),blade(.088,.57),blade(.018,.52)],"33445c")
            rod((u,-.146,.311),(u,-.146,.343),.017,"92a6be",8)
    # Vertical tail, rudder stripe and anti-collision beacon.
    for sign in (-1,1):
        u=.009*sign
        face([(u,.11,-.91),(u,.627,-1.352),(u,.627,-1.56),(u,.08,-1.475)],
             [tint,"fd9551",tint,tint])
        face([(u*1.1,.257,-1.08),(u*1.1,.521,-1.294),(u*1.1,.49,-1.374),(u*1.1,.251,-1.15)],"ffc580")
    face([(-.009,.11,-.91),(.009,.11,-.91),(.009,.627,-1.352),(-.009,.627,-1.352)],"e69662")
    box((0,.169,.12),(.035,.029,.029),"ff6154")
    if parked:
        for tx,d in [(0,.934),(-.333,-.173),(.333,-.173)]:
            radius=.061 if tx==0 else .079
            strut=-.421+radius
            rod((tx,-.078,d),(tx,strut,d),.014,chrome,6)
            rod((tx,-.118,d-.146),(tx,strut+.022,d),.009,"606d83",6)
            for delta in (-.031,.031):
                p=(tx+delta,strut,d)
                lathe(p,[(-.028,0,.62),(-.028,radius,.82),(.028,radius,1),(.028,0,.78)],
                      "090d1a",10,(1,0,0),"matte")
                rod((p[0]-.03,strut,d),(p[0]+.03,strut,d),radius*.49,"9da8b8",8)
            pool(tx,-.419,d,.116,.097,"070f20","10192d")
        pool(0,-.42,-.05,1.52,.49,"090f20","1b2c49",20)
        pool(0,-.421,-.08,.563,1.65,"091224","1b2c49",20)
    for j in range(start,len(vertices)):
        u,v,d,*attrs=vertices[j]
        vertices[j]=(x+scale*(u*cos(yaw)+d*sin(yaw)),y+scale*v,
                     z+scale*(d*cos(yaw)-u*sin(yaw)),*attrs)


def apron():
    ground = -1.435

    def marking(points, c, w=.027, h=.011):
        for (x,z),(u,v) in zip(points,points[1:]):
            a,b=norm(np.array([v-z,x-u]))*w
            y=ground+h
            i=vertex((x-a,y,z-b),c)
            vertex((x+a,y,z+b),c)
            vertex((u+a,y,v+b),c)
            vertex((u-a,y,v-b),c)
            quad(i,i+1,i+2,i+3)

    # Low-contrast ground markings leave the instrument cues in the foreground.
    for side in (-1,1):
        marking([(side*2.09,-3.7),(side*2.09,-24)],"667389",.035,.037)
        for i in range(6):
            x=(2.28+i*1.33)*side
            marking([(x,-3.8),(x,-20)],"222d43",.016)
        for i in range(11):
            z=-3.89-i*1.39
            marking([(2.29*side,z),(10.8*side,z)],"253349",.018)
        marking([(side*3.41,-17),(side*3.41,-7),(side*3.6,-6.2),
                 (side*4,-5.94),(side*4.9,-5.64),(side*8.22,-5.64)],"be8654",.045,.019)
        for i in range(7):
            x=side*(2.5+.25*i)
            marking([(x,-9.67),(x,-9.32)],"9a6947",.058,.022)
        # Hangars with a recessed glazed facade, open bays and apron lighting.
        for i,(cx,z,w,h) in enumerate([(8.2,-7.9,3.6,1.4),(6.92,-12.4,4.6,1.74),(10,-16.3,5,2.5)]):
            x=side*cx
            box((x,ground+h*.5,z-.74),(w,h,1.6),"374260")
            box((x,ground+h,z-.67),(w+.16,.096,1.76),"627498")
            box((x,ground+h*.41,z+.089),(w-.2,h*.78,.032),"1c2036")
            box((x,ground+h*.86,z+.112),(w-.21,h*.108,.026),"96735d" if i==1 else "517195")
            for k in range(7):
                u=x+(k-3)*(w-.18)/6
                box((u,ground+h*.48,z+.13),(.073,h*.97,.18),"445068")
                if k%2==1:
                    box((u,ground+h*.94,z+.19),(.15,.045,.064),"e4c08b")
                    pool(u,ground+.003,z+.68,.72,.526,"946652","1b2c49")
                if k==6:continue
                for row in range(5):
                    bottom=ground+h*(.076+row*.131)
                    right=u+(w-.18)/6-.045
                    f=("654b40" if k in (1,4) else "304563") if row==4 else "253553"
                    face([(u+.045,bottom,z+.112),(right,bottom,z+.112),
                          (right,bottom+h*.117,z+.112),(u+.045,bottom+h*.117,z+.112)],
                         [f,f,color(f,1.31),color(f,1.31)])
                if k in (1,4):
                    for j in range(3):
                        xx=u+.112+j*.143
                        box((xx,ground+.107,z+.285),(.051,.212,.055),"bd884b")
            for k in range(3):
                marking([(x-.39,z+.16+k*.088),(x+.39,z+.16+k*.088)],"ad8957")

        # Stand lead-in, wheel stops, festoon lights and a warm landing pool.
        x=side*(4.04 if side>0 else 4.25)
        z=-9.16 if side>0 else -8.1
        yaw=.39 if side>0 else 1.22
        px,pz=x+1.26*sin(yaw),z+1.26*cos(yaw)
        marking([(px,pz),(px+.2,pz+.52),(px+.51,pz+.84),(px+side*1.22,pz+.84)],"da9950",.018,.021)
        marking([(px-.32,pz+.19),(px+.32,pz+.19)],"bf7e41",.021,.024)
        airliner(x,ground+.429,z,yaw)
        for k in range(3):
            u,z0=side*(3.88+.41*k),-12.8
            box((u,ground+.39,z0),(.047,.78,.06),"49536d")
            box((u,ground+.788,z0),(.108,.076,.1),"c86b56")


def runway():
    # Smooth baked apron lighting. The runway stays one opaque surface.
    rng=random.Random(198)
    for j in range(26):
        z=-3.5-j*.84
        for k in range(25):
            x=(k-12)*.18333
            wash=.27*exp(-((x+.71)/.89)**2)+.11*sin(z*2.3+x)
            wear=.20*exp(-((abs(x)-.39)/.17)**2)
            light=1+wash-wear+.16*cos(3.7*x+1.2)+rng.uniform(-.055,.055)
            dusk=(1+sin((z+13)*.17))*.5
            c=(37*light+7*dusk,54*light+4*dusk,79*light)
            i=vertex((x,-1.414,z),c)
            if j*k:quad(i-26,i-25,i,i-1)
    for i in range(12):
        z=-5.2-i*1.54
        face([(-2.18,-1.413,z),(2.18,-1.413,z),(2.18,-1.413,z-.013),
              (-2.18,-1.413,z-.013)],"21304a")
    for side in (-1,1):
        for i in range(22):
            z=rng.uniform(-15.6,-7.2)
            x=side*rng.uniform(.242,.64)
            w=rng.uniform(.008,.023)
            face([(x,-1.412,z),(x+w,-1.412,z),(x+w,-1.412,z-.824),
                  (x,-1.412,z-.824)],["273751","283750","213049","213048"])
        for j in range(6):
            # Slightly worn, inset threshold keys.
            x=side*(.42+.23*j)
            face([(x-.065,-1.401,-5.635),(x+.065,-1.401,-5.635),
                  (x+.065,-1.401,-7.265),(x-.065,-1.401,-7.265)],
                 ["a5999b","8e838e","736e84","978c98"])
        for j in range(4):
            z=-9.8-j*3.21
            x=side*1.29
            face([(x-.097,-1.405,z),(x+.097,-1.405,z),(x+.097,-1.405,z-1),
                  (x-.097,-1.405,z-1)],["72798d","6c7288","515975","545d7a"])
    for j in range(11):
        z=-6.1-j*1.62
        face([(-.043,-1.403,z+.39),(.043,-1.403,z+.39),(.043,-1.403,z-.39),
              (-.043,-1.403,z-.39)],["a5a0a7","9395a7","727b91","9696ab"])
        pool(0,-1.402,z-.571,.083,.187,"5e7590","263651",8)
        box(center_lights[j],(.033,.013,.039),"92c6e4")


def room():
    part("terminal")
    # Gradient sky and distant apron. Thin mullions leave the panes open to the view.
    for i,(a,b) in enumerate(zip([-9,-1,0,1,4,10,32],[-1,0,1,4,10,32,65])):
        shades = ["142036","553650","c17265","714e7a","203464","0b1431","060819","07091b"]
        for h,idx in [(a,i),(b,i+1)]:
            for x in (-60,60):
                vertex((x,h,-42),shades[idx])
        n = len(vertices)
        quad(n-4,n-3,n-1,n-2)
    box((0,-1.45,-20),(100,.03,40),"182741")
    runway()
    apron()
    for _ in range(390):
        x,y = rng.uniform(-39,39),rng.uniform(2,30)
        r = rng.uniform(.008,.041)
        face([(x-r*.5,y,-40),(x,y+r*.62,-40),(x+r*.5,y,-40),
              (x,y-r*.62,-40)],color("accfff",rng.uniform(.35,1)))
    lathe((11.92,5,-34),[(0,0,1),(.02,1.42,1),(.02,1.56,.8)],"ffecc4",64,(0,0,1),"matte")
    for k in range(62):
        x,z=rng.uniform(-24,24),rng.uniform(-37,-18)
        h=rng.uniform(.8,3.2)
        if abs(x)<2.98 and z>-26:
            z-=10
        box((x,h/2-1.422,z),(1.3,h+.044,.8),"1b263f")
        for j in range(6):
            u,v=x+rng.uniform(-.56,.56),-1.4+rng.uniform(.2,h)
            face([(u-.06,v,z+.407),(u+.06,v,z+.407),(u+.06,v+.06,z+.407),
                  (u-.06,v+.06,z+.407)],rng.choice(["e8a975","779dde","595d89"]))
    for x,y,z in runway_lights:
        edge=abs(x)==2
        blue=abs(x)==3
        hue="87dfff" if blue else "ffca7d"
        base=-1.414 if edge else -1.435
        c="23314e" if edge else "1b2c49"
        pool(x,base+.002,z,.142,.318,"446a88" if blue else "926552",c,10)
        box((x,base+.014,z),(.075,.026,.074),"273142")
        box((x,base+.042,z),(.029,.041,.029),"56657c")
        box((x,y,z),(.044,.024,.044),hue)
        # Narrow reflections away from the lamp housings, no additive plane.
        if edge:
            face([(x-.011,base+.003,z+.053),(x+.011,base+.003,z+.053),
                  (x+.005,base+.003,z+.282),(x-.005,base+.003,z+.282)],
                 ["be8662","ad7956",c,c])
    # Tower with glazed lantern, mast and obstruction lights.
    p=(-5,-1.4,-16)
    lathe(p,[(0,.48,.55),(3.8,.32,.8),(4.25,1.06,.55),(4.34,1.1,1),(4.8,1.25,.8),
             (4.91,1.28,.65),(5,0,.87)],"454167",12,style="lacquer")
    for h,r,c in [(4.33,1.12,"ffab70"),(4.52,1.2,"7cc8ed"),(4.82,1.3,"ffd288")]:
        lathe(p,[(h,r,.8),(h+.078,r,1)],c,12,style="matte")
    rod((-5,3.56,-16),(-5,4.69,-16),.04,rubber)
    box((-5,4.67,-16),(.11,.11,.11),"ff654a")
    part("flight")
    airliner(0,0,0,pi/2,.545,False)
    for k,(u,v,d,*attrs) in enumerate(vertices):
        vertices[k]=(u,v+u*.102,d,*attrs)
    part("room")
    parquet()
    box((0,-1.166,-.37),(2.84,.013,2.28),"8a4642",3)
    box((0,-1.158,-.37),(2.75,.006,2.18),"d39a64",3)
    box((0,-1.153,-.37),(2.71,.006,2.14),"38273a",3)
    for j in range(65):
        for sign in [-1,1]:
            box((-1.29+j*.04,-1.149,-.37+sign*1.04),(.02,.001,.024),"b15a40")
    panes = [-3,-1.58,.69,1.86,3]
    for x in panes:
        box((x,.40,-3),(.057,3.16,.09),"292b38")
        box((x+.022,.40,-2.95),(.006,3.16,.007),"ac7460")
    for h in [-1.08,1.81]:
        box((0,h,-3),(6,.15,.14),"363447")
        for sign in (-1,1):
            box((sign*1.71,h,-2.927),(2.48,.022,.02),"ffbb72")
    box((0,1.98,0),(6.2,.16,6.3),"352535")
    for j in range(13):
        box((0,1.824,-2.83+j*.467),(5.84,.16,.097),"6f4232",2)
    for side in [-1,1]:
        box((3*side,.4,0),(.14,3.3,6.2),"291c2a")
        for i in range(50):
            z=i*.116-2.89
            for j in range(5):
                depth=.08+.18*(.5+.5*sin(i*.9+j*.6))
                l=.56+.45*exp(-((j-2)**2)*.4)+.26*sin(i*.32+j)
                box(((2.931-depth/2)*side,-.856+j*.62,z),(depth,.606,.107),color("d87c46",l),2)
        for h in [-.96,1.59]:
            box((2.65*side,h,.04),(.041,.029,5.93),"ffc982")
        monitor(side*1.36)
    box((0,.4,3),(6.2,3.3,.18),"734233",2)
    for i in range(37):
        box((-2.74+i*.15,.4,2.85),(.11,2.89,.14),color("bf6e3b",.72+.3*sin(.76*i)),2)
    for x in [-1.49,0,1.49]:
        box((x,.38,2.72),(1.14,2.18,.24),"302838",3)
        for i in range(17):
            box((x-.48+.06*i,.46,2.58),(.024,.15+.69*sin(i*.51+x)**2,.01),"d88a55")
    box((0,-.936,2.14),(3.6,.466,.7),"4a2633",3)
    box((0,-.691,2.14),(3.52,.035,.684),"301f2c",3)
    box((0,-.533,2.51),(3.5,.435,.109),"512535",3)
    for x in [-1.16,0,1.16]:
        box((x,-.605,2.126),(1.14,.14,.72),"864333",3)
        box((x,-.299,2.41),(1.13,.46,.14),"713434",3)
        for y,z in [(-.549,1.764),(-.658,1.764),(-.086,2.338),(-.511,2.338)]:
            rod((x-.56,y,z),(x+.56,y,z),.005,"b86746",8)
        for d in [-1,1]:
            rod((x+.55*d,-.51,2.338),(x+.55*d,-.085,2.338),.005,"b86746",8)
            for h in [-.21,-.387]:
                rod((x+.24*d,h,2.342),(x+.24*d,h,2.327),.018,"522432",10)
    # Single translucent pass over the window, with raking light from the ceiling strips.
    part("glass")
    for x,right in zip(panes,panes[1:]):
        width=right-x-.056
        for u,v in [(0,0),(1,0),(1,1),(0,1)]:
            i=vertex((x+.028+width*u,-1.02+2.76*v,-2.994),"85bcf1")
        quad(i-3,i-2,i-1,i)
        for dx,width in [(.08,.087),(.205,.015),(.54,.032)]:
            for u,v in [(0,0),(1,0),(1,1),(0,1)]:
                i=vertex((x+dx+u*width+v*.39,-1.02+2.76*v,-2.991),"d6edff")
            quad(i-3,i-2,i-1,i)
    part("shadow")
    for j in range(29):
        for k in range(45):
            x,z = (k-22)*.04,(j-15)*.04-.5
            fall = max(.75*exp(-((x-u)**2+(z-v)**2)/.042) for u,_,v,_,_ in pads)
            i = vertex((x,-1.147,z),color("ffffff",fall))
            if j and k:
                quad(i-46,i-45,i,i-1)
    for k,(x,_,z,_,_) in enumerate(pads):
        for a in range(3):
            t=tau*a/3+tripod_angles[k]
            pool(x+.165*cos(t),-1.148,z+.165*sin(t),.055,.048,"e8e8e8","010101")
    pool(.091,-1.148,-.59,.087,.222,"efefef","010101")
    pool(-.444,-1.148,-.31,.083,.221,"efefef","010101")


def bake():
    atlas()
    room()
    kit()
    binary = bytearray(b"PF02")
    for pad in pads:
        binary += struct.pack("<5f",*pad)
    binary += struct.pack("<i",len(parts))
    for name,(points,idx) in parts.items():
        v = np.array(points)
        out = np.ones((len(v),12),dtype="<f4")
        out[:,:3] = v[:,:3]
        out[:,3:6] = [0,1,0]  # Unlit material, baked colors.
        out[:,6:8] = v[:,3:5]
        out[:,8:11] = (v[:,5:]/255)**2.2
        if name=="shadow":
            out[:,11] = .79*v[:,5]/255
            out[:,8:11] = [.002,.001,.006]
        if name=="glass":
            out[:,11] = np.tile([.018,.018,.047,.047,.005,.005,.067,.067,
                                  .005,.005,.09,.09,.002,.002,.048,.048],4)
        binary += struct.pack("<16sii6f",name.encode(),len(v),len(idx),*v[:,:3].min(0),*v[:,:3].max(0))
        binary += out.tobytes()+np.array(idx,dtype="<i4").tobytes()
        print(name,len(points),len(idx)//3)
    (assets/"studio.pf").write_bytes(gzip.compress(binary,compresslevel=6,mtime=0))
    print("Total vertices, triangles, decoded bytes:",sum(len(v) for v,i in parts.values()),sum(len(i)//3 for v,i in parts.values()),len(binary))


if __name__ == "__main__":
    bake()
