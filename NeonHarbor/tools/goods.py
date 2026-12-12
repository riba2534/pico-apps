"""Objects are modelled in metres, on the actual 965 mm counter top."""
from mesh import *

def hoop(o,X,Y,r,gauge,c,kind=steel,n=16):
    path([add(o,add(mul(X,r*cos(a*2*pi/n)),mul(Y,r*sin(a*2*pi/n)))) for a in range(n+1)],gauge,c,kind,5)

def fish(x,z,yaw,tone):
    # Profiles along the spine, snout to tail. The belly lies on the crushed ice.
    def p(u,v,h):
        return (x+u*sin(yaw)+v*cos(yaw),1.089+h,z+u*cos(yaw)-v*sin(yaw))
    old=None
    for u,w,h in [(-.315,.01,.01),(-.239,.061,.037),(-.123,.093,.05),(.014,.087,.046),
                  (.121,.057,.033),(.2,.014,.015),(.234,.023,.01)]:
        row=[p(u,w*cos(k*pi/6),h*sin(k*pi/6)) for k in range(12)]
        if old:
            for k in range(12):
                col=0xf0dbc2 if k in (11,0,1) else tone if k in (4,5,6,7) else 0x71aabb
                quad(old[k-1],old[k],row[k],row[k-1],col,paint)
        old=row
    for s in [-1,1]:
        quad(p(.195,0,0),p(.326,s*.103,.013),p(.304,s*.035,.017),p(.267,0,.015),tone,cloth)
    quad(p(-.081,-.076,.011),p(.007,-.138,.03),p(.133,-.084,.019),p(.07,-.05,.015),tone,cloth)
    quad(p(-.126,.002,.047),p(-.058,.06,.075),p(-.013,.042,.062),p(-.048,.019,.044),tone,paint)
    path([p(-.194+.027*sin(a),.075*cos(a),.047*sin(a)) for a in [0,.5,1,1.5,2,2.5,3]],.004,red)
    beam(p(-.233,.006,.03),p(-.233,.006,.043),.019,ochre,china,12)
    beam(p(-.233,.006,.043),p(-.233,.006,.047),.013,black,glass,12)
    for i in range(6):
        u=i*.035-.11
        beam(p(u,-.063,.028),p(u+.012,-.022,.049),.004,tone,paint,5)

def catch(x,z):
    for j in [-1,0,1]:
        u=x+1.26
        v=z+.814*j
        plate(u,.994,v,.841,.058,.783,.045,blue,paint)
        plate(u,1.024,v,.796,.036,.732,.036,dim(ice,.18),glass)
        for i in range(34):
            a,b=rnd(-.35,.35),rnd(-.323,.323)
            ring(u+a,1.037,v+b,[(.037,0),(.043,.013),(.008,rnd(.022,.047))],
                 pick([0x9bdada,0xe7f7ef,0xbad4dd]),china,5)
        for i,c in enumerate([0x135579,0xc54d2e,0x138572]):
            if (j,i)==(1,2): continue
            angle=pi if (i+2*j)%3==2 else 0
            fish(u+(i-1)*.249,v+.02*sin(3*i+j),angle+(i+j)*.047,c)
        block(u+.403,1.05,v,.013,.105,.76,tin,steel)
        block(u+.418,1.05,v+.199,.019,.095,.193,ivory,paint)
        for i in range(4):block(u+.43,1.05,v+.139+i*.038,.01,.055,.02,red,paint)
    for i in range(3):
        v=z-.76+i*.76
        ring(x+.36,.024+1.353,v,[(.166,0),(.201,.201),(.194,.217),(.168,.186),(.135,.018)],teak,wood)
        for h in [1.414,1.577]:ring(x+.36,h,v,[(.202,0),(.202,.023)],iron,steel)
    for j in range(6):
        v=z-.964+j*.383
        beam((x+.31,1.85,v),(x+.31,2.19,v),.011,tin)
        for h in [2.142,1.982]:
            ring(x+.31,h,v,[(.045,-.117),(.117,0),(.112,.018),(.033,-.105)],ivory,china,12)
    beam((x+.31,2.19,z-1.25),(x+.31,2.19,z+1.25),.025,teak)

