"""Tidal ferries, berthing fittings and landside cranes."""
from market import *
from goods import hoop
import mesh

def boat(name,hue):
    batch(name,motion=name)
    # Loft the chine, belt and gunwale from the same stations. Positive X points ahead.
    stations=[(-3.87,.62,.14),(-3.64,1.03,.086),(-2.8,1.27,.03),(-1.6,1.32,0),
              (1.31,1.32,0),(2.53,1.21,.09),(3.43,.934,.31),(4.06,.477,.518),(4.55,.018,.79)]
    for s in [-1,1]:
        def section(x,w,h):
            return [(x*.82,-1.08,s*w*.62),(x*.93,-.486,s*w*.956),(x*.98,.078+h*.84,s*w),
                    (x*.99,.182+h*.88,s*(w+.025)),(x,.458+h,s*w),(x,.527+h,s*w),
                    (x,.527+h,s*(w-.076)),(x,.39+h*.64,s*(w-.076)),(x,.39+h*.64,0)]
        rows=[section(*a) for a in stations]
        for j,(a,b) in enumerate(zip(rows,rows[1:])):
            for k,(c,mat) in enumerate([(0x813323,paint),(hue,paint),(black,cloth),(hue,paint),
                                       (ochre,paint),(tin,steel),(iron,steel),(0x855339,wood)]):
                quad(a[k],b[k],b[k+1],a[k+1],c,mat)
            # Bent rail with line tied through each stanchion.
            if j==0:prev=add(a[5],(0,.342,0))
            end=add(b[5],(0,.342,0))
            beam(b[5],end,.026,tin,steel,6)
            beam(prev,end,.025,tin,steel,6)
            mid=add(mul(add(prev,end),.5),(0,-.265,0))
            path([add(prev,(0,-.12,0)),mid,add(end,(0,-.12,0))],.015,0xb68755,cloth,5)
            prev=end
        for j,x in enumerate([-2.64,-1.04,.822,2.49]):
            z=s*(1.42 if j!=3 else 1.322)
            # Tyres suspended just outside the hull, roped to the deck.
            hoop((x,-.028,z),east,up,.281,.096,0x101820,cloth,16)
            for d in [-1,1]:
                path([(x+d*.25,.869,z-s*.126),(x+d*.09,.2,z+s*.089),
                      (x+d*.026,.134,z),(x+d*.126,.43,z-s*.042)],.018,teak,cloth,5)
        beam((3.37,.825,s*.781),(3.37,1.138,s*.781),.052,iron)
        beam((3.37,1.138,s*.781),(3.37,1.284,s*.781),.095,mint if s>0 else pink,bulb)
        for j in (-1,1):
            x=2.691*j
            beam((x,.441,s*.494),(x,.697,s*.494),.075,iron)
            beam((x,.687,s*.494),(x,.732,s*.494),.109,tin)
    for k,row in enumerate([stations[0],stations[-1]]):
        x,w,h=row
        quad((x*.84,-1.1,-w*.65),(x*.84,-1.1,w*.65),(x,.52+h,w),(x,.52+h,-w),hue,paint)
    # Separate lower lounge and offset upper wheelhouse, with a working deck aft.
    plate(-.086,.807,0,4.426,.836,1.928,.247,0xe1c18d if name=='boat' else 0x8ba8ae,paint,worn=True)
    plate(-.086,1.201,0,4.591,.132,2.087,.246,hue,paint,worn=True)
    plate(.491,1.688,0,2.495,.899,1.679,.257,iron,glass)
    plate(.491,2.162,0,2.89,.152,1.94,.266,hue,paint,worn=True)
    plate(.491,2.261,0,2.71,.066,1.831,.237,ivory,paint)
    for s in [-1,1]:
        for j in range(5):
            x=-1.46+j*.702
            beam((x,.886,s*.944),(x,.886,s*1.008),.167,iron,steel,12)
            beam((x,.886,s*1.005),(x,.886,s*1.036),.129,dim(ice,.21) if j%3 else black,
                 bulb if j%3 else glass,12)
        for j in range(4):
            x=-.319+j*.532
            block(x,1.726,s*.844,.485,.564,.039,iron,steel,top=tin)
            level=[.26,.52,.94,.39][j if name=='boat' else 3-j]
            block(x,1.726,s*.871,.418,.473,.031,dim(amber,level*.31),bulb,top=dim(gold,level*1.44))
            if j%2==0:block(x-.081,1.722,s*.896,.023,.475,.024,iron,steel)
            block(x,1.859,s*.896,.429,.022,.022,iron,steel)
            if j%2:block(x+.078,1.625,s*.893,.127,.275,.036,iron,glass)
        block(.47,1.356,s*.862,2.183,.096,.057,ochre,paint,top=tin)
        block(.47,2.049,s*.892,2.301,.074,.113,iron,steel)
        block(-.04,.622,s*.976,3.812,.071,.069,hue,paint,top=iron)
        for j in range(4):
            block(-1.109+j*.702,.902,s*.977,.056,.445,.041,iron,steel,top=dim(tin,.45))
        block(1.752,1.737,s*.324,.057,.53,.59,dim(amber,.14),bulb,top=dim(gold,.66))
        block(1.791,1.742,s*.362,.033,.557,.037,iron,steel)
    block(1.793,1.878,0,.039,.033,1.258,iron,steel)
    for s in [-1,1]:
        for a in [1.744,2.103]:
            beam((a,1.254,s*.919),(a,.509,s*1.182),.021,tin)
        for j in range(5):
            beam((1.744,1.163-j*.131,s*(.951+j*.046)),(2.103,1.163-j*.131,s*(.951+j*.046)),.019,tin)
        hoop((-.92,1.667,s*.637),up,south,.266,.052,red,paint)
        beam((-.959,1.216,s*.637),(-.959,1.933,s*.637),.038,iron)
        for j in range(3):
            block(-3.075,.528+.153*j,s*.408,.792,.144,.62,[red,teak,blue][j],paint)
        for x in (-3.276,-2.897):block(x,.682,s*.408,.045,.492,.638,black,cloth)
        beam((-1.487,1.242,s*.486),(-1.692,2.479,s*.486),.157,iron)
        beam((-1.674,2.371,s*.486),(-1.7,2.496,s*.486),.168,red,paint)
        beam((-1.89,1.283,s*.491),(.006,3.478,0),.021,black)
    beam((0,2.242,0),(0,3.663,0),.053,iron)
    beam((0,3.644,0),(0,3.82,0),.081,pink,bulb)
    beam((0,2.976,-.816),(0,2.976,.816),.036,tin)
    beam((0,2.921,.743),(0,3.114,.743),.079,mint,bulb)
    for i in range(3):
        ring(2.888,.536+i*.057,0,[(.276,0),(.296,.032),(.265,.057),(.211,.045),(.212,0)],teak,cloth,12)
    for j in range(4):
        block(.38+j*.173,2.317,0,.092,.096,1.32,iron,steel)
    if name=='ferry':
        # Rotate the return vessel about Y, including normals, without a per-frame transform.
        for i,(x,y,z,nx,ny,nz,*rest) in enumerate(mesh.m.v):
            mesh.m.v[i]=(-x,y,-z,-nx,ny,-nz,*rest)

