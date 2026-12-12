package com.riba2534.crimsonloong.core

/** The two mouth lights are also used for close shots, controller casts and lightning. */
internal enum class DuelLightRange(val fire: Float, val frost: Float) {
    FULL(46f, 48f),
    VALLEY(36f, 38f);

    fun select(
        time: Float,
        valley: Boolean,
        eye: Vec3,
        redMouth: Vec3,
        whiteMouth: Vec3,
        trial: Boolean,
        boltLight: Boolean,
        roar: RoarMiracleState?,
        lightning: LightningMiracleState?,
        pearl: DragonPearlState?,
    ): DuelLightRange {
        // During continuous playback the two time boundaries fall in darkness.
        // On a chapter seek, apply the new shot's range immediately.
        if (!valley || trial || boltLight || !(time >= 59f && time <= FilmBeats.BLAST + 1f)) return FULL
        if (roar != null && (roar.charge > 0f || roar.redBurst > 0f || roar.whiteBurst > 0f)) return FULL
        if (lightning != null && lightning.activeAge >= 0f) return FULL
        if (pearl != null && (pearl.held || pearl.gazeActive)) return FULL

        // Allow for the beam moving each light towards the viewer. Hysteresis prevents
        // toggling on head sway if the spectator flies away from the valley overlook.
        val limit = if (this == VALLEY) 68f else 72f
        return if (far(eye, redMouth, limit) && far(eye, whiteMouth, limit)) VALLEY else FULL
    }

    private fun far(eye: Vec3, source: Vec3, limit: Float): Boolean {
        val dx = eye.x - source.x
        val dy = eye.y - source.y
        val dz = eye.z - source.z
        val distanceSq = dx * dx + dy * dy + dz * dz
        return distanceSq.isFinite() && distanceSq >= limit * limit
    }
}
