package com.riba2534.oilpaint3d.interaction

import com.riba2534.oilpaint3d.oil.Atmosphere
import com.riba2534.oilpaint3d.oil.OilColor
import com.riba2534.oilpaint3d.oil.Quat
import com.riba2534.oilpaint3d.oil.Rgb
import com.riba2534.oilpaint3d.oil.SceneId
import com.riba2534.oilpaint3d.oil.Vec3
import com.riba2534.oilpaint3d.oil.clamp
import com.riba2534.oilpaint3d.oil.clamp01
import com.riba2534.oilpaint3d.oil.damp
import com.riba2534.oilpaint3d.oil.lerp
import com.riba2534.oilpaint3d.oil.sanitizeFinite
import com.riba2534.oilpaint3d.oil.smoothstep
import com.riba2534.oilpaint3d.render.StrokeMeshBuilder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * Pure-Kotlin 6DoF oil-painting world magic simulation with fixed-capacity particle pools:
 * - Aurora: 3-wave overhead aurora curtain ripples + warm brass lantern halo + swirling star-snow motes
 * - Autumn wood: golden breeze vortex curling existing 750 falling leaves + 72-slot 3D impasto swirling
 *   autumn-leaf brushstrokes + 128-slot shared luminous FX pool (star-snow, sunbeam dust)
 */
