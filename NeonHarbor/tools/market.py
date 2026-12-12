"""Food, hand-lettered shop fronts and the rain arcade."""
from mesh import *

# Hand-drawn stroke centrelines. Each pair is x/y on a 10 by 10 grid.
letters={
 '九':'30342809 0373799987',
 '里':'1181851511 1383 5159 1777 0999',
 '面':'0191 5143 139399 1319 1989 3338 6368 3565 3767',
 '馆':'2003 133324 232837 6061 43429293 548485555989878757',
 '汤':'0112 0415 0926 319134949969 645739 847659',
 '小':'505939 2307 7397',
 '夜':'4051 0292 3206 2429 6346 5494765949 568899 6576',
 '市':'4051 0292 1814848878 5259',
 '潮':'0112 0415 0926 3141 2151 4042 2353552523 2454 4549 2757 616749 61919979 6393 6696',
 '汐':'0112 0415 0926 6035 5292845939 4567',
 '鱼':'3013 327252 2484872724 2585 5457 0999',
 '生':'3023 2292 5059 1585 0999',
 '鲜':'2003 124232 0454570704 0555 3437 0958 6071 9082 6292 6494 5696 7279',
 '花':'0292 3033 6063 4407 2529 64686999 9567',
 '茶':'0292 3033 6063 5306 5396 2777 5559 3829 6889',
 '修':'3005 2329 4348 7054 62927654 648597 7657 8759',
 '理':'0141 2454 2227 0847 5191955551 5393 7179 5797 4999',
 '电':'1383871713 1585 50597998',
 '台':'4004 0483 7295 1686891916',
 '灯':'1104 3314 202609 2648 4191 717959',
 '港':'0112 0415 0926 3191 4044 8084 2494 5436 7496 46868747499998',
 '口':'1181881811',
 '上':'5059 5393 0999',
 '行':'3003 4407 2529 5191 4494 747959',
 '北':'040433 0957 4049 60698998 9265',
 '水':'04142309 505939 5498 9375',
 '站':'1122 0343 1417 4337 0847 6065 6393 5595995955',
 '3':'1181845484881817 5484',
 '7':'118126',
 '0':'2181882821',
 '4':'7379 710696',
 '→':'0595 639567',
 '←':'9505 330537',
}
def sign(x,y,z,text,sz,col,side=0,vertical=False,case=black,reverse=False):
    # side 0 faces south; 1 east; 2 north; 3 west.
    nx,nz=[(0,1),(1,0),(0,-1),(-1,0)][side]
    w,h=((1.33,len(text)+.29) if vertical else (len(text)+.38,1.33))
    def slab(off,ww,hh,t,c,k):
        block(x+nx*off,y,z+nz*off,ww*sz if nz else t,hh*sz,t if nz else ww*sz,c,k)
    if not reverse:slab(0,w,h,.127,iron,steel)
    slab(.061,w-.055,h-.055,.029,dim(col,.24),bulb)
    slab(.078,w-.12,h-.12,.021,case,paint)
    for j,ch in enumerate(text):
        pos=j-(len(text)-1)/2
        def point(a,b):
            u=((int(a)-4.5)*.084+(0 if vertical else pos))*sz
            v=((4.5-int(b))*.084-(pos if vertical else 0))*sz
            return (x+nz*u+.102*nx,y+v,z-nx*u+.102*nz)
        for segment in letters[ch].split():
            pts=[point(a,b) for a,b in zip(segment[::2],segment[1::2])]
            for a,b in zip(pts,pts[1:]):
                if a!=b:beam(a,b,.033*sz,col,bulb,5)
    lamp(x+nx*.25,y,z+nz*.25,col,sz*5+1,.81,sz*.84)

def lantern(x,y,z,c):
    ring(x,y,z,[(.09,-.199),(.151,-.15),(.175,-.03),(.175,.08),(.14,.16),(.09,.21)],c,bulb,16)
    for k in [-1,1]:
        beam((x,y+k*.18,z),(x,y+k*.237,z),.098,black,steel,12)
    for k in range(-4,5):
        t=k*.039
        r=.18-.035*(t/.16)**2
        ring(x,y+t,z,[(r,-.004),(r,.004)],dim(c,.41),bulb,16)
    beam((x,y-.225,z),(x,y-.35,z),.021,red,cloth)
    lamp(x,y,z,c,3.35,1.05,.81)

