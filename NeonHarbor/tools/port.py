"""Tideway, elevated tram and cargo handling equipment."""
from market import *
from marine import boat, quay, winch

def rails(x1,x2,z,y):
    n=ceil((x2-x1)/1.4)
    for h in [.39,.73]:
        beam((x1,y+h,z),(x2,y+h,z),.019,tin)
    if not y:beam((x1,1.06,z),(x2,1.06,z),.037,tin)
    for i in range(n+1):
        x=x1+(x2-x1)*i/n
        if y:
            block(x,y+.04,z,.194,.05,.146,black,paint,top=0x745d4e)
            if i:
                # Segments pick up the indirect light at each upright, including beacon caps.
                u=x-(x2-x1)/n
                a=(x+u)/2+.09*sin(i)
                beam((u,y+1.06,z),(a,y+1.06,z),.037,0x70615a,steel,8,False,tin)
                beam((a,y+1.06,z),(x,y+1.06,z),.037,tin,steel,8,False,0x504b48)
                beam((x-.109,y+1.06,z),(x-.054,y+1.06,z),.045,0x332415,paint,6,end=ochre)
                beam((x-.127,y+1.06,z),(x-.109,y+1.06,z),.041,black,steel,8,False)
        beam((x,y,z),(x,y+1.083,z),.047,iron)
        for h in (.04,.86):
            band=0xac6435 if y and i%5==1 else ochre
            beam((x,y+h,z),(x,y+h+.092,z),.06,dim(band,.29),paint,end=band)
        if i%3==0:
            beam((x,y+1.07,z),(x,y+1.124,z),.058,mint,bulb)
            lamp(x,y+1.12,z,mint,2,.29,.35)

