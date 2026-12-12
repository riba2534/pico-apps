package com.riba2534.clockworkisles

import kotlin.math.*

enum class Fit(val feedback: String) {
    READY("感到轻震后松开扳机"), FAR("靠近榫口再松开"), TURN("朝向不对"),
    WRONG("榫形不同，换一块试试"), BLOCK("这里还缺支撑，请先装下面一层"),
    PADDLE("先插小铜轮，叶片会挡住它的入口"),
    BACK("榫口被挡住，从开口一侧靠近"), FULL("这里已经装好了")
}

data class Hand(val pose: Pose, val trigger: Boolean = false, val grip: Boolean = false,
                val x: Float = 0f, val y: Float = 0f, val press: Int = 0, val ui: Boolean = false,
                val panelDepth: Float = 0f) {
    val dir = pose.q*(FRONT*-1f)
    val tip = pose.p+dir*.047f
    companion object {
        const val TAKE = 1
        const val A = 2
        const val B = 4
        const val STICK = 8
    }
}

private class Hold(val id: Int, val hand: Int, val start: Pose, val wrist: Q, var reach: Float,
                   val offset: V) {
    var steps = 0
    var fit = Fit.FAR
}

class Assembly(val book: Ledger, val save: (String)->Unit = {}, val cue: (Int,Int)->Unit = {_,_->}) {
    val page get() = book.page
    val pieces get() = book.parts
    val level get() = book.level
    var baseYaw = 0f
        private set
    var zoom = 1f
        private set
    var hint = -1
        private set
    var paused = false
        private set
    var status = ""
        private set
    var pick = -1
        private set
    var turns = 0
        private set
    var clock = 0f
        private set
    var sceneMark = 0L
        private set
    private var feedbackMark = 0L
    val mark get() = sceneMark + feedbackMark
    var inspecting = false
        private set
    var split = false
        private set
    private var separation = 0f
    private val depths = Array(book.layouts.size) { l ->
        val layout = book.layouts[l]
        val result = IntArray(layout.size)
        for (i in layout.indices) for (j in 0 until i) {
            if (layout[j].bit and layout[i].requires!=0) result[i] = max(result[i],result[j]+1)
        }
        result
    }
    var recalibrate = false
    private var hold: Hold? = null
    val held get() = hold?.id ?: -1
    val carrying get() = hold?.hand ?: -1
    val verdict get() = hold?.fit
    private var from = Pose(ZERO)
    private var flight = -1
    private var travel = 0f
    private var assistTime = 0f
    private var failed = false
    private var previousGrip = 0
    private var lastSpan = 0f
    private var lastAngle = 0f
    private var velocity = 0f
    private var rotation = ID
    private val positions = Array(7) { Pose(ZERO) }
    val onTray = BooleanArray(7)
    private val table = V(0f,.034f,0f)
    var pivot = Pose(ZERO)
        private set
    var transformRevision = 0L
        private set
    val busy get() = flight>=0 || assistTime>0
    val next get() = pieces.indexOfFirst { it.open(page.mask) }
    val solved get() = (inspecting || page.done) && !busy && !split && separation==0f
    val returning get() = if (failed) flight else -1
    init { refresh() }

    fun location(i: Int) = positions[i]
    fun target(i: Int) = Pose(pivot.at(pieces[i].seat),rotation,zoom)
    fun home(i: Int): Pose {
        val p = pieces[i]
        if (page.replay==0) return p.home
        val q = yaw(((i*2+page.replay)%4)*2*STEP)*p.home.q
        val c = p.home.at(p.bounds.mid)
        val mirror = if (page.replay%2==0) 1 else -1
        return Pose(V(c.x*mirror,c.y,c.z)-q*p.bounds.mid,q)
    }

