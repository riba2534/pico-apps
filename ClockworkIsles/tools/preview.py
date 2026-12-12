#!/usr/bin/env -S uv run python3
"""Offline preflight only. Render actual APK asset records using tools/raster.cpp."""
import ctypes
import os
import subprocess
import sys
import tempfile

from build import *

def read():
    with (OUT/"models.bin").open("rb") as f:
        magic,n = struct.unpack("<ii",f.read(8))
        assert magic == 0x4b434c43
        for _ in range(n):
            name,v,i,*bounds = struct.unpack("<16sii6f",f.read(48))
            a = np.frombuffer(f.read(v*48),"<f4").reshape(v,12)
            b = np.frombuffer(f.read(i*4),"<i4")
            assert b.max()<v and b.min()>=0 and np.isfinite(a).all()
            meshes[name.rstrip(b"\0").decode()] = (a,b,np.array(bounds).reshape(2,3)*1000)
        assert not f.read(1)
    for line in (OUT/"parts.tsv").read_text().splitlines():
        parts.append(line.split("\t"))


def poses(level, assembled, time):
    yield "workshop", np.zeros(3), I, 1, 1
    yield "platen", np.zeros(3), I, 1, 1
    for fields in parts:
        if int(fields[0])!=level:
            continue
        key = fields[1]
        slot = int(fields[-1])
        lo,hi = meshes[key][2]
        motion = fields[-2]
        if motion!="still":
            a,b = meshes[motion][2]+[0,0,42 if motion=="pinion" else (58 if motion=="wheel" else 0)]
            lo,hi = np.minimum(lo,a),np.maximum(hi,b)
        r = rot(1,radians(float(fields[10])))
        center = np.array([(1 if slot%2 else -1)*(280 if slot%4<2 else 514),14.15,(1 if slot<4 else -1)*114])
        mount = center-r@[(lo[0]+hi[0])/2,lo[1],(lo[2]+hi[2])/2]
        stand = {"1_3":"pinRest","1_4":"wheelRest","0_3":"tinyRest","1_5":"roofRest",
                 "0_0":"rail","1_0":"rail"}.get(key,"foot" if key!="2_0" else "rail")
        yield stand,mount+[0,lo[1],0],r,1,1
        if int(key[2:])<assembled:
            mount = np.array(fields[3:6],float)
            r = I
        elif motion in ("pinion","wheel"):
            yield "shaftShade",mount+r@[0,lo[1]+.35,42 if motion=="pinion" else 74],r,hi[0],.52
        elif key in ("0_0","1_0","1_1","1_5"):
            yield "plateShade",center+[0,.35,0],r,hi[0],.52
        else:
            yield "shade",center+[0,.35,0],r,max(hi[0],hi[2])*1.08,.52
        yield key,mount,r,1,1
        if key=="0_2":
            for a in circle(8):
                yield "leaf",mount+r@a@[0,13,32],r@a@rot(0,.06+1.12*(.5-.5*cos(time*1.8))),1,1
        motion = fields[-2]
        if motion=="pollen":
            yield motion,mount,r@rot(1,time),1,1
        if motion in ("pinion","wheel"):
            yield motion,mount+r@[0,0,42 if motion=="pinion" else 58],r@rot(2,time*(32/18 if motion=="pinion" else -1)),1,1
        if motion=="fresnel":
            yield motion,mount,r@rot(1,time),1,1
            if time>0:
                yield "beam",mount,r@rot(1,time),1,.13


def render(path,eye,target,lens,level,assembled,time,size=(1440,960)):
    w,h = size[0]*2,size[1]*2
    rgb = np.zeros((h,w,3),np.float32)
    z = np.zeros((h,w),np.float32)
    f = np.subtract(target,eye)
    f = f/np.linalg.norm(f)
    right = np.cross(f,[0,1,0])
    right /= np.linalg.norm(right)
    view = np.array([right,np.cross(f,right),f]).T
    for key,c,r,s,alpha in sorted(poses(level,assembled,time),key=lambda p:-p[4]):
        v,i,_ = meshes[key]
        p = (v[:,:3]@r.T*(s*1000)+c-eye)@view
        a = v.copy()
        a[:,:2] = p[:,:2]/np.maximum(p[:,2:],.01)*lens*w + [w/2,h/2]
        a[:,2] = 1/np.maximum(p[:,2],.01)*np.sign(p[:,2])
        raster(w,h,*(ctypes.c_void_p(x.ctypes.data) for x in (rgb,z,tex,a,i)),len(i),ctypes.c_float(alpha))
    pixels = np.clip(rgb.reshape(h//2,2,w//2,2,3).mean((1,3)),0,1)**(1/2.2)
    Image.fromarray(np.uint8(pixels*255)).save(path)
    print(path.name,flush=True)


if __name__=="__main__":
    dest = Path(sys.argv[1])
    dest.mkdir(parents=True,exist_ok=True)
    read()
    tex = np.asarray(Image.open(OUT/"craft.png").convert("L"))
    with tempfile.TemporaryDirectory() as tmp:
        lib = os.path.join(tmp,"raster.so")
        subprocess.run(["c++","-std=c++17","-O2","-shared","-fPIC",str(Path(__file__).with_name("raster.cpp")),"-o",lib],check=True)
        raster = ctypes.CDLL(lib).raster
    if "--section" in sys.argv:
        # Inspection only. Exclude the foreground paddle cage and hub cap to see
        # the mating faces of the original gear triangles. No geometry is added.
        vertices,indices,bounds = meshes["wheel"]
        tri = indices.reshape(-1,3)
        keep = np.max(vertices[tri,2],axis=1)<.00251
        meshes["wheel"] = vertices,tri[keep].reshape(-1),bounds
        render(dest/"section.png",(17,96,183),(17,96,74),2.27,1,5,.44)
        sys.exit(0)
    render(dest/"intro.png",(0,338,585),(0,80,0),.51,0,0,0)
    render(dest/"bench.png",(0,590,770),(0,63,-5),.63,1,0,0)
    render(dest/"half.png",(185,313,375),(0,106,0),1.07,1,4,0)
    render(dest/"wheel.png",(183,207,371),(0,128,0),1.21,1,6,1.26)
    render(dest/"bloom.png",(98,278,320),(0,104,0),1.11,0,4,1.75)
    render(dest/"coast.png",(161,360,535),(0,210,0),.82,2,7,1.34)
    render(dest/"back.png",(-212,252,-327),(0,108,0),1.05,1,6,2.1)
    render(dest/"lens.png",(114,370,191),(0,305,0),1.12,2,6,0)
    render(dest/"gear.png",(52,113,221),(16,98,74),1.72,1,5,.44)
    render(dest/"engagement.png",(12,222,85),(16,95,74),1.55,1,5,.44)
    render(dest/"cradle.png",(-79,93,113),(-276,46,-110),1.38,1,0,0)
    render(dest/"craft.png",(-143,505,704),(266,70,-185),.68,1,0,0)
    if "--motion" in sys.argv:
        frames = []
        for i in range(48):
            path = dest/"frame.png"
            render(path,(149,201,334),(0,124,0),1.16,1,6,i*3*pi/192,(672,448))
            frames.append(Image.open(path).convert("P",palette=Image.Palette.ADAPTIVE))
        frames[0].save(dest/"drive.gif",save_all=True,append_images=frames[1:],duration=49,loop=0)
