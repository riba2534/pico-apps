package com.riba2534.abyssalgarden.render

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Quat as SQuat
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.core.math.Vector4
import com.riba2534.abyssalgarden.garden.AppMode
import com.riba2534.abyssalgarden.garden.DetailTier
import com.riba2534.abyssalgarden.garden.HandTracker
import com.riba2534.abyssalgarden.garden.LeviathanOrbit
import com.riba2534.abyssalgarden.garden.MantaOrbit
import com.riba2534.abyssalgarden.garden.SonarSystem
import com.riba2534.abyssalgarden.garden.SteerMode
import com.riba2534.abyssalgarden.garden.TorchMode
import com.riba2534.abyssalgarden.garden.Vec3
import com.riba2534.abyssalgarden.garden.WorldStageTransform
import com.riba2534.abyssalgarden.garden.clamp
import com.riba2534.abyssalgarden.garden.violetZoneFactor

/**
 * Per-frame synchronization of Stage/Garden transforms, 6 manta ray orbits, dual-hand
 * bioluminescent wisps/torch under `rigRoot`, pooled sonar ripple shells under `worldRoot`,
 * and all 8 custom GLSL ShaderGraphMaterial parameter blocks.
 */
object SceneUpdater {
    /** Live manta world positions updated each frame (zero allocation, consumed by SonarSystem). */
    val liveMantaPositions: Array<Vec3> = Array(MantaOrbit.SPECS.size) { MantaOrbit.SPECS[it].center }

    /** Live 28m Abyssal Leviathan world position updated each frame (consumed by SonarSystem & spatial audio). */
    var liveLeviathanPosition: Vec3 = LeviathanOrbit.evaluate(0f).position
        private set

    private val mantaPoses = Array(MantaOrbit.SPECS.size) { MantaOrbit.evaluate(MantaOrbit.SPECS[it], 0f) }
    private var levPose = LeviathanOrbit.evaluate(0f)
    private var lift = 0f
    private var surgePhase = 0f
    private var lastTransform: WorldStageTransform? = null
    private var lastAnchor: Vec3? = null

    fun reset() {
        lift = 0f
        surgePhase = 0f
        lastTransform = null
        lastAnchor = null
    }

    fun sample(time: Float, whaleTime: Float, dt: Float, sonar: SonarSystem) {
        sonar.updateBells(time)
        for (i in mantaPoses.indices) {
            val p = MantaOrbit.evaluate(MantaOrbit.SPECS[i], time, sonar.mantaExcitement[i])
            mantaPoses[i] = p
            liveMantaPositions[i] = p.position
        }
        lift += (sonar.leviathanExcitement - lift) * com.riba2534.abyssalgarden.garden.damp(2f, dt)
        surgePhase += dt * 0.30f * lift
        levPose = LeviathanOrbit.evaluate(whaleTime, lift)
        liveLeviathanPosition = levPose.position
    }

    private val zeroVec4 = Vector4(0f, 0f, 0f, 0f)

    fun computeExposure(camGardenY: Float): Float {
        val q = clamp((-camGardenY - 8f) / 26f, 0f, 1f)
        return 0.86f * (0.68f + 0.32f * q)
    }

