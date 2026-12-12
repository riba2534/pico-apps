"""Continuous scene-space clearance: sweep a 36 cm body up to maximum standing eye height."""
from mesh import OUT, np

def triangles(path):
    data=path.read_bytes()
    count=int.from_bytes(data[4:8],'little')
    vertices=np.frombuffer(data,'<f4',count=count*12,offset=36).reshape(-1,12)
    indices=np.frombuffer(data,'<u4',offset=36+count*48).reshape(-1,3)
    return vertices[indices,:3].astype('d')

def contacts(faces,start,end,half):
    # Sweep along one straight section. Face normals of the swept box are
    # pairwise crosses of its four generators. The remaining axes come from
    # triangle edges crossed with those generators and the triangle normal.
    a,b=np.array(start),np.array(end)
    lo,hi=np.minimum(a,b)-half,np.maximum(a,b)+half
    tri=faces[((faces.max(1)>=lo)&(faces.min(1)<=hi)).all(1)]-(a+b)*.5
    if not len(tri):return 0
    axes=np.vstack((np.diag(half),(b-a)*.5))
    edges=np.roll(tri,1,axis=1)-tri
    def separated(axis):
        dots=np.einsum('ijk,ik->ij',tri,axis)
        extent=np.abs(axis@axes.T).sum(1)+1e-8
        return (dots.min(1)>extent)|(dots.max(1)<-extent)
    reject=separated(np.cross(edges[:,0],edges[:,1]))
    for i,axis in enumerate(axes):
        for edge in edges.transpose(1,0,2):reject|=separated(np.cross(edge,axis))
        for other in axes[:i]:
            normal=np.broadcast_to(np.cross(axis,other),(len(tri),3))
            reject|=separated(normal)
    return int((~reject).sum())

def flight(x):
    return [(x,0,-8.042),(x,0,-8.4),(x,.485,-9.2),(x,3.4,-15.03),(x,3.4,-16.04)]

def body(faces,path):
    lift=np.array([0,(.259+2.11)*.5,0])
    half=np.array([.18,(2.11-.259)*.5,.18])
    return sum(contacts(faces,a+lift,b+lift,half) for a,b in zip(path,path[1:]))

def main():
    west,east=-6.5,9.8
    loop=[(-.21,0,3.86),(.04,0,3.86),(.04,0,-1.31),(1.02,0,-1.31),(.04,0,-1.31),
          (.04,0,-3.1),(-2.14,0,-3.1),(.04,0,-3.1),(.04,0,-9.32),(-1.05,0,-9.32),
          (.04,0,-9.32),(.04,0,-17.68),(1.76,0,-17.68),(1.76,0,-18.32),
          (1.76,0,-17.16),(3,0,-17.16),(.04,0,-17.16),(.04,0,-8.042),
          *flight(west),(3,3.4,-16.04),(3,3.4,-16.64),(3,3.4,-16.04),
          *flight(east)[::-1][:-1],(east,0,3.12),(-.21,0,3.12),(-.21,0,3.86)]
    paths={'loop':loop}
    for x in [west,east]:
        for side in [-1,1]:
            lane=x+side*.68
            paths['edge %.3f'%lane]=flight(lane)+[(lane,3.4,-17.2)]
    # Check stanchion collars even at the limits of the landing. Skip the bell's
    # .41 m exclusion circle at x=3 on the seaward side.
    paths['deck inland']=[(-7.18,3.4,-15.48),(10.48,3.4,-15.48)]
    paths['deck seaward west']=[(-7.18,3.4,-17.2),(2.59,3.4,-17.2)]
    paths['deck seaward east']=[(3.41,3.4,-17.2),(10.48,3.4,-17.2)]
    paths['low east pipe']=[(8.438,0,-2.7598),(8.238,0,-2.7598)]
    paths['west service lane']=[(-9.462,0,-7.86),(-9.462,0,-4.372)]
    paths['west cabinet gap']=[(-3.79,0,-4.372),(-4.018,0,-4.372)]
    for z in [-4.109,-4.05]:
        paths['alley %.3f'%z]=[(.04,0,z),(-3.36,0,z)]
    # Natural head motion from the three oblique approaches. Keep 20 mm of
    # local clearance even at the high eye and along the lowered galley path.
    eyes=[
        ((8.438,y,-4.26),(8.238,y,-4.26)) for y in (1.61,1.63,2.11)
    ]+[
        ((8.438,y,-2.7598),(8.238,y,-2.7598)) for y in (1.04,1.61,2.04)
    ]+[
        ((-9.51,y,-7.86),(-9.51,y,-4.374)) for y in (1.04,1.61,2.04)
    ]+[
        ((-3.79,y,-4.382),(-4.018,y,-4.382)) for y in (1.04,1.61,2.04)
    ]+[
        ((x,y,-17.45),(x,y,-17.65)) for x in (-4.63,5.083) for y in (1.61,1.99,2.11)
    ]+[
        ((-2.68,y,2.459),(-2.88,y,2.459)) for y in (1.38,1.61)
    ]+[
        ((2.36,1.61,-.39),(2.36,2.11,-.39)),
        ((2.16,1.87,-.39),(2.56,1.87,-.39)),
        ((2.16,2.11,-.39),(2.56,2.11,-.39))
    ]
    total=0
    collisions=[]
    for line in (OUT/'city.txt').read_text().splitlines():
        name,material,motion,_=line.split()
        if material!='Surface' or not (motion=='fixed' or motion.startswith('key')):continue
        faces=triangles(OUT/(name+'.nh'))
        total+=len(faces)
        # Fast rejection before running the swept test for each leg.
        low,high=faces.min(1),faces.max(1)
        for start,end in eyes:
            hits=contacts(faces,start,end,np.full(3,.02))
            if hits:collisions.append(('eye',start,name,hits))
        for label,path in paths.items():
            bounds=np.array(path)
            lo=bounds.min(0)-[.18,-.259,.18]
            hi=bounds.max(0)+[.18,2.11,.18]
            possible=faces[((low<=hi)&(high>=lo)).all(1)]
            if len(possible):
                hits=body(possible,path)
                if hits:collisions.append((label,name,hits))
    print('Continuous sweep',total,'static/key triangles;',len(loop)-1,'loop segments; 4 stair edges; 3 deck edges; 2 alley depths; height 0.259..2.110 m')
    assert not collisions,collisions
    print('Swept contacts 0 including',len(eyes),'eye tracks')

if __name__=='__main__':main()