def bridge():
    batch('skywalk')
    block(1.65,3.19,-16.35,18.28,.42,2.3,iron,steel)
    cover(1.65,-16.35,18.28,2.3)
    for i in range(41):
        x=-7.24+i*.444
        # The deck skin sits above a dark subplate. Bevels shed water into the seams.
        z=-16.35
        block(x,3.405,z,.436,.018,2.29,dim(tin,.24),steel)
        # Raised tread down the wear line, darker tapered ends at the drains.
        sheet=dim(0x6597a4 if i%7==1 else tin,.59+.16*sin(5*i) if i%5 else .84)
        profile=[(-.211,3.414),(-.187,3.422),(.183,3.422),(.21,3.414)]
        for j,((a,h),(b,k)) in enumerate(zip(profile,profile[1:])):
            cuts=[(-.668,.16),(-.388,.68),(.083,1.19),(.499,.67),(.668,.18)] if j==1 else [(-.668,1.),(.668,.7)]
            for (lo,gl),(hi,gh) in zip(cuts,cuts[1:]):
                quad((x+a,h,z+lo),(x+a,h,z+hi),(x+b,k,z+hi),(x+b,k,z+lo),
                     dim(sheet,[1.53,1.,.26][j]),paint if j==1 else steel,gain=(gl*.68,gh*.8,gh,gl))
        for m in range(-2,3):
            if i%5==0 and not m:continue
            u=z+m*.187
            k=1 if (i+m)%2 else -1
            def edge(s,t):return (x+s*.127,3.4222 if t else 3.428,u+t+.034*s*k)
            for a,b in [(-.027,.00),(.00,.027)]:
                quad(edge(-1,a),edge(-1,b),edge(1,b),edge(1,a),
                     dim(iron,1.33) if a else dim(tin,.76),steel,gain=(.52,1.,.86,.39))
        for s in (-1,1):
            # Low anti-slip ribs terminate just inside the slotted grating.
            v=z+s*.592
            quad((x-.161,3.423,v-.023),(x-.161,3.423,v+.011),
                 (x+.154,3.423,v+.011+s*.037),(x+.154,3.423,v-.023+s*.037),
                 dim(ochre,.63) if i%5==0 else dim(iron,.82),paint)
        if i%5==0:
            block(x,3.424,z,.089,.009,.233,black,steel)
            block(x,3.428,z,.043,.009,.172,tin,steel)
        for z in [-15.55,-17.12]:
            block(x,3.419,z,.19,.009,.079,ochre,paint)
        block(x,2.94,-16.35,.15,.162,2.39,iron,steel)
    rails(-7.45,10.75,-17.46,3.4)
    rails(-5.51,8.81,-15.219,3.4)
    for x in [-7.44,10.74]:
        for y in [3.83,4.42]:
            beam((x,y,-17.47),(x,y,-15.21),.046,tin)
    for x in [-6.5,-2.64,5.86,9.8]:
        block(x,1.58,-16.26,.42,3.16,.57,iron,steel,True)
        block(x,.22,-16.26,.65,.47,.79,ochre,paint,True)
        for d in [-1,1]:
            beam((x,1.79,-16.26),(x+d*1.08,3.06,-16.26),.117,iron)
        beam((x-.72,2.94,-15.31),(x+.72,2.94,-15.31),.051,ice,bulb)
        lamp(x,2.77,-15.32,ice,4.5,1.16,.98)
    for x in [-6.5,9.8]:
        for j in range(20):
            y=(j+1)*.17
            z=-8.57-.34*j
            block(x,y/2,z,1.87,y,.34,iron,paint)
            block(x,y+.002,z+.129,1.87,.016,.076,ochre if j%4 else tin,paint)
            for s in [-1,1]:
                block(x+s*.847,y+.011,z,.077,.019,.31,dim(ice,.29),bulb)
                if j%3==0:
                    beam((x+s*.941,y-.18,z),(x+s*.941,y+.98,z),.037,tin)
        for s in [-1,1]:
            for h in [.51,1.04]:
                beam((x+s*.941,h+.08,-8.4),(x+s*.941,h+3.48,-15.2),.041,tin)
    sign(1.3,2.99,-15.073,'潮汐港',.359,mint)
    sign(-1.11,2.99,-17.57,'九里',.352,amber,2)
    batch('pier')
    rails(-10,12,-18.99,0)
    quay()
    batch('pier')
    for x in (-8.4,-4.,.5,4.15,7.45,11.1):
        beam((x,-.29,-18.42),(x,.39,-18.42),.162,iron,steel,16)
        ring(x,.338,-18.42,[(.154,0),(.214,.027),(.216,.061),(.13,.082)],ochre,paint)
        wall(x,-18.42,.45,.45)
        for k in range(3):
            ring(x,.061+k*.057,-18.42,[(.165,0),(.196,.023),(.17,.054)],0x846645,cloth,16)
    for x in [-10.15,12.16]:
        for z in range(-19,7):
            block(x,.417,z+.5,.29,.889,.99,iron)
            block(x,.858,z+.5,.34,.082,.85,ochre if z%2 else black,paint)
    for x,z in [(-9.,-9.5),(-8.82,-14.63),(11.32,-4.6),(8.33,4.89),(-4.7,-14.58),(6.15,-9.32)]:
        for i in range(2):
            crate(x,0,z-i*.612,pick([blue,iron,red]))
        crate(x,.445,z,ochre)
    for j in range(9):
        z=-9+j*1.53
        x=11.71
        beam((x,.9,z),(x,4.2,z),.061,iron)
        beam((x,4.1,z),(x-1.42,3.7,z),.042,tin)
        beam((x-.73,3.84,z),(x-1.42,3.64,z),.061,ice if j%3 else amber,bulb)
        lamp(x-1.,3.68,z,ice if j%3 else amber,4.,.8,.61)
        wall(x,z,.12,.12)
    for i in range(8):
        block(7.76,.01,-7.7+i*1.4,6.8,.017,.079,dim(ochre,.76),paint)
    block(-6.72,.61,6.28,6.4,1.33,.56,blue,paint,True)
    for x in range(4,12):
        block(x,.029,1.1,.852,.021,.22,0xb3a18a,paint)

