package com.riba2534.stardrift.render

import com.riba2534.stardrift.game.Quat
import com.riba2534.stardrift.game.Track
import com.riba2534.stardrift.game.Vec3
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Plain mesh buffers, converted to SDK MeshModel by the scene builder. */
class MeshData {
    val positions = ArrayList<Vec3>()
    val normals = ArrayList<Vec3>()
    val uvs = ArrayList<FloatArray>()
    val indices = ArrayList<Int>()

    val vertexCount get() = positions.size

    fun vertex(p: Vec3, n: Vec3, u: Float, v: Float): Int {
        positions += p; normals += n; uvs += floatArrayOf(u, v)
        return positions.size - 1
    }

    /** Quad a-b-c-d (counter-clockwise when viewed from the normal side). */
    fun quad(a: Vec3, b: Vec3, c: Vec3, d: Vec3, n: Vec3, uv: Uv, uv2: Uv = uv) {
        val i0 = vertex(a, n, uv.u0, uv.v0)
        val i1 = vertex(b, n, uv2.u1, uv.v0)
        val i2 = vertex(c, n, uv2.u1, uv2.v1)
        val i3 = vertex(d, n, uv.u0, uv2.v1)
        indices += listOf(i0, i1, i2, i0, i2, i3)
    }

    fun append(other: MeshData) {
        val base = positions.size
        positions += other.positions; normals += other.normals; uvs += other.uvs
        other.indices.forEach { indices += it + base }
    }

    fun boundsCenter(): Vec3 = (minCorner() + maxCorner()) * 0.5f
    fun boundsHalf(): Vec3 = (maxCorner() - minCorner()) * 0.5f
    fun minCorner() = positions.fold(Vec3(1e9f, 1e9f, 1e9f)) { a, p -> Vec3(min(a.x, p.x), min(a.y, p.y), min(a.z, p.z)) }
    fun maxCorner() = positions.fold(Vec3(-1e9f, -1e9f, -1e9f)) { a, p -> Vec3(max(a.x, p.x), max(a.y, p.y), max(a.z, p.z)) }
}

/** A UV rectangle. Swatches use a point-like rect so the whole face samples one color. */
data class Uv(val u0: Float, val v0: Float, val u1: Float, val v1: Float) {
    companion object {
        fun point(u: Float, v: Float) = Uv(u, v, u, v)
    }
}

/** Transform helper: rotate then translate. */
class Xf(val pos: Vec3 = Vec3.ZERO, val rot: Quat = Quat.IDENTITY) {
    fun p(v: Vec3) = pos + rot.rotate(v)
    fun n(v: Vec3) = rot.rotate(v)
}

object Geometry {

    /** Axis-aligned box (in local space of [xf]) with one UV for all faces. */
    fun box(m: MeshData, xf: Xf, center: Vec3, half: Vec3, uv: Uv) {
        val (hx, hy, hz) = Triple(half.x, half.y, half.z)
        fun c(x: Float, y: Float, z: Float) = xf.p(center + Vec3(x, y, z))
        // +Y
        m.quad(c(-hx, hy, hz), c(hx, hy, hz), c(hx, hy, -hz), c(-hx, hy, -hz), xf.n(Vec3(0f, 1f, 0f)), uv)
        // -Y
        m.quad(c(-hx, -hy, -hz), c(hx, -hy, -hz), c(hx, -hy, hz), c(-hx, -hy, hz), xf.n(Vec3(0f, -1f, 0f)), uv)
        // +Z
        m.quad(c(-hx, -hy, hz), c(hx, -hy, hz), c(hx, hy, hz), c(-hx, hy, hz), xf.n(Vec3(0f, 0f, 1f)), uv)
        // -Z
        m.quad(c(hx, -hy, -hz), c(-hx, -hy, -hz), c(-hx, hy, -hz), c(hx, hy, -hz), xf.n(Vec3(0f, 0f, -1f)), uv)
        // +X
        m.quad(c(hx, -hy, hz), c(hx, -hy, -hz), c(hx, hy, -hz), c(hx, hy, hz), xf.n(Vec3(1f, 0f, 0f)), uv)
        // -X
        m.quad(c(-hx, -hy, -hz), c(-hx, -hy, hz), c(-hx, hy, hz), c(-hx, hy, -hz), xf.n(Vec3(-1f, 0f, 0f)), uv)
    }

