#!/usr/bin/env -S uv run python3
# /// script
# dependencies = ["numpy==2.5.5", "pillow==13.0.0"]
# ///
"""从发布用 llm 原始缓冲生成机位样张。可读 JVM 回放输出的逐实体矩阵。"""
import sys
import ctypes as C
from pathlib import Path
import numpy as np
from PIL import Image

assets=Path(__file__).resolve().parents[1]/"app/src/main/assets"
draw=C.CDLL(sys.argv[1]).draw
out=Path(sys.argv[2])
out.mkdir(parents=True,exist_ok=True)
white=np.ones((1,1,3),'f')
maple=(np.array(Image.open(assets/'maple.png'),dtype='f')/255)**2.2


def unit(p):
    return p/np.linalg.norm(p)


def shot(name,eye,aim,fov,angle=None):
    w,h=(3200,1800) if angle is None else (800,450)
    front=unit(np.subtract(aim,eye))
    right=unit(np.cross(front,[0,1,0]))
    view=np.array([right,np.cross(right,front),front]).T
    pixels=np.zeros((h,w,3),'f')
    depth=np.zeros((h,w),'f')

    def place(mesh,p=(0,0,0),matrix=np.eye(3)):
        data=(assets/(mesh+'.llm')).read_bytes()
        nv,ni=np.frombuffer(data,'<u4',2)
        v=np.frombuffer(data,'<f',int(nv)*12,32).reshape(-1,12)
        i=np.frombuffer(data,'<u4',ni,32+int(nv)*48)
        tex=maple if mesh=='maple' else white
        points=np.hstack([((v[:,:3]@matrix.T+p)-eye)@view,v[:,6:]]).astype('f',order='C')
        ptr=lambda arr:C.c_void_p(arr.ctypes.data)
        draw(ptr(points),ptr(i),int(ni),w,h,C.c_float(.5*w/np.tan(np.deg2rad(fov/2))),
             ptr(depth),ptr(pixels),ptr(tex),tex.shape[1],tex.shape[0])

    if angle is None:
        for m in ['hall','club','spares','maple']:
            place(m)
    if len(sys.argv)>3 and name!='lounge':
        frame='rack' if name=='rightRack' else name
        for line in (Path(sys.argv[3])/(frame+'.txt')).read_text().splitlines():
            key,*v=line.split()
            t=np.array(v,float)
            rotation=t[3:].reshape(3,3)
            if angle is None:
                place(key,t[:3],rotation)
            elif key=='pearl':
                c,s=np.cos(angle),np.sin(angle)
                place(key,t[:3],np.array([[1,0,0],[0,c,-s],[0,s,c]])@rotation)
    else:
        for j in range(3):
            place('tile0',((j-1)*.225,.93,-18.39))
        place('sweep',(0,.55,-18.31))
        place('pearl',(.83,.833,.09))
        for row in range(4):
            for i in range(row+1):
                x,z=.3048*(i-.5*row),-18.9-row*.264
                place('pin',(x,0,z))
                place('shade',(x,.002,z),np.diag([.099,1,.134]))
    display=pixels.clip(0,1)**(1/2.2)*255
    if angle is not None:
        return display@np.array([.2126,.7152,.0722]),depth
    im=Image.fromarray(display.astype('uint8'))
    im.resize((w//2,h//2),Image.Resampling.LANCZOS).save(out/(name+'.png'))


def oblique():
    # 固定球心，逐帧绕滚动轴旋转 0.1 度。单采样、无降采样，剔除最外圈剪影。
    center=np.array([.83,.833,.09])
    y,x=np.mgrid[0:450,0:800]
    radius=.108*400/np.tan(np.deg2rad(24))/np.sqrt(.58**2-.108**2)
    mask=np.hypot(x-400,y-225)<.94*radius
    lines=['azimuth_deg,step_deg,pixels,holes,mean_luma_diff,p99_luma_diff,max_luma_diff']
    for degrees in [-83,-4,60]:
        j=np.deg2rad(degrees)
        eye=center+.58*unit(np.array([np.sin(j),.24,np.cos(j)]))
        diffs=[]
        holes=0
        for k in range(13):
            display,depth=shot('rack',eye,center,48,np.deg2rad(.1*k))
            holes+=np.count_nonzero(depth[mask]<=0)
            if k:
                diffs.append(abs(display[mask]-previous))
            previous=display[mask]
        diff=np.concatenate(diffs)
        lines.append(f'{degrees},0.1,{len(diff)},{holes},{diff.mean():.3f},'
                     f'{np.percentile(diff,99):.3f},{diff.max():.3f}')
        assert holes==0 and np.isfinite(diff).all()
    (out/'oblique.csv').write_text('\n'.join(lines)+'\n')


shot('rack',(.17,1.10,.418),(.82,.778,-.206),61)
shot('release',(0,1.45,1.1),(0,.46,-3),82)
shot('deck',(-.32,.43,-17.56),(0,.148,-19.24),58)
shot('lounge',(-.65,1.44,1.95),(.8,.96,4.87),91)
if len(sys.argv)>3:
    shot('rightRack',(1.40,1.08,.39),(.83,.78,-.19),59)
    shot('roll',(-.51,.40,-16.26),(0,.17,-18.6),48)
    shot('firstHit',(-.32,.43,-17.56),(0,.148,-19.24),58)
    shot('pit',(.04,.54,-19.31),(0,-.17,-20.37),79)
    shot('reset',(-.32,.43,-17.56),(0,.21,-19.24),62)
    shot('return',(.27,.46,.14),(.83,.55,.09),58)
    shot('gutter',(.14,.24,-15.43),(.662,.02,-16.5),50)
    oblique()
