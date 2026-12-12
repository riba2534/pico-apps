package com.riba2534.skycoaster.render

import com.riba2534.skycoaster.model.*
import kotlin.math.*
import kotlin.random.Random

/** All formations use real depth. Only the atmospheric dome follows the anchor. */
object Fjord {
    val falls = V(85.0,1.0,-31.0)
    fun sky() = Mesh().apply {
        val sun=V(.48,.29,-.83).unit()
        val horizontal=(sun cross Y).unit()
        val vertical=horizontal cross sun
        val steps=96
        for(j in -18..24) {
            val alt=j*PI/48
            val blue=mixColor(0xffdfae,0x73cbe7,smooth(alt/.48))
            val hue=mixColor(blue,0x2055a1,smooth((alt-.21)/1.13))
            for(i in 0..steps) {
                val a=i*2*PI/steps
                val p=V(cos(alt)*cos(a),sin(alt),cos(alt)*sin(a))
                val glow=max(.0,(p dot sun)).pow(28)
                val k=vertex(p*885.0,-p,mixColor(hue,0xffebaa,glow),1.0+.22*glow)
                if(j> -18 && i>0) join(k-steps-2,k-1,k,k-steps-1)
            }
        }
        fun edge(i: Int) = sun*801.0+(horizontal*cos(i*PI/24)+vertical*sin(i*PI/24))*43.0
        for(i in 0..47) sail(edge(i),edge(i+1),sun*801.0,0xfffbd1,0xffffff,false)
    }
    private fun Mesh.foam(p: V,w: Double,h: Double,d: Double,c: Int) {
        val stacks=4
        val n=6
        val start=count
        for(j in 0..stacks) for(i in 0..n) {
            val a=i*2*PI/n
            val b=(j.toDouble()/stacks-.5)*PI
            val dir=V(cos(a)*cos(b),sin(b),sin(a)*cos(b))
            val v=p+V(dir.x*w,dir.y*h,dir.z*d)
            val value=.47+.44*dir.y+.1*dir.x-.13*dir.z
            val color=mixColor(0x96bed9,c,smooth(value))
            val k=vertex(v,dir,color,.93+.16*value)
            if(k>start && i>0 && j>0) join(k-n-2,k-1,k,k-n-1)
        }
    }
    // Broad, rounded cloud bellies with overlapping tops. All layers share one opaque mesh.
    private fun Mesh.billows(p: V,wind: V,w: Double,h: Double,d: Double,phase: Double,n: Int) {
        val stacks=if(n>16) 10 else 7
        val depth=wind cross Y
        for(j in 0..stacks) for(i in 0..n) {
            val a=(i%n)*2*PI/n
            val b=(j.toDouble()/stacks-.5)*PI
            val x=cos(a)*cos(b); val z=sin(a)*cos(b); val y=sin(b)
            val fold=.058*sin(3*x+phase+2*z)+.035*cos(4*z-2*y+phase)
            val rolls=cos(6*x+phase+2*z)*(.041+.041*y)+.058*sin(4*z+phase)
            val lift=y*(.84+.20*y)+fold+rolls+.15*x*cos(phase)
            val v=p+wind*(w*(x*(1+fold)+.16*y))+depth*(z*d*(1+fold))+Y*(h*lift)
            val normal=(wind*x+depth*z+Y*y).unit()
            val warmth=.23*normal.x-.13*normal.z+fold+.28*rolls
            val core=mixColor(0x87afcd,0xf1f7f5,smooth(.55+.42*y+warmth))
            val rim=smooth((.45*normal.x-.62*normal.z+.58*y-.18)*1.17)
            val k=vertex(v,normal,mixColor(core,0xfff3d6,rim))
            if(i>0 && j>0) {
                if(j<stacks) tri(k-n-2,k-1,k)
                if(j>1) tri(k-n-2,k,k-n-1)
            }
        }
    }