def bowl(x,y,z,proxy=False):
    # The cobalt bands share the actual cross section with the glaze.
    profile=[(.055,-.0005),(.058,.004),(.06,.018),(.059,.022),(.087,.034),(.111,.063),
             (.13,.099),(.132,.104),(.134,.109),(.135,.113),(.136,.118),(.135,.121),
             (.131,.123),(.127,.121),(.125,.114),(.11,.082),(.04,.024)]
    if proxy:profile[0]=(.043,0)
    for a,b,c in [(0,6,ivory),(6,7,blue),(7,9,ivory),(9,10,blue),(10,16,ivory)]:
        ring(x,y,z,profile[a:b+1],c,china,64)
    beam((x,y+.091,z),(x,y+.099,z),.12,0xb54d13,broth,48)
    for i in range(12):
        u=rnd(-.045,.045)
        v=rnd(-.037,.036)
        path([(x+u+.058*cos(t*.31),y+.100+.003*sin(.5*t+i),z+v+.047*sin(.324*t)) for t in range(19)],.003,0xf1c872,china,4)
    for a,b in [(-.04,-.048),(.038,-.044)]:
        ring(x+a,y+.1,z+b,[(.031,-.006),(.035,.004),(.031,.012),(.002,.013)],ivory,china,20,.8)
        ring(x+a,y+.112,z+b,[(.02,0),(.016,.004),(.004,.006),(.0001,.006)],ochre,china,14,.77)
    for j in range(14):
        u,v=rnd(-.074,.062),rnd(.012,.069)
        r=rnd(.004,.007)
        ring(x+u,y+.1,z+v,[(r,-.001),(r,.007),(r*.64,.007),(r*.61,0)],pick([0x48913b,0x8ebe54,0xbad25b]),china,10,.78)
    for j in range(22):
        a=j*2.399
        r=rnd(.074,.111)
        ring(x+r*cos(a),y+.099,z+r*sin(a),[(rnd(.002,.006),0),(.0001,.0011)],0xffad32,broth,8,.89)
    # The low point of each octagonal rod rests on both 123 mm rim crests.
    for s,overhang in [(-1,.071),(1,.119)]:
        p=(x-.093,y+(.129 if proxy else .1276),z-.088+s*.012)
        q=(x+.167,y+(.127 if proxy else .1276),z+.058+s*.024)
        axis=sub(q,p)
        tip=p if proxy else sub(p,mul(axis,overhang))
        beam(tip,q,.0046,0x923c18,wood)
        for k in ([.86,.91] if proxy else [.888,.938]):
            a=add(p,mul(axis,k))
            beam(a,add(a,mul(axis,.022)),.00495,ochre,paint)
    lamp(x,y+.24,z,(.41,.22,.08),.5,1,.21)

def jar(x,y,z,i=0):
    r=.054+i*.007
    ring(x,y,z,[(r*.83,0),(r,.015),(r,.105),(r*.91,.12),(r*.68,.132),(r*.67,.17)],
         [0x882d16,0x287670,0xc37e32][i],china)
    beam((x,y+.16,z),(x,y+.184,z),r*.78,black,steel,14)
    ring(x,y+.05,z,[(r+.002,-.012),(r+.002,.012)],ivory,cloth,14)

def crate(x,y,z,c,w=.68):
    plate(x,y+.228,z,w,.445,.52,.042,c,paint,y<.15)
    for h in (.04,.39):
        plate(x,y+h,z,w+.028,.058,.55,.028,black)
    for j in range(-3,4):
        block(x+j*w*.124,y+.22,z+.261,.035,.255,.014,dim(c,.61),paint)
    block(x,y+.252,z+.282,.205,.12,.009,ivory,cloth)
    for i in range(9):
        block(x-.081+.019*i,y+.252,z+.288,.004+(i%3)*.002,.087,.003,black)

def cable(a,b,sag,r=.023,c=black):
    pts=[add(add(a,mul(sub(b,a),i/16)),(0,-sag*i*(16-i)/64,0)) for i in range(17)]
    path(pts,r,c,paint,6)
    for k in (2,8,13):
        beam(pts[k],add(pts[k],mul(unit(sub(pts[k+1],pts[k])),.066)),r*1.38,tin,steel)

