package com.riba2534.crimsonloong.core

import com.riba2534.crimsonloong.BuildConfig
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

data class LegPose(
    val pos: Vec3,
    val quat: Quat,
    val scale: Float,
)

data class DragonPose(
    val headPos: Vec3,
    val headQuat: Quat,
    val headScale: Float,
    val mouthPos: Vec3,
    val jaw: Float,
    val roar: Float,
    val charge: Float,
    val breath: Float,
    val glow: Float,
    val lid: Float,
    val reach: Float,
    val vis: Float,
    val speed: Float,
    val legs: Array<LegPose>,
    val knotC: FloatArray, // nKnots * 3
    val knotN: FloatArray, // nKnots * 3
    val knotR: FloatArray, // nKnots
    val nKnots: Int,
    val bodyLen: Float,
    val scaleK: Float,
) {
    val isVisible: Boolean get() = vis > 0.005f


    /** Forward (+Z in head local space) direction in world coordinates. */
    fun headForward(): Vec3 = headQuat.rotate(Vec3.FORWARD).normalized(Vec3.FORWARD)

    /** Up (+Y in head local space) direction in world coordinates. */
    fun headUp(): Vec3 = headQuat.rotate(Vec3.UP).normalized(Vec3.UP)

    /**
     * Evaluate smooth Catmull-Rom spine across [nSegs + 1] rings from head (0) to tail (nSegs).
     * Writes unit-length tangent (tail-ward), normal (dorsal +Y), binormal (right +X), and radius.
     */
    fun evaluateSpine(
        nSegs: Int,
        outC: FloatArray,
        outT: FloatArray,
        outN: FloatArray,
        outB: FloatArray,
        outR: FloatArray,
    ) {
        val nk = nKnots
        val lastK = nk - 1
        // 1) Smooth spline positions + normals + radii
        for (i in 0..nSegs) {
            val uTotal = (i.toFloat() / nSegs.toFloat()) * lastK
            val k1 = min(lastK - 1, floor(uTotal).toInt().coerceAtLeast(0))
            val k0 = max(0, k1 - 1)
            val k2 = min(lastK, k1 + 1)
            val k3 = min(lastK, k1 + 2)
            val f = clamp(uTotal - k1, 0f, 1f)

            val i3 = i * 3
            val p0 = k0 * 3; val p1 = k1 * 3; val p2 = k2 * 3; val p3 = k3 * 3
            outC[i3] = catmullRom(knotC[p0], knotC[p1], knotC[p2], knotC[p3], f)
            outC[i3 + 1] = catmullRom(knotC[p0 + 1], knotC[p1 + 1], knotC[p2 + 1], knotC[p3 + 1], f)
            outC[i3 + 2] = catmullRom(knotC[p0 + 2], knotC[p1 + 2], knotC[p2 + 2], knotC[p3 + 2], f)

            // Linear interpolate dorsal normal (avoid Catmull overshoot on unit vectors)
            outN[i3] = lerp(knotN[p1], knotN[p2], f)
            outN[i3 + 1] = lerp(knotN[p1 + 1], knotN[p2 + 1], f)
            outN[i3 + 2] = lerp(knotN[p1 + 2], knotN[p2 + 2], f)
            outR[i] = max(0f, lerp(knotR[k1], knotR[k2], f))
        }

        // 2) Compute orthonormal frame (T tail-ward, N dorsal, B = T x N)
        for (i in 0..nSegs) {
            val i0 = max(0, i - 1) * 3
            val i1 = min(nSegs, i + 1) * 3
            var tx = outC[i1] - outC[i0]
            var ty = outC[i1 + 1] - outC[i0 + 1]
            var tz = outC[i1 + 2] - outC[i0 + 2]
            val tl = sqrt(tx * tx + ty * ty + tz * tz)
            if (tl > 1e-6f) {
                tx /= tl; ty /= tl; tz /= tl
            } else {
                tx = 0f; ty = 0f; tz = -1f
            }
            val i3 = i * 3
            outT[i3] = tx; outT[i3 + 1] = ty; outT[i3 + 2] = tz

            // Gram-Schmidt orthogonalize N against T
            var nx = outN[i3]; var ny = outN[i3 + 1]; var nz = outN[i3 + 2]
            val dot = nx * tx + ny * ty + nz * tz
            nx -= tx * dot; ny -= ty * dot; nz -= tz * dot
            var nl = sqrt(nx * nx + ny * ny + nz * nz)
            if (nl < 1e-5f) {
                nx = tz; ny = 0f; nz = -tx
                nl = sqrt(nx * nx + ny * ny + nz * nz)
                if (nl < 1e-5f) { nx = 0f; ny = 1f; nz = 0f; nl = 1f }
            }
            nx /= nl; ny /= nl; nz /= nl
            outN[i3] = nx; outN[i3 + 1] = ny; outN[i3 + 2] = nz

            // B = T x N
            outB[i3] = ty * nz - tz * ny
            outB[i3 + 1] = tz * nx - tx * nz
            outB[i3 + 2] = tx * ny - ty * nx
        }
    }
}