def viaduct():
    batch('railway')
    cover(0,-11.72,25,3.51)
    block(0,5.87,-11.72,68,.49,3.53,iron)
    for s in [-1,1]:
        z=-11.72+s*1.64
        block(0,6.16,z,68,.22,.28,tin,steel)
        block(0,5.61,z,68,.15,.19,blue,paint)
        block(0,6.19,-11.72+s*.73,68,.19,.17,iron,steel)
        for i in range(-19,20):
            block(i*1.66,5.923,z+s*.211,.95,.098,.041,ice if i%5 else pink,bulb)
    for j in range(-10,11):
        x=j*1.34
        block(x,5.55,-11.72,.213,.35,3.49,black,steel)
        if j%4==0:
            beam((x,5.34,-12.87),(x,5.34,-10.56),.058,ice,bulb)
            lamp(x,5.26,-11.72,ice,6.49,1.47,.94)
    for x in [-12.5,-3.48,4.86,13.1]:
        plate(x,2.75,-11.72,.845,5.52,1.39,.166,iron,stone,True)
        plate(x,.29,-11.72,1.12,.62,1.61,.12,blue,paint,True)
        for j in range(6):
            block(x,1.47+j*.137,-11.014,.74,.053,.061,tin,steel)
        for s in [-1,1]:
            beam((x,3.58,-11.72),(x+s*1.85,5.72,-11.72),.214,iron,steel)
            beam((x+s*.479,0,-11.37),(x+s*.479,5.44,-11.37),.11,tin)
            for y in (1.,2.63,3.28):
                beam((x+s*.479,y,-11.37),(x+s*.479,y+.119,-11.37),.143,ochre,paint)
        sign(x,2.83,-10.94,'港口',.351,mint)
    batch('tram',motion='train')
    for i in range(-1,2):
        x=i*5.274
        z=-11.72
        plate(x,7.42,z,5.147,2.12,2.27,.343,0x14747c,paint)
        plate(x,8.48,z,5.071,.28,2.21,.301,tin)
        plate(x,6.69,z,5.23,.443,2.317,.32,ivory,paint)
        plate(x,6.333,z,4.82,.21,1.93,.231,black)
        for side in [-1,1]:
            for j in range(-2,3):
                u=x+j*.854
                block(u,7.69,z+side*1.144,.763,1.04,.037,black,steel)
                block(u,7.72,z+side*1.165,.647,.808,.024,dim(gold,rnd(.2,1.04)),bulb)
                if j%2:
                    # Warm carriage interior with silhouettes at different depths and heights.
                    height=.066*((j+2*i+side)%3)
                    a=u+.078*i*side
                    v=z+side*1.204
                    ring(a,7.329,v,[(.185,0),(.155,.224+height),(.062,.273+height),(.051,.324+height)],iron,cloth,9,.23)
                    ring(a+.025,7.702+height,v,[(.047,-.086),(.102,-.018),(.104,.068),(.061,.128),(.002,.134)],black,cloth,10,.4)
                    beam((u-.233,7.329,v),(u-.233,8.108,v),.013,tin)
                elif (i+j+side)%3:
                    block(u,8.016,z+side*1.192,.632,.067,.022,dim(amber,.52),bulb)
                    beam((u+.124,7.792,z+side*1.194),(u+.124,8.115,z+side*1.194),.021,iron)
            block(x,6.83,z+side*1.16,4.54,.054,.026,mint,bulb)
            if i==side:
                block(x+side*2.564,7.66,z,.117,.891,1.84,black,glass)
                for j in [-1,1]:
                    beam((x+side*2.49,6.98,z+j*.642),(x+side*2.655,6.98,z+j*.642),.127,gold if i==1 else pink,bulb)
    batch('tramShine',motion='train')
    # Hatch ribs and flashers are part of the same moving frame.
    for j in range(-6,7):
        block(j*1.08,8.663,-11.72,.357,.101,1.74,black,steel)
    for x in [-2.64,2.64]:block(x,7.43,-11.72,.489,1.69,1.78,black,cloth)