    fun checkFit(i: Int, pose: Pose): Fit {
        val part = pieces[i]
        if (page.mask and part.bit!=0) return Fit.FULL
        if (!pose.p.valid() || pose.q.dot(pose.q) !in .998f..1.002f) return Fit.FAR
        val relative = pivot.local(pose.p)
        val delta = relative-part.seat
        val along = delta.dot(part.normal)
        val lateral = (delta-part.normal*along).len()
        // Resolve the physical opening in model space before applying a world-space
        // accessibility tolerance. A paddle socket exists once its post is installed,
        // even though the pinion is still needed to leave an insertion path.
        var closest = i
        var distance = delta.dot(delta)
        for (j in pieces.indices) {
            if (j==i) continue
            val other = pieces[j]
            val present = if (other.motion=="wheel") page.mask and 4!=0
                else page.mask and other.requires==other.requires
            if (!present || other.side!=part.side) continue
            val offset = relative-other.seat
            val squared = offset.dot(offset)
            if (squared<distance && squared*zoom*zoom<=.083f*.083f) {
                distance = squared
                closest = j
            }
        }
        if (closest!=i) return if (page.mask and pieces[closest].bit!=0) Fit.FULL else Fit.WRONG
        val small = max(part.pin.first,part.pin.second)<=18
        val capture = if (small) .031f else .052f
        val depth = if (small) .048f else .083f
        if (delta.len() > depth/zoom || lateral > capture/zoom) {
            for (j in pieces.indices) {
                val other = pieces[j]
                if (j!=i && (relative-other.seat).len()<.033f) {
                    if (page.mask and other.bit!=0) return Fit.FULL
                    if (part.pin!=other.pin || other.side!=part.side) return Fit.WRONG
                }
            }
            return Fit.FAR
        }
        if (part.motion=="wheel" && page.mask and 4!=0 && page.mask and 8==0) return Fit.PADDLE
        if (!part.open(page.mask)) return Fit.BLOCK
        if (along < -.018f/zoom) return Fit.BACK
        if (!part.fits(rotation.inverse()*pose.q)) return Fit.TURN
        return Fit.READY
    }

    private fun refresh(changeHud: Boolean = true) {
        rotation = yaw(baseYaw)
        pivot = Pose(table-rotation*(table*zoom),rotation,zoom)
        transformRevision++
        for (i in pieces.indices) {
            if (i==held || i==flight || (assistTime>0 && i==pick)) continue
            val loose = !inspecting && page.mask and pieces[i].bit==0
            val part = pieces[i]
            positions[i] = if (loose) {
                val start = home(i)
                if (i!=pick || turns==0) start else {
                    val rotated = yaw(turns*STEP)*start.q
                    Pose(start.at(part.bounds.mid)-rotated*part.bounds.mid,rotated)
                }
            } else {
                val depth = depths[level][i]
                val stretch = if (level==2) .019f else .038f
                val raise = UP*((if (part.side) depth-1 else depth)*stretch)
                val lift = if (part.side) raise+FRONT*.067f else raise
                Pose(pivot.at(part.seat+lift*separation),rotation,zoom)
            }
            onTray[i] = loose
        }
        if (changeHud) sceneMark++
    }

    private fun write() {
        book.generation++
        save(book.encode())
        sceneMark++
    }

    private fun sound(note: Int, hand: Int = -1) {
        if (!book.muted) cue(note,hand)
    }

    fun explode() {
        if (busy || held>=0 || paused || (!inspecting && page.past.size<2)) {
            status = "装上两件后即可查看分层"
        } else {
            split = !split
            hint = -1
            pick = -1
            status = if (split) "分层查看 · 可以转台，合拢后继续拼装" else ""
        }
        sceneMark++
    }

    fun review() {
        if (inspecting) {
            cancel()
        } else if (page.displayed) {
            cancel()
            inspecting = true
            status = "展品重看 · 不影响本局进度"
            refresh()
        }
    }

    fun cancel() {
        inspecting = false
        split = false
        separation = 0f
        hold = null
        assistTime = 0f
        flight = -1
        previousGrip = 0
        velocity = 0f
        pick = -1
        turns = 0
        hint = -1
        status = ""
        refresh()
    }

    fun center() {
        cancel()
        baseYaw = 0f
        zoom = 1f
        refresh()
    }

    fun pause(value: Boolean) {
        if (value!=paused) {
            cancel()
            paused = value
        }
    }

    fun change(index: Int) {
        require(index in titles.indices)
        if (index!=level) {
            cancel()
            book.level = index
            clock = 0f
            center()
            write()
        }
    }

    fun restart() {
        cancel()
        page.reset()
        center()
        clock = 0f
        paused = false
        write()
    }

    fun undo() {
        cancel()
        if (page.undo()) {
            clock = 0f
            refresh()
            sound(5)
            write()
        }
    }

    fun redo() {
        cancel()
        if (page.redo()) {
            refresh()
            sound(if (page.done) 3 else 1)
            write()
        }
    }

    fun display() {
        if (solved) {
            page.displayed = true
            status = "已放上后方展架 · 重开仍保留"
            write()
        }
    }

    fun mute() {
        book.muted = !book.muted
        write()
    }

