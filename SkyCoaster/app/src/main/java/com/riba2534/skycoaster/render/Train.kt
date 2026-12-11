package com.riba2534.skycoaster.render

import com.riba2534.skycoaster.model.*
import kotlin.math.*

object Train {
    // In car coordinates +Z is aft. Arm pivots are fixed to the two cheek plates.
    // Front-mounted pivots swing the bar away from the face on release.
    val hinge = V(0.0,.788,-.837)
    private val lap = V(.0,.91,.12)
    fun restraintRotation(closed: Double) = turn(X,-.79*(1-closed))
    fun restraintOrigin(rotation: Q) = hinge+rotation*(lap-hinge)
    const val TYRE = .145
    val axleHeight = Track.RAIL+TYRE

    fun cabin(full: Boolean=false) = Mesh(full).apply {
        // Underframe, rubber footwell, anti-slip strips and kick plate
        box(V(0.0,.37,-.06),1.14,.12,2.17,IRON,1)
        box(V(0.0,.455,-.06),1.15,.06,2.06,BLACK,3)
        for(i in 0..12) box(V(0.0,.49,-.98+i*.07),.92,.016,.022,IRON,3)
        box(V(0.0,.57,.07),.94,.18,.83,0x13263c,3)
        box(V(0.0,.697,.07),.86,.1,.75,0x265165,3)
        box(V(0.0,1.01,.48),.95,.98,.17,BLACK,3)
        for(i in 0..6) tube(V(-.38,.78+i*.103,.36),V(.38,.78+i*.103,.36),.062,0x265165,14,3)
        tube(V(-.25,1.54,.53),V(.25,1.54,.53),.132,IRON,24,3)
        // Double skin with recessed bevels and a wraparound enamel prow.
        val profile = listOf(0.0 to -1.21,.34 to -1.19,.51 to -1.125,.627 to -1.015,
            .694 to -.84,.711 to -.56,.711 to .48,.665 to .77,.5 to .915,.0 to .98)
        for(h in listOf(-1.0,1.0)) {
            fun shell(i: Int,y: Double,inset: Double): V {
                val (x,z)=profile[i]
                val top=.786+.15*smooth((z+1)/.6)+.19*smooth((z-.22)/.65)
                return V(x*h*inset,.36+(top-.36)*y,z*inset)
            }
            for(i in 0 until profile.lastIndex) {
                fun band(a: Double,b: Double,w: Double,d: Double,c: Int,tile: Int=0) {
                    val p=shell(i,a,w); val q=shell(i+1,a,w)
                    val u=shell(i+1,b,d); val v=shell(i,b,d)
                    if(h>0) face(p,v,u,q,c,tile) else face(p,q,u,v,c,tile)
                }
                band(.0,.22,.94,1.0,IRON,1)
                band(.22,.77,1.0,1.0,RED)
                band(.77,.83,1.0,1.0,CREAM)
                band(.83,.94,1.0,1.0,RED)
                band(.94,1.0,1.0,.98,GOLD,1)
                band(1.0,1.0,.98,.87,RED)
                band(1.0,.94,.87,.84,IRON,1)
                band(.94,.0,.84,.84,0x294053,3)
                tube(shell(i,1.0,.89),shell(i+1,1.0,.89),.016,STEEL,10)
            }
        }
    }

    fun hardware() = Mesh(true).apply {
        for(h in listOf(-1.0,1.0)) {
            for(z in listOf(-.72,.04,.65)) {
                val p=V(h*.57,.81,z)
                tube(p,p-X*(.024*h),.041,BLACK,20,3)
                tube(p-X*(.023*h),p-X*(.043*h),.027,STEEL,6)
            }
            for(z in listOf(-.66,-.27)) {
                val p=V(h*.555,.71,z)
                tube(p,p+Y*.285,.025,STEEL,14)
                tube(p+Y*.258,p+Y*.29,.045,GOLD,14)
            }
            tube(V(h*.555,.997,-.705),V(h*.555,.997,-.225),.034,IRON,16)
            for (i in 0..27) {
                val p=V(h*.555,.997,-.635+.012*i)
                tube(p,p+Z*.009,.041,BLACK,16,3)
            }
            val pivot=hinge+X*(h*.53)
            tube(pivot-X*.048,pivot+X*.048,.103,IRON,28)
            tube(pivot-X*.052,pivot+X*.052,.08,GOLD,28)
            tube(pivot-X*.062,pivot+X*.062,.043,STEEL,6)
        }
        for(h in listOf(-1.0,1.0)) {
            val mount=dial+X*(h*.176)
            tube(mount-Y*.016,mount-Y*.002,.023,IRON,18)
            tube(mount-Y*.002,mount+Y*.007,.016,STEEL,6)
            tube(mount-X*.011+Y*.007,mount+X*.011+Y*.007,.002,BLACK,5)
        }
        tube(dial-Y*.016,dial+Y*.012,.147,GOLD,48)
        hoop(dial+Y*.012,X,Z,.139,.008,STEEL,44)
    }