    fun updateFrame(
        handle: AbyssalSceneHandle,
        timeSec: Float,
        camGarden: Vec3,
        eye: Vec3,
        forward: Vec3,
        songSignal: Float,
        gardenYaw: Float,
        anchorPos: Vec3,
        anchorYaw: Float,
        detailTier: DetailTier,
        mode: AppMode,
        steerMode: SteerMode,
        torchMode: TorchMode,
        handTracker: HandTracker,
        sonarSystem: SonarSystem,
        swimVelocityGarden: Vec3,
        boostAmount: Float,
        torchFocusLeft: Float,
        torchFocusRight: Float,
    ): WorldStageTransform {
        val safeAnchor = if (anchorPos.isFinite()) anchorPos else Vec3(0f, 1.45f, 0f)
        val safeCam = if (camGarden.isFinite()) camGarden else Vec3(10f, -41.9f, 7f)
        val xf = WorldStageTransform.fromCamera(safeCam, gardenYaw, safeAnchor, anchorYaw)

        handTracker.left.reproject(xf)
        handTracker.right.reproject(xf)
        handle.visibility.updateCells(eye, detailTier, forward)
        if (handle.worldRoot.valid && xf != lastTransform) {
            lastTransform = xf
            val q = xf.rotation.normalized()
            handle.worldRoot.components[TransformComponent::class.java]?.apply {
                setPosition(Vector3(xf.rootPos.x, xf.rootPos.y, xf.rootPos.z))
                setQuaternion(SQuat(q.x, q.y, q.z, q.w))
            }
        }
        if (handle.skyRoot.valid && lastAnchor != safeAnchor) {
            lastAnchor = safeAnchor
            handle.skyRoot.components[TransformComponent::class.java]?.apply {
                setPosition(Vector3(safeAnchor.x, safeAnchor.y, safeAnchor.z))
                setQuaternion(SQuat(0f, 0f, 0f, 1f))
            }
        }

        // Advance all 6 graceful manta ray orbits with sonar resonance excitement
        for (i in handle.mantaEntities.indices) {
            val pose = mantaPoses[i]
            val entity = handle.mantaEntities[i]
            if (!entity.valid) continue
            val q = pose.rotation.normalized()
            entity.components[TransformComponent::class.java]?.apply {
                setPosition(Vector3(pose.position.x, pose.position.y, pose.position.z))
                setQuaternion(SQuat(q.x, q.y, q.z, q.w))
            }
        }

        // Advance the 28m Abyssal Leviathan along its verified open-water Catmull-Rom patrol
        handle.materials.leviathanMat.setParameter("mantaPhase", surgePhase)
        handle.materials.leviathanAuraMat.setParameter("mantaPhase", surgePhase)
        if (handle.leviathanEntity.valid) {
            val lq = levPose.rotation.normalized()
            handle.leviathanEntity.components[TransformComponent::class.java]?.apply {
                setPosition(Vector3(levPose.position.x, levPose.position.y, levPose.position.z))
                setQuaternion(SQuat(lq.x, lq.y, lq.z, lq.w))
            }
        }

        // Synchronize dual-hand wisps & dive torch under rigRoot (zero-latency Stage space)
        val diving = mode == AppMode.DIVING
        val leftHand = handTracker.left
        val rightHand = handTracker.right

        val baseGlow = when (torchMode) {
            TorchMode.OFF -> 0f
            TorchMode.SOFT -> 0.85f
            TorchMode.BRIGHT -> 1.15f
        }
        val leftVis = leftHand.visibilityAlpha * leftHand.nearEyeAlpha
        val rightVis = rightHand.visibilityAlpha * rightHand.nearEyeAlpha
        val leftLightPower = if (diving && leftVis > 0.01f) {
            leftVis * (baseGlow + torchFocusLeft * 0.70f)
        } else {
            0f
        }
        val rightLightPower = if (diving && rightVis > 0.01f) {
            rightVis * (baseGlow + torchFocusRight * 0.70f)
        } else {
            0f
        }

        syncHandWispEntity(
            entity = handle.handWispLeft,
            mat = handle.materials.handWispLeftMat,
            hand = leftHand,
            visAlpha = leftVis * (if (diving) 1f else 0.55f),
            hue = 0.08f,
            pulseBoost = clamp(torchFocusLeft + boostAmount * 0.45f, 0f, 1.2f),
            steerFilamentAlpha = if (diving && steerMode == SteerMode.LEFT_HAND) 1f else 0f,
        )
        syncHandWispEntity(
            entity = handle.handWispRight,
            mat = handle.materials.handWispRightMat,
            hand = rightHand,
            visAlpha = rightVis * (if (diving) 1f else 0.55f),
            hue = 0.42f,
            pulseBoost = clamp(torchFocusRight + boostAmount * 0.45f, 0f, 1.2f),
            steerFilamentAlpha = 0f,
        )

        // Primary volumetric dive torch cone (suppresses near eyes, in Menu, or when aiming at HUD)
        val torchHand = if (leftHand.trackingActive && torchFocusLeft > torchFocusRight) leftHand else handTracker.primaryTorchHand
        val activeFocus = if (torchHand === leftHand) torchFocusLeft else torchFocusRight
        val baseBeam = when (torchMode) {
            TorchMode.OFF -> activeFocus * 1.15f
            TorchMode.SOFT -> 0.52f + activeFocus * 0.90f
            TorchMode.BRIGHT -> 1.15f + activeFocus * 0.45f
        }
        val torchVis = if (diving && torchHand != null && !torchHand.pointingAtHud && baseBeam > 0.02f) {
            torchHand.visibilityAlpha * torchHand.nearEyeAlpha
        } else {
            0f
        }
        val showTorchCone = torchVis > 0.02f && torchHand != null
        setEntityEnabled(handle.torchCone, showTorchCone)
        val torchDirVec = if (showTorchCone) {
            val activeHand = torchHand
            val q = activeHand.stageRot.normalized()
            handle.torchCone.components[TransformComponent::class.java]?.apply {
                setPosition(Vector3(activeHand.stageTipPos.x, activeHand.stageTipPos.y, activeHand.stageTipPos.z))
                setQuaternion(SQuat(q.x, q.y, q.z, q.w))
            }
            val hue = if (activeHand === leftHand) 0.08f else 0.42f
            handle.materials.torchConeMat.setParameter(
                "uInteractParam",
                Vector4(torchVis * clamp(baseBeam, 0f, 1.35f), hue, activeFocus, 0f),
            )
            handle.materials.torchConeMat.setParameter("uInteractVel", zeroVec4)
            Vector4(
                activeHand.gardenForward.x,
                activeHand.gardenForward.y,
                activeHand.gardenForward.z,
                torchVis * baseBeam * (if (activeHand === leftHand) -1f else 1f),
            )
        } else {
            Vector4(0f, 0f, -1f, 0f)
        }

        // Synchronize pooled gossamer sonar ripple shells under worldRoot
        var shellMask = 0
        var sonar0Pos = zeroVec4
        var sonar0Meta = if (songSignal == 0f) zeroVec4 else Vector4(0f, 0f, 0f, songSignal)
        var sonar1Pos = zeroVec4
        var sonar1Meta = zeroVec4
        for (i in handle.sonarShells.indices) {
            val slot = sonarSystem.slots.getOrNull(i)
            val shell = handle.sonarShells[i]
            val active = slot != null && slot.active && slot.strength > 0.002f
            if (!active) setEntityEnabled(shell, false)
            if (active) {
                val r = slot.radius.coerceAtLeast(0.15f)
                // Whole shell is invisible inside near fade, or only normal
                // incidence is visible. Keep surface and gameplay waves alive.
                val separation = (eye-slot.origin).length() + 0.09f
                val draw = r + separation >= 1.55f && separation > 0.25f*r
                if (draw) shellMask = shellMask or (1 shl i)
                setEntityEnabled(shell, draw)
                if (draw) shell.components[TransformComponent::class.java]?.apply {
                    setPosition(Vector3(slot.origin.x, slot.origin.y, slot.origin.z))
                    setQuaternion(SQuat(0f, 0f, 0f, 1f))
                    setScaleVector(Vector3(r, r, r))
                }
                if (draw) handle.materials.sonarShellMats[i].setParameter(
                    "uInteractParam",
                    Vector4(slot.strength, slot.hue, 0f, 0f),
                )
                val posV = Vector4(slot.origin.x, slot.origin.y, slot.origin.z, r)
                val metaV = Vector4(slot.strength, slot.bandWidth, slot.hue, if (i == 0) songSignal else 0f)
                if (i == 0) {
                    sonar0Pos = posV; sonar0Meta = metaV
                } else {
                    sonar1Pos = posV; sonar1Meta = metaV
                }
            }
        }

        // Push underwater optics & interactive lighting uniforms to all custom GLSL shaders
        val camZone = violetZoneFactor(safeCam.x, safeCam.z)
        val exposure = computeExposure(safeCam.y)
        val rootPosVec = Vector4(xf.rootPos.x, xf.rootPos.y, xf.rootPos.z, camZone)
        val rootRotVec = Vector4(xf.cosYaw, xf.sinYaw, exposure, detailTier.index.toFloat())
        handle.materials.updateFrameUniforms(timeSec, rootPosVec, rootRotVec,
            leftVis > 0.01f, rightVis > 0.01f, showTorchCone, shellMask)

        val handPosLVec = if (leftLightPower > 0.001f) {
            Vector4(leftHand.gardenTipPos.x, leftHand.gardenTipPos.y, leftHand.gardenTipPos.z, leftLightPower)
        } else {
            zeroVec4
        }
        val handPosRVec = if (rightLightPower > 0.001f) {
            Vector4(rightHand.gardenTipPos.x, rightHand.gardenTipPos.y, rightHand.gardenTipPos.z, rightLightPower)
        } else {
            zeroVec4
        }
        val safeVel = if (swimVelocityGarden.isFinite()) swimVelocityGarden else Vec3.ZERO
        val swimFlowVec = Vector4(safeVel.x, safeVel.y, safeVel.z, clamp(boostAmount, 0f, 1f))

        handle.materials.updateInteractiveUniforms(
            handPosL = handPosLVec,
            handPosR = handPosRVec,
            torchDir = torchDirVec,
            sonar0Pos = sonar0Pos,
            sonar0Meta = sonar0Meta,
            sonar1Pos = sonar1Pos,
            sonar1Meta = sonar1Meta,
            swimFlow = swimFlowVec,
            eye = Vector4(eye.x, eye.y, eye.z, 1f),
            mantaExcite = sonarSystem.mantaExcitement,
            leviathanExcite = lift,
        )

        if (!handle.worldRoot.selfEnabled) handle.worldRoot.enabled = true
        return xf
    }

