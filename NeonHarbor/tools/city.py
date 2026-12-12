#!/usr/bin/env -S uv run python3
"""Produce all city chunks, navigation footprints and shading maps in a single pass."""
from port import *
from detail import alley, details, profile
from shore import shore

def facade(x,z,w,d,h,near=False,clear_sides=()):
    body=pick([0x464761,0x31455c,0x634c50,0x434958,0x445e62])
    block(x,h/2,z,w,h,d,body,stone,near)
    roof=pick([tin,black,iron,blue])
    block(x,h+.56,z,w*.67,1.12,d*.78,roof,paint)
    y0=h+.9
    beam((x,y0,z),(x,y0+3,z),.075,iron)
    beam((x,y0+3,z),(x,y0+3.28,z),.094,pink,bulb)
    for k in range(1,int(h/3.18)):
        y=k*3.18
        if k%3==1 or near:
            block(x,y,z,w+.229,.245,d+.201,iron,paint)
        for side in ([0,1,2,3] if near else [0 if z<-8 else 2,1 if x<0 else 3]):
            nx,nz=[(0,1),(1,0),(0,-1),(-1,0)][side]
            span=w if nz else d
            count=max(1,int(span/(1.69 if near else 2.68)))
            for j in range(count):
                u=span*((j+.5)/count-.5)
                v=span/count*(.736 if near else .59)
                a,b=x+nz*u+nx*(w/2+.022),z-nx*u+nz*(d/2+.022)
                c=pick([amber,gold,ice,mint]) if rng.random()<.42 else None
                if c or near:
                    col=dim(c,rnd(.051,.41) if near else rnd(.023,.171)) if c else 0x102034
                    block(a,y+1.56,b,v if nz else .096,1.46 if near else .93,v if nx else .096,col,bulb if c else glass)
                    if c and not near:
                        block(a+nx*.06,y+1.56,b+nz*.06,.09,1.07,.09,black,paint)
                if near:
                    block(a+.061*nx,y+1.47,b+.061*nz,.117,1.81,.119,black,steel)
                    block(a+.061*nx,y+.778,b+.061*nz,v+.131 if nz else .263,.109,v+.131 if nx else .264,tin,paint)
                    if rng.random()<.45:
                        block(a+.21*nx,y+.58,b+.21*nz,.8 if nz else .43,.49,.79 if nx else .43,tin,paint)
                        for r in range(5):block(a+.437*nx,y+.435+r*.065,b+.437*nz,.56 if nz else .037,.038,.56 if nx else .037,black)
    if not near:
        # Set-back plant rooms and projecting ribs break up the large bankside towers.
        for s in [-1,1]:
            u=x+s*(w*.5+.124)
            a=z-d*.412
            b=z+d*.412
            block(u,h*.482,a,.446,h*.968,.619,roof,steel)
            block(u,h*.472,b,.418,h*.949,.282,iron,steel)
            for j in range(2,int(h/3.18),3):
                y=j*3.18
                block(u,y,z,1.012,1.014,d-.39,roof,paint)
                block(u+.537*s,y+.164,z,.112,.093,d-.747,dim(ice if x>0 else gold,.39),bulb)
            block(x+s*w*.38,h*.45,z+d*.501,.28,h*.924,.38,roof,steel)
        if h>23:
            block(x,h+1.441,z,w*.54,2.971,d*.52,blue,paint)
            block(x,h+2.579,z,w*.586,.292,d*.564,dim(ice,.393),bulb)
    if near:
        for s in (-1,1):
            u=x+s*(w/2+.09)
            alley = s in clear_sides
            for v in (z-d*.42,z+d*.42):
                if alley:
                    # Return into the service chase above the full-height walking prism.
                    beam((u-s*.137,2.28,v),(u,2.43,v),.103,iron)
                beam((u,2.43 if alley else 0,v),(u,h+.71,v),.103,iron)
                for y in range(3 if alley else 1,int(h),2):
                    beam((u,y,v),(u,y+.084,v),.129,tin)
                    block(u,y+.031,v,.402,.062,.115,iron,steel)
        block(x,1.48,z+d/2+.04,w-.23,2.94,.079,iron,steel)
        for j in range(4):
            for s in [-1,1]:
                lip=.034 if s in clear_sides else .164
                block(x+s*w/2,1.+j*.39,z,lip,.083,d-.16,black,paint)