def spout(a,v,c):
    # Loft continuous sections normal to the pouring curve, then turn in the lip.
    profile=[(.111,1.084,.048),(.161,1.108,.042),(.193,1.161,.029),
             (.217,1.211,.024),(.248,1.232,.026),(.267,1.238,.031)]
    prev=None
    for i,(d,y,r) in enumerate(profile):
        p=profile[max(0,i-1)]
        q=profile[min(i+1,len(profile)-1)]
        t=unit((0,q[1]-p[1],p[0]-q[0]))
        n=cross(east,t)
        o=(a,y,v-d)
        ringPts=[add(o,add(mul(east,r*cos(j*pi/6)),mul(n,r*sin(j*pi/6)))) for j in range(12)]
        if prev:
            for j in range(12):
                quad(prev[j-1],prev[j],ringPts[j],ringPts[j-1],c,china,gain=(.63,.63,1.,1.))
        prev=ringPts
    beam(o,add(o,mul(t,.008)),.031,dim(ochre,.57),paint,12)
    beam(add(o,mul(t,.008)),add(o,mul(t,.009)),.022,0x17110d,wood,12)

def tea(x,z):
    for j,c in enumerate([0x537744,0x915330,0x285e74]):
        v=z+(j-1)*.795
        u=x-1.252
        board=[0xad5b2c,0x84401f,0x9d532b][j]
        plate(u,.987,v,.767,.043,.745,.062,board,wood)
        for i in range(9):
            t=u-.28+i*.07
            block(t,1.009,v,.014,.006,.654,0x301d15,wood,top=0x4a2717)
        for s in (-1,1):
            block(u-.379,.987,v+.244*s,.012,.039,.055,0x6d3518,paint,top=ochre)
            block(u+.349,1.012,v+.164*s,.018,.015,.323,dim(teak,.46),wood,top=teak)
        a=u+.116
        ring(a,1.01,v,[(.088,0),(.103,.018),(.153,.071),(.154,.133),(.111,.201),(.083,.207)],
             c,china,24,gain=[.15,.27,.82,1.19,.92,.25])
        ring(a,1.218,v,[(.096,0),(.078,.025),(.018,.036),(.023,.058),(.001,.064)],ochre,china)
        for h,r in [(1.046,.124),(1.19,.129)]:ring(a,h,v,[(r,0),(r,.007)],ochre,paint,24)
        hoop((a,1.236,v),south,up,.146,.015,0x593420,wood,22)
        spout(a,v,c)
        ring(a,1.214,v,[(.095,0),(.096,.005)],0x301b11,paint,20)
        for s in [-1,1]:
            beam((a,1.211,v+s*.146),(a,1.252,v+s*.146),.022,0x4e2413,paint,10,end=ochre)
        for n in [-1,0,1]:
            if (n,j) in [(-1,0),(1,2)]:continue
            b=v+.207*n+.012*cos(j+3*n)
            ring(u-.207,1.011,b,[(.032,0),(.045,.016),(.077,.079),(.074,.084),(.068,.083),(.03,.012)],
                 ivory,china,gain=[.16,.54,1.,1.28,.87,.22])
            if n!=0 or j!=2:
                y=1.075+.004*sin(j+n)
                ring(u-.207,y,b,[(.065,0),(.001,.0003)],[0x805020,0xa94b13,0xcb8322][j],broth)
                if n==0:
                    ring(u-.188,y+.0008,b,[(.016,0),(.001,.0005)],0x625221,cloth,8,.35)
            ring(u-.207,1.061,b,[(.063,0),(.066,.008)],c,china)
    for j in range(3):
        for i in range(6):
            if (i,j) in [(1,0),(4,2)]:continue
            v=z-.95+.38*i+.021*sin(7*i+5*j)
            h=1.357+j*.463
            c=[0x7b281d,0x173e37,0x996232][(i+2*j)%3]
            high=h+.214+.027*((i+j)%4)
            beam((x-.31,h,v),(x-.31,high,v),.134,dim(c,.26),paint,10,end=c)
            ring(x-.31,h+.046,v,[(.137,0),(.137,.012)],0x392714,paint,10)
            ring(x-.31,high-.018,v,[(.137,0),(.137,.014)],ochre,paint,10)
            if (i,j) in [(3,0),(0,1)]:
                beam((x-.31,high,v),(x-.31,high+.007,v),.122,0x231e13,cloth,10)
                beam((x-.31,high+.012,v-.011),(x-.31,high+.043,v-.021),.131,ochre,steel,10)
            else:
                beam((x-.31,high,v),(x-.31,high+.027,v),.139,ochre,steel,10)
            paper=[ivory,0xfac786,0x9ddcca][(2*i+j)%3]
            block(x-.444,h+.127,v,.012,.123,.083,dim(paper,.52),cloth,top=paper)
            for k in range(2+i%3):
                block(x-.453,h+.158-k*.021,v,.008,.009,.048-.009*((k+i)%3),iron,ink)

