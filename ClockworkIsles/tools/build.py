#!/usr/bin/env -S uv run python3
"""Millimetre workshop, Y up. Bake shared-grain atlas, keyed joints and 48-byte Spatial vertices."""
from math import sin, cos, pi, sqrt, radians
from pathlib import Path
import struct
import wave

import numpy as np
from PIL import Image

OUT = Path(__file__).resolve().parents[1] / "app/src/main/assets"
rng = np.random.default_rng(803)
tau = 2 * pi
oak, walnut, honey, gold, shadow = "bc693d", "6a3526", "f7b456", "ffc562", "321c26"
teal, pool, ivory, rust, rose = "167a79", "4dd4c8", "fff0c7", "d54d34", "fb7251"
slate, leaf, sky = "294558", "86b854", "fffdcb"
I = np.eye(3)


def rot(axis, a):
    c, s = cos(a), sin(a)
    return np.roll(np.roll(np.array([[1, 0, 0], [0, c, -s], [0, s, c]]), axis, 0), axis, 1)


def grain(x, y):
    r = y+5*np.sin(x/46+y/54)+2*np.sin(x/16+y/13)+.5*np.sin(y*2+x/15)
    # Cut across slowly changing growth rings, bending fibres around two small pin knots.
    for cx,cy,radius in [(150,197,21),(420,435,14)]:
        distance = np.hypot((x-cx)*.49,y-cy)
        r += radius*1.9*np.exp(-(distance/(radius*1.6))**2)
    phase = r/2.44+1.6*np.sin(r/14)+.28*np.cos(r/4+x/110)
    rays = np.maximum(0,np.sin(.87*x+4*np.sin(r/27)))**12
    return (.855+.043*np.sin(phase*2)+.061*np.cos(r/8)-.16*np.maximum(0,np.cos(phase))**14
            +.028*np.sin(r*2)+.033*rays+rng.normal(0,.021,x.shape))


def atlas():
    # X strips, mirrored vertically so V orientation is immaterial.
    y, x = np.indices((512, 512))
    strips = [grain(x, y), .885 + rng.normal(0, .023, x.shape) + .035*np.sin(y*2+x/140),
              .965 + rng.normal(0, .007, x.shape) + .023*np.cos(.012*y-.007*x),
              .83 + rng.normal(0, .081, x.shape) + .022*np.sin(x*1.7+y*1.4)]
    albedo = np.concatenate(strips, axis=1)
    pixels = np.uint8(np.clip(np.vstack((albedo, albedo[::-1])) * 255, 0, 255))
    Image.fromarray(pixels).convert("RGB").save(OUT / "craft.png")


meshes, parts = {}, []
mat, origin = I, np.zeros(3)


def mesh(key):
    global faces, mat, origin
    mat, origin = I, np.zeros(3)
    faces = meshes[key] = []


def frame(center=(0, 0, 0), orientation=I):
    global mat, origin
    mat, origin = orientation, np.asarray(center)


def surface(p, color, texture=2, brightness=1, uv=None, rim=None):
    """Quads in outward winding. Preserve individual grain direction across bevels."""
    q = np.asarray(p, float).reshape(-1, 4, 3)
    world = q @ mat.T + origin
    normal = np.cross(world[:, 2] - world[:, 0], world[:, 3] - world[:, 1])
    normal /= np.maximum(np.linalg.norm(normal, axis=1)[:, None], 1e-10)
    light = np.maximum(0, normal @ [-.55, .786, .28])
    sheen = np.maximum(0, normal @ [-.42, .63, .65])
    rgb = np.array(list(bytes.fromhex(color))) / 255
    base = .5 + .49 * light + .12 * normal[:, 1] + .08 * np.maximum(0, normal[:, 0])
    if texture == 1:
        base += .18*np.cos(normal[:, 1]*11 - normal[:, 0]*6) + .19
    value = rgb * base[:, None] + (.42 if texture == 1 else .13) * sheen[:, None]**12
    if texture==1:
        # Soft, narrow reflections of two brass-cased windows on bevels.
        glint = np.maximum(0,normal @ [.77,.47,.43])**32 + .6*np.maximum(0,normal @ [-.8,.22,.56])**24
        value = value*.96 + glint[:,None]*[.25,.24,.2]
    elif texture==2:
        edge = np.maximum(0,normal @ [.62,.7,-.35])**13
        band = np.maximum(0,normal @ [-.82,.23,.52])**24
        value = value*(.94+.055*light[:,None]) + (edge+.75*band)[:,None]*[.13,.17,.18]
    elif texture==0:
        value += np.maximum(0,normal @ [.53,.82,.22])[:,None]**16*[.052,.041,.028]
    if texture == 4:
        texture, value = 2, np.broadcast_to(rgb, value.shape)
    if uv is None:
        uv = np.broadcast_to([[0, 0], [1, 0], [1, 1], [0, 1]], (*q.shape[:2], 2))
    data = np.ones((*q.shape[:2], 12), dtype="<f4")
    data[:, :, :3] = world * .001
    data[:, :, 3:6] = normal[:, None, :]
    data[:, :, 6:8] = (np.asarray(uv) * [.237, .46] + [.006 + .25 * texture, .02])
    rgb = value[:, None, :] * brightness
    if rim is not None:
        rgb = rgb * np.array(rim)[..., None]
    data[:, :, 8:11] = np.maximum(0, rgb)**2.2
    faces.append(data)


