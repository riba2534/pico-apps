package com.riba2534.neonharbor

import java.io.InputStream
import java.util.zip.InflaterInputStream
import kotlin.math.*

/** Conservative occupancy of nearby opaque triangles. Each XZ cell contains
 * 96 height bits. Projection uses the union of both eyes and the entire panel. */
internal class PanelSpace(source: InputStream) {
    private val cells = ByteArray(384 * 432 * 12)

    init {
        InflaterInputStream(source).use {
            java.io.DataInputStream(it).readFully(cells)
            require(it.read() == -1)
        }
    }

    private fun occupied(index: Int, low: Float, high: Float): Boolean {
        val from = (low * 16f).toInt().coerceAtLeast(0)
        val to = (high * 16f).toInt().coerceAtMost(95)
        for (i in from..to) {
            if (cells[index + (i shr 3)].toInt() and (1 shl (i and 7)) != 0) return true
        }
        return false
    }

    /** Return the distance to the first occupied cell in this truncated pyramid.
     * A 40 mm eye offset plus 20 mm motion margin protects both button edges. */
    fun reach(w: Walk, eye: Float, heading: Float, slope: Float, dock: Boolean,
              pan: Float = 0f, scale: Float = 1f, retaining: Boolean = false): Float {
        val s = sin(heading)
        val c = cos(heading)
        val r = (abs(s) + abs(c)) / 32f
        val half = PanelPlacement.width(dock) * .5f * scale
        val h = half * if (dock) 168f / 960 else 760f / 960
        val x = ((w.x + 11f) * 16).toInt()
        val z = ((w.z + 20f) * 16).toInt()
        // For an off-axis panel the centreline also traverses each cell sideways.
        val pad = if (retaining) .018f else .04f
        val extent = if (retaining) 23 else 19
        val sidePad = r + .06f + abs(pan)*r
        var limit = if (retaining) 1.24f else 1.04f
        for (i in max(0,x-extent)..min(383,x+extent)) {
            val dx = (i + .5f) / 16f - 11f - w.x
            for (j in max(0,z-extent)..min(431,z+extent)) {
                val dz = (j + .5f) / 16f - 20f - w.z
                val f = -dx*s - dz*c
                if (f+r < 0f || f-r >= limit) continue
                if (abs(dx*c-dz*s-f*pan) > sidePad + half*(f+r)) continue
                val y = eye + f*slope
                val height = .024f + abs(slope)*r + h*(f+r)
                val cart = y-height < 1.35f && abs(w.x+dx-CART_X) < .555f &&
                    abs(w.z+dz-w.porterZ) < .66f
                if (cart || occupied((i*432+j)*12,y-height,y+height)) limit = f-r
            }
        }
        return limit - pad
    }
}

/** A panel lives in physical tracking space. A lean changes the two sight
 * lines to the same rectangle, not its position relative to the controller. */
internal class PanelPlacement {
    companion object {
        fun width(dock: Boolean) = if (dock) .48f else .64f
        private val offsets = floatArrayOf(.38f, -.38f, .68f, -.68f)
        private val depths = floatArrayOf(.98f,.81f,.66f,.55f,.46f)
        private fun delta(a: Float) = atan2(sin(a), cos(a))
    }

    var space: PanelSpace? = null
    var depth = .98f
        private set
    var offset = 0f
        private set
    var slope = .19f
        private set
    var x = 0f
        private set
    var y = 0f
        private set
    var z = 0f
        private set
    var angle = 0f
        private set
    private var lastDock = false
    private var heading = Float.NaN
    private var steering = false
    private var shifting = false
    private var anchorX = 0f
    private var anchorZ = 0f
    private var lastX = 0f
    private var lastZ = 0f
    private var lastEye = 0f
    private var lastCart = 0f
    private var lastRotation = 0f
    private var lastHx = 0f
    private var lastHy = 0f
    private var lastHz = 0f
    private var checkedHx = 0f
    private var checkedHy = 0f
    private var checkedHz = 0f

    private fun rise(height: Float, pitchY: Float, dock: Boolean) =
        if (dock) .19f + min(0f, pitchY + .12f).coerceAtLeast(-.52f)
        else .085f + .5f * (1.61f - height).coerceIn(0f,.35f)

