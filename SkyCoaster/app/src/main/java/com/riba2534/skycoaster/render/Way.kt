package com.riba2534.skycoaster.render

import com.riba2534.skycoaster.model.*
import kotlin.math.*

/** Fused steelwork, with additional ties and fasteners streamed into view by sector. */
class Way(val track: Track) {
    companion object {
        const val SECTORS=16
        fun visible(centre: V,eye: V,look: V): Boolean {
            val delta=centre-eye
            return (delta dot delta)<4900 || (delta dot look)> -38
        }
    }
    private fun Mesh.sweep(a: Double,b: Double,x: Double,y: Double,r: Double,
                           color: Int, sides: Int,step: Double) {
        val steps=ceil((b-a)/step).toInt()
        val first=count
        for(i in 0..steps) {
            val f=track.frame(a+(b-a)*i/steps)
            val p=f.at(x,y)
            val darkness=if(f.mark in 516.0..593.0) .25+.45*cos(f.mark*PI/8).pow(4) else 1.0
            for(j in 0..sides) {
                val u=j.toDouble()/sides
                val n=f.r*cos(2*PI*u)+f.u*sin(2*PI*u)
                val glint=if(color==STEEL && j==2) .86 else 0.0
                val k=vertex(p+n*r,n,color,(shade(n)+glint)*darkness,1,u,if(i%2==0) .01 else .99)
                if(i>0 && k>first && j>0) join(k-sides-2,k-1,k,k-sides-1)
            }
        }
    }
    fun rails(sector: Int, fine: Boolean) = Mesh().apply {
        val a=track.length*sector/SECTORS
        val b=track.length*(sector+1)/SECTORS
        // Equal section topology at every end cap, even where the two detail levels meet.
        for(h in listOf(-1.0,1.0))
            sweep(a,b,h*Track.GAUGE,.0,Track.RAIL,STEEL,12,if(fine) .55 else 2.3)
        sweep(a,b,.0,-.49,.17,RED,8,if(fine) 1.1 else 2.7)
        val ties=if(fine) 56 else 28
        for(i in 0 until ties) {
            val f=track.frame(a+(b-a)*i/ties)
            exposure=if(f.mark in 516.0..593.0) .42 else 1.0
            block(f.at(.0,-.327),f.r*.813,f.u*.062,-f.f*.089,if(i%7==0) GOLD else RED)
            for(h in listOf(-1.0,1.0)) {
                block(f.at(.549*h,-.171),f.r*.055,f.u*.135,-f.f*.074,IRON,1)
                if(fine) {
                    block(f.at(.552*h,-.054),f.r*.048,f.u*.027,-f.f*.085,STEEL,1)
                    tube(f.at(.515*h,-.06),f.at(.515*h,-.015),.027,GOLD,6)
                    if(i%7==0) tube(f.at(Track.GAUGE*h,.0,-.013),f.at(Track.GAUGE*h,.0,.013),.075,IRON)
                }
            }
            if(f.mark in 12.0..137.0 || f.mark in 965.0..1031.0) {
                val lift=f.mark<150
                val span=(b-a)/ties
                block(f.at(.0,-.192),f.r*.181,f.u*.075,-f.f*(span*.505),BLACK,1)
                if(fine && lift) for(j in 0..5) {
                    val o=(j-2.5)*span/6
                    block(f.at(.0,-.103,o),f.r*.111,f.u*.036,-f.f*.052,STEEL,1)
                    block(f.at(.0,-.06,o),f.r*.062,f.u*.011,-f.f*.029,IRON,1)
                }
                if(!lift) for(h in listOf(-1.0,1.0))
                    block(f.at(.165*h,-.07),f.r*.028,f.u*.122,-f.f*(span*.42),GOLD,1)
            }
        }
    }