def canopy(x,z,side,w,c):
    end=x+side*2.04
    cover((x+end)/2,z,2.04,w)
    def corner(i,j):
        return (x+side*2.04*i,3.16-.56*i-.16*sin(i*pi)-.093*sin(j*pi)**2,z-w/2+w*j)
    for k in range(24):
        a,b=k/24,(k+1)/24
        colorBand=c if k%8<7 else dim(ivory,.58)
        for j in range(6):
            p,q=j/6,(j+1)/6
            quad(corner(p,a),corner(p,b),corner(q,b),corner(q,a),colorBand,cloth)
        u,v=corner(1,a),corner(1,b)
        quad(u,v,add(v,(0,-.16-.051*sin(k*pi/3)**2,0)),add(u,(0,-.16-.051*sin((k-1)*pi/3)**2,0)),colorBand,cloth)
    beam((end,2.51,z-w/2),(end,2.51,z+w/2),.03,tin)
    for v in [z-w/2+.055,z+w/2-.055]:
        beam((end,0,v),(end,2.58,v),.034,0x2f383f,steel,end=tin)
        wall(end,v,.09,.09)
        beam((x,3.09,v),(end,2.48,v),.024,iron)
        # Keep the collar above the standing sight line across the fish beacon.
        for y in [.25,2.14,2.4]:
            band=ochre if (z<-5) != (y<.3) else 0x676456
            beam((end,y,v),(end,y+.065,v),.051,dim(band,.32),paint,end=band)
    beam((end-.28*side,2.42,z-w*.32),(end-.28*side,2.42,z+w*.32),.026,gold,bulb)
    lamp(end-.28*side,2.4,z,gold,3.6,1.24)