    fun air() = Mesh().apply {
        val rng=Random(442)
        for(i in 0..15) {
            val a=i*2.4
            val radial=V(cos(a),.0,sin(a))
            val altitude=rng.nextDouble(92.0,167.0)+when(i%5) {
                0 -> 54.0
                3 -> 22.0
                else -> .0
            }
            val p=V(62.0,altitude,-82.0)+radial*rng.nextDouble(263.0,410.0)
            val wind=radial cross Y
            val w=rng.nextDouble(37.0,70.0)*(.82+.17*cos(a))
            val h=w*rng.nextDouble(.31,.52)
            // A wind-stretched shelf, a broken tower or a small patch of low cloud.
            // Use the same four opaque lobes in each bank.
            val width=w*(1.18+.23*sin(2*a))
            val depth=21+6*cos(a+.1)
            val height=h*(.70+.21*cos(3*a))
            billows(p,wind,width,height,depth,a,26)
            val crest=rng.nextDouble(-.36,.32)
            val tower=.55+.39*sin(3*a+1.3)
            billows(p+wind*(width*crest)+Y*(h*tower*.61)-radial*5,wind,
                width*(.78-.45*tower),h*(.33+tower),depth*.81,a*3,18)
            repeat(2) {
                val side=if(it==0) -1 else 1
                val flow=sin(a+side*.94)
                val edge=p+wind*(width*side*rng.nextDouble(.44,.91))+Y*(height*(.17+.33*flow))-radial*(7+4*flow)
                billows(edge,wind,width*rng.nextDouble(.26,.57),
                    height*rng.nextDouble(.49,1.17),depth*.73,a+it,16)
            }
        }
        for((i,p) in listOf(V(43.0,68.0,-215.0), V(-49.0,44.0,-242.0),V(158.0,59.0,97.0),
            V(57.0,37.0,88.0),V(226.0,37.0,-149.0)).withIndex()) {
            balloon(p,if(i%2==0) RED else TEAL)
        }
    }

    private fun Mesh.balloon(p: V,tint: Int) {
        val profile=listOf(-9.0 to 1.41,-8.6 to 1.88,-6.0 to 3.91,-3.4 to 5.62,
            .0 to 6.31,2.5 to 6.04,4.6 to 5.11,6.13 to 3.5,6.88 to 1.38,7.0 to .0)
        fun radial(j: Int)=V(cos(j*PI/24),.0,sin(j*PI/24))
        fun point(j: Int,k: Int): V {
            val (height,r)=profile[k]
            return p+radial(j)*(r*if(j%4==0) .968 else 1.0)+Y*height
        }
        // Recessed fabric seams and reinforced skirt are modelled in each gore.
        for(gore in 0 until 12) {
            val stripe=if(gore%2==0) tint else CREAM
            for(k in profile.indices) for(i in 0..4) {
                val j=gore*4+i
                val along=point(j,min(k+1,profile.lastIndex))-point(j,max(0,k-1))
                val normal=(along cross (radial(j+1)-radial(j-1))).unit()
                val seam=if(i==0 || i==4) .68 else 1.0
                val color=if(k==0) 0x805439 else stripe
                val q=vertex(point(j,k),normal,color,shade(normal)*seam)
                if(k>0 && i>0) {
                    if(k<profile.lastIndex) tri(q-6,q-1,q)
                    tri(q-6,q,q-5)
                }
            }
        }
        val basket=p-Y*12.53
        box(basket,2.28,1.52,2.28,0x925537)
        for(j in 0..4) box(basket+Y*(j*.294-.58),2.32,.23,2.32,
            if(j%2==0) 0xd08844 else 0xb56d37)
        box(basket+Y*.79,2.48,.2,2.48,0x5f392e)
        box(basket+Y*.90,2.07,.06,2.07,0x392c2d)
        tube(p-Y*10.23,p-Y*9.39,.44,IRON,10,0,.58)
        tube(p-Y*9.42,p-Y*8.7,.27,GOLD,8,0,.09)
        for(j in 0..3) {
            val r=radial(6+j*12)
            val corner=basket+r*1.55
            val hook=p-Y*9.68+r*1.13
            tube(corner-Y*.73,corner+Y*.89,.081,0x57332d,5)
            tube(corner+Y*.89,hook,.055,IRON,5)
            tube(hook,p-Y*9.84,.055,GOLD,5)
            for(h in listOf(-2,2)) tube(hook,point(6+j*12+h,1),.042,IRON,5)
        }
    }