def box(center, size, col, b=0, tex=0, r=I, strength=1):
    h = np.array(size, float)/2
    b = min(b, h.min()*.75)
    d = h-b
    polys, coords, shade = [], [], []

    def add(p, v=1):
        p = np.asarray(p)
        polys.append(p)
        lengths = np.ptp(p, axis=0)
        a, c = np.argsort(lengths)[::-1][:2]
        coords.append((p[:, [a, c]]/h[[a, c]] * .5 + .5))
        shade.append([v]*4)

    for a in range(3):
        i, j = (a+1)%3, (a+2)%3
        for s in (-1, 1):
            add([I[a]*h[a]*s + I[i]*d[i]*u*s + I[j]*d[j]*v for u,v in [(-1,-1),(1,-1),(1,1),(-1,1)]])
            if b:
                for t in (-1, 1):
                    mid = I[i]*d[i]*s + I[j]*d[j]*t
                    p = [mid+I[i]*s*b, mid+I[j]*t*b]
                    add([p[0]-I[a]*s*t*d[a], p[1]-I[a]*s*t*d[a],
                         p[1]+I[a]*s*t*d[a], p[0]+I[a]*s*t*d[a]], 1.08)
    if b:
        for signs in np.ndindex(2,2,2):
            s = np.array(signs)*2-1
            p = s*d + I*b*s
            if np.prod(s)<0:
                p = p[::-1]
            add([p[0], p[1], p[2], p[2]], 1.1)
    surface(np.array(polys)@r.T+center, col, tex, strength, coords, shade)


def turn(center, profile, col, tex=1, n=32, r=I, strength=1):
    a = np.arange(n)*tau/n
    rings = [np.stack((radius*np.cos(a), np.full(n, y), radius*np.sin(a)), axis=1) for radius, y in profile]
    for lo, hi in zip(rings, rings[1:]):
        q = np.stack((lo, hi, np.roll(hi, -1, 0), np.roll(lo, -1, 0)), axis=1)
        surface(q@r.T+center, col, tex, strength)


def disc(c, radius, height, col=gold, b=.6, tex=1, n=32, r=I, hole=0):
    h = height/2
    b = min(b, h*.75, (radius-hole)*.35)
    profile = [(hole,-h), (radius-b,-h)]
    if b:
        profile += [(radius,b-h), (radius,h-b)]
    profile += [(radius-b,h), (hole,h)]
    if hole:
        profile += [(hole,-h)]
    turn(c,profile,col,tex,n,r)


front = rot(0, pi/2)


def circle(n, start=0):
    for i in range(n):
        a = i*tau/n + start
        yield rot(1, a)


def gear(c, radius, teeth, thick=5, col=gold):
    """20° involute spur gear, module 2.5, with 0.05 mm relief on each flank."""
    alpha = radians(20)
    base = radius*cos(alpha)
    root, tip = radius-3.125, radius+2.5
    def half(r):
        beta = np.arccos(min(1,base/r))
        return pi/(2*teeth) + np.tan(alpha)-alpha - np.tan(beta)+beta - .05/radius
    flank = [(root,half(root)+.013)]
    flank += [(r,half(r)) for r in np.linspace(max(root+.15,base),tip,10)]
    tooth = [(root,-pi/teeth)] + [(r,-a) for r,a in flank] + [(tip,0)] + flank[::-1]
    radial,angle = np.array([(v,k*tau/teeth+a) for k in range(teeth) for v,a in tooth]).T
    center = np.array(c)

    def ring(rad,z):
        return np.stack((np.sin(angle)*rad,-np.cos(angle)*rad,np.full_like(angle,z)),axis=1)+center
    h = thick/2
    rings = [ring(radius-8,-h),ring(radial-.32,-h),ring(radial,-h+.38),
             ring(radial,h-.38),ring(radial-.32,h),ring(radius-8,h)]
    for a,b in zip(rings,rings[1:]+rings[:1]):
        surface(np.stack((a,np.roll(a,-1,0),np.roll(b,-1,0),b),axis=1),col,1)
    disc(center, 8, thick, col, .5, 1, 32, front, 5.23)
    for a in circle(6):
        r = front@a
        box(center+r@[0,0,(radius-1)/2], (4,thick-1,radius-14), col, .55, 1, r)
    disc(center+[0,0,thick/2+.5], 6.4, 1, shadow, .3, 1, 18, front)
    disc(center+[0,0,thick/2+1.6], 3, 1.5, honey, .3, 1, 6, front)


def socket(x, z, y, w, d, key, col=walnut, h=8):
    """True open rectangular mortise in a four-rail plate. Clearance on each side."""
    # A 0.25 mm reveal leaves the brass inlay clear of the next shoulder.
    y -= .25
    h -= .25
    u,v = key[0]+1.4, key[1]+1.4
    for s in (-1,1):
        box((x+s*(w+u)/4,y-h/2,z),((w-u)/2,h,d),col,1)
        box((x,y-h/2,z+s*(d+v)/4),(u,h,(d-v)/2),col,1)
    box((x,y-h+.08,z),(u,.12,v),shadow,0,2)
    for s in (-1,1):
        box((x,y+.065,z+s*(v/2+2)),(u+6,.1,1),gold,0,1)


def part(name, seat, pin, need, order, yaw, side=False, motion="still", slot=None):
    key = str(level)+"_"+str(len([p for p in parts if p[0]==level]))
    mesh(key)
    parts.append((level,key,name,*seat,*pin,need,order,yaw,int(side),motion,slot if slot is not None else int(key[2:])))
    if side:
        box((0,0,-3.6),(pin[0],pin[1],7.2),honey,.7)
    else:
        box((0,-3.6,0),(pin[0],7.2,pin[1]),honey,.7)


