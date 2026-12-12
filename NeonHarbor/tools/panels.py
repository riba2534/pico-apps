"""Conservative near-field occupancy for placing both interactive spatial panels.

One bit per 62.5 mm cell, x-major with vertical bit columns. A box around
each triangle also covers sloped rails, small dials and the button travel.
"""
from clearance import triangles, OUT, np
import zlib

SIZE=(384,432,96)
ORIGIN=(-11.,-20.,0.)

def world():
    for line in (OUT/'city.txt').read_text().splitlines():
        name,shader,motion,_=line.split()
        if shader!='Surface' or name=='dome':continue
        if motion not in ('fixed','dial','needle') and not motion.startswith('key'):continue
        t=triangles(OUT/(name+'.nh'))
        if motion=='dial':t+=[-2.449,1.193,-5.994]
        if motion=='needle':t+=[-2.489,1.327,-6.1]
        yield name,motion,t

def occupancy():
    grid=np.zeros(SIZE,dtype=np.bool_)
    for name,motion,t in world():
        lo=t.min(1)
        hi=t.max(1)
        if motion.startswith('key'):lo[:,1]-=.073
        if motion=='needle':hi[:,2]+=.212
        def cell(p):
            return np.clip(np.floor((p[:,[0,2,1]]-ORIGIN)*16).astype('i'),0,SIZE)
        low=cell(lo-.001)
        high=cell(hi+.001+1/16)
        keep=(low<high).all(1)
        for (x,z,y),(i,j,k) in zip(low[keep],high[keep]):grid[x:i,z:j,y:k]=True
    data=np.packbits(grid,axis=2,bitorder='little').tobytes()
    print('panel grid',len(data),'bytes in memory, occupied',int(grid.sum()))
    return data

if __name__=='__main__':
    data=occupancy()
    (OUT/'panels.z').write_bytes(zlib.compress(data,9))
