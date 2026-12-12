#!/usr/bin/env -S uv run python3
# /// script
# dependencies = ["numpy==2.5.5", "pillow==13.0.0"]
# ///
"""Re-read the shipped meshes. Render sample views or the launcher artwork offline."""
import ctypes as ct
from io import BytesIO
import subprocess
import sys
import tempfile
from studio import assets, gzip, np, Image, Path, struct, norm, cos, sin, runway_lights, center_lights

out = Path(sys.argv[1])
out.mkdir(exist_ok=True,parents=True)
temp = tempfile.TemporaryDirectory()
lib = Path(temp.name)/"proof.so"
subprocess.run(["c++","-std=c++17","-O2","-shared","-fPIC",str(Path(__file__).with_suffix(".cpp")),"-o",str(lib)],check=True)
paint = ct.CDLL(str(lib)).paint
paint.argtypes = [ct.c_int,ct.c_int,ct.c_float]+[ct.c_void_p]*5+[ct.c_int]
paint.restype = None
texture = np.asarray(Image.open(assets/"surfaces.png").convert("L"))
assert texture.shape==(2048,2048)
stream = BytesIO(gzip.decompress((assets/"studio.pf").read_bytes()))
assert stream.read(4)==b"PF02"
pads = [struct.unpack("<5f",stream.read(20)) for _ in range(5)]
meshes = {}
for _ in range(struct.unpack("<i",stream.read(4))[0]):
    name,n,m,*bounds = struct.unpack("<16sii6f",stream.read(48))
    v = np.frombuffer(stream.read(48*n),"<f4").reshape(n,12)
    i = np.frombuffer(stream.read(4*m),"<i4")
    assert np.isfinite(v).all() and i.min()>=0 and i.max()<n and m%3==0
    assert v[:,6:8].min()>=0 and v[:,6:8].max()<1
    assert np.allclose(v[:,:3].min(0),bounds[:3]) and np.allclose(v[:,:3].max(0),bounds[3:])
    meshes[name.decode().rstrip("\x00")] = v,i
assert not stream.read()

# Measure both edges of every brass inlay against the crown of the decoded cymbal.
# The narrow vertical skirts can enter the body, but two top faces must never coincide.
for lane in (0,4):
    v,_ = meshes["face"+str(lane)]
    bands=v.reshape(-1,129,12)
    profile=bands[:9,0]
    rings=bands[13:].reshape(4,3,129,12)[:,:2]
    r=np.hypot(rings[...,0],rings[...,2])
    clearance=rings[...,1]-np.interp(r,profile[:,0],profile[:,1])
    print("cymbal",lane,"minInlayGapMm",round(float(clearance.min())*1000,3))
    assert clearance.min()>.00015


def rotation(pitch):
    return np.array([[1,0,0],[0,cos(pitch),-sin(pitch)],[0,sin(pitch),cos(pitch)]])


def aim(direction):
    forward = norm(np.array(direction,dtype=float))
    right = norm(np.cross(forward,[0,1,0]))
    return np.array([right,np.cross(right,forward),-forward]).T