    private val basin=V(64.0,.0,-84.0)
    private fun coast(a: Double)=269+9*sin(a*4)+8*sin(a*9+.77)+5*cos(a*22)+2*cos(a*41)

    // Four distinct radial profiles share samples at the seam. The near strand goes below
    // the water. Each successive crest rises farther back, with a separate saddle pattern.
    fun mountains() = Mesh().apply {
        val sun=V(-.65,.61,-.46).unit()
        for(layer in 0..3) {
            val n=if(layer<2) 284 else 352
            val levels=if(layer==0) 7 else 12
            val tint=listOf(0x436e64,0x416774,0x547694,0x7899bc)[layer]
            val rows=Array(levels+1) { k -> Array(n) { j ->
                val a=j*2*PI/n
                val u=k.toDouble()/levels
                val phase=layer*2.13
                val spur=sin(14*a+phase+u*2.3)+.45*cos(25*a-u*3.5+phase)
                val toe=if(layer==0) coast(a) else 251+62*layer+16*sin(5*a-phase)+7*spur
                val radius=toe+u*(35+layer*15+6*cos(9*a+phase))+u*4*spur
                val fold=.49+.23*sin(a*(6+layer)+phase)+.135*cos(17*a-phase)+
                    .077*sin(31*a+phase)+.032*cos(55*a-phase)+.012*sin(91*a+phase)
                val height=when(layer) {
                    0 -> 3+23*smooth((fold-.21)*1.41)
                    1 -> 14+75*fold
                    2 -> 35+141*fold
                    else -> 97+184*fold
                }
                val ridge=.61*spur+.28*cos(38*a+phase-u*5)+.15*sin(67*a+k*1.37)
                val rise=if(layer==0) .53*u+.47*u*u else u*(.79+.21*u)
                val y=-1.39+height*rise*(1+.095*ridge)
                basin+V(cos(a)*radius,y,sin(a)*radius)
            } }
            for(k in 0..levels) for(i in 0..n) {
                val j=i%n
                val v=rows[k][j]
                val along=rows[k][(j+1)%n]-rows[k][(j+n-1)%n]
                val up=rows[min(k+1,levels)][j]-rows[max(k-1,0)][j]
                val normal=(along cross up).unit()
                val light=(normal dot sun).coerceIn(.0,1.0)
                val grain=noise(v*.29)+.29*noise(v)
                val gully=sin(.12*v.x+.19*v.z+.031*v.y+layer)+.48*cos(.26*v.x-.20*v.z)
                val facing=(.04+.74*light+.15*grain+.11*gully).coerceIn(.0,1.0)
                val rock=mixColor(tint,if(layer<2) 0xa7b975 else 0xc9b7a2,facing*.77)
                // Dark spurs stand proud through the snow. Vary the snowline with
                // the lee of the ridge so it does not form a ring of equal white caps.
                val runoff=sin(j*2*PI*47/n+layer+.025*v.y+1.4*sin(v.z*.035))
                val snow=if(layer<2) .0 else {
                    val line=104+15*layer+18*sin(v.x*.032+v.z*.017+layer)
                    val cover=smooth((v.y-line+21*grain+29*normal.y-11*gully+13*runoff)/27)
                    cover*(.42+.58*smooth(.35+.52*runoff+.31*grain+.32*normal.y))
                }
                val ice=mixColor(0x98bad8,0xfff5dc,.23+.77*light)
                val slope=mixColor(rock,ice,snow)
                val foot=1-smooth((v.y+6*grain)/(21+16*layer))
                val haze=.02+layer*.108+foot*(if(layer==0) .36 else .54)
                val col=mixColor(slope,0xb8d9df,haze)
                val edge=if(layer==0) mixColor(0x6cb5b6,col,smooth((v.y+.6)/3.2)) else col
                val index=vertex(v,normal,edge)
                if(i>0 && k>0) join(index-n-2,index-1,index,index-n-1)
            }
        }
    }