def frequency(x,y,z,text):
    # Printed dial legends on the brass face, read from the street (+X).
    segments=[(0,1),(-1,.5),(1,.5),(0,0),(-1,-.5),(1,-.5),(0,-1)]
    for i,digit in enumerate(text):
        for k in {'0':(0,1,2,4,5,6),'3':(0,2,3,5,6),'4':(1,2,3,5),'7':(0,2,5)}[digit]:
            u,h=segments[k]
            t=y+h*.013
            v=z-i*.032-u*.009
            a,b=(.0017,.011) if not u else (.007,.0016)
            quad((x,t-a,v-b),(x,t+a,v-b),(x,t+a,v+b),(x,t-a,v+b),0x372319,ink)

def bezel(x,y,z,rings,count=24):
    # Radial cross-sections facing the customer (+X). Keep front normals
    # separate from side normals, including at the lip of the instrument glass.
    import mesh
    m=mesh.m
    base=len(m.v)
    for i,(depth,r,c,kind,nx,shade) in enumerate(rings):
        for j in range(count):
            a=j*2*pi/count
            u,v=cos(a),sin(a)
            radial=sqrt(max(0,1-nx*nx))
            gain=1-shade*max(0,u) if kind==bulb else 1+shade*u
            m.vertex((x+depth,y+r*u,z+r*v),(nx,u*radial,v*radial),dim(c,gain),(kind,0))
            if i:
                k=base+i*count+j
                q=base+i*count+(j+1)%count
                if r==0:m.i.extend([k-count,q-count,k])
                else:m.connect(k-count,q-count,q,k)