    fun pylons() = Mesh().apply {
        for(i in 0 until 84) {
            val f=track.frame(track.length*i/84)
            val top=f.at(.0,-.715)
            val r=(f.f cross Y).unit()
            block(top,f.r*.86,f.u*.085,-f.f*.28,IRON,1)
            for(h in listOf(-1.0,1.0)) {
                val foot=top-Y*(top.y-.18)+r*(h*(.96+top.y*.082))
                val head=top+f.r*(h*.63)
                box(foot,.99,.77,.99,0x849293)
                val shadow=V(foot.x,.102,foot.z)
                sail(shadow-X*.68-Z*.51,shadow+X*.51-Z*.64,shadow+Z*1.87+X*.93,0x11495a,0x19858d,false)
                box(foot+Y*.405,.72,.081,.72,IRON)
                tube(foot,head,.183,0x297477,8)
                tube(head,head.mix(foot,.08),.215,CREAM,8)
                if(top.y>5) {
                    val levels=ceil(top.y/7).toInt()
                    for(k in 0 until levels) {
                        val start=foot.mix(head,k.toDouble()/levels)
                        val end=foot.mix(head,(k+1.0)/levels)
                        val otherFoot=foot-r*(2*((foot-top) dot r))
                        val other=otherFoot.mix(top-f.r*(h*.63),(k+1.0)/levels)
                        tube(start,other,.073,0x397478,5,caps=false)
                        if(h<0) tube(end,other,.094,0x397478,5,caps=false)
                    }
                }
            }
        }
    }

    fun catwalk() = Mesh().apply {
        val a=track.distance(12)
        val b=track.distance(271)
        for(h in listOf(-1.0,1.0)) {
            for(i in 0..3) {
                val p=V(1.28*h,10.32-i*.094,-11.2-i*.266)
                box(p,.532,.129,.28,WOOD,2)
                tube(p+X*(h*.24),p+X*(h*.24)+Y*.86,.04,IRON,7)
            }
            tube(V(1.52*h,11.22,-10.89),V(1.52*h,11.19,-12.0),.046,GOLD)
            sweep(a,b,1.52*h,1.19,.046,GOLD,8,.68)
            sweep(a,b,1.52*h,.72,.029,STEEL,6,1.1)
            sweep(a,b,1.27*h,-.08,.14,IRON,7,.84)
            for(i in 0..132) {
                val f=track.frame(a+(b-a)*i/132)
                val base=f.at(1.52*h,-.43)
                tube(base,f.at(1.52*h,1.19),.048,IRON,7)
                tube(f.at(1.52*h,1.09),f.at(1.52*h,1.24),.066,if(i%4==0) CREAM else RED)
                tube(f.at(.0,-.49),base,.076,RED,6)
                block(f.at(1.28*h,.054),f.r*.273,f.u*.041,-f.f*.983,
                    if(i%4==0) 0x866049 else WOOD,2)
            }
        }
        // Portal fins mark the dive and pass outside the train's full swept envelope.
        for(i in 0..5) {
            val f=track.frame(track.distance(215+i*9))
            for(h in listOf(-1.0,1.0)) {
                val a0=f.at(h*2.78,-.55)
                val top=f.at(h*3.9,5.66)
                tube(f.at(.0,-.49),a0,.137,IRON)
                tube(a0,top,.145,RED,10)
                tube(a0.mix(top,.64),top,.17,CREAM)
                tube(a0.mix(top,.88),top,.189,GOLD)
                val banner=top+f.r*(h*1.8)-f.u*.51
                sail(top,a0.mix(top,.8),banner,if(i%2==0) RED else TEAL,CREAM)
            }
        }
    }

