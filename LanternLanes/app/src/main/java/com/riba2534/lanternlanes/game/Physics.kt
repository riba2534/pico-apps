package com.riba2534.lanternlanes.game

import kotlin.math.*

private const val H = .15
private const val PIN_MASS = 1.55
private const val BALL_MASS = 6.35
private const val INERTIA = .0188
private val RADIUS = doubleArrayOf(.038,.059,.054,.028,.038)
private val HEIGHT = doubleArrayOf(.04,.10,.151,.221,.341)
const val STEP = 1.0/240

/**
 * 以质心为平动自由度，倾角向量的方向是倒向。每瓶五个球形接触区共用质量和转动惯量。
 * 支撑面边沿到重心投影的力臂决定回正或继续倾倒。底面约束消去垂直平动。
 */
class Pin(val id: Int) {
    var active = true
    var x = 0.0
    var z = 0.0
    var vx = 0.0
    var vz = 0.0
    var ax = 0.0
    var az = 0.0
    var wx = 0.0
    var wz = 0.0
    private var ux = 0.0
    private var uz = 0.0
    private var up = 1.0
    var angle = 0.0
        private set
    val off get() = abs(x)>.54 || z < -19.98
    val standing get() = active && !off && angle<.20
    val baseX get() = x-H*ux
    val baseZ get() = z-H*uz
    var lift = 0.0
        private set
    var drop = 0.0
        private set
    var dropping = false
        private set
    private var fallSpeed = 0.0
    val quiet get() = !active || abs(vx)+abs(vz)<.05 &&
        (angle>1.5 || angle<.03 && hypot(wx,wz)<.24)
    val px = DoubleArray(5)
    val py = DoubleArray(5)
    val pz = DoubleArray(5)

    fun reset(mask: Int) {
        active=mask and (1 shl id)!=0
        val row = if (id<1) 0 else if (id<3) 1 else if (id<6) 2 else 3
        x=(id-row*(row+1)/2-.5*row)*.3048
        z=-18.9-row*.26396
        az=0.0; ax=0.0; wx=0.0; wz=0.0; vx=0.0; vz=0.0
        drop=.0; fallSpeed=.0; dropping=false
        shape()
    }

    private fun shape() {
        angle=hypot(ax,az)
        val s=sin(angle)
        up=cos(angle)
        ux=ax*s/max(angle,1e-9)
        uz=az*s/max(angle,1e-9)
        lift=max(.026*s,.0605-.095*up)
        for(i in HEIGHT.indices) {
            px[i]=baseX+ux*HEIGHT[i]
            pz[i]=baseZ+uz*HEIGHT[i]
            py[i]=lift+up*HEIGHT[i]
        }
    }

    fun rotation(): Rotation {
        if (angle==0.0) return Body.IDENTITY
        val q=sin(angle*.5)/max(angle,1e-9)
        return Rotation(az*q,0.0,-ax*q,cos(angle*.5))
    }

    fun step() {
        if (vx==0.0 && vz==0.0 && wx==0.0 && wz==0.0 && angle==0.0 && px[0]==x && pz[0]==z) return
        val speed=hypot(vx,vz)
        val drag=max(0.0,1-(if (angle>.7) 3.5 else 1.85)*STEP/max(speed,1e-8))
        vx*=drag; vz*=drag
        x+=vx*STEP; z+=vz*STEP
        if (off) { active=false; dropping=true; return }
        if (angle>1e-8) {
            val arm=H*sin(angle)-.026*cos(angle)
            val torque=9.81*PIN_MASS*arm*STEP/INERTIA/angle
            wx+=ax*torque
            wz+=az*torque
        }
        val damping=if (angle<.18) .977 else .993
        wx*=damping; wz*=damping
        ax+=wx*STEP; az+=wz*STEP
        val t=hypot(ax,az)
        if (t>1.56) {
            ax*=1.56/t; az*=1.56/t
            val impulse=(ax*wx+az*wz)/(1.56*1.56)
            wx=(wx-1.18*ax*impulse)*.94
            wz=(wz-1.18*az*impulse)*.94
        } else if (t<.0015 && hypot(wx,wz)<.22) {
            ax=0.0; az=0.0; wx=0.0; wz=0.0
        }
        shape()
    }

    /** 离台后不再参与场上计分，侧槽把瓶导向后部的落瓶坑。 */
    fun fall() {
        fallSpeed-=9.81*STEP
        drop+=fallSpeed*STEP
        x=(x+vx*STEP).coerceIn(-.68,.68)
        z=max(-20.54,z+vz*STEP)
        vx*=.92
        if (z> -19.99) {
            drop=max(-.084,drop)
            fallSpeed=.0
            vz=min(vz,-2.6)
        }
        ax+=wx*STEP; az+=wz*STEP
        val scale=1.56/max(1.56,hypot(ax,az))
        ax*=scale; az*=scale
        wx*=.978; wz*=.978
        shape()
        if (drop< -.54) dropping=false
    }

    fun arm(i: Int) = py[i]-.071*up-lift
    fun impulse(ix: Double, iz: Double, arm: Double) {
        vx+=ix/PIN_MASS; vz+=iz/PIN_MASS
        wx=(wx+ix*arm/INERTIA).coerceIn(-40.0,40.0)
        wz=(wz+iz*arm/INERTIA).coerceIn(-40.0,40.0)
    }
}