def ground():
    batch('tarmac','Quay')
    for i in range(-20,22):
        for j in range(-32,11):
            def tile(i,j):
                return (i*.6,.006*sin(i*2+j)*cos(j*5-i*.7),j*.6)
            corners=(tile(i,j),tile(i,j+1),tile(i+1,j+1),tile(i+1,j))
            # Interpolated city coordinates make shelter edges identical for both eyes.
            quad(*corners,ivory,uv=[(x+16,z+24) for x,y,z in corners])
    quad((-145,-.62,65),(145,-.62,65),(145,-.62,-145),(-145,-.62,-145),blue,1)
    batch('paving')
    block(0,-.391,-6,26,.72,26,iron)
    for s in [-1,1]:
        for j in range(14):
            z=-j*.798-.47
            x=s*1.78
            block(x,.018,z,.202,.058,.776,0x85837a)
            if j%3==1:
                block(x-s*.238,.008,z,.226,.018,.557,black)
                for i in range(11):
                    block(x-s*.238,.022,z-.249+i*.049,.228,.021,.013,tin,steel)
            if j%4==0:block(x-s*.318,.011,z,.069,.011,.556,ochre,paint)
    for j in range(12):
        plate(.228,.015,-.72-j*.838,.091,.02,.22,.04,dim(ivory,.58),paint)
    for j in range(14):
        x=-1.121+j*.174
        block(x,.029,-.172,.148,.046,.284,tin,steel)
    batch('dome')
    ring(0,0,0,[(136*cos(t*.1),136*sin(t*.1)) for t in range(-15,17)],black,ink,36)
    block(0,136,0,48,.5,48,black,ink)
    block(0,-120,0,210,.5,210,black,ink)

def city(proxy=False):
    ground()
    shop(proxy)
    stalls()
    for i,(x,z,w,d,h) in enumerate([(-7,1.4,5.6,11,22),(6.1,-5.41,3.86,6.31,15.72),
                                     (-6.74,-5.78,5.03,3.23,12.61),(8.14,6.53,9.28,2.37,25.8)]):
        batch('house'+str(i))
        facade(x,z,w,d,h,True,clear_sides={1:(1,),2:(-1,1)}.get(i,()))
    batch('west')
    sign(-3.906,6.78,-1.3,'夜市',1.13,amber,1,True)
    # Keep the whole box above the passage and let it face the approaching lane.
    sign(-4.031,3.95,-4.127,'潮汐',.573,ice,1)
    for z in [-4.65,-3.57]:
        block(-4.164,3.95,z,.204,.446,.077,iron,steel)
    sign(4.042,5.88,-4.18,'花茶',.983,pink,3,True)
    sign(6.33,2.21,-2.154,'九里夜市',.606,mint)
    batch('horizon')
    for s in [-1,1]:
        for j in range(8):
            facade(s*rnd(17,23),-18+j*6.3,rnd(4.1,8),5.8,rnd(14.5,51))
    for j in range(10):
        facade(j*7.6-35,rnd(13,16),7.31,6.5,rnd(16,46))
        facade(j*8-38,rnd(-51,-46),6.6,6.3,rnd(11,32))
    for i in range(15):
        x=13.67*cos(i*.45)
        z=-8+17*sin(i*.45)
        if abs(x)>10:lamp(x,6.18,z,pick([amber,pink,ice]),7,1,1.19)

if __name__=='__main__':
    import argparse
    import mesh
    parser=argparse.ArgumentParser()
    parser.add_argument('--proxies',type=Path,help='write only tabletop occluders to this scratch directory')
    proxies=parser.parse_args().proxies
    if proxies and proxies.resolve()==OUT.resolve():parser.error('use a separate scratch directory')
    city(bool(proxies))
    bridge()
    viaduct()
    horizon()
    beacons()
    alley()
    details(bool(proxies))
    if proxies:
        # Keep the occluder order and broad silhouettes stable for distant coplanar edges.
        mesh.OUT=proxies
        for name in ('shop','galley'):meshes[name].bake()
    else:
        profile()
        shore()
        weather()
        finish()