    fun station() = Mesh().apply {
        for(h in listOf(-1.0,1.0)) {
            for(i in -39..39) {
                val z=i*.28
                val c=if(i%4==0) 0xc08a61 else if(i%3==0) 0xeaac6d else 0xe6a366
                box(V(h*2.83,10.37,z),3.6,.19,.27,c,2)
                box(V(h*1.16,10.472,z),.18,.019,.26,GOLD)
                if(i%4==0) box(V(h*2.9,10.04,z),3.64,.48,.19,IRON)
            }
            for(i in -2..2) {
                val p=V(3.83*h,10.0,i*4.85)
                box(p-Y*5,.59,10.64,.59,0x926044,2)
                box(p+Y*2.2,.31,4.4,.31,0xa64527,2)
                box(p+Y*.64,.47,.48,.47,IRON)
                box(p+Y*4.0,.56,.35,.7,GOLD)
                val joint=p+Y*4.73-X*(h*1.49)
                tube(p+Y*2.7,joint,.117,WOOD)
                for(j in listOf(p+Y*2.7,joint,p+Y*4.0)) {
                    box(j,.411,.27,.442,IRON,1)
                    for(x in listOf(-.132,.132)) for(z in listOf(-1.0,1.0))
                        tube(j+X*x+Z*(z*.219),j+X*x+Z*(z*.244),.044,GOLD,6)
                }
                for(k in listOf(3.78,4.23,.93)) {
                    box(p+Y*k,.382,.058,.391,IRON,1)
                    box(p+Y*(k+.057),.392,.032,.402,GOLD,1)
                }
                tube(p+Y*4.31,V(.0,15.42,p.z),.153,WOOD)
                val lamp=p+Y*3.07-X*(h*.89)
                tube(lamp,lamp+Y*1.51,.027,IRON)
                for(k in -5..5) {
                    val y=k*.046
                    val r=.151+.069*cos(y*6.1)
                    tube(lamp+Y*(y-.023),lamp+Y*(y+.023),r,
                        mixColor(0xff9b27,0xfff6b6,1-abs(k)/6.0),18,0,caps=false)
                    if(k%2==0) tube(lamp+Y*(y-.006),lamp+Y*(y+.006),r+.004,0xd85b21,18)
                }
                for(k in listOf(-1.0,1.0)) {
                    tube(lamp+Y*(k*.248),lamp+Y*(k*.302),.178,IRON,18)
                    tube(lamp+Y*(k*.302),lamp+Y*(k*.325),.144,GOLD,18)
                    tube(lamp+Y*(k*.326),lamp+Y*(k*.405),.067,RED,16)
                }
                for(k in -2..2) tube(lamp-Y*.39,lamp+X*(k*.023)-Y*.65,.019,RED,6)
                val pool=p+Y*.482-X*(h*.92)
                face(pool-X*.55-Z*.6,pool+X*.61-Z*.62,pool+X*.62+Z*.63,pool-X*.55+Z*.6,
                    0xd79551,2,false,0xf6b961)
                box(p+Y*.478-X*(h*.2),1.04,.015,1.25,0x915432)
            }
            for(k in 0..15) {
                val x=k*.31+.145
                box(V(h*x,15.57-.28*x,.0),.314,.23,22.1,if(k%2==0) TEAL else 0x195360,2)
            }
            for(i in -20..20) {
                val z=i*.53
                box(V(h*4.3,11.04,z),.066,1.22,.066,IRON)
                tube(V(h*4.67,14.33,z),V(h*4.67,14.33,z+.51),.18,0x234554)
            }
            box(V(h*4.3,11.63,.0),.15,.128,21.82,WOOD,2)
            box(V(h*3.83,14.20,.0),.38,.31,22.18,0xac4023,2)
            for(i in -3..3) {
                val p=V(3.22*h,10.84,i*1.31)
                box(p,.63,.13,1.16,WOOD,2)
                box(p+X*(h*.29)+Y*.28,.088,.55,1.16,0xb55835,2)
                for(j in listOf(-.36,.36)) box(p-Y*.21+Z*j,.43,.41,.092,IRON)
            }
        }
        for(i in 0..7) {
            val z=7.3-i*2.3
            box(V(.0,14.22,z),7.88,.24,.19,0xbd5732,2)
            box(V(.0,14.09,z),3.17,.057,.14,0xffcc80)
        }
    }