    private fun syncHandWispEntity(
        entity: Entity,
        mat: com.pico.spatial.core.ecs.resource.ShaderGraphMaterial,
        hand: HandTracker.HandState,
        visAlpha: Float,
        hue: Float,
        pulseBoost: Float,
        steerFilamentAlpha: Float,
    ) {
        val show = visAlpha > 0.01f
        setEntityEnabled(entity, show)
        if (!show) return
        val q = hand.stageRot.normalized()
        entity.components[TransformComponent::class.java]?.apply {
            setPosition(Vector3(hand.stageTipPos.x, hand.stageTipPos.y, hand.stageTipPos.z))
            setQuaternion(SQuat(q.x, q.y, q.z, q.w))
            setScaleVector(Vector3(1f, 1f, 1f))
        }
        mat.setParameter("uInteractParam", Vector4(visAlpha, hue, pulseBoost, steerFilamentAlpha))
        mat.setParameter(
            "uInteractVel",
            Vector4(hand.stageVelocity.x, hand.stageVelocity.y, hand.stageVelocity.z, 0f),
        )
    }

    private fun setEntityEnabled(entity: Entity, enabled: Boolean) {
        if (!entity.valid) return
        if (entity.selfEnabled != enabled) {
            entity.enabled = enabled
        }
    }
}