def daylight():
    # A sun patch spanning several planks. Bake soft projected mullions and contact occlusion.
    def top(x,z,sx,sz,y,c,tex,subx,subz):
        i,j = np.indices((subx+1,subz+1))
        u,v = i/subx,j/subz
        def cells(a):
            return np.stack((a[:-1,:-1],a[:-1,1:],a[1:,1:],a[1:,:-1]),axis=2).reshape(-1,4)
        X,Z = x+sx*(u-.5),z+sz*(v-.5)
        def smooth(t):
            return np.clip(.5+t,0,1)
        light = .72+.39*smooth((425-np.abs(X+.52*Z+76))/54)
        light -= .205*smooth((32-abs(X+.52*Z+166))/39)
        light -= .14*smooth((33-abs(Z-.27*X-124))/47)
        if tex==3:
            light *= .42+.58*smooth((np.minimum(sx*np.minimum(u,1-u),sz*np.minimum(v,1-v))-11)/31)
            light *= 1-.15*smooth((24-abs(X+.43*Z-365))/41)
        else:
            for xx,zz,ww,dd in [(-396,1,242,248),(406,1,242,248),(-103,300,159,19),(430,337,116,28)]:
                light *= 1-.44*smooth((7-np.maximum(abs(X-xx)-ww,abs(Z-zz)-dd))/27)
            light *= 1-.48*smooth((156-np.hypot(X-7,Z-2))/27)
            for xx,zz,rad in [(519,-338,68),(-528,-332,41),(-364,-332,41),(-653,216,41)]:
                light *= 1-.55*smooth((rad+7-np.hypot(X-xx-6,Z-zz-4))/24)
            light *= 1-.46*smooth((5-np.maximum(abs(X-340)-69,abs(Z+328)-52))/22)
        p = np.stack((cells(X),cells(X)*0+y,cells(Z)),axis=2)
        coords = np.stack((cells(u),cells(v)),axis=2)
        surface(p,c,tex,1,coords,cells(light))
    for k in range(7):
        top(0,120*(k-3),1498,118,.2,["c47745","d99257","cc8350"][k%3],0,105,9)
    for x in (-398,398):
        top(x,0,454,470,14.15,"226572",3,33,32)


def bench():
    mesh("workshop")
    # Inlaid radial indexing plate on a massive walnut bench.
    box((0,-36,0),(1510,65,845),walnut,10)
    for k in range(7):
        box((0,-4,120*(k-3)),(1500,8,119.6),["c47745","d99257","cc8350"][k%3],.7)
    box((0,-36,423),(1470,4,2),gold,.5,1)
    for s in (-1,1):
        for t in (-1,1):
            box((680*s,-415,340*t),(94,760,94),walnut,6)
            disc((680*s,-180,340*t),69,16,gold,1,1,12)
        x = 398*s
        box((x,.8,0),(488,1.5,502),"613523",.45,0)
        box((x,6,0),(480,10,495),walnut,3)
        box((x,11,0),(461,6,475),"15505a",2,3)
        for t in (-1,1):
            box((x+234*t,16,0),(13,19,494),oak,2)
            box((x,16,241*t),(454,19,12),oak,2)
            box((x+234*t,26,0),(1,1,483),gold,0,1)
            box((x,26,241*t),(453,1,1),gold,0,1)
            for k in (-1,1):
                disc((x+234*t,26,k*241),4,1,gold,0,1,10)
        for i in range(37):
            for t in (-1,1):
                box((x+12*(i-18),14.12,224*t),(7,.15,.85),"a88a52",0,0)
    for y,rad,h,col,tex in [(1,151,1.7,"633023",0),(5,148,7,walnut,0),(10,144,4,gold,1),
                             (16,139,8,walnut,0),(21,140,2,gold,1),(26,137,8,teal,2),(32,130,4,slate,2)]:
        disc((0,y,0),rad,h,col,1,tex,72)
    disc((0,34.3,0),128,.5,gold,0,1,72,hole=126)
    for i,a in enumerate(circle(72)):
        m = 12 if i%6==0 else 5
        box(a@[0,34.35,124-m/2], (1.3,.4,m), gold,0,1,a)

    # Brass ruler, offset punched hole, loose washers, stylus and watchmaker's magnifier.
    box((-103,2,299),(320,4,36),honey,.7,1)
    for i in range(61):
        mm = 16 if i%10==0 else (11 if i%2==0 else 5)
        box((-253+i*5,4.15,282+mm/2),(1 if i%10 else 2,.2,mm),shadow,0,2)
    for x,z,rad in [(82,295,13),(120,306,10),(101,327,8),(181,310,27),(-328,312,23)]:
        disc((x,2,z),rad,4,gold,.7,1,24,hole=rad*.57)
    for i,col in enumerate([teal,rose,gold]):
        r = rot(1,-.12-i*.025)
        c = np.array([419,6,312+23*i])
        box(c,(225,11,11),col,2,2,r)
        box(c+r@[-117,0,0],(9,11,11),gold,.7,1,r)
        box(c+r@[-133,0,0],(23,6,6),walnut,1,0,r)
    for x,z in [(-528,-332),(-364,-332),(-653,216)]:
        disc((x,35,z),39,68,walnut,3,0,28,hole=33)
        for y in (8,62):
            disc((x,y,z),40,5,gold,.7,1,28,hole=34)
        for i in range(6):
            a = rot(2,(i-2.5)*.11)
            box((x+(i-2.5)*13,103+i%3*11,z+(i%2)*22-11),(9,121,9),[gold,rose,teal][i%3],1,0,a)
    # Teacup, tea, loop handle and a little leather-bound repair ledger.
    disc((519,4,-338),67,7,teal,1,2,36)
    disc((519,8,-338),56,2,honey,.4,1,36,hole=52)
    turn((519,9,-338),[(0,0),(29,0),(39,57),(39,62),(36,63),(35,61),(26,6),(0,6)],ivory,2)
    disc((519,58,-338),34,1,"73331d",.2,2,32)
    disc((557,43,-338),22,6,ivory,1,2,24,front,16)
    frame((332,.3,-335),rot(1,.16))
    box((0,12,0),(138,18,96),ivory,2,3)
    for y in (2,22):
        box((0,y,0),(142,4,100),rust,1,3)
    box((-69,13,0),(6,18,99),walnut,1)
    box((3,24,3),(68,1,35),gold,0,1)
    box((3,24.7,3),(65,.6,32),teal,0,2)
    for i in range(3):
        box((-7,25.2,8*i-5),(30+i*6,.5,1.8),ivory)
    frame()
    daylight()
    room()
    mesh("platen")
    socket(0,0,42,98,82,(36,22))


