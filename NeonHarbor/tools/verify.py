#!/usr/bin/env -S uv run python3
"""Check real-mesh head clearance along a full loop, textures and asset hashes."""
from mesh import OUT, np, Image
from clearance import main as swept_clearance
from math import ceil,hypot
from pathlib import Path
import hashlib
import sys

def route():
    # Each leg maintains a 0.36 m wide body. The two staircases overlap the pier in plan.
    path=[(.04,3.86,0),(.04,-18.04,0),(.04,-8.042,0),(-6.5,-8.042,0),
          (-6.5,-8.4,0),(-6.5,-15.2,3.4),(-6.5,-16.04,3.4),
          (9.8,-16.04,3.4),(9.8,-15.2,3.4),(9.8,-8.4,0),(9.8,3.12,0),
          (-.21,3.12,0),(-.21,3.86,0)]
    result=np.concatenate([np.linspace(a,b,1+ceil(hypot(b[0]-a[0],b[1]-a[1])/.093))
                           for a,b in zip(path,path[1:])])
    y=result[:,2]
    y[:]=np.minimum(3.4,y+.085*np.minimum(1.,y/.4))
    return result

def vertices(name):
    data=(OUT/(name+'.nh')).read_bytes()
    n=int.from_bytes(data[4:8],'little')
    return np.frombuffer(data,dtype='<f4',offset=36,count=n*12).reshape(-1,12)

def place_settings():
    shop,galley=vertices('shop'),vertices('galley')
    faces=np.frombuffer((OUT/'galley.nh').read_bytes(),'<u4',offset=36+galley.nbytes).reshape(-1,3)
    top=shop[(abs(shop[:,6]-5)<.5)&(shop[:,7]>1.5)]
    assert len(top)==48 and np.all(top[:,4]==1), 'flat tray tops'
    for z in [1.72,3.16,4.67]:
        tray=top[abs(top[:,2]-z)<.24]
        assert len(tray)==16 and np.allclose(tray[:,6:8]-[5,2],tray[:,[0,2]]-[-1.27,z],atol=1e-6)
        assert np.all(tray[:,1]==tray[0,1])
        bowl=shop[(shop[:,6]==4)&(abs(shop[:,0]+1.27)<.14)&(abs(shop[:,2]-z)<.14)]
        spoon=galley[(galley[:,6]==4)&(abs(galley[:,0]+1.49)<.05)&(abs(galley[:,2]-z-.129)<.03)]
        for piece in [bowl,spoon]:
            assert piece[:,1].min()==tray[0,1], 'ceramic support'
        for y in (tray[0,1],1.05):
            cap=(abs(galley[:,0]+1.49)<.02)&(abs(galley[:,2]-z-.129)<.012)&(abs(galley[:,1]-y)<1e-6)
            assert cap[faces].all(1).sum()==14, 'spoon cap'
        rods=shop[(shop[:,6]==5)&(abs(shop[:,0]+1.27)<.18)&(abs(shop[:,2]-z)<.16)&
                  (abs(shop[:,1]-1.1636)<.005)].reshape(2,9,2,12)
        ends=rods[:,-1]
        assert np.all(np.hypot(ends[:,:,0]+1.27,ends[:,:,2]-z)>.14), 'both tips must span the lip'
        assert np.allclose(rods[:,:,:,1].min(1),bowl[:,1].max(),atol=1e-6,rtol=0), 'chopstick support'
    print('three trays, ceramic feet and six rim supports passed')