    /** Select a new target. Depth may contract in tight spaces before we
     * turn away. Once to one side, don't cross the centre for a tiny gain. */
    fun update(w: Walk, eye: Float, yaw: Float, pitchY: Float, dock: Boolean, force: Boolean): Boolean {
        val rise = rise(eye-w.floor,pitchY,dock)
        val field = space
        val straight = field?.reach(w,eye,yaw,rise,dock) ?: 1f
        var free = straight
        var chosen = 0f
        if (field != null && straight < .46f) {
            val prior = if (force || dock != lastDock) 0f else offset
            if (prior != 0f) {
                val old = field.reach(w,eye,yaw+prior,rise,dock)
                if (old >= .32f || old > straight) {
                    free = old
                    chosen = prior
                }
            }
            if (free < .28f) {
                for (a in offsets) {
                    val available = field.reach(w,eye,yaw+a,rise,dock)
                    if (available > free + (if (chosen == prior && prior != 0f) .06f else .01f)) {
                        free = available
                        chosen = a
                    }
                    if (free >= .46f) break
                }
            }
        }
        var d = free.coerceIn(.30f,.46f)
        for (candidate in depths) {
            if (candidate <= free) {
                d = candidate
                break
            }
        }
        val changed = force || depth != d || offset != chosen || slope != rise
        depth = d
        offset = chosen
        slope = rise
        lastDock = dock
        return changed
    }

    /** Project a fixed physical rectangle from the current, possibly off-axis
     * eye pair. The projected half-width must still use the original pixel scale. */
    private fun clear(w: Walk, head: HeadMotion, eye: Float, cx: Float, cy: Float, cz: Float,
                      a: Float, scale: Float, dock: Boolean): Boolean {
        val s = sin(a)
        val c = cos(a)
        val dx = cx-head.x
        val dz = cz-head.z
        val d = -dx*s-dz*c
        if (d < .26f || d > 1.21f) return false
        val lateral = dx*c-dz*s
        val available = space?.reach(w,eye,w.yaw+a-head.yaw,(cy-head.y)/d,dock,
            lateral/d,scale/d,true) ?: 1.22f
        return available >= d
    }