def vista(x):
    # A single batch of distant layers viewed through each individual bay.
    def band(z, xs, low, high, base, top):
        line = lambda y: np.stack((x+xs,np.broadcast_to(y,xs.shape),np.full_like(xs,z)),1)
        a,b = line(low),line(high)
        surface(np.stack((a[:-1],a[1:],b[1:],b[:-1]),1),base,4)
        faces[-1][:,2:,8:11] = (np.array(list(bytes.fromhex(top)))/255)**2.2
    xs = np.linspace(-832,832,65)
    band(-2207,xs,290,1680,"fff2bf","81cbe1")
    horizon = 760+105*np.sin(xs/171+x)+37*np.sin(xs/50+.6*x)+17*np.sin(xs/23)
    band(-2202,xs,290,horizon,"fce6b9","9db8ba")
    ridge = 523+71*np.cos(xs/164+x)+37*np.sin(xs/93)+10*np.sin(xs/12)
    band(-2198,xs,292,ridge,"839f97","558f92")
    for i in range(17):
        xx = -758+i*91
        roof = 397+59*sin(i*5+x)+43*cos(i*2.91)
        house = np.array([xx-45,xx,xx+45])
        band(-2194,house,294,roof,"967055","ffdb99" if i%2 else "e9b080")
        band(-2192,house,roof-4,roof+np.array([1,40,1]),"554758","ba6b50")
    for dx,dy in [(-312,962),(92,1110),(473,909)]:
        for side in (-1,1):
            a = np.array([[dx,dy],[dx+19*side,dy+19],[dx+49*side,dy+22],[dx+18*side,dy+11]])
            surface(np.c_[a[:,0]+x,a[:,1],np.full(4,-2203)],"68858b",4)