    /** Tapered box: bottom rectangle [bw]x[bl], top rectangle [tw]x[tl], top shifted by [topShiftZ]. */
    fun wedge(m: MeshData, xf: Xf, center: Vec3, bw: Float, bl: Float, tw: Float, tl: Float, h: Float, topShiftZ: Float, uv: Uv) {
        val b = listOf(Vec3(-bw, 0f, bl), Vec3(bw, 0f, bl), Vec3(bw, 0f, -bl), Vec3(-bw, 0f, -bl)).map { xf.p(center + it) }
        val t = listOf(Vec3(-tw, h, tl + topShiftZ), Vec3(tw, h, tl + topShiftZ), Vec3(tw, h, -tl + topShiftZ), Vec3(-tw, h, -tl + topShiftZ)).map { xf.p(center + it) }
        fun face(a: Vec3, bb: Vec3, c: Vec3, d: Vec3) {
            val n = ((bb - a) cross (d - a)).normalized()
            m.quad(a, bb, c, d, n, uv)
        }
        face(t[0], t[1], t[2], t[3]) // top
        face(b[3], b[2], b[1], b[0]) // bottom
        face(b[0], b[1], t[1], t[0]) // back (+z)
        face(b[2], b[3], t[3], t[2]) // front (-z)
        face(b[1], b[2], t[2], t[1]) // right
        face(b[3], b[0], t[0], t[3]) // left
    }

    /** Cylinder along local X axis (wheels). */
    fun cylinderX(m: MeshData, xf: Xf, center: Vec3, radius: Float, halfLen: Float, segments: Int, sideUv: Uv, capUv: Uv) {
        for (i in 0 until segments) {
            val a0 = 2 * PI.toFloat() * i / segments
            val a1 = 2 * PI.toFloat() * (i + 1) / segments
            val p0 = Vec3(0f, cos(a0) * radius, sin(a0) * radius)
            val p1 = Vec3(0f, cos(a1) * radius, sin(a1) * radius)
            val n = Vec3(0f, cos((a0 + a1) / 2), sin((a0 + a1) / 2))
            val l = Vec3(-halfLen, 0f, 0f)
            val r = Vec3(halfLen, 0f, 0f)
            m.quad(xf.p(center + p0 + l), xf.p(center + p1 + l), xf.p(center + p1 + r), xf.p(center + p0 + r), xf.n(n), sideUv)
            // caps
            for (side in listOf(-1f, 1f)) {
                val o = Vec3(side * halfLen, 0f, 0f)
                val i0 = m.vertex(xf.p(center + o), xf.n(Vec3(side, 0f, 0f)), capUv.u0, capUv.v0)
                val i1 = m.vertex(xf.p(center + o + p0), xf.n(Vec3(side, 0f, 0f)), capUv.u0, capUv.v0)
                val i2 = m.vertex(xf.p(center + o + p1), xf.n(Vec3(side, 0f, 0f)), capUv.u0, capUv.v0)
                if (side > 0) m.indices += listOf(i0, i2, i1) else m.indices += listOf(i0, i1, i2)
            }
        }
    }

    /** Tube following a polyline (closed or open), square-ish cross-section with [sides] sides. */
    fun tube(m: MeshData, path: List<Vec3>, ups: List<Vec3>, radius: Float, sides: Int, uv: Uv, closed: Boolean) {
        val n = path.size
        val rings = ArrayList<List<Int>>()
        val count = if (closed) n else n
        for (i in 0 until count) {
            val prev = path[if (closed) (i - 1 + n) % n else max(i - 1, 0)]
            val next = path[if (closed) (i + 1) % n else min(i + 1, n - 1)]
            val f = (next - prev).normalized()
            val up = ups[i]
            val r = (f cross up).normalized()
            val u = (r cross f).normalized()
            val ring = ArrayList<Int>(sides)
            for (k in 0 until sides) {
                val a = 2 * PI.toFloat() * k / sides
                val dir = r * cos(a) + u * sin(a)
                ring += m.vertex(path[i] + dir * radius, dir, uv.u0, uv.v0)
            }
            rings += ring
        }
        val segs = if (closed) n else n - 1
        for (i in 0 until segs) {
            val r0 = rings[i]
            val r1 = rings[(i + 1) % n]
            for (k in 0 until sides) {
                val k1 = (k + 1) % sides
                m.indices += listOf(r0[k], r1[k], r1[k1], r0[k], r1[k1], r0[k1])
            }
        }
    }