    private fun Mesh.pine(p: V,h: Double,c: Int,full: Boolean) {
        tube(p-Y*(h*.12),p+Y*(h*.91),h*.034,0x674632,5,0,.03,false)
        val layers=if(full) 6 else 4
        for(i in 0 until layers) {
            val scale=1-i*.78/layers
            val z=p+Y*(h*(.13+i*.747/layers))
            val tip=z+Y*(h*.26)
            val n=if(full) 13 else 7
            fun point(j: Int): V {
                val a=j*2*PI/n+i*.86
                val r=h*scale*(.223+.057*sin(j*15.6+i*8.73))
                return z+V(cos(a)*r,-.29*r+sin(11*a)*.027*h,sin(a)*r)
            }
            val green=mixColor(c,0xa9be61,.31*i/layers)
            for(j in 0 until n) {
                val a=point(j); val b=point((j+1)%n)
                sail(b,a,tip,mixColor(green,0x103533,.54),mixColor(green,0xb2ce62,.31),tile=1)
                if(full && j%2==0) {
                    val twig=a+Y*(.099*h)
                    sail(a,b.mix(a,.39),twig,green,0x6b9550,tile=1)
                    sail(twig,b,z+Y*(h*.16),c,green,tile=1)
                }
            }
        }
    }

    private const val CASCADE=523
    private data class Island(val p: V,val r: Double,val h: Double,val seed: Int)
    private val islands=buildList {
        fun addIsland(p: V,r: Double,h: Double,seed: Int) { add(Island(p,r,h,seed)) }
        val rng=Random(579)
        for(h in listOf(-1.0,1.0)) for(i in 0..12) {
            val origin=V(if(h<0) -77.0 else 219.0,-.63,i*35.0-306)
            addIsland(origin+X*(h*rng.nextDouble(.0,39.0)),rng.nextDouble(31.0,54.0),
                rng.nextDouble(16.0,104.0), i+(h*100).toInt())
        }
        for(i in 0..7) {
            val p=V(45+11*cos(i*1.9),-.56,33.0-i*38)
            addIsland(p,22.0,9.0+26*cos(i*1.6).pow(2),119+i)
        }
        addIsland(V(67.0,-.5,-31.0),21.0,38.0,CASCADE)
        addIsland(V(-22.0,-.5,-34.0),15.8,15.0,88)
        addIsland(V(-28.0,-.5,-212.0),22.4,19.0,334)
        addIsland(V(64.0,-.6,-276.0),20.0,17.0,94)
        addIsland(V(-21.0,-.45,-262.0),13.9,9.8,227)
        addIsland(V(79.0,-.5,-216.0),16.8,27.0,524)
    }

    private fun noise(p: V) = .48*sin(.26*p.x+.17*p.z+.13*p.y)+
        .32*cos(.52*p.z-.24*p.x+.23*p.y)+.20*sin(.69*p.x+.45*p.z-.73*p.y)

    private fun Mesh.boulder(p: V,r: Double,rng: Random) {
        val top=p+V(r*.16,r*rng.nextDouble(.52,1.32),r*.04)
        val color=mixColor(0x435761,0xb4a38d,rng.nextDouble(.1,.94))
        val ring=Array(6) { i ->
            val a=i*PI/3
            p+V(cos(a)*r,r*rng.nextDouble(.09,.49),sin(a)*r*.72)
        }
        val low=p-Y*r
        for(i in ring.indices) {
            val a=ring[i]; val b=ring[(i+1)%ring.size]
            sail(a,top,b,color,mixColor(color,0xada783,.28))
            sail(a,b,low,0x455460,0x245164)
        }
    }

