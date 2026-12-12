package com.riba2534.crimsonloong.core

/** Clip empty corners in the texture's own plane. Both eyes still see the same
 * world-space polygon, with the original UV mapping, centre and depth. The
 * limits enclose the bilinear footprint down to a 32 × 32 box-filtered mip. */
enum class EffectCard(val halfHeight: Float, val diagonal: Float) {
    MIST(14f / 32, 23f / 32),
    GLOW(0.5f, 24f / 32);

    val outline: List<Vec3> = run {
        val x = diagonal - halfHeight
        val y = diagonal - 0.5f
        listOf(
            Vec3(-x, -halfHeight), Vec3(x, -halfHeight),
            Vec3(0.5f, -y), Vec3(0.5f, y),
            Vec3(x, halfHeight), Vec3(-x, halfHeight),
            Vec3(-0.5f, y), Vec3(-0.5f, -y),
        )
    }
}

/** The original 12-cell lake has constant colour from grid lines 2 to 10.
 * Keep both ramp segments on each edge, including the original corner diagonals. */
object LakeShimmer {
    val axis = listOf(0, 1, 2, 10, 11, 12).map { it / 12f }
    fun edge(t: Float) = sm(0f, 0.14f, t) * (1f - sm(0.86f, 1f, t))
}