def crane(x,z,tint):
    block(x,.53,z,6.17,2.41,4.94,0x101e26,paint,top=0x6c7174)
    for i in range(4):
        block(x-2.22+1.48*i,1.12,z+2.49,.173,1.33,.219,black,steel,top=tint)
        block(x-2.22+1.48*i,1.614,z+2.61,.21,.181,.085,dim(gold,.67),bulb)
    for s in [-1,1]:
        for d in [-1,1]:
            a=(x+s*2.51,.21,z+d*1.84)
            b=(x+s*.918,10.1,z+d*1.14)
            beam(a,b,.26,tint,paint)
            beam(a,(x-s*.94,10.1,z+d*1.14),.091,iron)
            beam(a,add(a,(0,1.8,0)),.33,black)
        block(x,10.21,z+s,17.1,.459,.435,tint,paint)
        block(x,11.51,z+s,17.38,.19,.218,iron,steel)
        for i in range(16):
            beam((x-8+i,10.21,z+s),(x-7+i,11.51,z+s),.092,tint,paint,5)
            if i%4==0:
                block(x-8+i,9.93,z+s,.624,.122,.28,amber,bulb)
                lamp(x-8+i,9.93,z+s,amber,2,0,.93)
        beam((x-1.45,11.41,z+s),(x,15.18,z+s),.176,tint,paint)
        beam((x,15.18,z+s),(x+1.45,11.41,z+s),.176,tint,paint)
        for d in [-1,1]:
            beam((x,15.18,z+s),(x+d*8.48,11.46,z+s),.056,black)
        beam((x+5.75,10.09,z+s*.62),(x+5.75,6.61,z+s*.62),.035,black)
    # Underside of the suspended freight cage, framed by two load channels.
    block(x+5.75,6.37,z,3.91,1.67,1.83,0x391f23,paint,top=red)
    for d in (-1,1):
        block(x+5.75,5.484,z+d*.797,4.,.138,.179,dim(ochre,.47),paint,top=ochre)
        block(x+5.75+d*1.842,6.27,z+.915,.15,1.544,.131,iron,steel,top=tin)
    for j in range(6):
        block(x+4.13+j*.647,5.466,z,.097,.181,1.512,0x764230,paint,top=iron)
    for j in range(11):block(x+4+j*.35,6.37,z+.93,.09,1.63,.08,iron,steel)
    block(x-2.15,9.35,z,1.97,1.81,1.67,blue,paint)
    block(x-2.15,9.57,z+.859,1.84,.79,.043,gold,bulb)
    beam((x,15.18,z-1.24),(x,15.18,z+1.24),.166,pink,bulb)
    lamp(x,15.21,z+1.28,pink,4,0,1.51)

    winch(x,z)

def horizon():
    batch('drydock')
    crane(-10.12,-32,ochre)
    crane(14.19,-33.1,blue)
    x,z=1.36,-36.18
    ring(x,0,z,[(3.13,-2),(2.2,5.6),(1.42,6.9),(.91,19.11),(1.84,20.03)],blue,paint,16)
    for y in [6.37,8.71,18.76,20.41,22.83]:
        beam((x,y,z),(x,y+.281,z),2.271 if y>18 else 1.785,tin,steel,20)
        beam((x,y+.27,z),(x,y+.47,z),2.251 if y>18 else 1.725,ice,bulb,20)
    beam((x,19.047,z),(x,23.,z),1.745,iron,steel,20)
    for i in range(12):
        a=pi*i/6
        u=x+1.761*cos(a)
        v=z+1.761*sin(a)
        beam((u,20.96,v),(u,22.77,v),.234,amber,13)
    for j in [-1,0,1]:
        beam((x+j*.76,23,z),(x+j*.76,27-abs(j),z),.092,iron)
        beam((x+j*.76,27-abs(j),z),(x+j*.76,27.38-abs(j),z),.118,pink,bulb)
    lamp(x,21.75,z+2,amber,7,0,4.19)
    for j in range(15):
        u=j*3.66-22
        beam((u,-.86,-35.),(u,1.798,-35.),.22,iron)
        beam((u,1.77,-35.),(u,2.09,-35.),.234,ice,12)
        lamp(u,2.,-35.,ice,3,0,1.26)
    boat('boat',blue)
    boat('ferry',red)
    batch('breakwater')
    for s in [-1,1]:
        for i in range(13):
            x=s*(36.51+i*2.441)
            z=-36.+i*2.67
            h=5.92-.19*i
            beam((x,-1.,z),(x,h,z),.53,iron)
            beam((x,h,z),(x+s*2.442,h-.19,z+2.67),.608,iron,steel)
            beam((x,h+.71,z),(x+s*2.442,h+.52,z+2.67),.082,dim(ice,.5),bulb)
            beam((x,h,z),(x,h+1.381,z),.072,tin)
            beam((x,h+1.38,z),(x,h+1.68,z),.112,amber,bulb)
            lamp(x,h+1.34,z,amber,3.,0.,.82)
            if i%2==0:
                beam((x+s*3,-1,z),(x+s*3,h+3.34,z),1.76,blue,paint,9)
                beam((x+s*3,h+3.34,z),(x+s*3,h+3.56,z),1.79,amber,bulb,9)