    // Height is monotone on each meridian. Keep the high-frequency rock detail
    // in the tint, away from the ridge where it would create vertical shards.
    internal fun hillside(r: Double,h: Double,seed: Int,a: Double,v: Double): V {
        val ridge=cos(3*a+seed*.7)+.48*sin(5*a-seed*.81)
        val ribs=sin(7*a+seed+v*1.38)+.49*cos(11*a+v*3.1)
        val shoulder=smooth((v-.55)/.54)
        val skirt=1-v*.51-.19*shoulder+.061*ribs*(1-.71*shoulder)
        val radial=r*(skirt+.033*ridge+.011*sin(5*a+v*14))
        val rise=v*(1+.046*ridge+.013*ribs)-.072*shoulder
        return V(cos(a)*radial,h*rise,sin(a)*radial)
    }

    // One datum for the submerged foot, lip and rock. The sheet drops 35.3 m,
    // including the last 1.3 m below the centre of the foam.
    private val foot=falls-Y*1.3
    private val lip=falls-X*9+Y*34
    private fun sheet(step: Int,v: Double)=foot.mix(lip,v)+Z*(step*1.26)
    private fun riverbed(step: Int,v: Double)=sheet(step,v)+Z*(step*.10)-
        X*(.32+.08*cos(step+6*v))

    private fun bank(sign: Int,k: Int): V {
        val v=k/12.0
        val rise=smooth((v-.51)*2.0)*(5.7+sign*1.26)
        val terrace=1.18*sin(k*1.79+sign)+.47*cos(k*3.2)
        return riverbed(sign*6,v)+V(-1.85+terrace-rise*.27,rise,
            sign*(3.4+.81*sin(k*.68+sign*2)))
    }

    private fun Mesh.cascade(source: V) {
        val rng=Random(264)
        // The stream follows the fan triangles on the cap, converging into the
        // spring. The last row shares the rock vertices at the head of the fall.
        fun stream(i: Int,k: Int): V {
            val v=k/5.0
            val swell=if(k==1) 1.21+.57*cos(i*1.27)+.27*sin(i*2.7)
                else sin(PI*v)*(.57+.22*cos(i*1.27+v*7))
            return riverbed(i,1.0).mix(source,v)+Y*swell+X*(if(k==1) 1.45 else .0)
        }
        for(i in -6 until 6) {
            val a=sheet(i,1.0); val b=sheet(i+1,1.0)
            val tint=mixColor(0x59cbd6,0xcaf4ee,.54+.36*sin(i*1.39))
            face(sheet(i,.0),sheet(i+1,.0),b,a,
                tint,lit=false,top=mixColor(tint,0xf9ffed,.86))
            face(a,b,riverbed(i+1,1.0),riverbed(i,1.0),0xf9ffed,lit=false,top=0x65c5cd)
            for(k in 0..3) face(stream(i,k),stream(i+1,k),stream(i+1,k+1),stream(i,k+1),
                if(k==0) 0x9cf3e9 else tint,lit=false,top=0x4cbdc3)
            sail(stream(i,4),stream(i+1,4),source,0x4cbdc3,0x278394,false)
        }
        for(sign in listOf(-1,1)) {
            val side=sign*6
            // Outer rivulets and stepped rock shoulders stay outside the core sheet.
            fun rim(k: Int): V {
                val w=.21+1.12*(.5+.5*sin(k*1.73+sign))+.37*cos(k*.86).pow(2)
                return sheet(side,k/12.0)+Z*(sign*w)-X*(w*.17)
            }
            for(k in 0 until 12) {
                val lo=k/12.0; val hi=(k+1)/12.0
                face(sheet(side,lo),sheet(side,hi),rim(k+1),rim(k),0xacede9,lit=false,top=0x80d3d7)
                face(rim(k),rim(k+1),riverbed(side,hi),riverbed(side,lo),0x468fa1,lit=false)
                if(k==0) boulder(bank(sign,k),2.64,rng)
            }
            sail(sheet(side,1.0),rim(12),riverbed(side,1.0),0xe8ffed,0x468fa1,false)
        }
        // Connected low churn at the waterline, broken white crests and spreading eddies.
        for(i in -10..10) {
            val p=falls+Z*(i*.79)-Y*.77
            val h=rng.nextDouble(.48,1.38)
            foam(p,rng.nextDouble(1.6,3.5),h,rng.nextDouble(.83,1.54),0x9deaea)
            foam(p+Y*(h*.54)+X*rng.nextDouble(.15,1.13),1.36,h*.97,.86,0xffffff)
            repeat(2) {
                val tip=p+X*rng.nextDouble(1.5,5.1)+Z*rng.nextDouble(-.6,.6)-Y*.16
                foam(tip,rng.nextDouble(.28,1.14),rng.nextDouble(.09,.33),.42,0xe5fffa)
            }
        }
    }

