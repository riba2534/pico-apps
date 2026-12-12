"""Occupied quay terraces and suspended access between the breakwater towers."""
from market import *

def frontage(x,z,side,levels,bays,lit,deep):
    # A recessed room behind the columns. Panes are solid tinted glass or a warm recess.
    nx,nz=[(0,1),(1,0),(0,-1),(-1,0)][side]
    span=bays*1.67
    h=2.84
    def p(u,y,d):return (x+u*nz+d*nx,y,z-u*nx+d*nz)
    def slab(u,y,d,w,t,f,c,k=paint):
        # Recessed lower panes are shaded by the balcony. Keep the city light budget fixed.
        if k==bulb and t>1:
            block(*p(u,y,d),w if nz else f,t,f if nz else w,dim(c,.31),k,top=dim(c,1.42))
        else:block(*p(u,y,d),w if nz else f,t,f if nz else w,c,k)
    for j in range(levels):
        y=.12+j*h
        offset=-.86*(j//2)
        slab(0,y+1.286,offset-1.584,span,2.94,3.2,iron,stone)
        slab(0,y+2.71,offset+.513,span+.382,.23,1.479,dim(tin,.49) if j%3 else dim(blue,.51))
        slab(0,y+.19,offset+.306,span+.147,.383,1.231,blue if j%3 else iron)
        slab(0,y+2.489,offset+.651,span,.123,.189,black)
        for i in range(bays):
            u=(i-(bays-1)/2)*1.67
            value=rnd(.072,.674)
            c=dim(pick([lit,lit,ice,gold]),value) if value>.21 else black
            slab(u,y+1.537,offset+.083,1.481,1.517,.167,c,bulb if value>.21 else glass)
            bay=(5*i+3*j+(1 if deep else 0))%7
            bar=-.213 if bay in (1,4) else .204
            slab(u+bar,y+1.55,offset+.203,.077,1.569,.114,iron,steel)
            # Unevenly raised shutters, wall units and drawn curtains break the arcade.
            if bay in (0,1,5):
                drop=(.58,.82,.33)[(i+2*j)%3]
                slab(u,y+2.299-drop*.5,offset+.254,1.471,drop,.064,0x39434a if j%2 else blue)
                slab(u,y+2.295-drop,offset+.284,1.467,.056,.098,tin,steel)
            elif bay==2:
                slab(u-.43,y+1.587,offset+.271,.53,1.43,.09,dim(teak,.53),cloth)
                slab(u-.168,y+1.587,offset+.287,.061,1.427,.108,teak,cloth)
            elif bay==3:
                slab(u,y+1.369,offset+.261,1.43,.089,.106,iron,steel)
            if deep:
                slab(u-.791,y+1.562,offset+.387,.156,2.31,.48,blue if j%2 else iron)
                slab(u,y+.682,offset+.427,1.462,.188,.744,teak if j%2 else tin)
                if (i+j)%3==1:
                    slab(u-.176,y+1.014,offset+.536,.721,.59,.532,0x64351d if j%2 else blue)
                    slab(u-.176,y+1.172,offset+.818,.562,.041,.04,teak)
                else:
                    slab(u-.329,y+2.103,offset+.626,.469,.513,.445,black)
                    slab(u-.329,y+1.868,offset+.626,.441,.099,.407,dim(lit,.78),bulb)
            if not i%3:
                slab(u,y+2.516,offset+1.104,1.447,.094,.184,dim(lit,.9),bulb)
                lamp(*p(u,y+2.336,offset+1.101),lit,4.53,.73 if deep else .45,.87)
        if j%2==0:
            for k in range(bays+1):
                u=(k-bays*.5)*1.67
                slab(u,y+.811,offset+1.026,.056,1.22,.056,tin)
            slab(0,y+1.389,offset+1.026,span+.27,.062,.079,tin)
            slab(0,y+.646,offset+1.026,span+.251,.223,.078,dim(ochre,.7) if j else dim(blue,.8))
    for s in [-1,1]:
        u=s*(span*.5+.096)
        beam(p(u,-.82,.238),p(u,levels*h+.054,.238),.133,iron)
        for j in range(levels):
            beam(p(u,h*j+.238,.238),p(u,h*j+.453,.238),.179,ochre,paint)
    for i in range(bays//2):
        pos=p(2.38*(i-(bays//2-1)*.5),levels*h,-2.187)
        ring(*pos,[(.604,-.26),(.803,.352),(.803,1.775),(.621,2.044),(.01,2.061)],tin,steel,10)
        ring(*pos,[(.812,.856),(.812,1.418)],blue,paint,10)

def corridor(a,b,y,z,lit):
    x=(a+b)/2
    w=b-a
    for t in [-1.321,1.293]:block(x,y+t,z,w,.327,2.373,iron,steel)
    block(x,y,z,w,2.293,1.61,black,glass)
    count=ceil(w/1.674)
    d=w/count
    for j in range(count):
        u=a+d*(j+.5)
        block(u,y,z+.857,d*.919,1.958,.113,dim(lit,rnd(.098,.481)),bulb)
        beam((u-d*.5,y-1.236,z+1.094),(u+d*.5,y+1.236,z+1.094),.084,tin,steel,5)
    block(x,y-.481,z+1.021,w,.137,.18,iron,steel)

def shore():
    batch('eastbank')
    frontage(13.97,-16.972,3,4,4,gold,True)
    sign(12.481,6.75,-19.602,'潮汐电台',1.026,amber,3,True)
    sign(13.72,4.314,-20.574,'北港',.873,ice,2)
    frontage(13.817,.77,3,3,7,ice,False)
    batch('westbank')
    frontage(-12.64,-17.12,1,3,4,ice,True)
    sign(-11.2,6.326,-19.724,'九里水站',.939,mint,1,True)
    sign(-12.884,4.307,-20.562,'夜市',.783,gold,2)
    frontage(-12.77,.74,1,4,7,gold,False)
    for side in [-1,1]:
        for h in [4.4,7.867]:
            a=12.481 if side==1 else -11.2
            beam((a,h,-19.643),(a+side*2.821,h,-19.643),.082,tin)
        # Both ends of the tram pass through a masonry arch.
        x=13.87*side
        for z in [-9.44,-13.993]:
            block(x,4.981,z,2.216,10.113,.585,iron)
            beam((x-.97*side,1.096,z),(x-.97*side,9.48,z),.148,blue,paint)
        block(x,10.1,-11.721,2.21,1.619,5.24,blue,paint)
        block(x-1.12*side,9.637,-11.721,.092,.139,4.616,dim(ice,.87),bulb)
        for j in range(3):
            block(x-1.14*side,8.722-j*1.23,-9.461,.083,.651,.419,ochre,paint)
    batch('tidelock')
    # A second, active dock behind the lifting cranes. Leave a sightline through the middle.
    for s in [-1,1]:
        frontage(11.3*s,-39.72,0,3,6,gold if s<0 else ice,False)
        if s>0:corridor(5,18,12.6,-43.633,ice)
        else:corridor(-20,-6,15.44,-43.612,gold)
        block(13.51*s,-.267,-39.593,26.,1.101,6.96,iron)
        for j in range(4):
            x=s*(23.592+j*5.14)
            z=-36.08
            h=10.1+3.41*j
            ring(x,-.46,z,[(2.08,0),(2.516,2.249),(2.012,h),(1.629,h+1.388),(.056,h+1.473)],blue,paint,10)
            for y in (2.148,h-1.341,h+.131):
                ring(x,y,z,[(2.327,0),(2.327,.299)],dim(gold if j%2 else mint,.612),bulb,10)
            for k in [-1,1]:
                beam((x+k*1.191,h,z),(x+k*1.191,h+3.61,z),.107,tin)
                beam((x+k*1.191,h+3.56,z),(x+k*1.191,h+4.191,z),.16,pink,bulb)
            if j==1:
                if s>0:corridor(20.,35.,9.,-37.322,amber)
                else:corridor(-36.,-20.,9.,-37.322,ice)
        # A distant ferry terminal bridges the gap behind the shipping lane.
        for j in range(5):
            a=(42.4+3.41*j)*s
            b=-31.6+2.29*j
            h=15.24+4.177*((j+2)%3)
            block(a,h*.5,b,5.271,h,6.811,blue if j%2 else iron)
            for y in [4.35,h-2.21,h-.477]:
                block(a,y,b,5.344,.337,6.882,dim(gold if j%2 else ice,.584),bulb)
            beam((a,h,b),(a,h+3.78,b),.157,tin)
            beam((a,h+3.75,b),(a,h+4.214,b),.239,pink,bulb)
        sign(6.474*s,6.61,-38.243,'北港' if s<0 else '水站',1.568,amber if s<0 else mint,0,True)
    # Beacon's cantilever service deck, tide scale and illuminated central nameplate.
    x,z=1.36,-36.18
    for i in range(4):
        a=i*pi*.5
        beam((x+2.276*cos(a),2.938,z+2.276*sin(a)),(x+3.693*cos(a),5.184,z+3.693*sin(a)),.163,iron)
    beam((x,5.064,z),(x,5.351,z),3.924,tin,steel,20)
    for j in range(12):
        a=j*pi/6
        u=x+3.757*cos(a)
        v=z+3.757*sin(a)
        beam((u,5.339,v),(u,6.451,v),.063,tin)
        if j%3==1:
            beam((u,5.956,v),(u,6.473,v),.12,gold,bulb)
            lamp(u,6.352,v,gold,4.626,.78,1.08)
    ring(x,6.332,z,[(3.826,0),(3.826,.119)],blue,paint,20)
    sign(x,12.482,z+1.631,'潮汐港',1.814,amber,0,True)
    for i in range(7):
        block(x,1.448+i*.448,z+2.961,1.711 if i%3==0 else .89,.173,.147,
              dim(mint,.86 if i%3==0 else .42),bulb)
    # Supply rails along the far bank, below the suspended rooms.
    for s in [-1,1]:
        for i in range(6):
            u=(4.748+4.093*i)*s
            block(u,1.029,-36.702,3.761,1.881,1.494,0x242329,paint,top=pick([red,ochre,blue]))
            for j in range(6):block(u-1.529+j*.58,1.036,-35.923,.124,1.732,.083,iron,steel)
    batch('crossroad',detail=21)
    for x,side in [(-3.49,-1),(4.86,1)]:
        for d in [-1,1]:
            beam((x+d*.471,2.52,-12.429),(x+d*.471,4.97,-12.429),.092,ochre,paint)
        for j in range(4):
            block(x,1.13+j*.573,-12.454,.799,.072,.067,tin,steel)
        sign(x,3.32,-12.491,'夜市',.401,gold,2)
        sign(x+side*1.836,4.718,-9.738,'上行',.606,ice)
        beam((x+side*1.836,5.,-9.738),(x+side*1.836,5.871,-10.222),.052,tin)
    for d in [-1,1]:
        for j in range(3):
            x=d*(1.871+j*.213)
            y=5.044+.047*(j%2)
            r=[.077,.09,.067][j]
            c=red if j==1 else blue if j==2 else iron
            a=-10.184-.093*((j+d)%3)
            beam((x,y,a),(x,y,-13.63),r,dim(c,.61),paint,end=c)
            beam((x,y,a),(x,y,a+.114),r+.025,0x615038,steel,8,end=tin)
            beam((x,y,a+.113),(x,y,a+.16),r*.84,0x131d23,cloth,8)
            for z in [-10.625,-12.823]:
                beam((x,y,z),(x,y,z-.12),r+.021,dim(ochre,.48) if j==1 else tin,steel)
        for z in [-10.677,-12.883]:
            block(2.08*d,4.912,z,.765,.052,.156,dim(iron,.4),paint,top=tin)
            for s in (-1,1):block(2.08*d+s*.352,5.234,z,.052,.642,.116,iron,steel)
    for x in (-4.63,5.083):
        sign(x,2.57,-17.56,'03' if x<0 else '04',.461,amber,2)
        beam((x,2.81,-17.56),(x,3.169,-17.44),.036,tin)