    fun suggest() {
        if (paused || page.done || busy || split || inspecting) return
        val ideal = if (held>=0 && pieces[held].open(page.mask)) held else next
        hint = if (hint>=0) -1 else ideal
        status = if (hint<0) "" else "先找" + pieces[hint].name + if (pieces[hint].side) "，从正面沿轴插入" else "，从上方落榫"
        if (hint>=0) sound(4)
        sceneMark++
    }

    /** Manual panel path. The player still chooses the part and its orientation. */
    fun select() {
        if (held>=0 || page.done || paused || busy || inspecting || split) return
        do { pick = (pick+1)%pieces.size } while (page.mask and pieces[pick].bit!=0)
        turns = 0
        status = pieces[pick].name
        refresh()
    }

    fun turnPiece() {
        if (pick<0 || busy || paused) return
        turns = (turns+1)%8
        if (status==Fit.TURN.feedback) status = pieces[pick].name
        refresh()
    }

    fun trySelected() {
        if (pick<0 || busy || paused) return
        assistTime = .62f
        onTray[pick] = false
        from = positions[pick]
        sound(0)
        sceneMark++
    }

    private fun finish(i: Int, pose: Pose, hand: Int, fit: Fit = checkFit(i,pose)) {
        failed = fit!=Fit.READY
        from = positions[i]
        flight = i
        travel = 0f
        hold = null
        if (!failed) {
            page.commit(i,hand==-1)
            hint = -1
            pick = -1
            sound(if (page.done) 3 else 1,hand)
            status = if (page.done) "上弦完成 · 可收入展架" else pieces[i].name + " 已就位"
            write()
        } else {
            status = fit.feedback
            sound(2,hand)
        }
        sceneMark++
    }

    fun raycast(h: Hand): Int {
        var best = 1.6f
        var selected = -1
        for (i in pieces.indices) {
            val pose = location(i)
            val p = pieces[i]
            val local = pose.local(h.tip)
            val direct = (local-p.bounds.mid).len()<min(.105f,p.bounds.half.len()+.026f)
            val d = if (direct) 0f else p.bounds.ray(local,pose.q.inverse()*h.dir,.012f)*pose.scale
            if (d<best) {
                best = d
                selected = if (onTray[i]) i else -1
            }
        }
        return selected
    }

    private fun take(hand: Int, h: Hand) {
        val i = raycast(h)
        if (i<0) return
        pick = -1
        val start = positions[i]
        turns = 0
        val offset = start.at(pieces[i].bounds.mid)-h.tip
        val near = offset.len()<.152f
        hold = Hold(i,hand,start,h.pose.q,if (near) 0f else offset.dot(h.dir).coerceIn(.1f,1.3f),if (near) offset else ZERO)
        status = if (near) pieces[i].name else pieces[i].name+" · 先捏住握把锁定托盘上的朝向，再按 A / X 转向"
        onTray[i] = false
        sound(0,hand)
        sceneMark++
    }

    // Keep the visible bottom above the table and assembled volumes while misaligned.
    private fun supported(i: Int, wanted: Pose): Pose {
        val part = pieces[i]
        val center = pivot.local(wanted.at(part.bounds.mid))
        val relative = rotation.inverse()*wanted.q
        val a = relative*RIGHT
        val b = relative*UP
        val c = relative*FRONT
        val half = part.bounds.half
        val rx = abs(a.x)*half.x+abs(b.x)*half.y+abs(c.x)*half.z
        val ry = abs(a.y)*half.x+abs(b.y)*half.y+abs(c.y)*half.z
        val rz = abs(a.z)*half.x+abs(b.z)*half.y+abs(c.z)*half.z
        var floor = if (abs(center.x)<rx+.145f && abs(center.z)<rz+.145f) .043f else .026f/zoom
        for (j in pieces.indices) {
            if (j==i) continue
            val other = pieces[j]
            if (other.bit and page.mask==0) continue
            val m = other.seat+other.bounds.mid
            val size = other.bounds.half
            if (abs(center.x-m.x)<size.x+rx && abs(center.z-m.z)<size.z+rz)
                floor = max(floor,m.y+size.y)
        }
        return wanted.copy(p=wanted.p+UP*(zoom*max(0f,floor+ry-center.y)))
    }

    // Shared approach volume for remote depth projection and input occlusion.
    // Snap still requires the tighter part-specific tolerances in checkFit.
    private fun approaching(offset: V, direction: V, depth: Float) =
        depth in .06f..1.38f && (offset-direction*depth).len()<.09f

