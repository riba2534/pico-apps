package com.riba2534.stardrift.game

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import kotlin.math.abs

/** Only real race laps can reach persistent storage. Distances are unwrapped within the lap. */
data class GhostPoint(val seconds: Float, val s: Float, val d: Float, val yaw: Float)

class LapRecord(val seconds: Float, val sectors: List<Float>, val path: List<GhostPoint>) {
    fun at(time: Float): GhostPoint? {
        if (time < 0f || time > seconds) return null
        var lo = 0
        var hi = path.lastIndex
        while (hi - lo > 1) {
            val mid = (lo + hi) ushr 1
            if (path[mid].seconds <= time) lo = mid else hi = mid
        }
        val a = path[lo]
        val b = path[hi]
        val f = ((time - a.seconds) / (b.seconds - a.seconds)).coerceIn(0f, 1f)
        return GhostPoint(time, a.s + (b.s - a.s) * f, a.d + (b.d - a.d) * f,
            a.yaw + wrapAngle(b.yaw - a.yaw) * f)
    }

    fun encode(): ByteArray = ByteArrayOutputStream().also { bytes ->
        DataOutputStream(bytes).use { out ->
            out.writeUTF(Track.ROUTE)
            out.writeFloat(seconds)
            sectors.forEach(out::writeFloat)
            out.writeInt(path.size)
            for (p in path) {
                out.writeFloat(p.seconds)
                out.writeFloat(p.s)
                out.writeFloat(p.d)
                out.writeFloat(p.yaw)
            }
        }
    }.toByteArray()

    companion object {
        const val MAX_POINTS = 18000
        fun decode(bytes: ByteArray, track: Track): LapRecord? = runCatching {
            DataInputStream(ByteArrayInputStream(bytes)).use { input ->
                require(input.readUTF() == Track.ROUTE)
                val time = input.readFloat()
                val sectors = List(3) { input.readFloat() }
                require(time > 0f && sectors.all { it > 0f } && abs(sectors.sum() - time) < 0.01f)
                val count = input.readInt()
                require(count in 2..MAX_POINTS)
                var previous = -1f
                val points = List(count) {
                    val p = GhostPoint(input.readFloat(), input.readFloat(), input.readFloat(), input.readFloat())
                    require(p.seconds > previous && p.seconds in 0f..time && abs(p.d) < track.halfWidth &&
                        p.s.isFinite() && abs(p.yaw) < 4f)
                    previous = p.seconds
                    p
                }
                require(points.first().seconds == 0f && points.last().seconds == time && input.available() == 0)
                LapRecord(time, sectors, points)
            }
        }.getOrNull()
    }
}