    private fun Mesh.island(p: V,r: Double,h: Double,seed: Int) {
        val rng=Random(seed)
        val close=p.x in -46.0..175.0 || p.z< -235
        val n=if(close) 48 else if(h>50) 40 else 24
        val levels=if(n>=40) 12 else 8
        fun rock(i: Int,k: Int): V {
            val a=(i%n)*2*PI/n
            val v=k.toDouble()/levels
            if(seed==CASCADE) {
                val step=if(i>n/2) i-n else i
                if(abs(step)<=6) return riverbed(step,v)
                if(abs(step)==7) return bank(step/7,k)
                if(abs(step)==8) {
                    val shelf=bank(step/8,k)+V(-2.4,-.31,(step/8)*2.71)
                    return shelf.mix(p+hillside(r,h,seed,a,v),.31)
                }
            }
            return p+hillside(r,h,seed,a,v)
        }
        val grid=Array(levels+1) { k -> Array(n) { rock(it,k) } }
        // Shared samples keep diffuse colour and illumination continuous across triangle edges.
        for(k in 0..levels) for(i in 0..n) {
            val j=i%n
            val a=grid[k][j]
            val edge=grid[k][(j+1)%n]-grid[k][(j+n-1)%n]
            val up=grid[min(k+1,levels)][j]-grid[max(0,k-1)][j]
            val normal=(up cross edge).unit()
            val v=k.toDouble()/levels
            val fleck=noise(a)
            val slope=normal.y.coerceIn(.0,1.0)
            val strata=sin(a.y*.63+.084*a.x+.073*a.z+fleck)
            val patch=noise(a*.46)+.19*strata
            val cover=smooth(v*.54+slope*.84+patch*.49+fleck*.24-.35)+smooth((v-.74)*3.8)
            val sandstone=mixColor(0x554e5c,0xc5a57f,.43+.27*fleck+.13*strata+.11*patch)
            val leaf=mixColor(0x254e42,0xa6b85a,.2+.33*v+.22*fleck+.37*patch)
            val bank=seed==CASCADE && min(j,n-j) in 6..8
            val moss=mixColor(sandstone,leaf,cover.coerceAtMost(if(bank && k<levels) .19 else 1.0))
            val base=mixColor(0x344e56,moss,smooth(a.y/3.7+.07))
            val col=mixColor(base,0xb4cfd5,if(close) .035 else .26)
            val index=vertex(a,normal,col,shade(normal),0,abs((i%8)-4)/4.0,
                .05+.90*abs((k%6)-3)/3.0)
            if(k>0 && i>0) join(index-n-2,index-1,index,index-n-1)
        }
        // Project the plateau in XZ, so all top triangles meet at the same texel.
        val center=p+Y*h
        if(seed==CASCADE) cascade(center)
        val cap=vertex(center,Y,0x8ea854,tile=1)
        for(i in 0..n) {
            val v=grid[levels][i%n]
            val col=mixColor(0x345c41,0x89a554,.38+.34*noise(v))
            val b=vertex(v,Y,col,1.0,1,.5+(v.x-p.x)/r*.79,.5+(v.z-p.z)/r*.79)
            if(i>0) tri(cap,b,b-1)
        }
        // Plant on the actual cap triangles. A separate stream leaves the
        // distribution of stones and foam independent of forest density.
        val forest=Random(seed+231)
        for(i in 0 until n) {
            val crown=grid[levels][i]
            val grove=noise(crown*.49)
            if(forest.nextDouble()<.36+.39*grove && (seed!=CASCADE || i in 7 until n-7)) {
                val foot=crown.mix(grid[levels][(i+1)%n],forest.nextDouble())
                val base=foot.mix(center,forest.nextDouble(.02,.54))
                val treeHeight=forest.nextDouble(1.9,7.4)+grove
                val green=mixColor(0x134337,0x51915f,forest.nextDouble(.02,.84))
                pine(base-Y*.13,treeHeight,green,close && treeHeight>3.2)
                if(grove>.31) pine(foot-Y*.09,treeHeight*.57,0x427b46,false)
            }
            // Leave the plunge pool to the foam, without shoreline stones in the stream.
            if(seed==CASCADE && (i<=6 || i>=n-7)) continue
            val a=grid[0][i]; val b=grid[0][(i+1)%n]
            val radial=(a-p).unit()
            if(rng.nextDouble() < (if(close) .32 else .14)) {
                val size=rng.nextDouble(.48,2.07)
                repeat(rng.nextInt(2,5)) {
                    val q=a.mix(b,rng.nextDouble())+radial*rng.nextDouble(.0,2.5)
                    boulder(V(q.x,-.17,q.z),size*rng.nextDouble(.46,1.3),rng)
                }
            }
            if(noise(a)<-.15 || rng.nextDouble()<.32) continue
            val white=mixColor(0x3ab6b5,0xb2efe2,rng.nextDouble(.12,.82))
            val span=rng.nextDouble(.38,.97)
            val offset=rng.nextDouble(.0,1.0-span)
            val width=rng.nextDouble(.22,.69)
            for(j in 0..5) {
                val u=j/5.0
                val q=a.mix(b,offset+u*span)+radial*(.21+.36*sin(5*u+seed))
                val w=width*sin(u*PI)*rng.nextDouble(.64,1.18)
                val o=V(q.x,.108,q.z)
                val index=vertex(o, Y, white, tile=2,u=u,v=.21)
                vertex(o+radial*w, Y, 0x32baba,tile=2,u=u,v=.82)
                if(j>0) join(index-2,index,index+1,index-1)
            }
        }
    }