def shop(proxy=False):
    batch('shop')
    cover(0,3.12,7.1,6.32)
    block(0,3.25,3.12,7.1,.21,6.32,iron)
    block(0,1.65,6.22,7,3.3,.16,0xb5825c,wood,True)
    block(-3.49,1.65,3.1,.15,3.3,6.23,blue,paint,True)
    for z in [1.,5.13]:block(3.49,1.65,z,.15,3.3,2.2,iron,paint,True)
    block(3.49,2.87,3.05,.15,.66,2.1,iron)
    for i in range(23):
        block(-3.28+i*.3,.013,3.1,.296,.045,6.18,dim(teak,rnd(.37,.73)),wood)
        block(-3.28+i*.3,2.99,3.1,.08,.27,6.18,dim(teak,.53),wood)
    for x in [-2.36,2.36]:
        block(x,.51,0,2.22,1,.15,teak,wood,True)
        block(x,2.89,0,2.22,.63,.15,iron)
        for j in range(-4,5):
            block(x+j*.269,1.74,0,.043,1.7,.079,teak,wood)
        for y in [1.01,1.58,2.55]:block(x,y,0,2.31,.063,.14,teak,wood)
        for y in [.22,.39,.56,.73,.90]:block(x,y,-.077,2.18,.04,.06,iron,steel)
        for a in (-1.11,1.11):block(x+a,1.51,0,.115,3.02,.18,iron,steel)
        lantern(x,2.556,-.39,amber)
        beam((x,2.656,-.39),(x,2.99,-.39),.013,black)
        block(x,2.98,-.23,.076,.085,.54,iron)
    sign(0,2.89,-.15,'九里面馆',.446,amber,2,case=0x3e2118)
    sign(-3.25,2.01,3.02,'夜汤面',.58,gold,1,case=0x482319)
    sign(0,2.05,6.09,'九里',.63,amber,2)
    sign(3.36,1.83,1.,'夜市→',.35,ice,3)
    for i in range(9):
        x=-1.09+i*.27
        block(x,2.635,0,.256,.42+.04*cos(i),.036,red if i%3 else 0x9c2924,cloth)
        block(x,2.51,-.021,.236,.018,.01,ivory,cloth)
    for x in [-1.19,1.43]:
        for z in [1.5,3.13,4.91]:
            beam((x,2.5,z),(x,3.16,z),.011,black)
            lantern(x,2.51,z,amber if x<0 else gold)
    block(-1.72,.46,3.21,1.04,.91,4.33,0x7d3e21,wood,True)
    plate(-1.59,.946,3.21,1.38,.142,4.56,.096,teak,wood,True)
    for i in range(31):
        block(-1.18,.48,1.13+i*.139,.077,.86,.067,teak,wood)
    block(-1.126,.779,3.21,.029,.035,4.31,dim(amber,.44),bulb)
    for i in range(8):
        jar(-2.04,1.018,1.6+i*.42,i%3)
    for z in [1.52,2.31,4.39,5.02]:
        beam((-.52,.042,z),(-.52,.55,z),.041,iron)
        beam((-.52,.031,z),(-.52,.076,z),.218,iron,steel,20)
        beam((-.52,.52,z),(-.52,.609,z),.223,red,paint,24)
        ring(-.52,.49,z,[(.21,0),(.212,.018)],ochre,steel,24)
        wall(-.52,z,.42,.43)
    for z in [1.72,3.16,4.67]:
        plate(-1.39,1.026,z,.697,.019,.47,.044,0x352020,wood,tray=None if proxy else (1.017,-1.27,z))
        bowl(-1.27,1.036,z,proxy)
        jar(-1.64,1.035,z-.04,1)
    for j in range(3):
        y=.67+j*.54
        block(3.19,y,5.23,.53,.051,1.62,teak,wood)
        for i in range(6):jar(3.14,y+.03,4.59+i*.241,(i+j)%3)
    for z in [4.41,6.05]:block(3.06,1.,z,.055,1.97,.056,tin,steel)
    wall(3.19,5.23,.54,1.7)
    for x in [1.64,2.54]:
        crate(x,.03,5.67,blue if x>2 else ochre)
    for i in range(3):
        z=.67+i*.47
        beam((-2.89,.04,z),(-2.89,1.2,z),.192,tin,steel,16)
        for y in [.25,1.05]:ring(-2.89,y,z,[(.2,0),(.2,.05)],black)
        wall(-2.89,z,.44,.44)
    for z in (2.862,3.097,4.354,5.728):
        beam((-3.252,2.86,z),(-3.252,.24,z),.079,iron)
        for y in [.37,2.47]:beam((-3.252,y,z),(-3.252,y+.093,z),.094,tin)
    wall(-3.295,3.16,.4,5.99)

def stalls():
    from goods import display
    original=rng.getstate()
    for i,(s,z,c,label,glow) in enumerate([(1,-2.17,red,'生鱼',pink),(-1,-3.71,blue,'花茶',mint),
                                         (1,-6.12,0x206782,'电台',ice),(-1,-7.44,0xa13622,'修理',amber)]):
        x=-s*4.13
        batch('stall'+str(i))
        w=3.31 if i!=1 else 2.83
        canopy(x,z,s,w,c)
        sign(x+1.92*s,3.81,z+1.1,label,.74,glow,0,True)
        sign(x+1.92*s,3.81,z+1.1,label,.74,glow,2,True,reverse=True)
        beam((x,4.73,z+1.1),(x+1.92*s,4.73,z+1.1),.042,iron)
        beam((x,3.01,z+1.1),(x+1.92*s,3.01,z+1.1),.042,iron)
        lantern(x+1.72*s,2.02,z+.99,amber)
        beam((x+1.72*s,2.22,z+.99),(x+1.72*s,2.65,z+.99),.012,iron)
        plate(x+1.25*s,.907,z,.999,.116,2.63,.069,tin,steel,True)
        block(x+1.18*s,.44,z,.91,.87,2.48,c,paint)
        sign(x+1.649*s,.51,z,label,.39,gold,1 if s>0 else 3)
        batch('wares'+str(i),detail=11)
        display(i,x,z,s,w)
        batch('stall'+str(i))
        for j in range(2):crate(x+s*.42,.01,z+1.01-j*.96,blue)
        wall(x+s*.56,z,1.,w-.28)
        cable((x,6,z),(-x,5,z+.82),1.08)
        cable((x,6.21,z),(-x,5.21,z+.82),1.35,.018,iron)
    rng.setstate(original)
