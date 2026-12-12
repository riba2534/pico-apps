"""Street hardware and second-read layers. Keep service clearances in the generated plan."""
from market import *

def pinwheel(x,y,z,r,col):
    beam((x,y,z-.019),(x,y,z+.015),r,iron,steel,16)
    beam((x,y,z),(x,y,z+.049),r*.21,col,paint)
    for j in range(7):
        a=j*2*pi/7
        def p(t,h,d):
            return (x+r*h*cos(a+t),y+r*h*sin(a+t),z+d)
        quad(p(0,.13,.023),p(.43,.9,.027),p(.74,.86,.032),p(.58,.22,.04),col,steel)
    for j in range(-3,4):
        h=j*r*.24
        radius=sqrt(r*r-h*h)
        beam((x-radius,y+h,z+.05),(x+radius,y+h,z+.05),.006,black,steel,5)

def alley():
    batch('sideyard')
    # Street-facing noodle shop access, grouped water meters and tea-green slatted lockers.
    for z in [2.14,4.01]:
        block(3.556,1.33,z,.111,2.61,.093,teak,wood)
        block(3.624,1.33,z,.03,2.52,.026,dim(amber,.62),bulb)
    sign(3.619,2.647,3.09,'九里面馆',.339,amber,1)
    for x in [4.2,5.36,6.52,7.68,8.84,10.]:
        block(x,1.27,5.288,1.09,2.49,.218,dim(blue,rnd(.51,1.19)),paint,True)
        block(x,2.189,5.153,.99,.472,.134,iron,steel)
        block(x,1.269,5.133,.759,.59,.084,black,glass)
        for i in range(6):
            block(x,2.017+.054*i,5.073,.874,.018,.046,tin,steel)
        for u in [-.23,0,.23]:
            beam((x+u,1.31,5.061),(x+u,1.31,5.113),.036,pick([amber,ice,red]),bulb)
        block(x,.889,5.137,.779,.122,.084,ochre,paint)
        block(x,1.753,5.144,.089,.09,.046,ivory,china)
        beam((x-.29,.387,5.094),(x+.29,.387,5.094),.051,iron)
    sign(6.958,2.937,5.232,'潮汐电台',.533,ice,2)
    for z in [.31,.72,1.08,1.69]:
        rad=rnd(.051,.09)
        beam((3.684,.04,z),(3.684,3.15,z),rad,iron)
        for h in [.42,1.12,1.49,2.81]:
            beam((3.684,h,z),(3.684,h+.054,z),rad+.031,tin)
        beam((3.675,1.24,z),(3.788,1.24,z),.115,red,paint)
        beam((3.775,1.24,z),(3.8,1.24,z),.097,ivory,china)
        beam((3.808,1.24,z),(3.808,1.317,z+.042),.009,black)
    wall(3.687,1.04,.22,1.72)
    for i in range(4):
        x=4.699+i*.974
        block(x,1.06,-2.18,.888,1.786,.312,iron,steel,True)
        block(x,1.06,-2.01,.766,1.553,.052,black,paint)
        pinwheel(x,1.494,-1.954,.276,tin)
        pinwheel(x,.69,-1.954,.276,blue)
        for j in range(7):block(x-.282+j*.081,1.083,-1.95,.05,.061,.025,dim(ice,.55),bulb)
    sign(8.16,2.59,-4.26,'港口→',.447,amber,1)
    for z in [-3.3,-6.39,-7.97]:
        block(8.11,1.55,z,.21,3.21,.32,tin,steel,True)
        for j in range(9):
            block(8.22,.46+j*.276,z,.06,.061,.36,black,paint)
    for j in range(5):
        cable((3.49,3.31-.07*j,4.6-j*.069),(9.64,5.84-j*.21,-2.32),.95+j*.091,.026)
    # Overhead heat exchanger and service arch at the corner.
    for x in [4.1,6.73,7.36,7.68]:
        beam((x,3.56,5.44),(x,3.56,-2.4),.093,blue if x<7 else tin)
        for j in range(6):
            z=-2+j*1.317
            beam((x,3.56,z),(x,3.56,z+.097),.13,iron)
    for z in [-1.47,2.74,4.21]:
        beam((4.03,3.434,z),(7.91,3.434,z),.056,iron)
        beam((4.79,3.36,z),(6.53,3.36,z),.041,gold,bulb)
        lamp(5.65,3.36,z,gold,4.4,.81,.798)
    for i in range(5):
        block(5+i*.95,.038,.008,.89,.069,.26,iron,steel)
        for j in range(8):block(4.61+i*.95+j*.106,.078,.008,.041,.017,.255,tin,steel)