def meters(x,y,z):
    plate(x,y+.086,z,.182,.177,.409,.015,0x384451,steel,worn=True)
    block(x+.091,y+.086,z,.002,.166,.003,black,ink)
    for j in (-1,1):
        v=z+j*.099
        cy=y+.092
        bezel(x,cy,v,[
            (.090,.081,black,steel,0,.35),(.101,.081,iron,steel,.26,.35),
            (.107,.076,tin,steel,.82,.23),(.107,.071,0x9da39b,steel,1,.28),
            (.105,.068,black,steel,1,.05),(.103,.066,0x293c4a,glass,1,.18)])
        bezel(x,cy,v,[
            (.103,.066,dim(mint,.153),bulb,1,.54),(.103,.057,dim(mint,.329),bulb,1,.44),
            (.103,0,dim(mint,.45),bulb,1,0.)])
        for m in range(-8,9):
            t=m*.157
            def tick(r,s):return (x+.108,cy+r*cos(t+s),v+r*sin(t+s))
            start=.059 if m%2 else .047 if m%4==0 else .053
            e=.013 if m%2 else .030
            quad(tick(start,-e),tick(.064,-e),tick(.064,e),tick(start,e),
                 red if m*j>5 else black,ink)
        # Coloured silk-screen arc, short scale identifier and recessed pivot.
        for m in range(5):
            a=j*(.87+.08*m)
            quad((x+.107,cy+.043*cos(a-.04),v+.043*sin(a-.04)),
                 (x+.107,cy+.045*cos(a-.04),v+.045*sin(a-.04)),
                 (x+.107,cy+.045*cos(a+.04),v+.045*sin(a+.04)),
                 (x+.107,cy+.043*cos(a+.04),v+.043*sin(a+.04)),ochre,ink)
        for m in range(2 if j<0 else 3):
            b=v-j*(.022+.004*m)
            quad((x+.108,cy-.008,b),(x+.108,cy+.006,b),(x+.108,cy+.006,b+.002),(x+.108,cy-.008,b+.002),iron,ink)
        beam((x+.112,cy-.034,v),(x+.112,cy+.034,v+j*.034),.003,black)
        beam((x+.111,cy+.032,v+j*.033),(x+.111,cy+.041,v+j*.038),.003,red)
        beam((x+.106,cy-.034,v),(x+.116,cy-.034,v),.011,black,paint,12)
        beam((x+.116,cy-.034,v),(x+.119,cy-.034,v),.006,teak,steel,10,end=ivory)
        for s in (-1,1):
            b=y+.085+s*.068
            beam((x+.091,b,z+j*.184),(x+.094,b,z+j*.184),.005,tin,steel,8)
            block(x+.094,b,z+j*.184,.001,.0014,.007,black,ink)

