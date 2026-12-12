package com.riba2534.abyssalgarden.garden

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.floor

/**
 * 3D signed-distance field collision query & gradient push-out solver
 * matching Abyssal Garden's `Er()` / `Jo()` canyon & reef collision.
 *
 * Positive SDF values are inside solid rock/seabed; negative values are open water.
 */
class CollisionField(
    val dimX: Int,
    val dimY: Int,
    val dimZ: Int,
    private val voxels: ByteArray,
    val originX: Float = -192f,
    val originY: Float = -56f,
    val originZ: Float = -192f,
    val extentX: Float = 384f,
    val extentY: Float = 60f,
    val extentZ: Float = 384f,
    val metersScale: Float = 4f,
    private val obstacles: IntArray = intArrayOf(),
) {
    init {
        require(dimX >= 2 && dimY >= 2 && dimZ >= 2) { "Invalid SDF dims: $dimX x $dimY x $dimZ" }
        require(voxels.size >= dimX * dimY * dimZ) {
            "SDF buffer too small: ${voxels.size} < ${dimX * dimY * dimZ}"
        }
    }

    private fun voxelAt(ix: Int, iy: Int, iz: Int): Float {
        val x = ix.coerceIn(0, dimX - 1)
        val y = iy.coerceIn(0, dimY - 1)
        val z = iz.coerceIn(0, dimZ - 1)
        val raw = voxels[x + dimX * (y + dimY * z)].toInt() // signed byte [-128, 127]
        return (raw / 127f) * metersScale
    }

    /** Trilinearly interpolated SDF value in meters (> 0 means inside solid terrain). */
    fun sample(p: Vec3): Float = sample(p.x, p.y, p.z)

    fun sample(wx: Float, wy: Float, wz: Float): Float {
        if (!wx.isFinite() || !wy.isFinite() || !wz.isFinite()) return 0f
        val gx = clamp((wx - originX) / extentX * (dimX - 1), 0f, (dimX - 1.001f))
        val gy = clamp((wy - originY) / extentY * (dimY - 1), 0f, (dimY - 1.001f))
        val gz = clamp((wz - originZ) / extentZ * (dimZ - 1), 0f, (dimZ - 1.001f))
        val ix = floor(gx).toInt()
        val iy = floor(gy).toInt()
        val iz = floor(gz).toInt()
        val fx = gx - ix
        val fy = gy - iy
        val fz = gz - iz

        val c000 = voxelAt(ix, iy, iz)
        val c100 = voxelAt(ix + 1, iy, iz)
        val c010 = voxelAt(ix, iy + 1, iz)
        val c110 = voxelAt(ix + 1, iy + 1, iz)
        val c001 = voxelAt(ix, iy, iz + 1)
        val c101 = voxelAt(ix + 1, iy, iz + 1)
        val c011 = voxelAt(ix, iy + 1, iz + 1)
        val c111 = voxelAt(ix + 1, iy + 1, iz + 1)

        val x00 = c000 + (c100 - c000) * fx
        val x10 = c010 + (c110 - c010) * fx
        val x01 = c001 + (c101 - c001) * fx
        val x11 = c011 + (c111 - c011) * fx

        val y0 = x00 + (x10 - x00) * fy
        val y1 = x01 + (x11 - x01) * fy
        return y0 + (y1 - y0) * fz
    }

    /** Central-difference gradient pointing toward deeper solid rock (+SDF). */
    fun gradient(p: Vec3, eps: Float = 0.45f): Vec3 {
        val gx = sample(p.x + eps, p.y, p.z) - sample(p.x - eps, p.y, p.z)
        val gy = sample(p.x, p.y + eps, p.z) - sample(p.x, p.y - eps, p.z)
        val gz = sample(p.x, p.y, p.z + eps) - sample(p.x, p.y, p.z - eps)
        return Vec3(gx, gy, gz)
    }

    /**
     * Resolves a sphere of [radius] against the solid SDF, returning the pushed-out position
     * and slide-projected velocity. If inside a flat saturated solid region where gradient vanishes,
     * gently lifts upward toward open ocean water instead of locking in place.
     */
    fun resolveSphere(
        pos: Vec3,
        vel: Vec3,
        radius: Float = 0.55f,
        iterations: Int = 2,
        from: Vec3? = null,
    ): Pair<Vec3, Vec3> {
        var p = pos.safeOr(Vec3(10f, -41.9f, 7f))
        var v = vel.safeOr(Vec3.ZERO)
        var existing = 0f
        for (iter in 0 until iterations) {
            val overlap = sample(p) + radius
            if (overlap <= 0f) break
            // Do not push the user out of a pre-existing physical lean. Only
            // swimming into the surface contributes to the virtual correction.
            if (iter == 0 && from != null) existing = maxOf(0f, sample(from) + radius)
            val pen = overlap - existing
            if (pen <= 0f) break
            val g = gradient(p)
            val len = g.length()
            val n = if (len >= 0.05f && len.isFinite()) {
                g / len // points into solid
            } else {
                // Saturated rock interior fallback: downward solid normal -> push player upward (+Y)
                Vec3(0f, -1f, 0f)
            }
            val push = if (len >= 0.05f) pen else pen.coerceAtMost(0.65f)
            p = p - n * push
            val vn = v dot n
            if (vn > 0f) {
                v = v - n * vn
            }
        }
        return p to v
    }

    // 40 cm samples of actual wood, rock and coral surfaces. Search only
    // adjacent occupied columns. A voxel centre is padded by half a cell.
    fun obstacleClearance(p: Vec3, radius: Float = 0.55f): Float {
        if (obstacles.isEmpty()) return Float.POSITIVE_INFINITY
        val x = floor(p.x * 2.5f).toInt() + 512
        val y = floor(p.y * 2.5f).toInt() + 512
        val z = floor(p.z * 2.5f).toInt() + 512
        var best = Float.POSITIVE_INFINITY
        for (k in z-2..z+2) {
            val first = (k shl 20) + ((y-2) shl 10)
            val last = first + 5*1024
            var i = obstacles.binarySearch(first)
            if (i < 0) i = -i-1
            while (i < obstacles.size && obstacles[i] < last) {
                val key = obstacles[i++]
                val u = key and 1023
                if (kotlin.math.abs(u-x) > 2) continue
                val dx = (u-511.5f)*0.4f - p.x
                val dy = (((key shr 10) and 1023)-511.5f)*0.4f - p.y
                val dz = (k-511.5f)*0.4f - p.z
                best = minOf(best, dx*dx + dy*dy + dz*dz)
            }
        }
        return kotlin.math.sqrt(best) - 0.20f - radius
    }

    fun clearLine(from: Vec3, to: Vec3): Boolean {
        val delta = to - from
        val count = (delta.length() / 0.32f).toInt()
        for (i in 1 until count) {
            val p = from + delta * (i.toFloat() / count)
            if (sample(p) > 0f || obstacleClearance(p, 0.09f) < 0f) return false
        }
        return true
    }

    companion object {
        /** Parses `sdf_collision.bin` produced by `tools/gen_abyssal.cpp`. */
        fun fromBytes(bytes: ByteArray, obstacleBytes: ByteArray = byteArrayOf()): CollisionField {
            require(bytes.size >= 12) { "sdf_collision.bin too short: ${bytes.size}" }
            val bb = ByteBuffer.wrap(bytes, 0, 12).order(ByteOrder.LITTLE_ENDIAN)
            val cx = bb.int
            val cy = bb.int
            val cz = bb.int
            val payload = ByteArray(bytes.size - 12)
            System.arraycopy(bytes, 12, payload, 0, payload.size)
            val points = ByteBuffer.wrap(obstacleBytes).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer()
            val obstacles = IntArray(points.remaining())
            points.get(obstacles)
            return CollisionField(cx, cy, cz, payload, obstacles = obstacles)
        }

        /** Open-water fallback field (flat seabed at y = -48m) for unit tests or pre-load state. */
        fun openFloor(floorY: Float = -48f): CollisionField {
            val dx = 4; val dy = 16; val dz = 4
            val vox = ByteArray(dx * dy * dz)
            for (z in 0 until dz) {
                for (y in 0 until dy) {
                    val wy = -56f + y.toFloat() / (dy - 1) * 60f
                    val d = floorY - wy // positive below floorY
                    val b = clamp(d / 4f, -1f, 1f) * 127f
                    for (x in 0 until dx) {
                        vox[x + dx * (y + dy * z)] = b.toInt().toByte()
                    }
                }
            }
            return CollisionField(dx, dy, dz, vox)
        }
    }
}