    private fun move(h: Hand, grip: Hold, dt: Float) {
        val i = grip.id
        val part = pieces[i]
        if (h.press and Hand.A!=0) grip.steps++
        // A seated player can steer the laser with the wrist while locking the
        // orientation to the tray. A/X remains available even with a fixed palm.
        val relative = if (grip.reach>0 && h.grip) ID else h.pose.q*grip.wrist.inverse()
        val q = (yaw(STEP*grip.steps)*relative*grip.start.q).unit()
        val end = target(i)
        val aim = end.at(part.bounds.mid)
        val offset = aim-h.tip
        val depth = offset.dot(h.dir)
        val center = if (grip.reach==0f) h.tip+grip.offset else {
            grip.reach = (grip.reach+dead(h.y)*dt*.62f).coerceIn(.075f,1.48f)
            val close = approaching(offset,h.dir,depth)
            h.tip+h.dir*(if (close) depth else grip.reach)
        }
        val proposed = Pose(center-q*(part.bounds.mid*zoom),q,zoom)
        // A remote ray cannot thread a shaft through the wall from behind the socket.
        val behind = part.side && grip.reach>0f && (pivot.local(h.tip)-part.seat).dot(part.normal)<-.008f
        val fit = if (behind) Fit.BACK else checkFit(i,proposed)
        if (fit!=grip.fit) {
            if (fit==Fit.READY) sound(4,grip.hand)
            grip.fit = fit
            status = if (fit==Fit.TURN) "按 A / X 每次转 45°。想用手腕转，先松开握把" else fit.feedback
            // Pose and hand rays update every tick. A new verdict alone changes no fixture.
            feedbackMark++
        }
        val snapped = fit==Fit.READY
        val ideal = if (snapped) {
            val closest = part.rotations.maxBy { abs((rotation*it).dot(q)) }
            end.copy(q=rotation*closest,p=end.p+end.q*part.normal*(.009f*zoom))
        } else supported(i,proposed)
        positions[i] = positions[i].mix(ideal,1f-exp(-(if (snapped) 17 else 37)*dt))
        if (!h.trigger) finish(i,proposed,grip.hand,fit)
    }

    // Retract before crossing the workpiece. Traverse above the highest occupied
    // shoulder, then lower vertically onto the original stand.
    private fun retreat(end: Pose, phase: Float): Pose {
        fun smooth(x: Float): Float {
            val u = x.coerceIn(0f,1f)
            return u*u*(3-2*u)
        }
        if (phase>=1f) return end
        val b = pieces[flight].bounds
        val a = from.at(b.mid)
        val c = end.at(b.mid)
        var high = maxOf(.165f,a.y+.045f,c.y)
        for (i in pieces.indices) {
            if (i==flight) continue
            val bounds = pieces[i].bounds
            high = max(high,positions[i].at(bounds.mid+UP*bounds.half.y).y+.025f)
        }
        high += b.half.len()*max(from.scale,1f)
        val sweep = smooth((phase-.28f)/.43f)
        val p = from.mix(end,sweep)
        val y = a.y+(high-a.y)*smooth(phase/.28f)+(c.y-high)*smooth((phase-.71f)/.29f)
        return p.copy(p=p.p+UP*(y-p.at(b.mid).y))
    }

    private fun dead(x: Float) = when {
        !x.isFinite() || abs(x)<.16f -> 0f
        else -> (x.coerceIn(-1f,1f)-.16f*sign(x))/.84f
    }

    private fun adjust(dt: Float, l: Hand?, r: Hand?) {
        val fingers = (if (l?.grip==true && !l.ui) 1 else 0)+(if (r?.grip==true && !r.ui) 2 else 0)
        val v = when (fingers) {
            3 -> r!!.tip-l!!.tip
            1 -> l!!.tip
            2 -> r!!.tip
            else -> ZERO
        }
        var turn = 0f
        var size = 0f
        if (fingers!=0) {
            val a = atan2(v.x,v.z)
            val span = v.len()
            if (fingers==previousGrip && span>.055f && lastSpan>.055f) {
                turn = atan2(sin(a-lastAngle),cos(a-lastAngle)).coerceIn(-.31f,.31f)
                if (fingers==3) size = (span-lastSpan)*1.68f
            }
            lastSpan = span
            lastAngle = a
            velocity = 0f
        } else {
            val left = if (l?.ui==false) l else null
            val right = if (r?.ui==false) r else null
            val stick = if (left!=null && (right==null || abs(left.x)+abs(left.y)>abs(right.x)+abs(right.y))) left else right
            val vx = dead(stick?.x ?: 0f)*1.75f
            velocity += (vx-velocity)*(1f-exp(-16*dt))
            if (abs(velocity)<.0001f) velocity = 0f
            turn = velocity*dt
            size = dead(stick?.y ?: 0f)*dt*.46f
        }
        previousGrip = fingers
        if (turn!=0f || size!=0f) {
            baseYaw = (baseYaw+turn)%(PI_F*2)
            zoom = (zoom+size).coerceIn(.72f,1.2f)
            refresh(false)
        }
    }