def receiver(x,z,y,main=False,style=0):
    c=0x1f4b4c if main else [0x724133,0x764121,0x214056,0x86342b][round(8*z+4*y)%4]
    h=.491 if main else [.355,.379,.319,.412,.338][style]
    plate(x,y+h/2,z,.373,h,.686,.054,c,paint,worn=True)
    a=x+.19
    block(a,y+h*.52,z,.025,h-.077,.62,black,steel)
    if not main and style in (1,4):
        # Pocket valve sets have a round, recessed speaker and a coloured surround.
        k=(y+h*.51,z-.156)
        for i,(r,col) in enumerate([(.125,0x8a6b48),(.112,black),(.087,0x273842),(.047,tin)]):
            t=a+.013+.006*i
            beam((t,*k),(t+.006,*k),r,col,steel if i%2 else paint,14)
    elif not main and style in (0,3):
        for k in range(6):
            block(a+.023,y+.074+k*(h-.147)/5,z-.153,.023,.017,.235,
                  dim(iron,.69),steel,top=tin if style else teak)
    else:
        for k in range(9):
            b=z-.266+.026*k
            beam((a+.019,y+.077,b),(a+.019,y+h-.071,b),.008,
                 0x36383b if main else 0x754a20,steel,6,end=tin if main else ochre)
    scale=[gold,(1.18,2.43,1.96),gold,amber,(2.86,2.06,1.27)][style]
    block(a+.028,y+h-.129,z+.126,.034,.115,.325,dim(scale,.65 if main else .48),bulb)
    if style in (1,3):
        # Folded handle in front of the carry strap, clear of the shelf above.
        block(x+.069,y+h+.012,z,.051,.022,.317,0x392825,cloth)
        for s in (-1,1):block(x+.069,y+h+.012,z+s*.162,.066,.024,.033,tin,steel)
    for k in range(15):
        u=a+.048
        t=y+h-.086
        b=t-(.051 if k%5==0 else .029)
        v=z-.012+.019*k
        quad((u,b,v),(u,t,v),(u,t,v+.006),(u,b,v+.006),iron,ink)
    if main:
        frequency(a+.049,y+h-.161,z+.211,'740')
        # Recess the luminous scale in an alloy frame.
        for s in (-1,1):
            block(a+.043,y+h-.129+s*.059,z+.126,.007,.004,.336,tin,steel)
            block(a+.043,y+h-.129,z+.126+s*.165,.007,.12,.005,iron,steel)
        for m in range(-6,7):
            t=m*.224
            def mark(r):return (a+.023,y+.228+r*cos(t),z+.126+r*sin(t))
            beam(mark(.068),mark(.080 if m%3==0 else .074),.0014,tin,ink,4,False)
        for i in (-1,1):
            for j in (-1,1):
                beam((a+.014,y+h*.5+i*.184,z+j*.29),
                     (a+.02,y+h*.5+i*.184,z+j*.29),.008,ochre,steel,6)
    elif style in (1,3):
        frequency(a+.049,y+h-.161,z+.256,'37' if style==1 else '04')
    if not main:
        block(a+.055,y+h-.108,z+.124+.096*sin(8*z+7*y),.012,.061,.009,red,paint)
    knobs=3 if main or style==0 else (1 if style in (2,4) else 2)
    for k in range(knobs):
        b=z+.123+(k-(knobs-1)*.5)*(.108 if knobs==3 else .169)
        radius=.056 if knobs==1 else .04
        beam((a+.02,y+.109,b),(a+.068,y+.109,b),radius,iron,steel,12,end=tin)
        if main:
            bezel(a,y+.109,b,[(.066,.034,iron,steel,0,.18),(.071,.031,black,paint,.85,.29),
                (.071,0,0x394451,steel,1,0)],16)
        else:
            beam((a+.067,y+.109,b),(a+.071,y+.109,b),radius*.8,black,paint,12)
        angle=sin(17*b+9*y)
        beam((a+.073,y+.11,b),(a+.073,y+.11+.024*cos(angle),b+.024*sin(angle)),.005,ivory)
    if main:
        beam((x-.121,y+h,z-.237),(x-.161,y+.904,z-.358),.009,tin)
        meters(x,y+h,z)
        for k in range(4):
            block(a+.033,y+.208,z-.274+.054*k,.028,.012,.029,black,paint)
        # Tuning dial pivot, in a separate local coordinate system.
        beam((a+.005,y+.228,z+.126),(a+.095,y+.228,z+.126),.062,tin,steel,20)
        batch('tuner',motion='dial')
        bezel(0,0,0,[(0,.056,black,paint,0,.09),(.024,.056,iron,paint,0,.23),
            (.028,.052,0x90a3aa,steel,.81,.22),(.029,.049,0x6e8185,steel,1,.18),
            (.028,.047,black,steel,1,.05),(.028,.043,iron,steel,1,.27),
            (.029,0,0x596470,steel,1,0.)],28)
        beam((.031,.021,0),(.031,.05,0),.0036,gold,bulb)
        beam((.029,0,0),(.031,0,0),.011,black,paint,12,end=iron)
        for j in range(14):
            t=j*pi/7
            beam((.006,.055*cos(t),.055*sin(t)),(.023,.055*cos(t),.055*sin(t)),.003,iron,steel,4)
        batch('slider',motion='needle')
        block(0,.019,0,.013,.061,.012,red,paint)
        batch('wares2')

def radio(x,z):
    u=x+1.396
    for j in (-1,0,1):
        v=z+.774*j
        receiver(u,v,.965,not j,style=1 if j<0 else 3 if j>0 else 0)
        cableStart=(u-.17,1.143,v+.09)
        for n,c in enumerate((red,blue,black)):
            path([cableStart,(u-.326,1.046,v+.171),(u-.361,.972,v+.242+n*.032),
                  (u-.48,.972,v+.241+n*.032),(x+.45,1.174,v+.17)],.012,c,paint)
    for j in range(2):
        for i in [-1,0,1]:
            if (i,j)==(-1,1):continue
            receiver(x+.31+.042*cos(i+j),z+.799*i+.031*sin(i+j),1.356+j*.463,style=i+1+2*j)
    beam((x+.374,2.29,z-1.21),(x+.374,2.29,z+1.21),.031,tin)
    for j in range(7):
        v=z-.955+.33*j
        beam((x+.364,2.303,v),(x+.364,2.529+rnd(.001,.32),v),.015,iron)
        beam((x+.364,2.293,v),(x+.364,2.34,v),.028,amber,bulb)