def beacons():
    for i,(x,y,z) in enumerate([(1.54,0,-1.31),(-1.57,0,-9.32),(2.28,0,-18.32),(3.,3.4,-17.16)]):
        batch('beacons')
        ring(x,y,z,[(.236,0),(.223,.15),(.116,.26),(.116,.83),(.194,.975),(.193,1.08),(.01,1.09)],blue,paint)
        for h,r in [(.124,.238),(.343,.12),(.73,.122),(.979,.198)]:
            beam((x,y+h,z),(x,y+h+.048,z),r,ochre if h<.2 else tin,steel,16)
        for j in range(i+1):
            angle=(j-i*.5)*.346
            beam((x+.125*sin(angle),y+.473,z+.125*cos(angle)),(x+.125*sin(angle),y+.673,z+.125*cos(angle)),.013,gold,bulb)
        ring(x,y+1.076,z,[(.196,-.025),(.198,.021),(.136,.021)],mint,10+i)
        batch('key'+str(i),motion='key'+str(i))
        beam((x,y+1.04,z),(x,y+1.17,z),.068,iron,steel,16)
        ring(x,y+1.128,z,[(.089,0),(.144,.025),(.139,.063),(.094,.086),(.001,.087)],red,paint,24)
        beam((x,y+1.21,z),(x,y+1.222,z),.078,amber,bulb,20)
    batch('porter',motion='porter')
    plate(0,.173,0,.718,.155,.992,.087,0x14202c,steel)
    plate(0,.341,0,.823,.304,1.082,.126,0x643b1f,paint)
    plate(0,.495,0,.87,.267,1.1,.129,ochre,paint,worn=True)
    plate(0,.617,0,.821,.042,1.043,.123,iron,steel)
    plate(0,.648,0,.764,.034,.979,.104,ochre,paint,worn=True)
    for f in (-1,1):
        plate(0,.212,f*.499,.771,.096,.16,.051,black,cloth)
        for n in range(6):
            block(-.216+.086*n,.214,f*.581,.046,.061,.01,ochre if n%2 else tin,paint)
        for side in [-1,1]:
            a=side*.261
            beam((a,.464,f*.514),(a,.464,f*.567),.066,black,paint,12)
            beam((a,.464,f*.566),(a,.464,f*.587),.049,tin,steel,12)
            beam((a,.464,f*.582),(a,.464,f*.595),.036,gold if f<0 else pink,bulb,12)
            block(side*.436,.504,f*.321,.016,.038,.142,0xf8c271,paint)
    # Enamel service badge: a bollard between wave crests.
    block(0,.496,-.556,.265,.124,.016,blue,paint)
    for y in [.461,.488]:
        path([(-.109+i*.027,y+.009*cos(i*pi*.5),-.569) for i in range(9)],.005,ivory,paint,4)
    block(0,.52,-.572,.031,.045,.012,ivory,paint)
    block(0,.54,-.572,.064,.012,.013,ivory,paint)
    for i in range(6):
        block(-.165+.066*i,.31,-.546,.037,.061,.027,black,steel)
    for s in [-1,1]:
        # Recessed access covers, worn along the lower returns and around their latches.
        for d in (-1,1):
            v=d*.206
            block(s*.435,.517,v,.009,.123,.234,0x624433,steel)
            block(s*.442,.516,v,.012,.106,.211,0xd88123 if d<0 else 0xeab855,paint)
            block(s*.453,.536,v,.014,.031,.08,iron,steel)
            block(s*.461,.544,v,.009,.011,.077,tin,steel)
            for k in (-1,1):
                beam((s*.448,.481,v+k*.079),(s*.453,.481,v+k*.079),.009,tin,steel,5)
        block(s*.422,.431,0,.035,.093,.291,blue,paint)
        for i in range(5):block(s*.448,.432,-.096+i*.048,.017,.067,.018,black,steel)
        for h in [.712,.841]:
            beam((s*.351,h,.014),(s*.351,h+.037,.014),.086,black)
        for z in [-.062,.33]:
            block(s*.276,.896,z,.031,.491,.051,0x412d1f,cloth)
            if s>0:block(0,1.124,z,.566,.031,.051,0x412d1f,cloth)
            block(s*.291,.902,z,.018,.073,.072,tin,steel)
        beam((s*.291,.657,-.421),(s*.291,.803,-.396),.032,tin)
    for s in [-1,1]:
        for j in [-1,1]:
            beam((s*.215,.193,j*.347),(s*.395,.193,j*.347),.066,black,steel,10)
        beam((s*.394,.42,0),(s*.337,.899,.029),.077,iron)
        beam((s*.337,.899,.029),(s*.361,.858,.352),.065,tin)
    crate(0,.663,.15,blue,.519)
    plate(0,.934,-.378,.462,.34,.325,.061,ivory,paint,worn=True)
    block(0,.95,-.551,.375,.227,.069,black,glass)
    for x in [-.077,.077]:beam((x,.95,-.552),(x,.95,-.61),.048,mint,bulb)
    block(0,.397,.562,.631,.052,.035,pink,bulb)
    batch('axle',motion='front')
    import mesh
    for s in (-1,1):
        # A tread with two actual grooves, indexed hubs and raised lugs. Turn Y into X.
        profile=[(r,s*h) for r,h in [(.087,.34),(.172,.344),(.201,.366),(.203,.389),
                 (.191,.394),(.203,.4),(.203,.436),(.191,.44),(.203,.445),(.203,.473),
                 (.176,.494),(.118,.497),(.106,.478)]]
        ring(0,0,0,profile[::s],0x0d1721,cloth,22)
        beam((0,s*.433,0),(0,s*.493,0),.118,tin,steel,16)
        beam((0,s*.493,0),(0,s*.505,0),.083,blue,paint,16)
        beam((0,s*.505,0),(0,s*.522,0),.042,ochre,paint,6)
        for k in range(16):
            a=k*pi/8
            if k%2==0:
                u,v=.098*cos(a),.098*sin(a)
                beam((u,s*.492,v),(u,s*.506,v),.009,black,steel,5)
            def lug(t,h):return (.205*cos(a+t),s*h,.205*sin(a+t))
            quad(lug(0,.406),lug(.098,.406),lug(.184,.435),lug(.086,.435),0x333338,cloth)
    for i,(x,y,z,nx,ny,nz,*rest) in enumerate(mesh.m.v):
        mesh.m.v[i]=(y,-x,z,ny,-nx,nz,*rest)
    batch('finger',motion='hand')
    ring(0,0,0,[(.001,-.027),(.023,-.014),(.026,.008),(.015,.021),(.001,.027)],mint,bulb,12)