def winch(x,z):
    for s in [-1,1]:
        c=x+5.75
        block(c,10.262,z+s*.73,1.96,.791,.36,iron,steel)
        beam((c,10.646,z+s*.68),(c,10.646,z+s*1.386),.364,black,steel,12)
        beam((c,10.646,z+s*1.39),(c,10.646,z+s*1.477),.42,ochre,paint,12)
        beam((c,10.646,z+s*1.47),(c,10.646,z+s*1.52),.16,iron,steel)
        for d in [-1,1]:
            beam((c+d*.412,10.64,z+s*.624),(c+d*.201,7.45,z+s*.624),.043,tin)
        beam((c,7.492,z+s*.517),(c,7.492,z+s*.72),.314,ochre,paint,10)
        block(c,7.281,z+s*.854,4.14,.189,.22,iron)
        for d in [-1,1]:block(c+d*1.91,7.35,z+s*.933,.204,.412,.218,gold,bulb)
    beam((x-2.78,8.71,z+.919),(x-2.78,10.051,z+.919),.069,black)
    for j in range(5):block(x-2.92+j*.388,9.51,z+.918,.052,1.17,.086,iron,steel)
    block(x,2.49,z,5.28,2.07,4.24,blue,paint)
    for i in range(5):
        col=dim(gold,[.22,.07,.42,.49,.16][i])
        u=x-1.938+.981*i
        block(u,2.854,z+2.176,.779,.776,.12,dim(col,.28),bulb,top=col)
        block(u,3.049,z+2.25,.804,.071,.071,iron,steel)
    block(x,2.356,z+2.197,5.01,.104,.346,iron,steel,top=tin)