    /** UV sphere; [inward] flips normals and winding for sky domes. */
    fun sphere(m: MeshData, center: Vec3, radius: Float, rings: Int, segments: Int, inward: Boolean, uvScaleU: Float = 1f) {
        val base = m.vertexCount
        for (i in 0..rings) {
            val th = PI.toFloat() * i / rings
            for (j in 0..segments) {
                val ph = 2 * PI.toFloat() * j / segments
                val n = Vec3(sin(th) * cos(ph), cos(th), sin(th) * sin(ph))
                m.vertex(center + n * radius, if (inward) -n else n, j.toFloat() / segments * uvScaleU, i.toFloat() / rings)
            }
        }
        for (i in 0 until rings) for (j in 0 until segments) {
            val a = base + i * (segments + 1) + j
            val b = a + segments + 1
            if (inward) m.indices += listOf(a, a + 1, b, b, a + 1, b + 1)
            else m.indices += listOf(a, b, a + 1, b, b + 1, a + 1)
        }
    }

    /** Flat annulus in the XZ plane (planet ring), u = radial. */
    fun annulus(m: MeshData, center: Vec3, r0: Float, r1: Float, segments: Int, rot: Quat) {
        for (j in 0 until segments) {
            val a0 = 2 * PI.toFloat() * j / segments
            val a1 = 2 * PI.toFloat() * (j + 1) / segments
            val p00 = center + rot.rotate(Vec3(cos(a0) * r0, 0f, sin(a0) * r0))
            val p01 = center + rot.rotate(Vec3(cos(a0) * r1, 0f, sin(a0) * r1))
            val p11 = center + rot.rotate(Vec3(cos(a1) * r1, 0f, sin(a1) * r1))
            val p10 = center + rot.rotate(Vec3(cos(a1) * r0, 0f, sin(a1) * r0))
            val n = rot.rotate(Vec3.UP)
            val i0 = m.vertex(p00, n, 0.02f, 0.5f)
            val i1 = m.vertex(p01, n, 0.98f, 0.5f)
            val i2 = m.vertex(p11, n, 0.98f, 0.5f)
            val i3 = m.vertex(p10, n, 0.02f, 0.5f)
            m.indices += listOf(i0, i1, i2, i0, i2, i3)
        }
    }

    // ------------------------------------------------------------------ track pieces

    /**
     * Road surface with thickness. UV: u across (0..1), v = distance / [tile] for the road texture.
     * The underside/sides use the dark band of the same texture (u ~= 0.01).
     */
    fun road(track: Track, tile: Float): MeshData {
        val m = MeshData()
        val hw = track.halfWidth
        val thick = 0.8f
        val smp = track.samples
        val n = smp.size
        val top = ArrayList<IntArray>()
        for (i in 0..n) {
            val sm = smp[i % n]
            val v = i * track.step / tile
            val l = sm.pos - sm.right * hw
            val r = sm.pos + sm.right * hw
            val il = m.vertex(l, sm.up, 0f, v)
            val ir = m.vertex(r, sm.up, 1f, v)
            val down = -sm.up * thick
            val ol = m.vertex(l, -sm.right, 0.002f, v)
            val olb = m.vertex(l + down, -sm.right, 0.002f, v)
            val or = m.vertex(r, sm.right, 0.002f, v)
            val orb = m.vertex(r + down, sm.right, 0.002f, v)
            val bl = m.vertex(l + down, -sm.up, 0.002f, v)
            val br = m.vertex(r + down, -sm.up, 0.002f, v)
            top += intArrayOf(il, ir, ol, olb, or, orb, bl, br)
        }
        for (i in 0 until n) {
            val a = top[i]
            val b = top[i + 1]
            // top: forward is along the strip; keep CCW seen from +up
            m.indices += listOf(a[0], b[0], b[1], a[0], b[1], a[1])
            // left side (outward -right)
            m.indices += listOf(a[2], a[3], b[3], a[2], b[3], b[2])
            // right side
            m.indices += listOf(a[4], b[4], b[5], a[4], b[5], a[5])
            // bottom
            m.indices += listOf(a[6], a[7], b[7], a[6], b[7], b[6])
        }
        return m
    }

