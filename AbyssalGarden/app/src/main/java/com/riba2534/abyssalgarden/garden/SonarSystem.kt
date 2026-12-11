package com.riba2534.abyssalgarden.garden

import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

enum class SonarEchoKind {
    JELLYFISH,
    MANTA,
    LEVIATHAN,
}

data class SonarEchoEvent(
    val sourceSide: ControllerSide,
    val kind: SonarEchoKind,
    val distanceMeters: Float,
    val pan: Float,
)

/**
 * Pure-Kotlin dual-slot bioluminescent sonar pulse simulation & ecosystem resonance tracker.
 *
 * - Anchors each wave origin in Abyssal Garden water space at the moment of launch.
 * - Advances up to 2 simultaneous waves (16.5 m/s over 3.8s -> ~62m coverage) with 0 GC.
 * - Detects physical wavefront arrival at the 23 real jellyfish hero clusters & 6 live manta rays
 *   to emit delayed harmonic echo responses and manta excitement impulses.
 */
class SonarSystem(
    worldMeta: WorldMeta = WorldMeta.DEFAULT,
) {
    class WaveSlot {
        var active: Boolean = false
        var origin: Vec3 = Vec3.ZERO
        var radius: Float = 0f
        var prevRadius: Float = 0f
        var ageSec: Float = 0f
        var strength: Float = 0f
        var bandWidth: Float = 2.6f
        var hue: Float = 0.0f // 0 = cyan-aqua, 0.5 = seafoam-emerald, 1.0 = orchid-violet
        var sourceSide: ControllerSide = ControllerSide.RIGHT
        var jellyEchoEmitted: Boolean = false
        var mantaEchoEmitted: Boolean = false
        var leviathanEchoEmitted: Boolean = false
        var mantaHitMask: Int = 0

        fun reset() {
            active = false
            origin = Vec3.ZERO
            radius = 0f
            prevRadius = 0f
            ageSec = 0f
            strength = 0f
            jellyEchoEmitted = false
            mantaEchoEmitted = false
            leviathanEchoEmitted = false
            mantaHitMask = 0
        }
    }

    val slots: Array<WaveSlot> = Array(MAX_WAVES) { WaveSlot() }
    val mantaExcitement: FloatArray = FloatArray(MantaOrbit.SPECS.size)
    var leviathanExcitement: Float = 0f
        private set

    private var leftCooldown = 0f
    private var rightCooldown = 0f
    // Keep displaced waves audible until their last possible arrival. With
    // 0.65s per hand and a 3.8s lifetime there are at most 12 in flight.
    private val tails = Array(10) { WaveSlot() }
    private val previousMantas = arrayOfNulls<Vec3>(MantaOrbit.SPECS.size)
    private var previousWhale: Vec3? = null
    private var previousBells = arrayOfNulls<Vec3>(38)
    private var landmarks = worldMeta
    private var nextReplaceSlot = 0
    private var jellyfishClusters: Array<Vec3> = buildJellyfishClusters(worldMeta)

    /** Read-only array of the 23 curated hero jellyfish landmark positions for proximity audio & sonar. */
    val jellyfishPositions: Array<Vec3> get() = jellyfishClusters

    fun configureWorldMeta(meta: WorldMeta) {
        landmarks = meta
        jellyfishClusters = buildJellyfishClusters(meta)
    }

    fun updateBells(time: Float) {
        for (i in jellyfishClusters.indices) {
            val center = landmarks.bells.getOrNull(i) ?: break
            val phase = landmarks.phases[i] * 6.2831853f
            val bob = 0.26f*cos(time*1.65f+phase) + 0.45f*sin(time*0.42f+phase*1.7f)
            jellyfishClusters[i] = center.copy(y = center.y + bob)
        }
    }

    fun reset() {
        for (s in slots) s.reset()
        for (s in tails) s.reset()
        previousWhale = null
        previousMantas.fill(null)
        previousBells.fill(null)
        mantaExcitement.fill(0f)
        leviathanExcitement = 0f
        leftCooldown = 0f
        rightCooldown = 0f
        nextReplaceSlot = 0
    }

    fun isReady(side: ControllerSide): Boolean =
        if (side == ControllerSide.LEFT) leftCooldown <= 0f else rightCooldown <= 0f

    val anyReady: Boolean get() = leftCooldown <= 0f || rightCooldown <= 0f

    /**
     * Attempts to launch a bioluminescent sonar wave anchored at [originGarden].
     * Returns true if launched, false if that hand is still on cooldown.
     */
    fun trigger(side: ControllerSide, originGarden: Vec3, inVioletZone: Boolean): Boolean {
        val cd = if (side == ControllerSide.LEFT) leftCooldown else rightCooldown
        if (cd > 0f) return false

        val safeOrigin = originGarden.safeOr(Vec3(10f, -41.9f, 7f))
        val slotIdx = pickSlot()
        if (slots[slotIdx].active) {
            val free = tails.indexOfFirst { !it.active }
            if (free < 0) return false
            val reusable = tails[free]
            tails[free] = slots[slotIdx]
            slots[slotIdx] = reusable
        }
        val slot = slots[slotIdx]
        slot.active = true
        slot.origin = safeOrigin
        slot.radius = INITIAL_RADIUS
        slot.prevRadius = INITIAL_RADIUS
        slot.ageSec = 0f
        slot.strength = 0.25f
        slot.bandWidth = 2.4f
        slot.hue = when {
            inVioletZone -> 0.85f
            side == ControllerSide.LEFT -> 0.08f
            else -> 0.42f
        }
        slot.sourceSide = side
        slot.jellyEchoEmitted = false
        slot.mantaEchoEmitted = false
        slot.leviathanEchoEmitted = false
        slot.mantaHitMask = 0

        if (side == ControllerSide.LEFT) {
            leftCooldown = PER_HAND_COOLDOWN_SEC
        } else {
            rightCooldown = PER_HAND_COOLDOWN_SEC
        }
        return true
    }

    /**
     * Advances waves and creature resonance by [dtSec], appending any newly arriving creature
     * echoes into [outEchoes] (zero allocation).
     */
    fun step(
        dtSec: Float,
        mantaPositions: Array<Vec3>,
        outEchoes: MutableList<SonarEchoEvent>,
        leviathanPosition: Vec3? = null,
        listener: Vec3? = null,
        right: Vec3 = Vec3.RIGHT,
        field: CollisionField? = null,
    ) {
        val dt = clamp(dtSec, 0.001f, 0.08f)
        outEchoes.clear()
        if (leftCooldown > 0f) leftCooldown = (leftCooldown - dt).coerceAtLeast(0f)
        if (rightCooldown > 0f) rightCooldown = (rightCooldown - dt).coerceAtLeast(0f)

        // Smooth decay on manta & Leviathan excitement
        val mantaDecay = exp(-dt / MANTA_EXCITE_TAU_SEC)
        for (i in mantaExcitement.indices) {
            mantaExcitement[i] *= mantaDecay
            if (mantaExcitement[i] < 0.002f) mantaExcitement[i] = 0f
        }
        leviathanExcitement *= exp(-dt / LEVIATHAN_EXCITE_TAU_SEC)
        if (leviathanExcitement < 0.002f) leviathanExcitement = 0f

        for (w in 0 until slots.size + tails.size) {
            val slot = if (w < slots.size) slots[w] else tails[w-slots.size]
            if (!slot.active) continue
            slot.prevRadius = slot.radius
            slot.ageSec += dt
            if (slot.ageSec >= WAVE_DURATION_SEC) {
                slot.reset()
                continue
            }
            slot.radius = INITIAL_RADIUS + slot.ageSec * WAVE_SPEED_MPS
            val normAge = clamp(slot.ageSec / WAVE_DURATION_SEC, 0f, 1f)
            val attack = smoothstep(0f, 0.06f, normAge)
            val tail = 1f - normAge
            slot.strength = attack * tail * tail
            slot.bandWidth = 2.2f + normAge * 2.8f

            // Check wavefront arrival at the living Abyssal Leviathan (cascading full-body bioluminescent response!)
            if (leviathanPosition != null && !slot.leviathanEchoEmitted) {
                val dist = (leviathanPosition - slot.origin).length()
                if (crossed(slot, previousWhale, leviathanPosition, dist, LEVIATHAN_ECHO_RANGE_M, field)) {
                    slot.leviathanEchoEmitted = true
                    leviathanExcitement = 1f
                    val pan = panOf(leviathanPosition, listener ?: slot.origin, right)
                    outEchoes.add(SonarEchoEvent(slot.sourceSide, SonarEchoKind.LEVIATHAN, dist, pan))
                }
            }

            // Check wavefront arrival at the 6 live manta rays (up to 1 manta echo per wave)
            val mCount = minOf(mantaPositions.size, mantaExcitement.size)
            for (i in 0 until mCount) {
                val bit = 1 shl i
                if ((slot.mantaHitMask and bit) != 0) continue
                val dist = (mantaPositions[i] - slot.origin).length()
                if (crossed(slot, previousMantas[i], mantaPositions[i], dist, MANTA_ECHO_RANGE_M, field)) {
                    slot.mantaHitMask = slot.mantaHitMask or bit
                    mantaExcitement[i] = 1f
                    if (!slot.mantaEchoEmitted) {
                        slot.mantaEchoEmitted = true
                        val pan = panOf(mantaPositions[i], listener ?: slot.origin, right)
                        outEchoes.add(SonarEchoEvent(slot.sourceSide, SonarEchoKind.MANTA, dist, pan))
                    }
                }
            }

            // Check wavefront arrival at nearby jellyfish clusters (up to 1 jellyfish echo per wave)
            if (!slot.jellyEchoEmitted) {
                for (i in jellyfishClusters.indices) {
                    val dist = (jellyfishClusters[i] - slot.origin).length()
                    if (crossed(slot, previousBells[i], jellyfishClusters[i], dist, JELLY_ECHO_RANGE_M, field)) {
                        slot.jellyEchoEmitted = true
                        val pan = panOf(jellyfishClusters[i], listener ?: slot.origin, right)
                        outEchoes.add(SonarEchoEvent(slot.sourceSide, SonarEchoKind.JELLYFISH, dist, pan))
                        break
                    }
                }
            }
        }
        previousWhale = leviathanPosition
        for (i in previousMantas.indices) previousMantas[i] = mantaPositions.getOrNull(i)
        for (i in jellyfishClusters.indices) previousBells[i] = jellyfishClusters[i]
    }

    private fun crossed(
        wave: WaveSlot, previous: Vec3?, target: Vec3, distance: Float,
        range: Float, field: CollisionField?,
    ): Boolean {
        if (distance > range || distance > wave.radius) return false
        if (wave.prevRadius > INITIAL_RADIUS && (previous?.minus(wave.origin)?.length() ?: distance) < wave.prevRadius) return false
        return field == null || field.clearLine(wave.origin, target)
    }

    private fun pickSlot(): Int {
        for (i in slots.indices) {
            if (!slots[i].active) return i
        }
        val idx = nextReplaceSlot % slots.size
        nextReplaceSlot++
        return idx
    }

    companion object {
        const val MAX_WAVES = 2
        const val INITIAL_RADIUS = 0.25f
        const val WAVE_SPEED_MPS = 16.5f
        const val WAVE_DURATION_SEC = 3.8f
        const val PER_HAND_COOLDOWN_SEC = 0.65f
        const val MANTA_EXCITE_TAU_SEC = 2.6f
        const val LEVIATHAN_EXCITE_TAU_SEC = 4.5f
        const val JELLY_ECHO_RANGE_M = 28f
        const val MANTA_ECHO_RANGE_M = 38f
        const val LEVIATHAN_ECHO_RANGE_M = 60f

        fun panOf(source: Vec3, listener: Vec3, right: Vec3): Float {
            val delta = source - listener
            return ((delta dot right) / delta.length().coerceAtLeast(0.1f)).coerceIn(-0.8f, 0.8f)
        }

        /** Exact 23 hero jellyfish landmark positions matching `tools/gen_abyssal.cpp`. */
        fun buildJellyfishClusters(meta: WorldMeta): Array<Vec3> {
            if (meta.bells.isNotEmpty()) return meta.bells.copyOf()
            val vps = Viewpoints.buildAll(meta)
            val list = ArrayList<Vec3>(23)
            fun addVpOffset(vpIdx: Int, fwd: Float, right: Float, upAboveVp: Float) {
                val vp = vps[vpIdx]
                val yaw = vp.yaw
                val fx = sin(yaw)
                val fz = -cos(yaw)
                val rx = cos(yaw)
                val rz = sin(yaw)
                list.add(
                    Vec3(
                        vp.position.x + fx * fwd + rx * right,
                        vp.position.y + upAboveVp,
                        vp.position.z + fz * fwd + rz * right,
                    ),
                )
            }
            // VP1 Whale Tail Sanctuary
            addVpOffset(0, 5.2f, 2.3f, 1.4f)
            addVpOffset(0, 9.5f, -4.6f, 3.6f)
            addVpOffset(0, 14.0f, 5.5f, 5.8f)
            // VP2 Shipwreck Canyon
            addVpOffset(1, 7.5f, -2.8f, 2.2f)
            addVpOffset(1, 13.0f, 4.2f, 5.5f)
            // VP3 Kelp Cathedral
            addVpOffset(2, 6.0f, 2.5f, 3.8f)
            addVpOffset(2, 11.5f, -3.5f, 8.2f)
            // VP4 Coral & Sponge Canyon
            addVpOffset(3, 4.8f, -1.9f, 1.5f)
            addVpOffset(3, 9.2f, 3.4f, 3.8f)
            addVpOffset(3, 15.0f, -2.5f, 6.2f)
            // VP5 Floating Stones
            addVpOffset(4, 6.5f, 2.6f, 2.8f)
            addVpOffset(4, 12.0f, -4.0f, 6.5f)
            // VP6 Violet Twilight Grotto
            addVpOffset(5, 4.6f, 1.8f, 1.6f)
            addVpOffset(5, 7.8f, -3.1f, 3.4f)
            addVpOffset(5, 11.5f, 2.8f, 5.5f)
            addVpOffset(5, 16.5f, -2.2f, 7.8f)
            // Curated hero close-up reef & scenic showcases
            list.add(Vec3(-56.2f, -38.8f, -9.4f))
            list.add(Vec3(-54.8f, -39.1f, -8.3f))
            list.add(Vec3(-58.4f, -38.1f, -7.8f))
            list.add(Vec3(53.5f, -33.2f, 24.0f))
            list.add(Vec3(56.8f, -30.5f, 17.5f))
            list.add(Vec3(-11.5f, -35.8f, -100.5f))
            list.add(Vec3(-7.5f, -33.2f, -104.2f))
            return list.toTypedArray()
        }
    }
}
