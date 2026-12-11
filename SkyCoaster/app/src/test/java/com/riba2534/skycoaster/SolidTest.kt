package com.riba2534.skycoaster

import com.riba2534.skycoaster.model.*
import com.riba2534.skycoaster.render.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class SolidTest {
    private val t=Track()
    private val way=Way(t)
    @Test fun sectorSeams() {
        var total=0
        var largest=0.0
        for(i in 0 until Way.SECTORS) for(fine in listOf(false,true)) {
            val mesh=way.rails(i,fine)
            validate(mesh)
            val f=t.frame(t.length*i/Way.SECTORS)
            assertTrue((point(mesh,0)-f.at(-Track.GAUGE+Track.RAIL,.0)).length()<.00004)
            val end=t.frame(t.length*(i+1)/Way.SECTORS)
            val span=t.length/Way.SECTORS
            val centre=t.frame((i+.5)*span).p
            for(v in 0 until mesh.count) largest=max(largest,(point(mesh,v)-centre).length())
            val segments=ceil(span/if(fine) .55 else 2.3).toInt()
            for(h in 0..1) for(j in 0..12) {
                val a=j*PI/6
                val x=Track.GAUGE*(h*2-1)+Track.RAIL*cos(a)
                val y=Track.RAIL*sin(a)
                val first=h*(segments+1)*13+j
                assertTrue((point(mesh,first)-f.at(x,y)).length()<.00004)
                assertTrue((point(mesh,first+segments*13)-end.at(x,y)).length()<.00004)
            }
            total+=mesh.size/3
        }
        println("rail triangles including both levels=$total largest sector radius=$largest")
        assertTrue(largest<36.0)
    }

    private fun point(m: Mesh,i: Int): V {
        val j=i*m.stride
        return V(m.data[j].toDouble(),m.data[j+1].toDouble(),m.data[j+2].toDouble())
    }
    private fun validate(m: Mesh) {
        assertTrue(m.size>0 && m.size%3==0)
        for(i in 0 until m.count*m.stride) assertTrue(m.data[i].isFinite())
        for(i in 0 until m.size) assertTrue(m.indices[i] in 0 until m.count)
    }
    @Test fun modelIntegrity() {
        for(m in listOf(Train.cabin(),Train.bar(),Train.wheels(),Train.truck(),Train.speedometer(),
            Train.hardware(),Train.needle(),Train.cabin(true),Train.bar(true),Fjord.air(),
            Fjord.sky(),Fjord.sea(),Fjord.mountains(),way.gate())) validate(m)
        assertEquals(Track.RAIL,Train.axleHeight-Train.TYRE,1e-7)
    }

    @Test fun distantWaterStopsBeyondTheHills() {
        val sea=Fjord.sea()
        val ranges=Fjord.mountains()
        val air=Fjord.air()
        fun radius(p: V)=hypot(p.x-64,p.z+84)
        // The four sides of the continuous grid, including corners, lie in this annulus.
        val w=103
        val h=104
        for(j in 0 until h) for(i in 0 until w) {
            val p=point(sea,j*w+i)
            if(i==0) assertTrue(p.x-64< -400)
            if(i==w-1) assertTrue(p.x-64>400)
            if(j==0) assertTrue(p.z+84< -400)
            if(j==h-1) assertTrue(p.z+84>400)
            assertTrue(radius(p)<590 && abs(p.y)<.04)
        }
        // For a ray ending at radius R, the crossing height at radius r is at most
        // .04 + eyeHeight * (R-r)/(R-eyeRadius). This increases with R. Bound each
        // band using its far edge and a complete ridge inside its near edge.
        fun clearance(near: Double,far: Double,crest: Int,n: Int): Double {
            var maxSlope=.0
            for(j in 0..2158) {
                val eye=t.frame(j*.5).at(.0,Track.EYE)
                assertTrue(radius(eye)+.5<300)
                maxSlope=max(maxSlope,(eye.y+.5)/(far-radius(eye)-.5))
            }
            var margin=Double.MAX_VALUE
            for(j in 0 until n) {
                val a=point(ranges,crest+j)
                val b=point(ranges,crest+j+1)
                assertTrue(max(radius(a),radius(b))<near)
                val distance=min(radius(a),radius(b))*cos(PI/n)
                assertTrue(distance>300)
                margin=min(margin,min(a.y,b.y)-.04-maxSlope*(far-distance))
            }
            return margin
        }
        val nextRange=(8+13)*285
        val margin=minOf(clearance(400.0,439.0,(8+12)*285,284),
            clearance(439.0,479.0,nextRange+6*353,352),
            clearance(479.0,590.0,nextRange+12*353,352))
        val tris=(sea.size+ranges.size+air.size)/3
        val vertices=sea.count+ranges.count+air.count
        println("outer ridge clearance=$margin vertices=$vertices triangles=$tris")
        assertTrue(margin>0)
        assertTrue(tris<79000 && vertices<54000)
    }

    // Test every scenery triangle against a conservative (larger than train) swept
    // rectangular corridor. Separating axis broadphase followed by triangle/box SAT.
    @Test fun clearance() {
        val frames=List(ceil(t.length*2).toInt()) { t.frame(it*.5) }
        for ((name,m) in listOf("station" to way.station(),"cliff" to way.cliff(),
            "pylons" to way.pylons(),"valley" to Fjord.valley(),"spray" to Fjord.spray(),
            "catwalk" to way.catwalk())) {
            validate(m)
            var tests=0
            for(i in 0 until m.size step 3) {
                val a=point(m,m.indices[i]);val b=point(m,m.indices[i+1]);val c=point(m,m.indices[i+2])
                val xmin=minOf(a.x,b.x,c.x)-3; val xmax=maxOf(a.x,b.x,c.x)+3
                val zmin=minOf(a.z,b.z,c.z)-3; val zmax=maxOf(a.z,b.z,c.z)+3
                val ymin=minOf(a.y,b.y,c.y)-3; val ymax=maxOf(a.y,b.y,c.y)+3
                for(f in frames) {
                    if(f.p.x !in xmin..xmax || f.p.z !in zmin..zmax || f.p.y !in ymin..ymax) continue
                    val inv=f.attitude().inverse()
                    val o=f.at(.0,1.01)
                    tests++
                    if(overlap(inv*(a-o),inv*(b-o),inv*(c-o)))
                        fail("$name intersects rider corridor, mark=${f.mark} triangle=${i/3} $a $b $c")
                }
            }
            println("$name: triangles=${m.size/3} near checks=$tests")
        }
    }
    private fun overlap(a: V,b: V,c: V): Boolean {
        fun outside(d: V): Boolean {
            val r=.975*abs(d.x)+1.3*abs(d.y)+.35*abs(d.z)
            val u=a dot d; val v=b dot d; val w=c dot d
            return minOf(u,v,w)>r || maxOf(u,v,w)< -r
        }
        if (outside(X)||outside(Y)||outside(Z)||outside((b-a) cross (c-a))) return false
        for(e in listOf(a-b,b-c,c-a)) if(outside(X cross e)||outside(Y cross e)||outside(Z cross e)) return false
        return true
    }
}