def details(proxy=False):
    batch('galley',detail=9)
    # Tiled prep wall with a row of clean dishes and taps.
    for i in range(12):
        for j in range(5):
            block(-3.39,.64+j*.216,1.65+i*.336,.063,.207,.326,
                  dim(0x447a79 if j!=3 else ivory,rnd(.54,.89)),china)
    for x in [-3.,-.97]:
        cable((x,2.83,.06),(x,2.96,6.04),.21,.016)
    for z in [2.18,3.75,4.96]:
        # Recess the washing station into the back counter. Leave a full lean in the aisle.
        block(-3.26,1.017,z,.31,.092,1.01,tin,steel,True)
        for j in range(6):
            ring(-3.226,1.074+j*.03,z,[(.065,0),(.102,.052),(.099,.06),(.057,.01)],ivory,china,14)
        beam((-3.32,1.05,z+.279),(-3.32,1.419,z+.279),.022,tin)
        beam((-3.32,1.41,z+.279),(-3.17,1.41,z+.279),.021,tin)
        beam((-3.17,1.41,z+.279),(-3.17,1.33,z+.279),.024,tin)
    for z in [1.97,3.86]:
        ring(-1.69,1.017,z,[(.056,0),(.07,.196),(.057,.197),(.053,.011)],0x422719,wood)
        for k in range(17):
            a=k*2*pi/17.
            beam((-1.69,1.025,z),(-1.69+.054*cos(a),1.31+rnd(-.024,.025),z+.055*sin(a)),.0049,ochre,wood,5)
    for x in [-1.985,-1.873]:
        for j in range(7):
            z=1.53+j*.57
            beam((x,1.019,z),(x,1.023,z),.01,dim(iron,.8))
    for z in [1.06,2.31,4.33,5.22]:
        block(-1.644,1.034,z,.141,.008,.096,dim(ivory,.74),cloth)
        for i in range(4):
            block(-1.601-i*.028,1.04,z,.009,.004,.066,iron,ink)
    # Porcelain tasting spoons on the front end of each lacquered tray.
    for z in [1.72,3.16,4.67]:
        foot=(.001,-.012) if proxy else (.018,-.0145)
        ring(-1.49,1.05,z+.129,[foot,(.046,.005),(.046,.011),(.027,.003),(.004,0)],ivory,china,16,.61,seal=not proxy)
        beam((-1.526,1.055,z+.129),(-1.664,1.103,z+.131),.009,ivory,china)
        # Pigment follows the outer slope of the bowl.
        for j in range(15):
            a=j*(2*pi/15)
            def p(da,r,h):return (-1.27+r*cos(a+da),1.036+h,z+r*sin(a+da))
            quad(p(-.069,.1212,.08),p(0,.129,.094),p(.069,.1212,.08),p(0,.1133,.065),blue,china)
    for x in [-2.69,-1.69,-.69,.69,1.69,2.69]:
        beam((x,.971,6.09),(x,2.981,6.09),.041,teak,wood)
    for i in range(5):
        block(1.437+i*.39,1.888,6.02,.294,1.17,.066,ivory,wood)
        block(1.437+i*.39,2.291,5.978,.221,.217,.022,red,paint)
        for k in range(7):block(1.437+i*.39,2.046-k*.096,5.976,rnd(.061,.171),.023,.024,iron,ink)

def profile():
    # Water tanks, pressure valves, mast cages and butterfly roof structures.
    batch('roofs')
    for x,z,h in [(-6.2,-2.3,22.2),(-6.,-6.1,13.6),(5.9,-4.45,16.8),(7.,6.49,26.9)]:
        ring(x,h,z,[(1.1,0),(1.32,.5),(1.32,2.76),(.94,3.12),(.02,3.28)],tin,paint,14)
        for y in [.77,1.17,2.39,2.54]:beam((x,h+y,z),(x,h+y+.098,z),1.39,iron,steel,16)
        for s in [-1,1]:
            beam((x+s*.97,h,z-.97),(x+s*.97,h+4.22,z-.97),.091,black)
            beam((x+s*.97,h+4.13,z-.97),(x+s*1.01,h+4.81,z-.97),.086,amber,bulb)
        cable((x-.97,h+3.68,z-.97),(x+.97,h+3.68,z-.97),.28)
    for i in range(17):
        x=-60+7.25*i
        z=rnd(-75.,-53.)
        h=rnd(21.,68.)
        r=rnd(2.1,5.07)
        c=pick([0x152335,0x263644,0x354459])
        ring(x,0,z,[(r,-2),(r,h*.78),(r*.74,h*.84),(r*.74,h),(.01,h)],c,stone,9)
        for j in range(5):
            y=h-1-j*1.31
            ring(x,y,z,[(r*.78,0),(r*.78,.297)],dim(pick([gold,ice,pink]),rnd(.12,.461)),bulb,9)
        beam((x,h,z),(x,h+4,z),.176,black)
        beam((x,h+4,z),(x,h+4.66,z),.218,pink,bulb)