    fun valley() = Mesh().apply {
        for((p,r,h,seed) in islands) island(p,r,h,seed)
        // A striped copper-capped beacon at the foot of the drop.
        val light=V(-21.0,8.7,-262.0)
        for(k in 0..5) tube(light+Y*(k*3.0),light+Y*(k*3.0+3.0),3.5-k*.31,
            if(k%2==0) CREAM else RED,18,0,3.19-k*.31,false)
        val deck=light+Y*18
        tube(deck,deck+Y*.5,3.26,IRON,24)
        tube(deck+Y*.51,deck+Y*4,1.92,0xffde8a,16)
        tube(deck+Y*4,deck+Y*6.2,2.6,RED,18,0,.17)
        for(i in 0..15) {
            val v=V(cos(i*PI/8),.0,sin(i*PI/8))
            tube(deck+v*3,deck+v*3+Y*1.65,.071,CREAM,5)
            if(i%2==0) tube(deck+v*1.94,deck+v*1.94+Y*4,.136,IRON,6)
        }
        hoop(deck+Y*1.65,X,Z,3.0,.083,CREAM,16)
        tube(deck+Y*6,deck+Y*8,.092,GOLD)
        // Cedar jetty at the water run with rope rails, warm lamps and moored skiffs.
        for(i in 0..82) {
            val p=V(94.0,1.04,-43.0+i*.74)
            box(p,3.7,.22,.703,if(i%2==0) WOOD else 0xc8935f,2)
            if(i%5==0) for(h in listOf(-1.0,1.0)) {
                val q=p+X*(h*1.61)
                tube(q-Y*1.8,q+Y*1.3,.121,0x8a5743,8,2)
                tube(q+Y*1.13,q+Y*1.13+Z*3.7,.048,CREAM,6)
                if(i%15==0) {
                    // Low lanterns along the pool leave the waterfall in view.
                    val post=if(i<=45) 1.7 else 3.0
                    tube(q,q+Y*post,.061,IRON)
                    tube(q+Y*post,q+Y*(post+.85),.21,0xffbd50)
                }
            }
        }
        for(i in 0..3) {
            val p=V(100.0,.16,-28+i*12.0)
            val hull=if(i%2==0) RED else TEAL
            fun keel(j: Int,t: Double)=p+V(.98*cos(j*PI/8)*t,t-1,2.94*sin(j*PI/8)*t)
            for(j in 0..15) {
                val a=keel(j,1.28); val b=keel(j+1,1.28)
                face(keel(j,.38),keel(j+1,.38),b,a,IRON,top=hull)
                tube(a,b,.067,CREAM,5)
                sail(a,b,p+Y*.27,WOOD)
                sail(a-Y*.32,b-Y*.32,p+(a-p)*1.55-Y*.48,0x135d73,0x1b9fa9,false,2)
            }
            val mast=Y*(if(i<2) .56 else 1.0)
            tube(p,p+mast*6,.069,WOOD)
            sail(p+mast*5.86,p+Y*.68,p+Z*2+Y*.93,CREAM,0xffda84)
            sail(p+mast*4.76,p+Y*.69,p-Z*1.81+Y*.94,0xff9952,CREAM)
            sail(p+mast*6,p+mast*5.46,p+X*1.28+mast*5.81,RED,CREAM)
        }
    }