class SceneMagicSimulation(
    val leafPoolCapacity: Int = DEFAULT_LEAF_CAPACITY,
    val glowPoolCapacity: Int = DEFAULT_GLOW_CAPACITY,
) {
    // Smoothed world-space right/left controller tip tracking (SDK 6.3.4 exposes pose only, not velocity)
    private var hasPrevRight = false
    private var prevRightTip = Vec3.ZERO
    var rightTipWorld: Vec3 = Vec3.ZERO
        private set
    var rightFwdWorld: Vec3 = Vec3.FORWARD
        private set
    var rightVelWorld: Vec3 = Vec3.ZERO
        private set
    var rightRotWorld: Quat = Quat.IDENTITY
        private set

    private var hasPrevLeft = false
    private var prevLeftTip = Vec3.ZERO
    var leftTipWorld: Vec3 = Vec3.ZERO
        private set
    var leftFwdWorld: Vec3 = Vec3.FORWARD
        private set
    var leftVelWorld: Vec3 = Vec3.ZERO
        private set

    // Aurora state
    val auroraRippleState = AuroraRippleState()
    var lanternBoost: Float = 0f
        private set
    private var snowSwirlCenter = Vec3.ZERO
    private var snowSwirlStrength = 0f
    private var auroraRippleCooldown = 0f
    private var rippleCursor = 0

    // Autumn state
    private var vortexCenter = Vec3.ZERO
    private var vortexDir = Vec3.FORWARD
    private var vortexStrength = 0f
    private var vortexSpin = 0f
    private var autumnBurstCooldown = 0f

    // Fixed-size SoA pool: 3D impasto swirling autumn-leaf strokes (rendered with shared.impastoFading)
    private val leafAlive = BooleanArray(leafPoolCapacity)
    private val lx = FloatArray(leafPoolCapacity)
    private val ly = FloatArray(leafPoolCapacity)
    private val lz = FloatArray(leafPoolCapacity)
    private val lvx = FloatArray(leafPoolCapacity)
    private val lvy = FloatArray(leafPoolCapacity)
    private val lvz = FloatArray(leafPoolCapacity)
    private val lPhase = FloatArray(leafPoolCapacity)
    private val lSize = FloatArray(leafPoolCapacity)
    private val lAge = FloatArray(leafPoolCapacity)
    private val lLife = FloatArray(leafPoolCapacity)
    private val lCell = IntArray(leafPoolCapacity)
    private val lCr = FloatArray(leafPoolCapacity)
    private val lCg = FloatArray(leafPoolCapacity)
    private val lCb = FloatArray(leafPoolCapacity)
    private var leafCursor = 0
    var activeLeafCount: Int = 0
        private set

    // Fixed-size SoA pool: shared additive luminous FX
    private val glowParticleCapacity = glowPoolCapacity
    private val glowAlive = BooleanArray(glowParticleCapacity)
    private val gx = FloatArray(glowParticleCapacity)
    private val gy = FloatArray(glowParticleCapacity)
    private val gz = FloatArray(glowParticleCapacity)
    private val gvx = FloatArray(glowParticleCapacity)
    private val gvy = FloatArray(glowParticleCapacity)
    private val gvz = FloatArray(glowParticleCapacity)
    private val gSize = FloatArray(glowParticleCapacity)
    private val gLen = FloatArray(glowParticleCapacity)
    private val gAge = FloatArray(glowParticleCapacity)
    private val gLife = FloatArray(glowParticleCapacity)
    private val gCell = IntArray(glowParticleCapacity)
    private val gCr = FloatArray(glowParticleCapacity)
    private val gCg = FloatArray(glowParticleCapacity)
    private val gCb = FloatArray(glowParticleCapacity)
    private var glowCursor = 0
    var activeGlowCount: Int = 0
        private set

    // 1st-person right-hand warm lantern bead rendered in a separate two-quad mesh when active in Aurora
    var showHandLanternBead = false
        private set
    private var handLanternPos = Vec3.ZERO
    private var handLanternIntensity = 0f

    private var simClock = 0f
    private var rngState = 0x5A17C3E9
    private var continuousFxAccum = 0f
    private var prevRightTriggerActive = false
    private var prevLeftTriggerActive = false

    val autumnVortexState: AutumnVortexState
        get() = AutumnVortexState(
            active = vortexStrength > 0.02f,
            center = vortexCenter,
            sweepDir = vortexDir,
            strength = vortexStrength,
            spinPhase = vortexSpin,
        )

    fun auroraSnowImpulse(fallbackLampPos: Vec3, isFirstPerson: Boolean, rightConnected: Boolean): AuroraSnowImpulse {
        val activeLamp = if (isFirstPerson && rightConnected && rightTipWorld.isFinite()) {
            rightTipWorld
        } else {
            fallbackLampPos
        }
        return AuroraSnowImpulse(
            swirlCenter = snowSwirlCenter,
            swirlStrength = snowSwirlStrength,
            lampPos = activeLamp,
            lampBoost = lanternBoost,
        )
    }

    val hasVisibleGlowFx: Boolean get() = activeGlowCount > 0
    val hasVisibleLeafFx: Boolean get() = activeLeafCount > 0

    fun resetForSceneSwitch() {
        for (w in auroraRippleState.waves) w.active = false
        auroraRippleState.glowPulse = 0f
        lanternBoost = 0f
        snowSwirlStrength = 0f
        vortexStrength = 0f
        showHandLanternBead = false
        handLanternIntensity = 0f
        for (i in 0 until leafPoolCapacity) leafAlive[i] = false
        for (i in 0 until glowParticleCapacity) glowAlive[i] = false
        activeLeafCount = 0
        activeGlowCount = 0
        hasPrevRight = false
        hasPrevLeft = false
        prevRightTriggerActive = false
        prevLeftTriggerActive = false
        auroraRippleCooldown = 0f
        autumnBurstCooldown = 0f
    }

    fun resetTrackingVelocity() {
        hasPrevRight = false
        hasPrevLeft = false
        rightVelWorld = Vec3.ZERO
        leftVelWorld = Vec3.ZERO
    }

    data class MagicTriggerFeedback(
        val auroraRippleFired: Boolean = false,
        val auroraAimY: Float = 0f,
        val autumnBurstFired: Boolean = false,
        val autumnSweepSpeed: Float = 0f,
        val continuousAuroraLantern: Boolean = false,
        val continuousAutumnBreeze: Boolean = false,
    )

    fun step(
        dtRaw: Float,
        scene: SceneId,
        eyePos: Vec3,
        anchor: Vec3,
        anchorYaw: Float,
        cameraYaw: Float,
        isFirstPerson: Boolean,
        leftPose: HandPoseSnapshot,
        rightPose: HandPoseSnapshot,
        leftTrigger: Float,
        rightTrigger: Float,
        leftGuarded: Boolean,
        rightGuarded: Boolean,
    ): MagicTriggerFeedback {
        val dt = clamp(sanitizeFinite(dtRaw), 0f, 0.05f)
        if (dt <= 0f) return MagicTriggerFeedback()
        simClock += dt
        if (auroraRippleCooldown > 0f) auroraRippleCooldown = (auroraRippleCooldown - dt).coerceAtLeast(0f)
        if (autumnBurstCooldown > 0f) autumnBurstCooldown = (autumnBurstCooldown - dt).coerceAtLeast(0f)

        // Exact Stage -> World transform matching Locomotion.worldRootTransform
        val invWorldRot = Quat.fromYaw(cameraYaw - anchorYaw)

        if (rightPose.connected && rightPose.position.isFinite() && rightPose.rotation.isFinite()) {
            val posW = eyePos + invWorldRot.rotate(rightPose.position - anchor)
            val rotW = (invWorldRot * rightPose.rotation.normalized()).normalized()
            val fwdW = rotW.rotate(Vec3.FORWARD).normalized()
            val tipW = posW + fwdW * TIP_OFFSET_M
            val trackingTip = rightPose.position + rightPose.rotation.rotate(Vec3.FORWARD) * TIP_OFFSET_M
            if (hasPrevRight) {
                val delta = invWorldRot.rotate(trackingTip - prevRightTip)
                val dist = delta.length()
                if (dist < MAX_TRACKING_JUMP_M) {
                    val instVel = delta / dt
                    rightVelWorld = rightVelWorld.lerpTo(instVel, clamp01(dt * 18f))
                } else {
                    rightVelWorld = Vec3.ZERO
                }
            } else {
                rightVelWorld = Vec3.ZERO
                hasPrevRight = true
            }
            prevRightTip = trackingTip
            rightTipWorld = tipW
            rightFwdWorld = fwdW
            rightRotWorld = rotW
        } else {
            hasPrevRight = false
            rightVelWorld = Vec3.ZERO
        }

        if (leftPose.connected && leftPose.position.isFinite() && leftPose.rotation.isFinite()) {
            val posW = eyePos + invWorldRot.rotate(leftPose.position - anchor)
            val rotW = (invWorldRot * leftPose.rotation.normalized()).normalized()
            val fwdW = rotW.rotate(Vec3.FORWARD).normalized()
            val tipW = posW + fwdW * TIP_OFFSET_M
            val trackingTip = leftPose.position + leftPose.rotation.rotate(Vec3.FORWARD) * TIP_OFFSET_M
            if (hasPrevLeft) {
                val delta = invWorldRot.rotate(trackingTip - prevLeftTip)
                val dist = delta.length()
                if (dist < MAX_TRACKING_JUMP_M) {
                    val instVel = delta / dt
                    leftVelWorld = leftVelWorld.lerpTo(instVel, clamp01(dt * 18f))
                } else {
                    leftVelWorld = Vec3.ZERO
                }
            } else {
                leftVelWorld = Vec3.ZERO
                hasPrevLeft = true
            }
            prevLeftTip = trackingTip
            leftTipWorld = tipW
            leftFwdWorld = fwdW
        } else {
            hasPrevLeft = false
            leftVelWorld = Vec3.ZERO
        }

        val rTrig = if (!hasPrevRight || rightGuarded) 0f else clamp(sanitizeFinite(rightTrigger), 0f, 1f)
        val lTrig = if (!hasPrevLeft || leftGuarded) 0f else clamp(sanitizeFinite(leftTrigger), 0f, 1f)
        val rActive = rTrig >= MAGIC_TRIGGER_THRESHOLD
        val lActive = lTrig >= MAGIC_TRIGGER_THRESHOLD
        val rEdge = rActive && !prevRightTriggerActive
        val lEdge = lActive && !prevLeftTriggerActive
        prevRightTriggerActive = rActive
        prevLeftTriggerActive = lActive

        val rSpeed = rightVelWorld.length()
        val lSpeed = leftVelWorld.length()
        val activeTip = when {
            rActive && rightPose.connected -> rightTipWorld
            lActive && leftPose.connected -> leftTipWorld
            rightPose.connected -> rightTipWorld
            leftPose.connected -> leftTipWorld
            else -> eyePos + Quat.fromYaw(cameraYaw).rotate(Vec3.FORWARD) * 1.1f + Vec3(0f, -0.25f, 0f)
        }
        val activeFwd = when {
            rActive && rightPose.connected -> rightFwdWorld
            lActive && leftPose.connected -> leftFwdWorld
            rightPose.connected -> rightFwdWorld
            else -> Quat.fromYaw(cameraYaw).rotate(Vec3.FORWARD)
        }
        val activeVel = if (rActive) rightVelWorld else if (lActive) leftVelWorld else rightVelWorld
        val activeSpeed = if (rActive) rSpeed else if (lActive) lSpeed else rSpeed

        var auroraRippleFired = false
        var autumnBurstFired = false
        var continuousAuroraLantern = false
        var continuousAutumnBreeze = false

        if (scene == SceneId.AURORA) {
            val targetBoost = when {
                rActive || lActive -> clamp01(0.45f + 0.55f * maxOf(rTrig, lTrig))
                else -> 0f
            }
            lanternBoost = damp(lanternBoost, targetBoost, if (targetBoost > lanternBoost) 8.5f else 2.2f, dt)

            // Upward flourish even without trigger OR trigger pull/sweep fires an aurora curtain wave!
            val upwardFlourish = rightPose.connected && !rightGuarded &&
                rightVelWorld.y > 0.72f && rSpeed > 1.05f
            val sweepWhileHolding = (rActive || lActive) && activeSpeed > 0.85f
            if ((rEdge || lEdge || upwardFlourish || sweepWhileHolding) && auroraRippleCooldown <= 0f) {
                spawnAuroraRipple(activeFwd, clamp01(0.65f + activeSpeed * 0.25f))
                snowSwirlCenter = activeTip
                snowSwirlStrength = clamp01(snowSwirlStrength + 0.85f)
                spawnAuroraSparkleBurst(activeTip, activeVel, count = if (rEdge || lEdge) 22 else 14)
                auroraRippleCooldown = 0.55f
                auroraRippleFired = true
            }

            if (rActive || lActive) {
                snowSwirlCenter = snowSwirlCenter.lerpTo(activeTip, clamp01(dt * 10f))
                snowSwirlStrength = damp(snowSwirlStrength, 0.75f, 6f, dt)
                continuousAuroraLantern = true
                continuousFxAccum += dt
                if (continuousFxAccum >= 0.08f) {
                    continuousFxAccum = 0f
                    spawnAuroraSparkleBurst(activeTip, activeVel, count = 3)
                }
            } else {
                snowSwirlStrength = damp(snowSwirlStrength, 0f, 1.8f, dt)
            }

            // Show warm glowing brass lantern halo at right hand tip when walking in 1st-person Aurora!
            showHandLanternBead = isFirstPerson && rightPose.connected && !rightGuarded
            handLanternPos = rightTipWorld
            handLanternIntensity = if (isFirstPerson && rightPose.connected) 0.42f + 0.68f * lanternBoost else 0f

            // Advance overhead curtain traveling waves
            var maxWavePulse = 0f
            for (w in auroraRippleState.waves) {
                if (!w.active) continue
                w.age += dt
                if (w.age >= w.maxAge) {
                    w.active = false
                    continue
                }
                w.radius += w.speed * dt
                val env = (1f - w.age / w.maxAge)
                maxWavePulse = maxOf(maxWavePulse, w.strength * env)
            }
            auroraRippleState.glowPulse = damp(auroraRippleState.glowPulse, maxWavePulse, 6f, dt)
        } else {
            // AUTUMN WOOD: golden breeze vortex + swirling 3D impasto autumn leaves + shimmering sunbeam dust
            showHandLanternBead = false
            lanternBoost = 0f
            auroraRippleState.glowPulse = 0f

            val breezeFlourish = rightPose.connected && !rightGuarded && rSpeed > 1.15f
            val sweepWhileHolding = (rActive || lActive) && activeSpeed > 0.75f
            val vortexTarget = activeTip + activeFwd * 1.4f + activeVel * 0.35f

            if ((rEdge || lEdge || breezeFlourish || sweepWhileHolding) && autumnBurstCooldown <= 0f) {
                vortexCenter = vortexTarget
                vortexDir = if (activeSpeed > 0.2f) activeVel.normalized() else activeFwd
                vortexStrength = clamp01(vortexStrength + 0.90f)
                spawnAutumnLeafBurst(activeTip, activeVel, count = if (rEdge || lEdge) 16 else 10)
                spawnAutumnSunDustBurst(activeTip, activeVel, count = if (rEdge || lEdge) 22 else 14)
                autumnBurstCooldown = 0.50f
                autumnBurstFired = true
            }

            if (rActive || lActive) {
                vortexCenter = vortexCenter.lerpTo(vortexTarget, clamp01(dt * 8f))
                if (activeSpeed > 0.2f) vortexDir = vortexDir.lerpTo(activeVel.normalized(), clamp01(dt * 8f)).normalized()
                vortexStrength = damp(vortexStrength, 0.88f, 6.5f, dt)
                continuousAutumnBreeze = true
                continuousFxAccum += dt
                if (continuousFxAccum >= 0.085f) {
                    continuousFxAccum = 0f
                    spawnAutumnLeafBurst(activeTip, activeVel, count = 2)
                    spawnAutumnSunDustBurst(activeTip, activeVel, count = 3)
                }
            } else {
                vortexStrength = damp(vortexStrength, 0f, 1.35f, dt)
            }
            vortexSpin += dt * (2.2f + 2.8f * vortexStrength)
        }

        stepLeafPool(dt)
        stepGlowPool(dt)

        return MagicTriggerFeedback(
            auroraRippleFired = auroraRippleFired,
            auroraAimY = activeFwd.y,
            autumnBurstFired = autumnBurstFired,
            autumnSweepSpeed = activeSpeed,
            continuousAuroraLantern = continuousAuroraLantern,
            continuousAutumnBreeze = continuousAutumnBreeze,
        )
    }

    private fun spawnAuroraRipple(aimFwd: Vec3, strength: Float) {
        val az = atan2(aimFwd.x, -aimFwd.z)
        val uCenter = clamp(az / 1.35f, -0.82f, 0.82f)
        val w = auroraRippleState.waves[rippleCursor % auroraRippleState.waves.size]
        rippleCursor++
        w.active = true
        w.uCenter = uCenter
        w.radius = 0.02f
        w.speed = 0.54f
        w.strength = clamp(strength, 0.45f, 1.25f)
        w.age = 0f
        w.maxAge = 2.8f
    }

    private fun spawnAuroraSparkleBurst(origin: Vec3, handVel: Vec3, count: Int) {
        for (k in 0 until count) {
            val slot = glowCursor
            glowCursor = (glowCursor + 1) % glowParticleCapacity
            val wasAlive = glowAlive[slot]
            glowAlive[slot] = true
            val ang = nextFloat() * (2f * PI.toFloat())
            val rad = 0.06f + nextFloat() * 0.34f
            gx[slot] = origin.x + cos(ang) * rad
            gy[slot] = origin.y + (nextFloat() - 0.35f) * 0.25f
            gz[slot] = origin.z + sin(ang) * rad
            gvx[slot] = cos(ang) * (0.22f + nextFloat() * 0.45f) + handVel.x * 0.28f
            gvy[slot] = 0.28f + nextFloat() * 0.65f + maxOf(0f, handVel.y * 0.25f)
            gvz[slot] = sin(ang) * (0.22f + nextFloat() * 0.45f) + handVel.z * 0.28f
            val isWarm = nextFloat() < 0.42f
            val base = if (isWarm) Rgb(1.00f, 0.80f, 0.42f) else Rgb(0.32f, 0.98f, 0.74f).mix(Rgb(0.58f, 0.56f, 1.0f), nextFloat())
            gCr[slot] = OilColor.srgbToLinear(base.r) * 1.35f
            gCg[slot] = OilColor.srgbToLinear(base.g) * 1.35f
            gCb[slot] = OilColor.srgbToLinear(base.b) * 1.35f
            gSize[slot] = 0.055f + nextFloat() * 0.11f
            gLen[slot] = gSize[slot] * (if (isWarm) 1.15f else 1.85f)
            gAge[slot] = 0f
            gLife[slot] = 1.35f + nextFloat() * 1.15f
            gCell[slot] = 4 + (slot % 4)
            if (!wasAlive) activeGlowCount++
        }
    }

    private fun spawnAutumnLeafBurst(origin: Vec3, handVel: Vec3, count: Int) {
        for (k in 0 until count) {
            val slot = leafCursor
            leafCursor = (leafCursor + 1) % leafPoolCapacity
            val wasAlive = leafAlive[slot]
            leafAlive[slot] = true
            val ang = nextFloat() * (2f * PI.toFloat())
            val rad = 0.12f + nextFloat() * 0.55f
            lx[slot] = origin.x + cos(ang) * rad
            ly[slot] = origin.y + (nextFloat() - 0.45f) * 0.35f
            lz[slot] = origin.z + sin(ang) * rad
            lvx[slot] = cos(ang + 1.2f) * (0.45f + nextFloat() * 0.75f) + handVel.x * 0.35f
            lvy[slot] = 0.18f + nextFloat() * 0.52f + handVel.y * 0.20f
            lvz[slot] = sin(ang + 1.2f) * (0.45f + nextFloat() * 0.75f) + handVel.z * 0.35f
            lPhase[slot] = nextFloat() * 20f
            lSize[slot] = 0.095f + nextFloat() * 0.085f
            lAge[slot] = 0f
            lLife[slot] = 2.0f + nextFloat() * 1.2f
            lCell[slot] = LEAF_CELLS[slot % LEAF_CELLS.size]
            val p = nextFloat()
            val srgb = when {
                p < 0.42f -> Rgb(1.00f, 0.80f, 0.20f)
                p < 0.74f -> Rgb(0.98f, 0.50f, 0.11f)
                else -> Rgb(0.90f, 0.22f, 0.09f)
            }
            lCr[slot] = OilColor.srgbToLinear(srgb.r) * 1.18f
            lCg[slot] = OilColor.srgbToLinear(srgb.g) * 1.18f
            lCb[slot] = OilColor.srgbToLinear(srgb.b) * 1.18f
            if (!wasAlive) activeLeafCount++
        }
    }

    private fun spawnAutumnSunDustBurst(origin: Vec3, handVel: Vec3, count: Int) {
        val sun = Atmosphere.AUTUMN.sunDir
        for (k in 0 until count) {
            val slot = glowCursor
            glowCursor = (glowCursor + 1) % glowParticleCapacity
            val wasAlive = glowAlive[slot]
            glowAlive[slot] = true
            val ang = nextFloat() * (2f * PI.toFloat())
            val rad = 0.10f + nextFloat() * 0.75f
            gx[slot] = origin.x + cos(ang) * rad
            gy[slot] = origin.y + (nextFloat() - 0.3f) * 0.55f
            gz[slot] = origin.z + sin(ang) * rad
            gvx[slot] = sun.x * 0.18f + cos(ang + 1.3f) * 0.38f + handVel.x * 0.25f
            gvy[slot] = 0.16f + nextFloat() * 0.32f
            gvz[slot] = sun.z * 0.18f + sin(ang + 1.3f) * 0.38f + handVel.z * 0.25f
            val base = Rgb(1.00f, 0.86f, 0.42f).mix(Rgb(1.00f, 0.68f, 0.24f), nextFloat())
            gCr[slot] = OilColor.srgbToLinear(base.r) * 1.15f
            gCg[slot] = OilColor.srgbToLinear(base.g) * 1.15f
            gCb[slot] = OilColor.srgbToLinear(base.b) * 1.15f
            val isRibbon = k % 5 == 0
            gSize[slot] = if (isRibbon) 0.06f else (0.04f + nextFloat() * 0.075f)
            gLen[slot] = if (isRibbon) 0.34f + nextFloat() * 0.22f else gSize[slot] * 1.1f
            gAge[slot] = 0f
            gLife[slot] = 1.4f + nextFloat() * 1.2f
            gCell[slot] = if (isRibbon) (slot % 4) else (4 + (slot % 4))
            if (!wasAlive) activeGlowCount++
        }
    }

    private fun stepLeafPool(dt: Float) {
        if (activeLeafCount == 0) return
        var live = 0
        val drag = clamp01(1f - 1.15f * dt)
        for (i in 0 until leafPoolCapacity) {
            if (!leafAlive[i]) continue
            val na = lAge[i] + dt
            if (na >= lLife[i]) {
                leafAlive[i] = false
                continue
            }
            lAge[i] = na
            // Helical swirl around vortex center
            val dx = lx[i] - vortexCenter.x
            val dz = lz[i] - vortexCenter.z
            val swirl = 0.85f * vortexStrength
            lvx[i] = (lvx[i] + (-dz * swirl * 0.35f + Atmosphere.AUTUMN.wind.x * 0.25f) * dt) * drag
            lvz[i] = (lvz[i] + (dx * swirl * 0.35f + Atmosphere.AUTUMN.wind.y * 0.25f) * dt) * drag
            lvy[i] = (lvy[i] + (0.45f * swirl - 0.38f) * dt) * drag
            lx[i] += lvx[i] * dt
            ly[i] += lvy[i] * dt
            lz[i] += lvz[i] * dt
            live++
        }
        activeLeafCount = live
    }

    private fun stepGlowPool(dt: Float) {
        if (activeGlowCount == 0) return
        var live = 0
        val drag = clamp01(1f - 1.4f * dt)
        for (i in 0 until glowParticleCapacity) {
            if (!glowAlive[i]) continue
            val na = gAge[i] + dt
            if (na >= gLife[i]) {
                glowAlive[i] = false
                continue
            }
            gAge[i] = na
            gvx[i] *= drag
            gvy[i] *= drag
            gvz[i] *= drag
            gx[i] += gvx[i] * dt
            gy[i] += gvy[i] * dt
            gz[i] += gvz[i] * dt
            live++
        }
        activeGlowCount = live
    }

    fun writeLeavesToMesh(builder: StrokeMeshBuilder, eyePos: Vec3, initial: Boolean = false) {
        builder.clearForRewrite()
        if (initial) builder.expandBounds(0f, 180f, 0f, 520f, 260f, 520f)
        val safeEye = eyePos.sanitized()
        for (i in 0 until leafPoolCapacity) {
            if (!leafAlive[i]) {
                builder.addDab(Vec3.ZERO, Vec3.UP, Vec3.RIGHT, Vec3.FORWARD, 0f, 0f, 4, ZERO_RGB, ZERO_RGB, alpha = 0f, alreadyLinear = true)
                continue
            }
            val u = clamp01(lAge[i] / lLife[i])
            val alpha = smoothstep(0f, 0.08f, u) * (1f - smoothstep(0.55f, 1.0f, u)).let { it * it }
            val scale = lerp(1.0f, 0.72f, u)
            val ph = lPhase[i] + lAge[i] * 4.2f
            val pos = Vec3(lx[i], ly[i], lz[i])
            val along = Vec3(sin(ph), cos(ph * 0.75f), cos(ph)).normalized()
            val toEye = (safeEye - pos).normalized()
            val across = (along cross toEye).let { if (it.lengthSq() < 1e-4f) Vec3.RIGHT else it.normalized() }
            val c1 = Rgb(lCr[i], lCg[i], lCb[i])
            val c2 = Rgb(lCr[i] * 1.18f, lCg[i] * 1.18f, lCb[i] * 1.12f)
            builder.addDab(
                center = pos,
                along = along,
                across = across,
                normal = toEye,
                width = lSize[i] * scale,
                length = lSize[i] * 1.65f * scale,
                cell = lCell[i],
                c1 = c1,
                c2 = c2,
                alpha = alpha,
                alreadyLinear = true,
            )
        }
    }

    fun writeGlowToMesh(builder: StrokeMeshBuilder, eyePos: Vec3, initial: Boolean = false) {
        builder.clearForRewrite()
        if (initial) builder.expandBounds(0f, 180f, 0f, 520f, 260f, 520f)
        val safeEye = eyePos.sanitized()
        for (i in 0 until glowParticleCapacity) {
            if (!glowAlive[i]) {
                builder.addDab(Vec3.ZERO, Vec3.UP, Vec3.RIGHT, Vec3.FORWARD, 0f, 0f, 4, ZERO_RGB, ZERO_RGB, alpha = 1f, alreadyLinear = true)
                continue
            }
            val u = clamp01(gAge[i] / gLife[i])
            val fade = smoothstep(0f, 0.12f, u) * (1f - smoothstep(0.45f, 1.0f, u)).let { it * it }
            val pos = Vec3(gx[i], gy[i], gz[i])
            val vel = Vec3(gvx[i], gvy[i], gvz[i])
            val along = if (vel.lengthSq() > 0.02f) vel.normalized() else Vec3.UP
            val toEye = (safeEye - pos).normalized()
            val across = (along cross toEye).let { if (it.lengthSq() < 1e-4f) Vec3.RIGHT else it.normalized() }
            val c1 = Rgb(gCr[i] * fade, gCg[i] * fade, gCb[i] * fade)
            val c2 = Rgb(gCr[i] * fade * 0.88f, gCg[i] * fade * 0.94f, gCb[i] * fade * 1.05f)
            builder.addDab(
                center = pos,
                along = along,
                across = across,
                normal = toEye,
                width = gSize[i],
                length = gLen[i],
                cell = gCell[i],
                c1 = c1,
                c2 = c2,
                alpha = 1f,
                alreadyLinear = true,
            )
        }

    }

    fun writeLantern(builder: StrokeMeshBuilder, eyePos: Vec3, initial: Boolean = false) {
        builder.clearForRewrite()
        if (initial) builder.expandBounds(0f, 180f, 0f, 520f, 260f, 520f)
        val safeEye = eyePos.sanitized()
        // 2 lantern halo quads at right controller tip in 1st-person Aurora mode
        for (layer in 0 until 2) {
            if (!showHandLanternBead || !handLanternPos.isFinite()) {
                builder.addDab(Vec3.ZERO, Vec3.UP, Vec3.RIGHT, Vec3.FORWARD, 0f, 0f, 5, ZERO_RGB, ZERO_RGB, alpha = 1f, alreadyLinear = true)
            } else {
                val pulse = 1f + 0.08f * sin(simClock * 4.5f + layer * 1.7f)
                val toEye = (safeEye - handLanternPos).normalized()
                val across = (Vec3.UP cross toEye).let { if (it.lengthSq() < 1e-4f) Vec3.RIGHT else it.normalized() }
                val along = (toEye cross across).normalized()
                val sz = (if (layer == 0) 0.11f else 0.42f) * (0.85f + 0.35f * lanternBoost) * pulse
                val gain = handLanternIntensity * (if (layer == 0) 0.85f else 0.34f)
                val warm = Rgb(0.95f * gain, 0.52f * gain, 0.14f * gain)
                builder.addDab(
                    center = handLanternPos,
                    along = along,
                    across = across,
                    normal = toEye,
                    width = sz,
                    length = sz,
                    cell = 5 + layer,
                    c1 = warm,
                    c2 = warm * 0.9f,
                    alpha = 1f,
                    alreadyLinear = true,
                )
            }
        }
    }

    private fun nextFloat(): Float {
        var x = rngState
        x = x xor (x shl 13)
        x = x xor (x ushr 17)
        x = x xor (x shl 5)
        rngState = x
        return ((x ushr 8) and 0xFFFFFF) / 16777216f
    }

    companion object {
        const val DEFAULT_LEAF_CAPACITY = 72
        const val DEFAULT_GLOW_CAPACITY = 128
        const val TIP_OFFSET_M = 0.22f
        const val MAGIC_TRIGGER_THRESHOLD = 0.26f
        private const val MAX_TRACKING_JUMP_M = 0.65f
        private val LEAF_CELLS = intArrayOf(4, 5, 3, 7)
        private val ZERO_RGB = Rgb(0f, 0f, 0f)
    }
}