def weather_and_wheels():
    # Bound each vertex over a whole animation cycle, including slant and quad tails.
    weather=vertices('weather').reshape(-1,4,12)
    drops=weather[weather[:,0,6]<11]
    steam=weather[weather[:,0,6]>11].reshape(3,19,2,4,12)
    for cards,z in zip(steam,[1.72,3.16,4.67]):
        assert np.all(cards[:,:,:,1]==np.array([1.135,1.135,1.321,1.321],'f')), 'steam origin'
        assert np.all(cards[:,:,:,7]==[0,0,1,1])
        assert np.all(cards[:,:,:,6]==np.arange(19)[:,None,None]*2+[12,13,13,12])
        radius=np.hypot(cards[:,:,:,0]+1.27,cards[:,:,:,2]-z)
        assert radius.max()+hypot(.022*.4,.010)<.126, 'steam footprint'
    seed=drops[:,:,6]
    fall=seed<7.8
    low=np.where(fall,seed-2.-5.46,0.)
    high=np.where(fall,seed-2.,0.)
    left=(drops[:,:,0]+.081*low).min(axis=1)
    right=(drops[:,:,0]+.081*high).max(axis=1)
    front=(drops[:,:,2]+.019*low).min(axis=1)
    back=(drops[:,:,2]+.019*high).max(axis=1)
    covers=[(0,3.12,7.1,6.32),(0,-11.72,25,3.51),(1.65,-16.35,18.28,2.3),
            (-3.11,-2.17,2.04,3.31),(3.11,-3.71,2.04,2.83),
            (-3.11,-6.12,2.04,3.31),(3.11,-7.44,2.04,3.31)]
    for x,z,w,d in covers:
        overlap=(left<x+w/2)&(right>x-w/2)&(front<z+d/2)&(back>z-d/2)
        if overlap.any():raise ValueError(('rain under cover',x,z,int(overlap.sum())))
    print('rain envelopes',len(drops),'including eave drips',int((~fall[:,0]).sum()),'shelters',len(covers))
    # The smallest tyre support radius for all possible roll angles is the
    # inradius of the tread polygon. Every road triangle lies within +/-6 mm.
    wheels=vertices('axle')
    for side in [-1,1]:
        rim=wheels[(np.abs(wheels[:,0] * side-.389)<.0001),1:3]
        assert len(rim)==22
        a=np.roll(rim,1,axis=0)
        radius=np.abs(a[:,0]*rim[:,1]-a[:,1]*rim[:,0])/np.linalg.norm(a-rim,axis=1)
        assert radius.min()>.193+.006
        assert np.linalg.norm(wheels[:,1:3],axis=1).max()<.206
    print('wheel tread inradius',round(float(radius.min()),6),'m; max axle to asphalt 0.199 m')

def verify():
    place_settings()
    weather_and_wheels()
    swept_clearance()
    points=route()
    failures=[]
    stats=[]
    for line in (OUT/'city.txt').read_text().splitlines():
        name,shader,motion,detail=line.split()
        data=(OUT/(name+'.nh')).read_bytes()
        v,i=np.frombuffer(data,dtype='<u4',offset=4,count=2)
        xyz=np.frombuffer(data,dtype='<f4',offset=36,count=v*12).reshape(-1,12)[:,:3]
        indices=np.frombuffer(data,dtype='<u4',offset=36+48*int(v)).reshape(-1,3)
        if len(indices)*3!=i or not np.isfinite(xyz).all(): raise ValueError(name)
        lo,hi=xyz.min(axis=0),xyz.max(axis=0)
        stats.append((name,v,i//3))
        if shader!='Surface' or motion!='fixed' or hi[1]<.23 or lo[1]>5.58:continue
        mesh=xyz[indices]
        a,b=mesh.min(axis=1),mesh.max(axis=1)
        # Conservative AABBs including thin pipes/railings. Broad diagonal members
        # use the separating-axis test against a body prism for confirmation.
        for x,z,h in points:
            center=np.array([x,h+1.163,z])
            half=np.array([.18,.904,.18])
            hits=(a[:,0]<x+.18)&(b[:,0]>x-.18)&(a[:,2]<z+.18)&(b[:,2]>z-.18)&(a[:,1]<h+2.067)&(b[:,1]>h+.259)
            for tri in mesh[hits]:
                edges=tri-np.roll(tri,1,axis=0)
                axes=np.vstack((np.cross(edges[0],edges[1]),*(np.cross(edges,axis) for axis in np.eye(3))))
                projected=(tri-center)@axes.T
                radius=np.abs(axes)@half
                if np.any((projected.min(axis=0)>radius)|(projected.max(axis=0)<-radius)):continue
                failures.append((name,round(float(x),2),round(float(z),2),tri.round(2).tolist()))
                break
            if failures and failures[-1][0]==name:break
    print('chunks',len(stats),'vertices',sum(int(s[1]) for s in stats),'triangles',sum(int(s[2]) for s in stats))
    print('body probes',len(points),'clearance 0.36 m wide, 0.259..2.067 m above path')
    if failures:raise ValueError(failures)
    for p in OUT.glob('*.png'):Image.open(p).verify()
    for p in (OUT.parent/'res').glob('*/*.png'):Image.open(p).verify()
    digest=''.join(hashlib.sha256(p.read_bytes()).hexdigest()+'  '+p.name+'\n' for p in sorted(OUT.iterdir()) if p.is_file())
    target=Path(__file__).parent/'assets.sha256'
    if '--record' in sys.argv:target.write_text(digest)
    if target.read_text()!=digest:raise ValueError('asset digest mismatch')
    print('All meshes, texture containers and asset checksums passed.')

if __name__=='__main__':verify()
