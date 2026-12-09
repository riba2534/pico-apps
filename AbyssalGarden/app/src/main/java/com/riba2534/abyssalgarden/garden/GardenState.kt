package com.riba2534.abyssalgarden.garden

enum class DetailTier(val label: String, val index: Int) {
    LOW("Low", 0),
    MEDIUM("Medium", 1),
    HIGH("High", 2),
}

enum class AppMode {
    LOADING,
    MENU,
    DIVING,
}

data class Viewpoint(
    val id: Int,
    val titleEn: String,
    val titleZh: String,
    val subtitleZh: String,
    val position: Vec3,
    val lookAt: Vec3,
) {
    val yaw: Float get() = gardenYawLookAt(position, lookAt)
}

data class SwimInput(
    val forward: Float = 0f,
    val strafe: Float = 0f,
    val vertical: Float = 0f,
    val turnYaw: Float = 0f,
    val boost: Boolean = false,
    val snapTurnDeltaRad: Float = 0f,
    val boostAmount: Float = if (boost) 1f else 0f,
)

data class RenderStats(
    val fps: Float = 0f,
    val frameMs: Float = 0f,
    val worstFrameMs: Float = 0f,
    val entityCount: Int = 0,
    val drawCallEstimate: Int = 0,
    val vertexCount: Int = 0,
    val loadTimeMs: Long = 0L,
)
