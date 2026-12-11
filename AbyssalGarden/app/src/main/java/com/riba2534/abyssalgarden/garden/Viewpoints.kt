package com.riba2534.abyssalgarden.garden

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI

data class WorldMeta(
    val viewpointY: FloatArray,
    val whaleGroundY: Float,
    val vents: Array<Vec3> = LeviathanOrbit.HYDROTHERMAL_VENTS,
    val bells: Array<Vec3> = emptyArray(),
    val phases: FloatArray = floatArrayOf(),
) {
    companion object {
        // Exact pre-computed values from tools/gen_abyssal.cpp as deterministic defaults
        val DEFAULT = WorldMeta(
            viewpointY = floatArrayOf(-41.9365f, -42.4826f, -42.3644f, -41.4939f, -42.8898f, -43.1321f),
            whaleGroundY = -43.266f,
        )

        fun fromBytes(bytes: ByteArray): WorldMeta {
            require(bytes.size >= 28) { "world_meta.bin too short: ${bytes.size}" }
            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val ys = FloatArray(6) { bb.float }
            val whaleY = bb.float
            if (!bb.hasRemaining()) return WorldMeta(ys, whaleY)
            require(bytes.size == 720)
            fun point() = Vec3(bb.float, bb.float, bb.float)
            val vents = Array(7) { point() }
            val phases = FloatArray(38)
            val bells = Array(38) { i -> point().also { phases[i] = bb.float } }
            return WorldMeta(ys, whaleY, vents, bells, phases)
        }
    }
}

/**
 * The 6 official curated Abyssal Garden viewpoints (`Yt` in app.pretty.js)
 * plus exact hero set-piece transforms (Whale Tail & Sunken Shipwreck).
 */
object Viewpoints {
    val WHALE_TAIL_ROTATION: Quat =
        Quat.axisAngle(Vec3.UP, 1.2f) *
            Quat.axisAngle(Vec3(0f, 0f, 1f), 0.16f) *
            Quat.axisAngle(Vec3(1f, 0f, 0f), -0.3f)

    val SHIPWRECK_POSITION = Vec3(59.5f, -23f, 6f)
    val SHIPWRECK_ROTATION: Quat =
        Quat.axisAngle(Vec3.UP, -(PI * 0.5).toFloat()) *
            Quat.axisAngle(Vec3(0f, 0f, 1f), -0.1f) *
            Quat.axisAngle(Vec3(1f, 0f, 0f), 0.32f)

    const val CLOSE_UP_ID = 7

    fun whaleTailPosition(meta: WorldMeta): Vec3 = Vec3(-5f, meta.whaleGroundY, -4f)

    /** Cycles cleanly through Viewpoints 1..[totalViewpoints] -> Close-Up ([CLOSE_UP_ID]) -> 1. */
    fun nextCycleId(currentVpIndex: Int, closeUpActive: Boolean, totalViewpoints: Int = 6): Int = when {
        closeUpActive -> 1
        currentVpIndex >= totalViewpoints - 1 -> CLOSE_UP_ID
        else -> (currentVpIndex + 2).coerceIn(1, totalViewpoints)
    }

    fun buildAll(meta: WorldMeta = WorldMeta.DEFAULT): List<Viewpoint> {
        val ys = meta.viewpointY
        return listOf(
            Viewpoint(
                id = 1,
                titleEn = "Whale Tail Sanctuary",
                titleZh = "鲸尾圣殿",
                subtitleZh = "巨鲸尾鳍雕像、发光水母与洋红海草甸",
                position = Vec3(10f, ys[0], 7f),
                lookAt = Vec3(-9f, -31f, -10f),
            ),
            Viewpoint(
                id = 2,
                titleEn = "Sunken Shipwreck",
                titleZh = "沉船峡谷",
                subtitleZh = "倾斜的深海木质古船残骸与游弋蝠鲼",
                position = Vec3(47.5f, -36.5f, 36.5f),
                lookAt = Vec3(59.5f, -24f, 6f),
            ),
            Viewpoint(
                id = 3,
                titleEn = "Kelp Cathedral",
                titleZh = "阳光海带穹顶",
                subtitleZh = "仰望斯涅尔之窗、丁达尔光束与巨型海带林",
                position = Vec3(-25.5f, -36.2f, -100f),
                lookAt = Vec3(0f, -20f, -108f),
            ),
            Viewpoint(
                id = 4,
                titleEn = "Coral & Sponge Canyon",
                titleZh = "珊瑚海绵秘谷",
                subtitleZh = "荧光脉络枝状珊瑚、巨型海绵与摇曳海葵",
                position = Vec3(-55f, ys[3], -18f),
                lookAt = Vec3(-60f, -30f, 8f),
            ),
            Viewpoint(
                id = 5,
                titleEn = "Floating Stones Grove",
                titleZh = "浮石森林",
                subtitleZh = "悬浮深海巨岩与银辉鱼群穿行海带间",
                position = Vec3(10f, ys[4], -62f),
                lookAt = Vec3(6f, -22f, -90f),
            ),
            Viewpoint(
                id = 6,
                titleEn = "Violet Twilight Grotto",
                titleZh = "紫光深渊幽谷",
                subtitleZh = "神秘紫罗兰水体光学区与生物荧光群落",
                position = Vec3(3f, ys[5], 62f),
                lookAt = Vec3(1f, -28f, 100f),
            ),
        )
    }
}