/**
 * Decodes our baked 15Hz exact full-body dragon animation binary (.canm)
 * and provides interpolated sampling with optional interactive roar boost.
 */
class DragonTrack private constructor(
    val nFrames: Int,
    val nKnots: Int,
    val fps: Float,
    val bodyLen: Float,
    val rMax: Float,
    val scaleK: Float,
    private val data: ByteBuffer,
    private val frameBytes: Int,
) {
    private val knotC = FloatArray(nKnots * 3)
    private val knotN = FloatArray(nKnots * 3)
    private val knotR = FloatArray(nKnots)

    fun sample(
        rawTime: Float,
        interactiveRoar: Float = 0f,
        overlay: DragonInteractionOverlay? = null,
    ): DragonPose {
        val base = basePose(rawTime)
        if (overlay == null && interactiveRoar <= 0f) return base
        return overlay(base, rawTime, interactiveRoar, overlay)
    }

    private var cachedTime = Float.NaN
    private lateinit var cachedPose: DragonPose
    var fullSamples = 0
        private set

    /** Knots are scratch data, valid until the next different film time. */
    private fun basePose(rawTime: Float): DragonPose {
        if (rawTime == cachedTime) return cachedPose
        if (BuildConfig.DEBUG) fullSamples++
        val dur = (nFrames - 1) / fps
        val t = clamp(rawTime, 0f, dur)
        val fIdx = t * fps
        val f0 = min(nFrames - 1, floor(fIdx).toInt().coerceAtLeast(0))
        val f1 = min(nFrames - 1, f0 + 1)
        val u = clamp(fIdx - f0, 0f, 1f)

        val off0 = 32 + f0 * frameBytes
        val off1 = 32 + f1 * frameBytes

        // Head
        val hp0 = readVec3(off0); val hp1 = readVec3(off1)
        val hq0 = readQuat(off0 + 12); val hq1 = readQuat(off1 + 12)
        val hs0 = data.getFloat(off0 + 28); val hs1 = data.getFloat(off1 + 28)
        val mp0 = readVec3(off0 + 32); val mp1 = readVec3(off1 + 32)

        // State (9 floats at +44)
        val jawBase = lerp(data.getFloat(off0 + 44), data.getFloat(off1 + 44), u)
        val roarBase = lerp(data.getFloat(off0 + 48), data.getFloat(off1 + 48), u)
        val chargeBase = lerp(data.getFloat(off0 + 52), data.getFloat(off1 + 52), u)
        val breathBase = lerp(data.getFloat(off0 + 56), data.getFloat(off1 + 56), u)
        val glowBase = lerp(data.getFloat(off0 + 60), data.getFloat(off1 + 60), u)
        val lidBase = lerp(data.getFloat(off0 + 64), data.getFloat(off1 + 64), u)
        val reachBase = lerp(data.getFloat(off0 + 68), data.getFloat(off1 + 68), u)
        val vis = lerp(data.getFloat(off0 + 72), data.getFloat(off1 + 72), u)
        val speed = lerp(data.getFloat(off0 + 76), data.getFloat(off1 + 76), u)

        // 4 Legs at +80 (each 32 bytes)
        val legs = Array(4) { li ->
            val lo0 = off0 + 80 + li * 32
            val lo1 = off1 + 80 + li * 32
            LegPose(
                pos = readVec3(lo0).lerpTo(readVec3(lo1), u),
                quat = readQuat(lo0 + 12).slerpTo(readQuat(lo1 + 12), u),
                scale = lerp(data.getFloat(lo0 + 28), data.getFloat(lo1 + 28), u),
            )
        }

        // Knots at +208 (each 16 bytes: 3*f32 pos, 3*i8 normal, 1*u8 radius)
        val ko0 = off0 + 208
        val ko1 = off1 + 208
        val inv127 = 1f / 127f
        val rScale = 5.5f / 255f
        for (ki in 0 until nKnots) {
            val p0 = ko0 + ki * 16
            val p1 = ko1 + ki * 16
            val k3 = ki * 3
            knotC[k3] = lerp(data.getFloat(p0), data.getFloat(p1), u)
            knotC[k3 + 1] = lerp(data.getFloat(p0 + 4), data.getFloat(p1 + 4), u)
            knotC[k3 + 2] = lerp(data.getFloat(p0 + 8), data.getFloat(p1 + 8), u)

            val nx = lerp(data.get(p0 + 12) * inv127, data.get(p1 + 12) * inv127, u)
            val ny = lerp(data.get(p0 + 13) * inv127, data.get(p1 + 13) * inv127, u)
            val nz = lerp(data.get(p0 + 14) * inv127, data.get(p1 + 14) * inv127, u)
            val nl = sqrt(nx * nx + ny * ny + nz * nz)
            if (nl > 1e-5f) {
                knotN[k3] = nx / nl; knotN[k3 + 1] = ny / nl; knotN[k3 + 2] = nz / nl
            } else {
                knotN[k3] = 0f; knotN[k3 + 1] = 1f; knotN[k3 + 2] = 0f
            }
            val r0 = (data.get(p0 + 15).toInt() and 0xFF) * rScale
            val r1 = (data.get(p1 + 15).toInt() and 0xFF) * rScale
            knotR[ki] = lerp(r0, r1, u)
        }

        // Avoid huge scale jump across visibility threshold
        val headScale = if (hs0 <= 0.001f || hs1 <= 0.001f) max(hs0, hs1) else lerp(hs0, hs1, u)

        return DragonPose(
            headPos = hp0.lerpTo(hp1, u),
            headQuat = hq0.slerpTo(hq1, u),
            headScale = headScale,
            mouthPos = mp0.lerpTo(mp1, u),
            jaw = jawBase,
            roar = roarBase,
            charge = chargeBase,
            breath = breathBase,
            glow = glowBase,
            lid = lidBase,
            reach = reachBase,
            vis = vis,
            speed = speed,
            legs = legs,
            knotC = knotC,
            knotN = knotN,
            knotR = knotR,
            nKnots = nKnots,
            bodyLen = bodyLen,
            scaleK = scaleK,
        ).also {
            cachedPose = it
            cachedTime = rawTime
        }
    }

    private fun overlay(
        base: DragonPose,
        rawTime: Float,
        interactiveRoar: Float,
        overlay: DragonInteractionOverlay?,
    ): DragonPose {
        val burst = clamp(max(interactiveRoar, overlay?.roarBurst ?: 0f), 0f, 1.35f)
        val burstNorm = clamp(burst, 0f, 1f)
        val preCharge = clamp(overlay?.roarCharge ?: 0f, 0f, 1f)
        val gazeLock = clamp(overlay?.gazeLockWeight ?: 0f, 0f, 1f)
        if (burst == 0f && preCharge == 0f && gazeLock == 0f &&
            (overlay?.gazeYawRad ?: 0f) == 0f && (overlay?.gazePitchRad ?: 0f) == 0f
        ) return base
        val tremorTime = overlay?.wallTimeSec ?: rawTime

        val jaw = clamp(max(base.jaw, max(0.92f * burstNorm, 0.36f * preCharge)), 0f, 1f)
        val roar = clamp(max(base.roar, burstNorm), 0f, 1f)
        val charge = clamp(max(base.charge, max(0.75f * burstNorm, 0.90f * preCharge)), 0f, 1f)
        val breath = clamp(max(base.breath, 0.95f * burst), 0f, 1.35f)
        val glow = clamp(max(base.glow, max(1.0f * burstNorm, 0.55f * preCharge)) + 0.28f * gazeLock, 0f, 1.35f)
        val lid = base.lid * (1f - max(burstNorm, 0.65f * gazeLock))

        // Additive head attitude: bounded pearl gaze + roar tilt-back & tremor, keeping mouthPos synced!
        val headPos = base.headPos
        val baseHeadQuat = base.headQuat
        val baseMouthPos = base.mouthPos

        val gazeYaw = clamp(overlay?.gazeYawRad ?: 0f, -DragonPearlState.MAX_GAZE_YAW_RAD, DragonPearlState.MAX_GAZE_YAW_RAD)
        val gazePitch = clamp(overlay?.gazePitchRad ?: 0f, -DragonPearlState.MAX_GAZE_PITCH_RAD, DragonPearlState.MAX_GAZE_PITCH_RAD)
        var localDeltaQ = Quat.IDENTITY
        if (kotlin.math.abs(gazeYaw) > 1e-4f || kotlin.math.abs(gazePitch) > 1e-4f) {
            localDeltaQ = Quat.fromYaw(gazeYaw) * Quat.fromAxisAngle(Vec3.RIGHT, gazePitch)
        }
        if (burst > 0.01f || preCharge > 0.05f) {
            val pitchBack = -0.24f * burstNorm - 0.07f * preCharge +
                (0.015f * burstNorm + 0.006f * preCharge) * sin(tremorTime * 49f)
            localDeltaQ = localDeltaQ * Quat.fromAxisAngle(Vec3.RIGHT, pitchBack)
        }

        val hq: Quat
        val mouthPos: Vec3
        if (localDeltaQ !== Quat.IDENTITY) {
            hq = baseHeadQuat * localDeltaQ
            // Rotate mouth offset from baseHeadQuat frame into adjusted hq frame so fire plume aligns with jaws!
            val localMouth = baseHeadQuat.conjugate().rotate(baseMouthPos - headPos)
            mouthPos = headPos + hq.rotate(localMouth)
        } else {
            hq = baseHeadQuat
            mouthPos = baseMouthPos
        }
        return base.copy(headQuat = hq, mouthPos = mouthPos, jaw = jaw, roar = roar,
            charge = charge, breath = breath, glow = glow, lid = lid)
    }

    private fun readVec3(off: Int): Vec3 =
        Vec3(data.getFloat(off), data.getFloat(off + 4), data.getFloat(off + 8))

    private fun readQuat(off: Int): Quat =
        Quat(data.getFloat(off), data.getFloat(off + 4), data.getFloat(off + 8), data.getFloat(off + 12)).normalized()

    companion object {
        fun parse(bytes: ByteArray): DragonTrack {
            require(bytes.size >= 32) { "CANM buffer too small: ${bytes.size}" }
            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            require(
                bb.get(0) == 'C'.code.toByte() &&
                    bb.get(1) == 'A'.code.toByte() &&
                    bb.get(2) == 'N'.code.toByte() &&
                    bb.get(3) == 'M'.code.toByte(),
            ) { "Invalid CANM magic" }
            val ver = bb.getInt(4)
            require(ver == 1) { "Unsupported CANM version: $ver" }
            val nFrames = bb.getInt(8)
            val nKnots = bb.getInt(12)
            val fps = bb.getFloat(16)
            val len = bb.getFloat(20)
            val rMax = bb.getFloat(24)
            val scaleK = bb.getFloat(28)
            val frameBytes = 208 + nKnots * 16
            require(bytes.size >= 32 + nFrames * frameBytes) {
                "CANM truncated: expected ${32 + nFrames * frameBytes}, got ${bytes.size}"
            }
            return DragonTrack(nFrames, nKnots, fps, len, rMax, scaleK, bb, frameBytes)
        }
    }
}