def scene(name,eye,target,fov,play=False,icon=False):
    w,h = (2048,2048) if icon else (3200,2000)
    f = .5*h/np.tan(np.radians(.5*fov))
    depth = np.zeros((h,w),dtype=np.float32)
    rgba = np.zeros((h,w,4),dtype=np.uint8)
    view = aim(np.subtract(target,eye))@[ [1,0,0],[0,1,0],[0,0,-1] ]

    def draw(key,p=(0,0,0),rot=np.eye(3),size=1,target_depth=depth,target_color=rgba):
        v,idx = meshes[key]
        pts = v[:,:3]*size@rot.T+p
        data = np.column_stack(((pts-eye)@view,v[:,6:12])).astype(np.float32,order="C")
        paint(w,h,f,target_color.ctypes.data,target_depth.ctypes.data,texture.ctypes.data,data.ctypes.data,idx.ctypes.data,len(idx))

    if icon:
        draw("body1",(0,-.018,0))
        draw("face1",(0,-.018,0))
        for hand in range(2):
            sign = hand*2-1
            draw("stick"+str(hand),(-sign*.065,.031+hand*.032,.102),aim([sign*.78,.57,-.96]),[1.55,1.55,.96])
    else:
        for key in ["terminal","room","rack"]+["stand"+str(k) for k in range(5)]:
            draw(key)
        draw("flight",(1.5,2.18,-12.8))
        for k,(x,y,z,r,pitch) in enumerate(pads):
            for key in ["body","face"]:
                draw(key+str(k),(x,y,z),rotation(pitch))
            if play:
                draw("beacon"+str(k),(x,y,z),rotation(pitch))
        if play:
            rows = (out/("scene-"+play+".txt")).read_text().splitlines()
            print(name,"score from JVM simulation:",rows[0])
            rings=[]
            for row in rows[1:]:
                key,*nums = row.split()
                values = [float(x) for x in nums]
                if key.startswith('cue'):
                    item=(key,values[:3],rotation(pads[int(key[-1])][4]))
                    rings.append(item)
                    draw(*item)
                else:
                    d = values[3:]
                    draw(key,values[:3],aim(d),[1,1,np.linalg.norm(d)/.277])
            # Compare each projected marker with the final depth buffer, including sticks.
            isolated=np.zeros_like(depth)
            discard=np.zeros_like(rgba)
            for key,p,rot in rings:
                isolated.fill(0)
                draw(key,p,rot,target_depth=isolated,target_color=discard)
                mask=isolated>0
                area=np.count_nonzero(mask)
                visible=np.count_nonzero(depth[mask]==isolated[mask])
                lights=(np.asarray(runway_lights+center_lights)-eye)@view
                dots=lights[:,:2]/lights[:,2,None]
                points=(meshes[key][0][:,:3]@rot.T+p-eye)@view
                xy=points[:,:2]/points[:,2,None]
                lo,hi=xy.min(0),xy.max(0)
                margin=np.linalg.norm(np.maximum(np.maximum(lo-dots,dots-hi),0),axis=1)-.055/lights[:,2]
                print(name,key,"samples",area,"visible",round(visible/max(1,area),4),
                      "runwayClearancePx",round(margin.min()*f*.5,1))
                assert margin.min()>0,(name,key,"overlap with runway light")
            del isolated,discard
        draw("glass")
        draw("shadow")
    img = Image.fromarray(rgba).resize((w//2,h//2),Image.Resampling.LANCZOS)
    img.save(out/(name+".png"))
    print(name, "coverage",round((depth>0).mean(),4),flush=True)


# The outer strips mirror each other. Reserve a neutral sample for bare
# metal and opaque scenery at either texture origin, including a filter margin.
assert np.array_equal(texture[:512],texture[-1:-513:-1])
assert np.all(texture[:128,-128:]==255)

if "icon" in sys.argv:
    scene("foreground",(0,.32,.60),(0,-.015,0),46,icon=True)
    y,x = np.mgrid[-512:512,-512:512]/512
    glow = np.exp(-((x+.28)**2+(y+.22)**2)*1.5)
    rim = np.exp(-((x*x+(y+.04)**2-.59)**2)*1700)
    sky = np.array([11,14,37])+glow[:,:,None]*[10,113,143]+rim[:,:,None]*[51,125,137]
    Image.fromarray(sky.clip(0,255).astype('uint8')).save(out/"background.png")
else:
    scene("studio",(.46,.11,.73),(-.14,-.44,-.74),65)
    scene("snare",(-.118,-.31,-.048),(-.16,-.514,-.393),45)
    scene("brass",(.343,-.142,-.245),(.423,-.296,-.636),45)
    if (out/"scene-at.txt").exists():
        scene("score",(0,.02,.055),(0,-.345,-.58),79,"at")
    if (out/"scene-cross.txt").exists():
        scene("cross",(0,0,.055),(-.212,-.375,-.47),75,"cross")
        scene("down",(-.146,.016,-.106),(-.177,-.437,-.431),80,"cross")
    if (out/"scene-tom.txt").exists():
        scene("tom",(0,0,0),(0,-.286,-.71),71,"tom")
    scene("window",(0,.02,.28),(0,-.05,-1),64)
    scene("apron",(0,.23,-2.25),(1.38,-.61,-7.72),55)
    scene("pedal",(-.321,-.746,.036),(-.26,-1.06,-.432),61)
    scene("rake",(.285,-.171,-.263),(.427,-.26,-.636),49)
    scene("seams",(-.4,.14,.29),(.52,-.26,2.11),78)
    scene("reverse",(-.8,.21,-1.48),(0,-.43,-.19),60)