def weather():
    batch('weather','Mist')
    # The same shelter footprints clip both the drops and their motion on the GPU.
    for i in range(2870):
        x,z=rnd(-10,12),rnd(-19,6)
        if any(a-.47<x<c+.47 and b-.13<z<d+.13 for a,b,c,d in covers):continue
        if any(a<x<c and b<z<d for a,b,c,d in walls):continue
        y=rnd(.07,5.48)
        width=rnd(.002,.005)
        end=add((x,y,z),(.014,-rnd(.056,.17),.01))
        quad((x-width,y,z),(x+width,y,z),add(end,(width,0,0)),add(end,(-width,0,0)),
             dim(ice,rnd(.019,.061)),uv=[(2+y,0)]*4)
    for x,z in [(-2.08,-2.17),(2.08,-3.71),(-2.08,-6.12),(2.08,-7.44)]:
        for i in range(34):
            u=z+rnd(-1.32,1.32)
            y=rnd(.07,2.34)
            quad((x,y,u),(x+.007,y,u+.005),(x+.008,y+.062,u+.006),(x,y+.062,u),
                 (.14,.24,.33),uv=[(8+y,0)]*4)
    for z in [1.72,3.16,4.67]:
        for j in range(19):
            x=-1.27+rnd(-.083,.083)*.49
            rng.random()  # Preserve the authored X/Z sequence when replacing random lift.
            v=z+rnd(-.074,.074)*.49
            # Each crossing pair has one integer slot and starts at broth level.
            u=12+2*j
            for dx,dz in [(.069,0),(0,.069)]:
                quad((x-dx,1.135,v-dz),(x+dx,1.135,v+dz),(x+dx,1.321,v+dz),(x-dx,1.321,v-dz),
                     (.13,.091,.07),uv=((u,0),(u+1,0),(u+1,1),(u,1)))