    /** Called once for both eyes. A slow physical lean keeps a readable panel
     * still, even after hover starts. Validate both ends of a soft adjustment. */
    fun follow(w: Walk, head: HeadMotion, dock: Boolean, reset: Boolean, held: Boolean,
               pressed: Boolean = false): Boolean {
        val eye = head.height(w)
        val fresh = reset || !heading.isFinite() || lastDock != dock
        val turn = if (fresh) 0f else delta(head.yaw - heading)
        val rotation = w.yaw-head.yaw
        val pitch = rise(eye-w.floor,head.pitchY,dock)
        if (fresh) {
            heading = head.yaw
            steering = false
            shifting = false
        } else if (abs(turn) > (if (held) .72f else .45f)) steering = true
        // A press on a face that has already caught up can pin its current ray.
        // Leave steering armed so release (or a real turn) resumes following.
        // A hover alone must never trap a returning glance off to one side.
        val pinned = pressed && !shifting && abs(turn) < .12f &&
            abs(delta(angle-heading-offset)) <= .001f
        if (steering && !pinned) {
            // Continue while turning back through the last aim direction. Ending
            // on the first crossing leaves a permanent sideways bias after a scan.
            val caught = abs(delta(angle-heading-offset)) < .009f
            if (caught && abs(turn) < .001f) steering = false
            heading += turn.coerceIn(-.031f,.031f)
        }
        val dx = head.x-lastHx
        val dy = head.y-lastHy
        val dz = head.z-lastHz
        val limit = if (held) .17f else .095f
        val catchUp = (steering && !pinned) || abs(delta(angle-heading-offset)) > .001f ||
            abs(pitch-slope) > (if (held) .28f else .14f) ||
            dx*dx+dy*dy+dz*dz > limit*limit
        val moved = abs(head.x-checkedHx)+abs(head.y-checkedHy)+abs(head.z-checkedHz) >= .008f ||
            abs(w.x-lastX)+abs(w.z-lastZ)+abs(eye-lastEye) >= .008f ||
            abs(rotation-lastRotation) >= .01f ||
            (abs(w.x-CART_X)<2f && abs(w.z-w.porterZ)<2f && abs(w.porterZ-lastCart) >= .025f)
        if (!fresh && !shifting && !catchUp && !moved) return false
        checkedHx = head.x
        checkedHy = head.y
        checkedHz = head.z
        lastX = w.x
        lastZ = w.z
        lastEye = eye
        lastRotation = rotation
        lastCart = w.porterZ
        val safe = !fresh && clear(w,head,eye,x,y,z,angle,depth,dock)
        if (safe && !catchUp && (!shifting || held)) {
            shifting = false
            // Walking with the stick leaves the physical head unchanged. Return
            // from an off-centre or close placement when the street opens up.
            if (held || (depth >= .98f && offset == 0f) ||
                hypot(w.x-anchorX, w.z-anchorZ) < .24f) return false
            val direct = space?.reach(w,eye,rotation+heading,pitch,dock) ?: 1f
            if (direct < (if (offset == 0f) depth+.13f else .50f)) return false
        }
        // At a rail or a shelf an edge can enter the conservative voxel margin
        // before the centre ray is blocked. Keep the old face and clear that
        // edge first, instead of snapping to a different depth or opposite side.
        if (!fresh && !safe && abs(turn) < .72f && abs(dy) < .32f) {
            for (step in 1..2) {
                val n = step*.006f
                if (clear(w,head,eye,x,y+n,z,angle,depth,dock)) {
                    y += n
                    return true
                }
                val nearX = x+sin(angle)*n
                val nearZ = z+cos(angle)*n
                if (depth-n >= .30f && clear(w,head,eye,nearX,y,nearZ,angle,depth-n,dock)) {
                    x = nearX
                    z = nearZ
                    depth -= n
                    return true
                }
            }
        }
        val oldOffset = offset
        val oldDepth = depth
        val oldSlope = slope
        update(w,eye,rotation+heading,head.pitchY,dock,fresh)
        val a = heading+offset
        val tx = head.x-sin(a)*depth
        val ty = head.y+slope*depth
        val tz = head.z-cos(a)*depth
        val distance = sqrt((tx-x)*(tx-x)+(ty-y)*(ty-y)+(tz-z)*(tz-z))
        // At one metre, a 90°/s head turn moves a face by 17 mm per 90 Hz frame.
        // Allow a deliberate turn to catch up, without accelerating ordinary leans.
        val step = if (steering) .025f else .006f
        val weight = if (!safe) 1f else step/max(step,distance)
        shifting = weight < 1f
        if (shifting) {
            val nextX = x+(tx-x)*weight
            val nextY = y+(ty-y)*weight
            val nextZ = z+(tz-z)*weight
            val nextAngle = angle+delta(a-angle)*weight
            val nextDepth = oldDepth+(depth-oldDepth)*weight
            if (!clear(w,head,eye,nextX,nextY,nextZ,nextAngle,nextDepth,dock)) {
                // A chord between two clear directions can still cut through a
                // shelf. Make room on the current ray, then retry from there.
                // Move both centre and edges in proportion to preserve angular size.
                val shrink = min(step, oldDepth - .30f)
                if (shrink > .0001f) {
                    val factor = 1f - shrink/oldDepth
                    val px = head.x + (x-head.x)*factor
                    val py = head.y + (y-head.y)*factor
                    val pz = head.z + (z-head.z)*factor
                    if (clear(w,head,eye,px,py,pz,angle,oldDepth-shrink,dock)) {
                        x = px
                        y = py
                        z = pz
                        depth = oldDepth-shrink
                        offset = oldOffset
                        slope = oldSlope
                        return true
                    }
                }
                depth = oldDepth
                offset = oldOffset
                slope = oldSlope
                shifting = false
                return false
            }
            x = nextX
            y = nextY
            z = nextZ
            angle = nextAngle
            depth = nextDepth
        } else {
            x = tx
            y = ty
            z = tz
            angle = a
            anchorX = w.x
            anchorZ = w.z
            lastHx = head.x
            lastHy = head.y
            lastHz = head.z
        }
        return true
    }
}
