#!/usr/bin/env -S uv run python3
"""Read actual packed geometry. Test final states, moving crossings and insertion clearance."""
from itertools import combinations
from preview import *

def shape(name, pos, r=I):
    v,i,_ = meshes[name]
    return (v[:,:3].astype(float)*1000@r.T + pos)[i].reshape(-1,3,3)


def check_drive():
    """Use actual outer tooth contours, including chord error, rather than pitch circles."""
    centers = []
    profiles = []
    tolerance = 0
    for name,count,pitch,pivot in [("pinion",18,22.5,42),("wheel",32,40,58)]:
        row = next(p for p in parts if p[12]==name)
        centers.append(np.asarray(row[3:6],float)+[0,0,pivot])
        v = meshes[name][0][:,:3].astype(float)*1000
        outline = np.unique(v[np.abs(v[:,2]-2.12)<1e-4,:2],axis=0)
        angle = np.arctan2(outline[:,0],-outline[:,1])%tau
        outline = outline[angle.argsort()]
        radius = np.linalg.norm(outline,axis=1)
        crowns = radius>pitch+2.499
        assert np.sum(crowns & ~np.roll(crowns,1))==count and len(outline)%count==0
        assert abs(radius.min()-pitch+3.125)<1e-4 and abs(radius.max()-pitch-2.5)<1e-4
        # Bound all departures from nominal periodicity in the stored single precision points.
        error = max(np.linalg.norm(np.roll(outline,-i*(len(outline)//count),axis=0)
                    -outline@rot(2,i*tau/count)[:2,:2].T,axis=1).max() for i in range(count))
        tolerance += error
        profiles.append(outline)
        shaft = meshes[row[1]][0][:,:3].astype(float)*1000
        shaft_r = np.linalg.norm(shaft[shaft[:,2]>1,:2],axis=1).max()
        bore_r = np.linalg.norm(v[np.abs(v[:,2]+2.5)<1e-4,:2],axis=1).min()
        clearance = bore_r*cos(pi/32)-shaft_r
        end_play = pivot+2.5-shaft[:,2].max()
        assert .19<clearance<.23 and .29<end_play<.31
        print(name,count,"teeth; radial and end clearance mm",round(clearance,4),round(end_play,4))
    offset = centers[1]-centers[0]
    assert np.allclose(offset,[62.5,0,0])
    x,y = [np.linalg.norm(p,axis=1) for p in profiles]
    tips = offset[0]-max(x.min()+y.max(),x.max()+y.min())
    assert .624<tips<.626

    def edges(p,angle,origin,left):
        v = p@rot(2,angle)[:2,:2].T+origin
        w = np.roll(v,-1,axis=0)
        # Outside these windows the gap along x alone is at least 0.5 mm.
        valid = np.maximum(v[:,0],w[:,0])>19.5 if left else np.minimum(v[:,0],w[:,0])<25.5
        return v[valid],w[valid]
    def no_crossing(a,b):
        # A vertex-to-edge gap only represents contour clearance for disjoint edges.
        def side(line,p):
            d = line[1]-line[0]
            v = p[None,:,:]-line[0][:,None,:]
            return d[:,0,None]*v[:,:,1]-d[:,1,None]*v[:,:,0]
        ab = side(a,b[0])*side(a,b[1])
        ba = side(b,a[0])*side(b,a[1])
        assert not ((ab<0) & (ba.T<0)).any()
    def distance(a,b):
        start,end = b
        e = end-start
        delta = a[0][:,None,:]-start
        t = np.clip((delta*e).sum(2)/(e*e).sum(1),0,1)
        d = delta-t[:,:,None]*e
        return np.sqrt((d*d).sum(2).min())
    # A full wheel revolution repeats the same engagement 32 times. Nearest-sample
    # motion of either outline is bounded by tip radius times half the phase step.
    step = tau/(32*1024)
    gaps = []
    for i in range(1025):
        a = edges(profiles[0],i*step*32/18,0,True)
        b = edges(profiles[1],-i*step,offset[:2],False)
        no_crossing(a,b)
        gaps.append(min(distance(a,b),distance(b,a)))
    bound = (x.max()*32/18+y.max())*step*.5+tolerance
    print("centers mm",offset[0],"ratio -32/18; tip to root mm",round(tips,4),
          "1025 samples per tooth; flank gap range mm",round(min(gaps),4),round(max(gaps),4),
          "lower bound mm",round(min(gaps)-bound,4),flush=True)
    assert min(gaps)>bound and max(gaps)+bound<.17


def verify():
    errors = set()
    tests = 0

    def check(a,x,b,y):
        nonlocal tests
        tests += 1
        if (a,b) in errors:
            return
        if (x.max((0,1))<=y.min((0,1))+.01).any() or (y.max((0,1))<=x.min((0,1))+.01).any():
            return
        point = np.zeros(3)
        ptr = ctypes.c_void_p
        if crosses(ptr(x.ctypes.data),len(x),ptr(y.ctypes.data),len(y),ptr(point.ctypes.data)):
            print(a,b,"cross at mm",point.round(2),flush=True)
            errors.add((a,b))

    check_drive()
    stands = ("rail","foot","pinRest","wheelRest","tinyRest","roofRest")
    counts = []
    for level in range(3):
        rows = [p for p in parts if p[0]==str(level)]
        orders = []
        def visit(mask, path):
            if len(path)==len(rows):
                orders.append(path)
            for i,p in enumerate(rows):
                if not mask&(1<<i) and mask&int(p[8])==int(p[8]):
                    visit(mask|(1<<i),path+[p[1]])
        visit(0,[])
        assert orders
        counts.append(len(orders))
        stand = None
        for key,c,r,s,alpha in poses(level,0,0):
            if key in stands:
                stand = shape(key,c,r)
                assert abs(stand[:,:,1].min()-14.15)<.001
            elif "_" in key:
                assert stand is not None
                check("stand",stand,key,shape(key,c,r))
                stand = None
        for sample in range(65):
            t = sample*tau/32 if sample<33 else (sample-32)*tau/(32*32)
            if level!=1:
                t = sample*tau/64
            groups = {}
            for key,c,r,s,alpha in poses(level,7,t):
                if key in ("workshop","beam") or key in stands:
                    continue
                if key=="platen" or "_" in key:
                    group = key
                    groups[group] = []
                groups[group].append(shape(key,c,r))
            if level==0:
                petals = groups["0_2"][1:]
                for a,b in combinations(range(8),2):
                    check("petal"+str(a),petals[a],"petal"+str(b),petals[b])
            by_key = {k:np.concatenate(v) for k,v in groups.items()}
            if level==1:
                for key in ("1_3","1_4"):
                    check(key+" shaft",groups[key][0],key+" hub",groups[key][1])
                check("wheel rotor", groups["1_4"][1],"pinion rotor",groups["1_3"][1])
            if level==2:
                check("Fresnel",groups["2_5"][1],"posts",groups["2_5"][0])
            for (a,x),(b,y) in combinations(by_key.items(),2):
                if sample==0 or len(groups[a])>1 or len(groups[b])>1:
                    check(a,x,b,y)
            if not sample:
                for row in rows:
                    key = row[1]
                    way = [0,0,1] if int(row[11]) else [0,1,0]
                    for mm in (1,3,6,9,12,18,25,40,50,75,100):
                        path = by_key[key]+np.multiply(way,mm)
                        for b,y in by_key.items():
                            if b=="platen" or any(order.index(b)<order.index(key) for order in orders):
                                check(key+" approach",path,b,y)
    print("models",len(meshes),"parts",len(parts),"solutions",counts,"poses per level 65","pairs",tests,"errors",len(errors))
    return len(errors)


if __name__=="__main__":
    read()
    with tempfile.TemporaryDirectory() as tmp:
        lib = os.path.join(tmp,"check.so")
        subprocess.run(["c++","-std=c++17","-O2","-shared","-fPIC",str(Path(__file__).with_name("clearance.cpp")),"-o",lib],check=True)
        crosses = ctypes.CDLL(lib).crosses
    sys.exit(verify())