def room():
    # Sunlit glazed bays, tiled wainscot, wall clock and apothecary drawers on all sides.
    for a in circle(4):
        frame((0,0,450),a)
        box((0,670,-2350),(4750,2970,80),"f6c888",0,3)
        for x in (-2180,0,2180):
            box((x,650,-2250),(90,2940,140),oak,4)
        for y in (-710,138,1780,2000):
            box((0,y,-2250),(4610,80,100),walnut,6)
        for x in (-1080,1080):
            box((x,980,-2240),(1690,1430,60),sky,2,4)
            vista(x)
            for k in range(6):
                box((x-845+338*k,980,-2180),(45,1490,70),honey,4)
            for y in (285,690,1385,1700):
                box((x,y,-2180),(1750,47,70),oak,4)
            box((x,221,-2120),(1840,90,270),walnut,6)
            for i in range(5):
                xx = x + 140*i-260
                h = 125+36*(i%3)
                disc((xx,265+h/2,-2030),56,h,[teal,rust,slate][i%3],5,2,12)
                disc((xx,277+h,-2030),59,24,gold,1,1,12)
        for x in range(-1800,1801,450):
            box((x,-334,-2180),(440,803,182),walnut,4)
            for y in (-565,-275,15):
                box((x,y,-2050),(427,267,89),oak,7)
                box((x,y,-1995),(143,65,27),gold,3,1)
                disc((x,y,-1950),26,65,walnut,3,0,10,front)
                mark = (x//450+y//290)%6
                if mark not in (1,4):
                    xx = x+(-133 if mark%2 else 133)
                    box((xx,y,-2002),(94,66,8),gold,1,1)
                    box((xx,y,-1997),(81,54,3),teal if mark==5 else ivory,0,2)
                    for k in range(3):
                        w = 29+(k*17+mark*7)%35
                        box((xx-31+w/2,y+13-k*13,-1995),(w,4,1),walnut if mark!=5 else honey)
        box((0,1975,0),(125,165,4730),walnut,4)
    frame()
    box((0,2120,400),(5000,90,4950),ivory)
    for i in range(27):
        box((180*(i-13),-814,420),(179,28,4940),["855239","996445","b5734a"][i%3])
    # Display shelf and mantel clock with enamel face.
    box((0,15,-600),(1140,42,235),walnut,5)
    for x in (-418,0,418):
        box((x,-54,-525),(88,130,89),walnut,5)
        disc((x,40,-590),102,8,gold,1,1,32)
        disc((x,47,-590),96,6,teal,1,3,32)
    for i in (-1,1):
        box((i*895,-200,-600),(396,1170,425),walnut,9)
        for j,y in enumerate(range(-615,365,165)):
            shade = [oak,"a85632","ca7b49"][(i+j)%3]
            box((i*895,y,-366),(372,149,44),shade,4)
            disc((i*895,y,-329),18,32,gold,2,1,14,front)
            if j%4!=i+1:
                x = i*895 + (-1 if j%3 else 1)*103
                frame((x,y+7,-341),rot(2,.034*sin(j*5+i)))
                box((0,0,0),(114,54,5),gold,1,1)
                box((0,0,3),(92,44,2),[ivory,teal,ivory][j%3],.5,2)
                for k in (-1,1):
                    disc((50*k,0,3),3,2,walnut,0,0,8,front)
                for k in range(2+j%2):
                    w = 42+(i+j+k*5)%8*4
                    box((w/2-37,10-10*k,4.4),(w,3,.6),walnut if j%3!=1 else gold)
                frame()
        for j in range(5):
            box((i*895+j*38-102,485,-555),(36,200+j*21,190),[teal,rust,slate][j%3],3,3)
            box((i*895+j*38-102,491,-458),(27,34,5),gold,1,1)
    p = (-542,442,-1270)
    for d,rad,col in [(0,205,walnut),(50,185,gold),(69,171,ivory)]:
        disc((p[0],p[1],p[2]+d),rad,34,col,1,0 if d==0 else 1,56,front)
    for a in circle(12):
        r = front@a
        box(np.array(p)+r@[0,91,142],(8,8,26),slate,1,2,r)
    for k,a in enumerate(circle(60)):
        if k%5:
            r = front@a
            box(np.array(p)+r@[0,89,155],(2,4,8),walnut,0,2,r)
    disc(np.array(p)+[0,0,103],10,4,gold,1,1,24,front)
    for angle,l in [(.65,94),(-1.27,127)]:
        r = rot(2,angle)
        box(np.array(p)+r@[0,l/2,99],(7,l,5),walnut,1,0,r)
    box((-542,-185,-1330),(60,900,60),walnut,4)
    frame()

def blossom():
    part("胡桃匣底", (0,42,0), (36,22), 0, 2, 0)
    box((0,7,0),(165,14,128),walnut,3)
    box((0,15,0),(157,2,122),gold,.5,1)
    box((0,26,0),(151,20,116),teal,2,2)
    for s in (-1,1):
        for t in (-1,1):
            box((71*s,26,54*t),(10,19,10),gold,1.4,1)
            disc((54*s,26,t*59),6,2,honey,.45,1,12,front)
            disc((54*s,26,t*60.3),3.8,.6,walnut,.15,0,12,front)
            box((54*s,26,t*60.8),(5,.9,.4),gold,0,1,rot(2,s*t*.6))
        for x in range(-33,34,11):
            box((x,26,s*58.2),(6,6,1),gold,.3,1,rot(2,pi/4))
    socket(0,0,44,148,110,(24,24),oak)
    part("四方簧台",(0,86,0),(24,24),1,2,45)
    for y,rad,h,col,t in [(2,53,4,gold,1),(10,49,12,rust,2),(18,46,4,gold,1)]:
        disc((0,y,0),rad,h,col,.9,t,48)
    for r in circle(20):
        box(r@[0,10,49],(6,10,3),gold,.7,1,r)
    socket(0,0,28,60,60,(28,16))
    # Align the rectangular key at the next seat.
    part("合瓣莲托",(0,114,0),(28,16),2,2,90)
    disc((0,4,0),50,8,teal,1,2,48)
    disc((0,9,0),48,2,gold,.3,1,48)
    socket(0,0,18,40,34,(15,15),walnut)
    mesh("leaf")
    # Hinged petal with convex enamel belly, brass piping and inlaid centre.
    # Nested arcs meet at rounded, closed ends. The concave back follows the front.
    t = (1-np.cos(np.linspace(0,pi,21)))[:,None]/2
    u = np.linspace(-1,1,11)[None,:]
    arch = np.maximum(0,np.sin(pi*t))
    width = 13*arch**.57
    enamel = np.stack((width*u,64*t+0*u,7*arch+3.2*(1-u*u)*arch**.55),axis=2)
    def cells(p):
        return np.stack((p[:-1,:-1],p[:-1,1:],p[1:,1:],p[1:,:-1]),axis=2).reshape(-1,4,3)
    ribs = .91+.14*np.cos(u*10+t*3)+.25*np.exp(-((u+.35-.17*np.sin(t*pi))/.22)**2)
    surface(cells(enamel),rose,2,1.38,rim=cells(ribs[:,:,None].repeat(3,axis=2))[:,:,0])
    surface(cells(enamel)[:,::-1]-[0,0,3],rust,2,1.46)
    edge = np.concatenate((enamel[:-1,0],enamel[:0:-1,-1]))
    rim = edge * [1.03,1,1] - [0,0,1.5]
    for a,b in [(edge,rim),(rim,edge-[0,0,3])]:
        surface(np.stack((a,b,np.roll(b,-1,0),np.roll(a,-1,0)),axis=1),gold,1)
    disc((0,0,0),3,20,gold,.4,1,12,rot(2,pi/2))
    for i in range(5):
        t = (i+1)/7
        disc((0,64*t,7*sin(pi*t)+3.2*sin(pi*t)**.55+.45),1.7,1,ivory,.2,1,10,front)
    part("蜜色花心",(0,132,0),(15,15),4,4,-45,motion="pollen")
    turn((0,0,0),[(0,0),(10,0),(12,2),(7,5),(5,27),(9,30),(0,30)],honey)
    mesh("pollen")
    turn((0,0,0),[(0,28),(11,28),(17,34),(18,41),(14,49),(7,52),(0,53)],gold,1,32)
    for r in circle(12):
        box(r@[0,39,17],(3,9,3),ivory,.8,1,r)
    disc((0,54,0),7,3,pool,.8,2)


def side_hole(x,y,z,pin):
    frame((x,y,z),front)
    socket(0,0,8,38,38,pin,walnut)
    frame()


def mill():
    part("河岸石台",(0,42,0),(36,22),0,1,0)
    box((0,6,0),(215,12,144),walnut,3)
    box((0,13,0),(211,2,140),gold,.4,1)
    box((0,18,0),(206,8,136),slate,2,2)
    for i in range(9):
        box((-88+22*i,23,51),(21,2,29),[pool,teal][i%2],.4,2)
        box((-85+22*i,24.5,51),(10,1,2),ivory,.2,2)
    socket(-35,-15,30,114,88,(24,19),oak)
    socket(57.5,-14,30,48,60,(19,14))
    part("磨坊墙身",(-35,72,-15),(24,19),1,1,90)
    box((0,43,0),(110,86,78),ivory,2,2)
    for s in (-1,1):
        for t in (-1,1):
            box((s*51,43,t*36),(9,86,8),walnut,1)
        for x in (-28,28):
            box((x,59,s*40),(29,32,3),walnut,.5)
            box((x,59,s*42),(24,27,2),honey,.3,4)
            box((x,59,s*43),(2,27,2),oak)
            box((x,59,s*43),(23,2,2),oak)
            box((x,42,s*42),(33,2,4),oak,.45)
            box((x,43.25,s*43),(30,.5,2),honey,.1,1)
        box((s*56,45,2),(2,44,26),teal,.4,2)
        box((s*57,67,2),(4,5,31),gold,.6,1)
        box((s*57,22,2),(4,5,31),gold,.6,1)
    box((-25,18,40),(25,36,5),teal,1,2)
    disc((-19,20,44),2,3,gold,.4,1,10,front)
    side_hole(30,25,39,(13,12))
    socket(0,0,94,114,84,(32,12))
    part("轮轴墩",(57.5,72,-14),(19,14),1,1,-90)
    box((0,40,0),(37,80,44),walnut,2)
    for y in (8,73):
        box((0,y,0),(42,6,50),gold,.8,1)
    side_hole(0,25,22,(15,15))
    # Two separate shafts and meshing front pinions in the same plane.
    part("小铜轮",(-5,97,32),(13,12),2,2,90,True,"pinion")
    disc((0,0,22.1),5,44.2,gold,.6,1,24,front)
    mesh("pinion")
    gear((0,0,0),22.5,18)
    # The outer paddles overhang the pinion's axial insertion path. Fit the pinion first.
    part("引水叶轮",(57.5,97,16),(15,15),12,2,-90,True,"wheel")
    disc((0,0,30.1),5,60.2,gold,.4,1,24,front)
    mesh("wheel")
    gear((0,0,0),40,32)
    for z in (7,25):
        disc((0,0,z),43,3,walnut,.45,0,48,front,36)
        disc((0,0,z+2),42,1,honey,.25,1,48,front,40)
        disc((0,0,z),9,4,teal,.5,2,20,front)
        for a in circle(8):
            r = front@a
            box(r@[0,z,22],(5,3,30),oak,.5,0,r)
    for a in circle(16):
        r = front@a
        box(r@[0,16,44],(5,26,9),teal,.7,2,r)
        disc(r@[0,30,43],1.6,2,gold,.2,1,8,front)
    disc((0,0,17),5,24,gold,.4,1,20,front)
    disc((0,0,29.75),7,3.5,honey,.4,1,8,front)
    disc((0,0,31.65),4,.3,walnut,.08,0,16,front)
    box((0,0,31.9),(5,1,.2),gold,0,1,rot(2,.42))
    part("赤瓦飞檐",(-35,166,-15),(32,12),2,2,90)
    box((0,3,0),(127,6,97),walnut,1)
    for s in (-1,1):
        a = rot(2,-s*.54)
        box((32*s,24,0),(76,7,108),rust,1,2,a)
        for k in range(-5,6):
            disc((34*s,27,k*10),3,76,rose,.4,2,10,a@rot(2,pi/2))
        for y in range(8,39,5):
            box((0,y,43*s),(max(5,119-y*3),5,4),oak)
    disc((0,47,0),5,111,gold,.5,1,16,front)


def lantern():
    part("潮礁",(0,42,0),(36,22),0,1,90)
    disc((0,6,0),103,12,teal,2,2,48)
    # Dark, layered basalt with wind-worn crowns and little glazed tide pools.
    for i,r in enumerate(circle(17)):
        angle = np.arange(8)*tau/8
        x = np.cos(angle)*(11+2*sin(i*2.8))
        z = np.sin(angle)*(10+2*cos(i*1.7))
        h = 14+6*sin(i*2.7)+7*cos(i*1.1)
        def ledge(f,y):
            a = np.stack((f*x+y*.08,y+x*(y/h)*.31,f*z+82+y*.06),axis=1)
            return a@r.T+[0,12,0]
        levels = [ledge(1,0),ledge(.95,h*.43),ledge(.88,h*.52),ledge(.86,h*.87),ledge(.69,h)]
        for a,b,col in zip(levels,levels[1:],[slate,"436075","355568","779297"]):
            surface(np.stack((a,b,np.roll(b,-1,0),np.roll(a,-1,0)),axis=1),col,2)
        crown = levels[-1]
        c = np.broadcast_to(crown.mean(0),crown.shape)
        surface(np.stack((c,np.roll(crown,-1,0),crown,c),axis=1),"93aaa1",2)
        if i%3:
            disc(r@[0,12.45,97],3.4,.9,pool,.25,2,10)
            disc(r@[6,12.35,95],1.7,.7,ivory,.2,2,8)
    disc((0,16,0),69,8,slate,1,2,36)
    socket(0,0,28,90,90,(28,20))
    part("拱门基座",(0,70,0),(28,20),1,1,-90)
    disc((0,6,0),63,12,walnut,1,0,32)
    turn((0,0,0),[(0,12),(57,12),(47,63),(0,63)],ivory,2,24)
    for r in circle(8):
        box(r@[0,33,51],(8,45,8),oak,1,0,r@rot(0,-.18))
    box((0,29,57),(20,32,6),teal,1,2)
    for x in (-6,-2,2,6):
        box((x,28,60.15),(.45,28,.3),"095257",0,2)
    disc((0,44,57),10,6,teal,.5,2,20,front)
    disc((6,29,61),2,2,gold,.3,1,10,front)
    socket(0,0,71,67,64,(19,19))
    part("朱漆塔身",(0,141,0),(19,19),2,2,45)
    disc((0,4,0),49,8,gold,1,1,48)
    turn((0,0,0),[(0,8),(47,8),(38,60),(0,60)],rust,2,32)
    for y in (12,15,55):
        radius = 47-9*(y-8)/52
        disc((0,y,0),radius+.55,1,gold,.18,1,40,hole=radius-.55)
    for r in circle(4):
        disc(r@[0,32,43],11,4,gold,.6,1,24,r@front)
        disc(r@[0,32,45.4],8,1,slate,.3,2,24,r@front)
        disc(r@[0,32,46.3],6,1,honey,.3,4,24,r@front)
    socket(0,0,68,53,53,(24,16))
    part("象牙塔颈",(0,209,0),(24,16),4,2,90)
    disc((0,2,0),39,4,teal,.7,2,36)
    turn((0,0,0),[(0,4),(38,4),(33,36),(0,36)],ivory,2)
    for r in circle(2):
        box(r@[0,20,35],(9,17,6),slate,.5,2,r)
        box(r@[0,20,38],(6,13,2),gold,.4,4,r)
    socket(0,0,44,45,45,(18,18))
    part("瞭望台",(0,253,0),(18,18),8,2,-45)
    disc((0,4,0),53,8,walnut,.9,0,48)
    disc((0,9,0),54,2,gold,.45,1,48)
    for r in circle(16):
        disc(r@[0,20,51],1.3,20,gold,.2,1,8)
    disc((0,30,0),53,3,gold,.5,1,48,hole=49)
    socket(0,0,18,55,55,(14,12))
    part("菲涅尔环镜",(0,271,0),(14,12),16,2,90,motion="fresnel")
    disc((0,2,0),33,4,teal,.6,2)
    for r in circle(4,pi/4):
        disc(r@[0,31,31],2,54,gold,.3,1,10)
    disc((0,60,0),34,4,teal,.6,2)
    socket(0,0,70,43,43,(14,14))
    mesh("fresnel")
    disc((0,31,0),15,53,"ffdc72",1,4)
    for i,y in enumerate(range(10,56,6)):
        turn((0,y,0),[(15,-3),(21,-3),(25,-.8),(25,.5),(20,3),(15,3)],
             ["ffe79b","fffcc6","e2fff4"][i%3],1,32,strength=1.24)
    for r in circle(2):
        disc(r@[0,31,25],9,3,ivory,.3,4,18,r@front)
    mesh("beam")
    fade = [(26,1),(52,.86),(112,.64),(170,.39),(240,.14),(301,.035),(355,0)]
    for (a,lo),(b,hi) in zip(fade,fade[1:]):
        turn((0,31,0),[(4+.12*a,a),(4+.12*b,b)],"ffe9a3",4,24,front)
        faces[-1][:,:,11] = [lo,hi,hi,lo]
    part("风标尖顶",(0,341,0),(14,14),32,4,45)
    disc((0,2,0),44,4,gold,.6,1,40)
    turn((0,0,0),[(0,4),(44,4),(13,26),(5,30),(0,30)],rust,2,40)
    for r in circle(8):
        box(r@[0,16,27],(1.4,1,41),gold,.3,1,r@rot(0,.61))
    disc((0,34,0),4,16,gold,.7,1,16)
    disc((0,43,0),6,6,honey,1,1,16)


def details():
    # Local falloff at the lower shoulders and under overhangs, also used by shelf miniatures.
    for key,height in (("0_0",36),("0_1",20),("1_1",86),("1_2",80),("1_5",44),
                       ("2_1",63),("2_2",60),("2_3",36),("2_4",30)):
        for quad in meshes[key]:
            y = quad[:,:,1]*1000
            edge = np.minimum(np.abs(y),np.abs(height-y))
            occlusion = 1-.20*np.exp(-edge/7)*(1-np.abs(quad[:,:,4]))
            quad[:,:,8:11] *= (occlusion**2.2)[:,:,None]
    mesh("target")
    disc((0,0,0),26,2,"7affec",.1,4,36,hole=24)
    for r in circle(4):
        box(r@[0,1,28],(3,2,11),sky,0,4,r)
    mesh("cursor")
    disc((0,0,0),5,7,"ffdd83",1,4,12)
    disc((0,0,0),9,1,ivory,.2,4,16,front,7)
    mesh("rod")
    box((0,0,-.5),(1.1,1.1,1),"ffdf8a",0,4)
    mesh("shade")
    a = np.arange(32)*tau/32
    rays = np.stack((np.cos(a),np.zeros(32),np.sin(a)),axis=1)
    for u,v,start,end in [(0,.57,.95,.8),(.57,1,.8,0)]:
        lo,hi = rays*u,rays*v
        surface(np.stack((lo,np.roll(lo,-1,0),np.roll(hi,-1,0),hi),1),"081423",4)
        faces[-1][:,:,11] = [start,start,end,end]
    # Feet meet felt at y=0 and the undersides of the pieces at y=7.2 mm.
    for key,offset,length in [("foot",18.3,20),("roofRest",24,45),("rail",48,104)]:
        mesh(key)
        for side in (-1,1):
            box((offset*side,3.1,0),(8,6.2,length),oak,.8)
            box((offset*side,6.7,0),(8,1,length),gold,.2,1)
    mesh("tinyRest")
    for side in (-1,1):
        box((8.5*side,3.6,0),(1.5,7.2,6),gold,.3,1)
    for name,y,z in [("pinRest",25,21),("wheelRest",48.5,31)]:
        mesh(name)
        box((0,2,z),(31,4,23),teal,1,2)
        box((0,(y-1)/2,z),(17,y-9,16),walnut,.8)
        for side in (-1,1):
            box((7*side,y-2.5,z),(3.5,5,16),gold,.6,1)
    for key,depth in [("plateShade",.705),("shaftShade",.23)]:
        mesh(key)
        a = np.arange(48)*tau/48
        p = np.stack((np.cos(a),np.zeros(len(a)),np.sin(a)),axis=1)
        p = np.sign(p)*np.abs(p)**.3*[1,1,depth]
        for u,v,start,end in [(0,.78,.97,.88),(.78,1.09,.88,0)]:
            lo,hi = p*u,p*v
            surface(np.stack((lo,np.roll(lo,-1,0),np.roll(hi,-1,0),hi),1),"071722",4)
            faces[-1][:,:,11] = [start,start,end,end]
    mesh("bad")
    disc((0,0,0),28,3,"ff6d49",.2,4,32,hole=25)
    # Merge shelf copies to one draw per completed model. Origin is the bottom of each model.
    for l in range(3):
        mesh("shelf"+str(l))

        def stamp(key, pos, q=I):
            a = np.concatenate(meshes[key])
            a[:,:,:3] = (a[:,:,:3]@q.T + (pos-[0,42,0])*.001)
            a[:,:,3:6] = a[:,:,3:6]@q.T
            faces.append(a)
        for p in parts:
            if p[0]!=l:
                continue
            seat = np.array(p[3:6])
            stamp(p[1],seat)
            if p[1]=="0_2":
                for r in circle(8):
                    stamp("leaf",seat+r@[0,13,32],r@rot(0,1.02))
            motion = p[-2]
            if motion!="still":
                stamp(motion,seat+[0,0,{"wheel":58,"pinion":42}.get(motion,0)])
    mesh("winner")
    disc((0,0,0),112,2,gold,.3,1,56,hole=109)
    for r in circle(16):
        box(r@[0,2,104],(4,2,6),sky,.3,4,r)


def sound():
    for i,(length,notes,fall) in enumerate([
            (.19,[561,1123],29),(.38,[880,1320,1760],14),(.22,[219,147],21),
            (2.7,[523,659,783,987,1175,1568],2.4),(.23,[987,1318],13),(.29,[328,491],13)]):
        t = np.arange(int(32000*length))/32000
        signal = rng.normal(0,.08,len(t))*np.exp(-95*t)
        for j,f in enumerate(notes):
            x = np.maximum(0,t-j*(.162 if i==3 else .013))
            signal += (.33*np.sin(tau*f*x)+.091*np.sin(tau*f*2.013*x))*np.exp(-fall*x)*np.minimum(1,x*560)
        with wave.open(str(OUT/f"note{i}.wav"),"wb") as w:
            w.setparams((1,2,32000,0,"NONE","NONE"))
            w.writeframes((np.clip(signal,-1,1)*24800).astype("<i2").tobytes())


def export():
    with (OUT/"models.bin").open("wb") as out:
        out.write(struct.pack("<ii",0x4b434c43,len(meshes)))
        for name, batches in meshes.items():
            vertices = np.concatenate(batches).reshape(-1,12)
            indices = (np.arange(len(vertices)//4)[:,None]*4 + [0,1,2,0,2,3]).reshape(-1,3)
            tris = vertices[indices,:3]
            valid = np.linalg.norm(np.cross(tris[:,1]-tris[:,0],tris[:,2]-tris[:,0]),axis=1)>1e-12
            indices = indices[valid].astype("<i4")
            assert np.isfinite(vertices).all()
            lo,hi = vertices[:,:3].min(axis=0),vertices[:,:3].max(axis=0)
            print(name,len(vertices),len(indices),np.round(lo*1000,1),np.round(hi*1000,1))
            out.write(struct.pack("<16sii6f",name.encode(),len(vertices),indices.size,*lo,*hi))
            out.write(vertices.tobytes())
            out.write(indices.tobytes())
    (OUT/"parts.tsv").write_text("".join("\t".join(map(str,p))+"\n" for p in parts))


if __name__ == "__main__":
    OUT.mkdir(exist_ok=True,parents=True)
    atlas()
    bench()
    for level, make in enumerate([blossom,mill,lantern]):
        make()
    details()
    export()
    sound()