/**
 * Parses baked film camera / pearl curves and fixed world anchors from dragon_rails.json
 * without Android-specific org.json dependencies so JVM unit tests run directly.
 */
class FilmAnchors(
    val dt: Float,
    private val camPts: FloatArray,
    private val lookPts: FloatArray,
    private val pearlPts: FloatArray,
    val rift: Vec3,
    val clash1: Vec3,
    val boltHit: Vec3,
    val clash2: Vec3,
    val splash: Vec3,
    val exitR: Vec3,
    val exitW: Vec3,
) {
    private val count: Int = camPts.size / 3

    fun camAt(t: Float): Vec3 = sampleArr(camPts, t)
    fun lookAt(t: Float): Vec3 = sampleArr(lookPts, t)
    fun pearlAt(t: Float): Vec3 = sampleArr(pearlPts, t)

    private fun sampleArr(arr: FloatArray, rawT: Float): Vec3 {
        if (count <= 0) return Vec3.ZERO
        val f = clamp(rawT / dt, 0f, (count - 1).toFloat())
        val i0 = min(count - 1, floor(f).toInt().coerceAtLeast(0))
        val i1 = min(count - 1, i0 + 1)
        val u = f - i0
        val a = i0 * 3
        val b = i1 * 3
        return Vec3(
            lerp(arr[a], arr[b], u),
            lerp(arr[a + 1], arr[b + 1], u),
            lerp(arr[a + 2], arr[b + 2], u),
        )
    }

    companion object {
        private val NUM_REGEX = Regex("""-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?""")

        private fun extractArray(json: String, key: String): FloatArray {
            val idx = json.indexOf("\"$key\"")
            require(idx >= 0) { "Missing JSON key: $key" }
            val start = json.indexOf('[', idx)
            val end = json.indexOf(']', start)
            require(start >= 0 && end > start) { "Malformed JSON array for key: $key" }
            val matches = NUM_REGEX.findAll(json.substring(start + 1, end)).toList()
            val out = FloatArray(matches.size)
            for (i in matches.indices) out[i] = matches[i].value.toFloat()
            return out
        }

        private fun extractFloat(json: String, key: String, default: Float): Float {
            val idx = json.indexOf("\"$key\"")
            if (idx < 0) return default
            val colon = json.indexOf(':', idx)
            if (colon < 0) return default
            val m = NUM_REGEX.find(json, colon + 1) ?: return default
            return m.value.toFloat()
        }

        private fun extractVec3(json: String, key: String): Vec3 {
            val a = extractArray(json, key)
            require(a.size >= 3) { "Expected 3 numbers for $key" }
            return Vec3(a[0], a[1], a[2])
        }

        fun parseJson(json: String): FilmAnchors {
            val dt = extractFloat(json, "dt", 0.25f)
            return FilmAnchors(
                dt = dt,
                camPts = extractArray(json, "cam"),
                lookPts = extractArray(json, "look"),
                pearlPts = extractArray(json, "pearl"),
                rift = extractVec3(json, "rift"),
                clash1 = extractVec3(json, "clash1"),
                boltHit = extractVec3(json, "boltHit"),
                clash2 = extractVec3(json, "clash2"),
                splash = extractVec3(json, "splash"),
                exitR = extractVec3(json, "exitR"),
                exitW = extractVec3(json, "exitW"),
            )
        }
    }
}