    /** Polyline of the track edge at lateral offset [d], height [h]. */
    fun edgePath(track: Track, d: Float, h: Float, stride: Int = 2): Pair<List<Vec3>, List<Vec3>> {
        val pts = ArrayList<Vec3>()
        val ups = ArrayList<Vec3>()
        var i = 0
        while (i < track.samples.size) {
            val s = track.samples[i]
            pts += s.pos + s.right * d + s.up * h
            ups += s.up
            i += stride
        }
        return pts to ups
    }

    /** A rectangular arch (gate) spanning the track at distance [s]. */
    fun arch(m: MeshData, track: Track, s: Float, height: Float, beam: Float, uv: Uv) {
        val smp = track.sampleAt(s)
        val rot = Quat.lookRotation(smp.forward, smp.up)
        val xf = Xf(smp.pos, rot)
        val w = track.halfWidth + 0.6f
        box(m, xf, Vec3(-w, height / 2, 0f), Vec3(beam, height / 2, beam), uv)
        box(m, xf, Vec3(w, height / 2, 0f), Vec3(beam, height / 2, beam), uv)
        box(m, xf, Vec3(0f, height, 0f), Vec3(w + beam, beam, beam), uv)
    }

    /** Chevron arrows lying on the surface for boost pads. */
    fun chevrons(m: MeshData, track: Track, s: Float, d: Float, length: Float, halfWidth: Float, uv: Uv) {
        val count = 3
        for (c in 0 until count) {
            val s0 = s + c * length / count
            val smp = track.sampleAt(s0 + length / count * 0.5f)
            val rot = Quat.lookRotation(smp.forward, smp.up)
            val base = smp.pos + smp.right * d + smp.up * 0.04f
            val xf = Xf(base, rot)
            val th = 0.35f
            val depth = length / count * 0.45f
            // two slanted bars forming a ">" pointing forward (-Z local)
            for (side in listOf(-1f, 1f)) {
                val a = Vec3(side * halfWidth, 0f, depth)
                val b = Vec3(0f, 0f, -depth)
                val dir = (b - a).normalized()
                val perp = Vec3(-dir.z, 0f, dir.x) * th
                m.quad(xf.p(a - perp), xf.p(a + perp), xf.p(b + perp), xf.p(b - perp), xf.n(Vec3.UP), uv)
                m.quad(xf.p(a + perp), xf.p(a - perp), xf.p(b - perp), xf.p(b + perp), xf.n(Vec3.UP), uv)
            }
        }
    }

    /** Glowing billboard-free halo strip: a vertical ribbon along a path; v runs across the ribbon. */
    fun haloRibbon(m: MeshData, path: List<Vec3>, ups: List<Vec3>, width: Float, row: Uv, closed: Boolean, horizontal: Boolean) {
        val n = path.size
        val segs = if (closed) n else n - 1
        val vertsA = IntArray(n)
        val vertsB = IntArray(n)
        for (i in 0 until n) {
            val prev = path[if (closed) (i - 1 + n) % n else max(i - 1, 0)]
            val next = path[if (closed) (i + 1) % n else min(i + 1, n - 1)]
            val f = (next - prev).normalized()
            val side = if (horizontal) (f cross ups[i]).normalized() else ups[i]
            val nrm = if (horizontal) ups[i] else (f cross ups[i]).normalized()
            vertsA[i] = m.vertex(path[i] - side * width, nrm, (row.u0 + row.u1) / 2, row.v0)
            vertsB[i] = m.vertex(path[i] + side * width, nrm, (row.u0 + row.u1) / 2, row.v1)
        }
        for (i in 0 until segs) {
            val j = (i + 1) % n
            m.indices += listOf(vertsA[i], vertsA[j], vertsB[j], vertsA[i], vertsB[j], vertsB[i])
            m.indices += listOf(vertsA[i], vertsB[j], vertsA[j], vertsA[i], vertsB[i], vertsB[j])
        }
    }
}