    fun spray() = Mesh().apply {
        val rng=Random(386)
        for(i in 0 until 165) {
            val y=rng.nextDouble(2.7,32.0)
            val p=falls+V(.53-y*9/34,y,rng.nextDouble(-7.0,7.2))
            val d=(Y-X*(9.0/34))*rng.nextDouble(.45,2.8)
            sail(p+Z*.094,p-Z*.094,p+d,0xffffff,0xc0efee,false)
        }
    }

    fun sea() = Mesh().apply {
        val rng=Random(852)
        // Bake a distance-to-shore field into a jittered shared grid, including the far haze.
        // Keep the original 8 m samples through the whole bay and behind both foothill
        // ranges. At least 400 m from the basin centre, the water is below the ridgelines.
        val cols=102
        for(j in -62..41) for(i in -43..59) {
            val p=V(i*8+1.56*sin(i*9.73+j*3.8),.036*sin(i*1.39+j),j*8+1.61*cos(i*7.7-j*3.5))
            val delta=p-basin
            val t=hypot(delta.x,delta.z)
            val outer=coast(atan2(delta.z,delta.x))-t
            val shore=islands.minOf { (center,r) ->
                val dx=p.x-center.x; val dz=p.z-center.z
                sqrt(dx*dx+dz*dz)-r
            }
            val wave=noise(p*.19)+.28*noise(p)
            val deep=mixColor(0x078a9e,0x12b4b9,.51+.31*wave)
            val jade=mixColor(deep,0x41cec1,1-smooth((shore+wave*3)/16.0))
            val blue=mixColor(0x195e70,jade,smooth((shore+4+wave*1.2)/8.0))
            val shelf=mixColor(blue,0x71bcbe,1-smooth((outer+8*wave)/35))
            val color=mixColor(shelf,0xadcfd6,smooth((t+wave*13-158)/243))
            val k=vertex(p,Y,color,1.0,2,abs(i%2).toDouble(),abs(j%2).toDouble())
            if(i> -43 && j> -62) join(k-cols-2,k-1,k,k-cols-1)
        }
        for(i in 0..610) {
            val o=V(rng.nextDouble(-53.0,210.0),.073,rng.nextDouble(-327.0,150.0))
            val along=V(cos(i*.327),.0,sin(i*.327))
            val gold=abs(o.x+o.z*.26)<10
            repeat(rng.nextInt(2,7)) {
                val p=o+along*rng.nextDouble(-2.0,2.0)+Z*rng.nextDouble(-1.2,1.2)
                val w=rng.nextDouble(.19,1.26)
                val crest=along*w
                val cross=(along cross Y)*.074
                face(p-crest,p+cross,p+crest,p-cross,if(gold) 0xffdb91 else 0x3fb8ba,
                    2,false,if(gold) 0xfffce1 else 0x82dcd9)
            }
        }
    }
}