    /** The rock is an annulus, including its actual bore and both cut faces. */
    fun cliff() = Mesh().apply {
        val n=37
        val steps=71
        fun wall(i: Int,j: Int,outer: Boolean): V {
            val s=track.distance(Track.BORE)+(track.distance(Track.EXIT)-track.distance(Track.BORE))*i/steps
            val f=track.frame(s)
            val a=j*2*PI/n
            val ridge=sin(5*a+i*.59)*cos(3*a-i*.29)
            val radius=if(outer) 13+8*sin(i*PI/steps)+ridge*2 else 4.48+.36*ridge
            return f.at(cos(a)*radius,1.46+sin(a)*radius*(if(outer) 1.63 else 1.0))
        }
        for(i in 0..steps) for(j in 0 until n) {
            val a=wall(i,j,false); val b=wall(i,j+1,false)
            val c=wall(i,j,true); val d=wall(i,j+1,true)
            if(i==0 || i==steps) face(a,b,d,c,0x736156,lit=false,top=0x44766b)
            if(i<steps) {
                val glow=cos(i*PI*10/steps).pow(6)
                val warm=cos(i*PI*10/steps)>.0
                val base=if((i+j)%3==0) 0x455572 else 0x4a4b66
                val light=if(warm) 0xfcab72 else 0x40dcf5
                val brightness=.19+.66*abs(cos(j*PI*2/n))
                face(a,b,wall(i+1,j+1,false),wall(i+1,j,false),
                    mixColor(base,light,glow*brightness),3,false,
                    mixColor(base,light,cos((i+1)*PI*10/steps).pow(6)*brightness))
                face(c,d,wall(i+1,j+1,true),wall(i+1,j,true),if(j in 3..15) 0x3e7459 else 0x706158)
            }
        }
        for(i in 0..10) {
            val f=track.frame(track.distance(Track.BORE)+(track.distance(Track.EXIT)-track.distance(Track.BORE))*i/10)
            val p=f.at(.0,1.46)
            hoop(p,f.r,f.u,4.09,.19,0x172534,24)
            for(j in 0 until 24) {
                val a=j*PI/12
                val n0=f.r*cos(a)+f.u*sin(a)
                val tangent=n0 cross f.f
                val joint=p+n0*4.09
                block(joint,tangent*.115,n0*.219,-f.f*.207,0x445672,1)
                val pin=joint-n0*.214
                tube(pin,pin-n0*.04,.06,if(j%3==0) GOLD else STEEL,6)
                if(j%3==0 && i<10) {
                    val g=track.frame(track.distance(Track.BORE)+(track.distance(Track.EXIT)-track.distance(Track.BORE))*(i+1)/10)
                    tube(pin,g.at(cos(a)*3.876,1.46+sin(a)*3.876),.05,IRON)
                }
            }
            for(h in listOf(-1.0,1.0)) {
                val light=p+f.r*(3.84*h)
                tube(light-f.u*.79,light+f.u*.79,.121,if(i%2==0) 0xffc473 else 0x50f7fd)
                val base=f.at(h*2.63,-.16)
                tube(base,base+f.u*1.97,.087,IRON)
                tube(base+f.u*1.37,base+f.u*1.94,.12,0x5aedff)
            }
        }
    }

    fun gate() = Mesh().apply {
        val p=Y*1.52
        fun at(i: Int)=p+X*(2.56*cos(i*PI/24))+Y*(2.56*sin(i*PI/24))
        for(i in -4 until 28) tube(at(i),at(i+1),.068,GOLD,8,0)
        for(i in -1..9) {
            val a=i*PI/8
            val dir=X*cos(a)+Y*sin(a)
            val side=Y*cos(a)-X*sin(a)
            val c=p+dir*2.56
            block(c,dir*(if(i%4==0) .22 else .105),side*.087,Z*.086,CREAM)
        }
        for(i in 0..4) {
            val a=i*2*PI/5
            sail(p+Y*2.05+X*(.16*sin(a-.63))+Y*(.16*cos(a-.63)),
                p+Y*2.05+X*(.16*sin(a+.63))+Y*(.16*cos(a+.63)),
                p+Y*2.05+X*(.39*sin(a))+Y*(.39*cos(a)),GOLD,CREAM,false)
        }
    }
}