    // A ray through a tall socket may continue into the control panel. Only a
    // held piece in front of that plane has priority. Explicit UI capture wins.
    fun panelBlocks(side: Int, h: Hand): Boolean {
        if (!h.ui) return false
        val grip = hold ?: return true
        if (grip.hand!=side || h.panelDepth<=0f || h.press and Hand.TAKE!=0) return true
        val part = pieces[grip.id]
        val end = target(grip.id)
        val offset = end.at(part.bounds.mid)-h.tip
        val depth = offset.dot(h.dir)
        if (depth>=h.panelDepth) return true
        if (grip.reach==0f) return (offset-grip.offset).len()>.045f
        if (approaching(offset,h.dir,depth)) return false
        // During a drag the ray can cross the panel before reaching the socket.
        // Keep the grasp only while it still hits the carried piece first.
        if (!h.trigger) return true
        val carried = location(grip.id)
        val hit = part.bounds.ray(carried.local(h.tip),carried.q.inverse()*h.dir,.012f)
        return hit*carried.scale>=h.panelDepth
    }

    fun tick(seconds: Float, left: Hand?, right: Hand?) {
        if (paused || seconds<=0f || !seconds.isFinite()) return
        val dt = seconds.coerceAtMost(.1f)
        if (solved) clock = (clock+dt).let { if (it>PI_F*360f) it-PI_F*360f else it }
        if (inspecting || split || separation>0f) {
            val goal = if (split) 1f else 0f
            if (separation!=goal) {
                separation += (goal-separation).coerceIn(-dt*2.9f,dt*2.9f)
                refresh(separation==goal)
            }
            adjust(dt,left,right)
            return
        }
        if (assistTime>0) {
            assistTime = max(assistTime-dt,0f)
            val t = 1-assistTime/.62f
            val part = pieces[pick]
            val seat = target(pick)
            val end = seat.copy(q=rotation*from.q,p=seat.p+rotation*part.normal*.024f)
            val path = from.mix(end,t)
            val approach = path.copy(p=path.p+UP*(sin(t*PI_F)*.19f))
            positions[pick] = if (checkFit(pick,approach)==Fit.READY) approach else supported(pick,approach)
            if (assistTime==0f) finish(pick,end,-1)
            return
        }
        if (flight>=0) {
            travel = min(1f,travel+dt/(if (failed) .72f else .14f))
            val t = travel*travel*(3f-2*travel)
            val end = if (failed) {
                val h = home(flight)
                if (pick!=flight) h else {
                    val q = yaw(turns*STEP)*h.q
                    val mid = pieces[flight].bounds.mid
                    Pose(h.at(mid)-q*mid,q)
                }
            } else {
                val nearest = pieces[flight].rotations.maxBy { abs((rotation*it).dot(from.q)) }
                target(flight).copy(q=rotation*nearest)
            }
            positions[flight] = if (failed) retreat(end,travel) else from.mix(end,t)
            if (travel>=1f) {
                flight = -1
                refresh()
            }
            return
        }
        val l = left?.takeUnless { panelBlocks(0,it) }
        val r = right?.takeUnless { panelBlocks(1,it) }
        val action = (l?.press ?: 0) or (r?.press ?: 0)
        if (action and Hand.STICK!=0) {
            center()
            recalibrate = true
            return
        }
        if (action and Hand.B!=0) suggest()
        hold?.let {
            val h = if (it.hand==0) l else r
            if (h==null) cancel() else move(h,it,dt)
            return
        }
        if (action and Hand.A!=0) undo()
        adjust(dt,left,right)
        if (l!=null && l.press and Hand.TAKE!=0) take(0,l)
        if (held<0 && r!=null && r.press and Hand.TAKE!=0) take(1,r)
    }
}