def repair(x,z):
    u=x-1.236
    for j in [-1,0,1]:
        v=z+.811*j
        plate(u,1.,v,.798,.07,.766,.054,iron)
        for s in [-1,1]:
            block(u+s*.379,1.071,v,.027,.095,.758,ochre,paint)
            block(u,1.071,v+s*.356,.726,.095,.028,tin,steel)
        block(u,1.071,v,.719,.092,.02,tin,steel)
        for i in [-1,0,1]:
            a=u+.219*i+.011*sin(i+j)
            b=v+.168+.029*cos(i+2*j)
            r=.085+i*.012
            ring(a,1.035,b,[(r,0),(r,.043),(.032,.043),(.032,.002)],tin,steel,14)
            for k in range(10):
                t=k*pi/5
                block(a+r*cos(t),1.056,b+r*sin(t),.031,.044,.031,tin,steel)
            for n in [-1,1]:
                if (2*j+i+n)%4==1:continue
                b=v-.165+n*.061+.014*sin(i+3*n)
                a=u+.219*i+.014*cos(i+3*j+n)
                beam((a-.081,1.065,b),(a+.081,1.065,b),.028,tin,steel)
                beam((a-.088,1.065,b),(a-.047,1.065,b),.046,red if j==1 else ochre,paint,6)
    for j in range(2):
        for i in range(4):
            v=z-.93+.62*i
            y=1.357+.463*j
            c=[blue,red,ochre,blue][(j+i)%4]
            block(x-.31,y+.16,v,.394,.318,.56,c,paint)
            for k in range(3):
                depth=.141 if (i,j,k) in [(0,0,2),(2,0,0),(3,1,1)] else 0
                a=x-.524-depth
                h=y+.061+k*.097
                if depth:
                    block(a+.09,h-.027,v,.178,.021,.47,black)
                    for d in (-1,1):block(a+.09,h,v+d*.228,.166,.059,.017,tin,steel)
                    for m in range(4):beam((a+.113,h-.018,v-.143+m*.097),(a+.113,h+.04,v-.143+m*.097),.033,ochre,paint,6)
                block(a,h,v,.077,.077,.49,iron,steel)
                block(a-.047,h,v,.028,.019,.151,tin,steel)
                if (i+k)%3==1:block(a-.045,h,v+.173,.019,.05,.089,ivory,cloth)
    for j in range(5):
        v=z-1.038+.519*j
        hoop((x-.448,2.232,v),south,up,.197,.039,[blue,ochre,red,black,black][j],paint,14)
        beam((x-.29,2.428,v),(x-.536,2.428,v),.021,tin)
        beam((x-.459,2.052,v),(x-.459,1.892,v+.117),.024,black)

def display(i,x,z,s,w):
    for j in [-1,1]:block(x+s*.197,1.356,z+j*(w*.404),.071,2.61,.061,iron)
    for h in ([1.33] if i==0 else [1.33,1.793,2.256] if i==1 else [1.33,1.793]):
        block(x+s*.29,h,z,.51,.055,w*.87,0x101a23,paint,top=0x647079)
        block(x+s*.546,h,z,.027,.038,w*.87,teak if i<2 else ochre,paint)
    (catch,tea,radio,repair)[i](x,z)
    lamp(x+1.561*s,1.994,z,[ice,gold,mint,amber][i],2.3,.64,.29)