    val dial = V(.0,.835,-.996)
    fun speedometer() = Mesh().apply {
        box(dial-Y*.102,.435,.166,.26,IRON,1)
        box(dial-Y*.181,.387,.209,.19,BLACK,3)
        for(h in listOf(-1.0,1.0)) {
            val o=dial+X*(h*.32)-Y*.133+Z*.063
            box(o,.162,.127,.083,0x1b3646,1)
            for(i in -2..2) box(o+Y*(i*.019)+Z*.046,.123,.009,.014,STEEL,1)
        }
        val center=dial+Y*.016
        for(i in 0 until 64) {
            fun rim(j: Int)=center+V(cos(j*PI/32)*.136,.0,sin(j*PI/32)*.136)
            sail(center,rim(i),rim(i+1),0x132036,0x263f52,false)
        }
        fun glyph(text: String,at: V,scale: Double,color: Int) {
            // Engraved monoline figures, 3 by 5 cells. The dial lies in local XZ.
            for((i,ch) in text.withIndex()) {
                val mask=when(ch) {
                    '0' -> "75557"; '2' -> "71747"; '4' -> "55711"; '6' -> "74757"
                    '8' -> "75757"; '1' -> "26227"; 'K' -> "55655"; 'M' -> "57755"
                    '/' -> "11244"; 'H' -> "55755"; else -> error("glyph")
                }
                for(row in 0..4) for(col in 0..2) if(mask[row].digitToInt() and (4 shr col)!=0) {
                    val p=at+V((i*4+col-2.0*text.length+1)*scale,.0,(row-2)*scale)
                    val x=X*(scale*.46); val z=Z*(scale*.46)
                    face(p-x-z,p-x+z,p+x+z,p+x-z,color,lit=false)
                }
            }
        }
        for(i in 0..50) {
            val n=turn(Y,-(i-25)*.09)*(-Z)
            val a=center+Y*.002
            val tint=if(i>=40) 0xff7042 else CREAM
            tube(a+n*(if(i%5==0) .102 else .116),a+n*.128,.0018,tint,5,0)
            if(i%10==0) glyph((i*2).toString(),a+n*.079,.0036,tint)
        }
        glyph("KM/H",center+Y*.002+Z*.046,.0033,0x77eed7)
    }

    fun needle() = Mesh().apply {
        tube(O,-Z*.107,.005,0xff5825,8,0,.002)
        tube(O,O+Y*.012,.016,GOLD,16)
    }

    fun bar(full: Boolean=false) = Mesh(full).apply {
        for(h in listOf(-1.0,1.0)) {
            val a=hinge-lap+X*(.475*h)
            val b=V(.422*h,.075,-.54)
            tube(a,b,.032,STEEL,16)
            tube(a,a.mix(b,.27),.055,RED,16)
            tube(b,b-X*(h*.13),.068,GOLD,20)
            tube(b,b+Y*.122+Z*.08,.022,STEEL,14)
            tube(b+Y*.122+Z*.08,b+Y*.12+Z*.19,.031,BLACK,14,3)
        }
        tube(V(-.37,.075,-.54),V(.37,.075,-.54),.073,0x142139,32,3)
        for(i in -5..5) {
            val a=V(i*.061,.075,-.54)
            tube(a-X*.028,a+X*.028,.079,0x28394d,20,3)
        }
        tube(V(-.086,.075,-.54),V(.086,.075,-.54),.084,RED,24,0)
        for(h in listOf(-1.0,1.0)) {
            val p=V(.085*h,.075,-.54)
            tube(p-X*.004,p+X*.004,.085,GOLD,20,0)
            val bolt=V(.064*h,.156,-.54)
            tube(bolt,bolt+Y*.007,.009,IRON,8)
            tube(bolt+Y*.008-X*.006,bolt+Y*.008+X*.006,.0014,STEEL,5)
        }
        val lock=V(.0,.16,-.54)
        box(lock,.088,.009,.053,BLACK,3)
        box(lock+Y*.006+Z*.006,.028,.005,.017,0x69ffc0)
        for(i in 0..8) {
            fun arc(j: Int)=lock+V(.011*cos(j*PI/9),.008,-.003-.013*sin(j*PI/9))
            tube(arc(i),arc(i+1),.0025,0x69ffc0,6)
        }
    }

    fun truck() = Mesh().apply {
        box(V(.0,.25,.0),1.19,.103,.19,IRON,1)
        tube(Y*.274,Y*.355,.169,BLACK,16,3)
        for(h in listOf(-1.0,1.0)) {
            val p=X*(h*Track.GAUGE)
            box(p+X*(h*.187)+Y*.054,.046,.45,.18,RED)
            tube(p+X*(h*.178)+Y*.218,p+X*(h*.079)+Y*.218,.052,STEEL)
            val side=p+X*(h*(Track.RAIL+.08))
            tube(side-Y*.053,side+Y*.053,.08,BLACK,18,3)
            val lower=p-Y*(Track.RAIL+.091)
            tube(lower-X*.068,lower+X*.068,.091,IRON,18,3)
            tube(lower+X*(h*.07),lower+X*(h*.2),.04,GOLD)
        }
    }
    fun wheels() = Mesh().apply {
        for(h in listOf(-1.0,1.0)) {
            val p=X*(h*Track.GAUGE)
            tube(p-X*.078,p+X*.078,TYRE,BLACK,32,3)
            tube(p-X*.083,p+X*.083,.109,STEEL,24)
            tube(p-X*.09,p+X*.09,.06,IRON,16)
            for (i in 0..5) {
                val bolt = p+V(.0,.079*cos(i*PI/3),.079*sin(i*PI/3))
                tube(bolt-X*.088,bolt+X*.088,.012,GOLD,6)
            }
        }
    }
}