class Lane {
    val pins = Array(10) { Pin(it) }
    var x=0.0; var y=.108; var z=.60
    var vx=0.0; var vy=0.0; var vz=0.0
    var spin=0.0; var roll=0.0
    var gutter=false
    var elapsed=0.0
    var finished=false
    var impact=0.0
    var pinContacts=0
    var ballContacts=0
    private var endTime=0.0
    val remaining get() = pins.fold(0) { mask,p -> if (p.standing) mask or (1 shl p.id) else mask }

    fun rack(mask: Int) {
        for (p in pins) p.reset(mask)
    }

    fun launch(s: Shot) {
        x=s.x; y=s.height; z=s.z
        vx=s.lateral; vy=s.vertical; vz=-s.speed
        spin=s.spin; roll=0.0; gutter=false
        finished=false; elapsed=0.0; endTime=0.0; impact=0.0
        pinContacts=0; ballContacts=0
    }

    fun step() {
        if (finished) return
        elapsed+=STEP
        if(z > -20.0) {
            vy-=9.81*STEP
            y+=vy*STEP
            if (y<=.108 && abs(x)>.533 && ballContacts==0) gutter=true
            val floor=if (gutter) .020 else .108
            if (y<=floor) {
                y=floor
                if (vy< -1.3) impact=max(impact,-vy*.49)
                vy=if (vy< -1.3) -vy*.105 else 0.0
                val friction=if (gutter) .49 else if (z> -9) .085 else if (z> -13.7) .16 else .29
                vz=min(-1.35,vz+STEP*friction)
                if (!gutter) {
                    vx+=spin*friction*.118*STEP
                    spin*=1-.56*friction*STEP
                }
            }
            if (gutter) {
                vx+=((sign(x)*.662-x)*265-vx*26)*STEP
            }
            x+=vx*STEP; z+=vz*STEP
            if (gutter) {
                // 球心沿沟沿的圆弧落下，不能和木道直角或外侧护条重叠。
                val edge=.533+sqrt(max(.0,.108*.108-y*y))
                x=sign(x)*abs(x).coerceIn(edge,.681)
            }
            roll+=vz*STEP/.108
        } else if (y> -.54) {
            vy-=9.81*STEP
            y+=vy*STEP
            z=max(-20.52,z+vz*STEP)
            roll+=vz*STEP/.108
        }
        if (z< -17.95) {
            for (p in pins) if (p.active) p.step() else if (p.dropping) p.fall()
            for (i in pins.indices) {
                val a=pins[i]
                if (!a.active) continue
                if (!gutter && z> -20.23) collision(a,null)
                for (j in i+1..9) {
                    val b=pins[j]
                    if (b.active) collision(a,b)
                }
            }
        }
        if (z<= -20.23 || elapsed>6) {
            endTime+=STEP
            val quiet=pins.all { it.quiet && !it.dropping }
            finished=endTime>1.9 || endTime>.55 && quiet
        }
    }

    /** 取最深接触，沿水平法线解冲量。惯量项包含接触高度，倒下的瓶头也能撞邻瓶。 */
    private fun collision(a: Pin,b: Pin?) {
        if (abs(a.x-(b?.x?:x))>.58 || abs(a.z-(b?.z?:z))>.58) return
        var depth=0.0; var nx=0.0; var nz=0.0
        var ia=0; var ib=0
        for (i in HEIGHT.indices) for (j in 0 until if(b==null) 1 else HEIGHT.size) {
            val dx=a.px[i]-(b?.px?.get(j)?:x)
            val dy=a.py[i]-(b?.py?.get(j)?:y)
            val dz=a.pz[i]-(b?.pz?.get(j)?:z)
            val r=RADIUS[i]+if (b==null) .108 else RADIUS[j]
            val d2=dx*dx+dy*dy+dz*dz
            if (d2>=r*r) continue
            val overlap=r-sqrt(d2)
            val horizontal=hypot(dx,dz)
            if (overlap>depth && horizontal>1e-7) {
                depth=overlap; nx=dx/horizontal; nz=dz/horizontal
                ia=i; ib=j
            }
        }
        if (depth==0.0) return
        val arm=a.arm(ia)
        val other=b?.arm(ib)?:0.0
        val relative=(a.vx+a.wx*arm-(b?.vx?:vx)-(b?.wx?:0.0)*other)*nx+
            (a.vz+a.wz*arm-(b?.vz?:vz)-(b?.wz?:0.0)*other)*nz
        val mass=if (b==null) BALL_MASS else PIN_MASS
        val correct=min(.009,depth*.7)/(1/PIN_MASS+1/mass)
        a.x+=nx*correct/PIN_MASS; a.z+=nz*correct/PIN_MASS
        if(b!=null) { b.x-=nx*correct/mass; b.z-=nz*correct/mass }
        else { x-=nx*correct/mass; z-=nz*correct/mass }
        if (relative>=0) return
        val impulse= -relative*(if(b==null) 1.67 else 1.69)/
            (1/PIN_MASS+1/mass+(arm*arm+other*other)/INERTIA)
        a.impulse(nx*impulse,nz*impulse,arm)
        if (b==null) {
            vx-=nx*impulse/mass; vz-=nz*impulse/mass
            if (impulse>.10) ballContacts++
        } else {
            b.impulse(-nx*impulse,-nz*impulse,other)
            if (impulse>.10) pinContacts++
        }
        impact=max(impact, -relative*impulse*.5)
    }
}