def quay():
    batch('landings',detail=14)
    for a in [-8.78,-5.12,-1.46,2.2,5.86,9.52]:
        for j in range(4):
            x=a+.888*j
            block(x,.011,-18.621,.868,.023,.753,0x51636e,steel)
            for k in range(7):
                z=-18.912+.093*k
                block(x,.026,z,.635,.012,.025,iron,stone)
            for d in [-1,1]:
                beam((x+d*.363,.023,-18.617),(x+d*.363,.038,-18.617),.031,tin,steel,6)
            block(x,.017,-18.156,.55,.025,.121,ochre if j%2 else black,paint)
        for y,c in [(-.247,blue),(-.109,tin)]:
            beam((a-.49,y,-19.231),(a+3.174,y,-19.231),.064,c,paint)
            beam((a-.211,y,-19.231),(a-.115,y,-19.231),.096,iron)
        for s in (-1,1):
            x=a+1.726+s*.285
            path([(x,-.884,-19.491),(x,.468,-19.491),(x,.642,-19.362),
                  (x,.658,-19.116),(x,.477,-18.933),(x,.02,-18.933)],.044,ochre,paint)
        for j in range(5):
            beam((a+1.441,.409-j*.253,-19.492),(a+2.011,.409-j*.253,-19.492),.03,tin)
    for x in [-8.4,-4.,.5,4.15,7.45,11.1]:
        for d in [-1,1]:
            beam((x+d*.126,.017,-18.571),(x+d*.126,.082,-18.571),.047,tin,steel,6)
        path([(x+.049,.2,-18.588),(x+.227,.128,-18.811),(x+.267,.089,-19.117),
              (x+.268,-.459,-19.454)],.027,0xad753b,cloth)
    for x,label in [(-6.62,'03'),(7.142,'04')]:
        sign(x,1.361,-19.077,label,.398,gold,case=blue)
        for s in (-1,1):
            beam((x+s*.329,.257,-19.083),(x+s*.329,1.637,-19.083),.027,tin)
    batch('promenade',detail=16)
    for i in range(41):
        x=-7.24+i*.444
        for s in [-1,1]:
            z=-16.35+.737*s
            block(x,3.428,z,.39,.016,.174,black,steel)
            for j in range(3):
                block(x-.128+j*.128,3.443,z,.062,.019,.168,tin,steel)
        for z in (-15.349,-17.339):
            beam((x,3.419,z),(x,3.443,z),.047,iron,steel,6)
    for z in (-17.481,-15.219):
        a,b=(-7.45,10.75) if z<-16 else (-5.51,8.81)
        for h,c in [(3.52,blue),(3.67,ochre)]:
            beam((a,h,z),(b,h,z),.054,c,paint)
            for j in range(14):
                x=a+.06+(b-a-.12)*j/13
                beam((x-.043,h,z),(x+.043,h,z),.074,iron,steel)
    for x in [-7.46,10.76]:
        s=1 if x<0 else -1
        sign(x-s*.089,4.131,-16.354,'上行',.393,ice,1 if s>0 else 3)
        for z in [-15.443,-17.24]:
            beam((x,3.4,z),(x,5.62,z),.057,iron)
            beam((x,5.57,z),(x,5.761,z),.092,gold,bulb)
        beam((x,5.421,-15.38),(x,5.421,-17.341),.077,iron)
        lamp(x,5.41,-16.354,gold,3.4,.81,.459)
