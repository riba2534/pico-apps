#!/usr/bin/env -S uv run python3
"""Clip real mesh triangles against the entire binocular panel, including controls.
Run after testDebugUnitTest. The Kotlin tests export placement parameters in JUnit XML.
"""
from panels import world, np
from pathlib import Path
from xml.etree import ElementTree as ET
from math import sin,cos,degrees,atan

def clip(tris,origin,eye,side,forward,d,w,h,slope):
    # Orthonormal basis with panel normal at +Z. The pyramid apex is one
    # eye and its base is the entire physical panel. No sparse ray sampling.
    transform=np.array([side,[0.,1.,0.],forward]).T
    local=(tris-origin)@transform
    planes=np.array([[0,0,1,0], [0,0,-1,d],
                     [1,0,(w+eye)/d,-eye],[-1,0,(w-eye)/d,eye],
                     [0,1,h/d-slope,0],[0,-1,h/d+slope,0]])
    for plane in planes:
        local=local[((local@plane[:3]+plane[3])>=-1e-7).any(1)]
        if not len(local):return 0
    count=0
    for tri in local:
        poly=list(tri)
        for normal in planes:
            cut=[]
            a=poly[-1]
            va=a@normal[:3]+normal[3]
            for b in poly:
                vb=b@normal[:3]+normal[3]
                if (va<0)!=(vb<0):cut.append(a+(b-a)*(va/(va-vb)))
                if vb>=0:cut.append(b)
                a,va=b,vb
            poly=cut
            if not poly:break
        count+=bool(poly)
    return count

def main():
    reports=Path(__file__).resolve().parents[1]/'app/build/test-results/testDebugUnitTest'
    triangles=np.concatenate([t for name,motion,t in world()])
    lo,hi=triangles.min(1),triangles.max(1)
    count=0
    failures=[]
    for test in ['PanelPlacementTest','ReviewTest']:
        result=ET.parse(next(reports.glob('*.'+test+'.xml')))
        assert int(result.getroot().get('failures'))==0
        for row in result.findtext('system-out','').splitlines():
            if not row.startswith('placement '):continue
            _,label,seated,dock,*params=row.split()
            x,y,z,a,d,slope,width,free=map(float,params)
            count+=1
            origin=np.array([x,y,z])
            forward=np.array([-sin(a),0.,-cos(a)])
            side=np.array([cos(a),0.,-sin(a)])
            w=width/2
            h=w*(168 if dock=='true' else 760)/960
            centre=origin+forward*d+[0,d*slope,0]
            spread=abs(side)*w+[0,h,0]
            l=np.minimum(origin-.041,centre-spread)
            u=np.maximum(origin+.041,centre+spread)
            local=triangles[((lo<=u)&(hi>=l)).all(1)]
            hits=[clip(local,origin,eye,side,forward,d,w,h,slope) for eye in [-.04,-.032,0.,.032,.04]]
            print(label,'seat='+seated,'tip='+dock,'depth',d,'width',width,'height',round(2*h,5),
                  'angle',round(degrees(atan(slope)),2),'faces',hits)
            if any(hits):failures.append((label,seated,dock,hits))
    assert count>=152 and not failures,(count,failures)
    print(count,'placements,',count*5,'complete panel pyramids, no opaque static intersections')

if __name__=='__main__':main()
