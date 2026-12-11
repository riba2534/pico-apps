package com.riba2534.crimsonloong

import com.riba2534.crimsonloong.core.EffectCard
import com.riba2534.crimsonloong.core.FilmBeats
import com.riba2534.crimsonloong.core.FilmTimeline
import com.riba2534.crimsonloong.core.LakeShimmer
import com.riba2534.crimsonloong.core.WonderPack
import com.riba2534.crimsonloong.core.pulse
import com.riba2534.crimsonloong.core.sm
import com.riba2534.crimsonloong.core.win
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EffectGeometryTest {
    @Test fun contactTracksEveryVisibleBlastFrameAndReleasesBeforeTheAscentEnds() {
        for (ms in 62000..75000) {
            val t = ms / 1000f
            val beam = win(t, FilmBeats.BEAM, FilmBeats.BLAST, 0.2f, 0.08f)
            val blast = pulse(t, FilmBeats.BLAST, 0.04f, 0.85f)
            val contact = FilmTimeline.contactPower(beam, blast)
            val power = maxOf(beam * 0.95f, blast * 1.65f)
            assertEquals(if (power > 0.03f) power else 0f, contact, 0f)
            if (beam > 0.05f || t in 70.53f..70.93f) assertTrue(contact > 0f)
            if (t >= 71f) assertEquals(0f, contact, 0f)
        }
    }

    @Test fun cardFansAreConvexAndEncloseBilinearSupportThroughThe32PixelMip() {
        val textures = WonderPack.read(File("src/main/assets", WonderPack.FILE).inputStream())
        for (key in listOf("ink_mist", "supernova_core", "supernova_starburst", "plasma_vortex")) {
            val mist = key == "ink_mist"
            val card = if (mist) EffectCard.MIST else EffectCard.GLOW
            val texture = textures.getValue(key)
            assertEquals(mist, texture.straightAlpha)
            assertEquals(256, texture.width)
            assertEquals(texture.width, texture.height)
            val outline = card.outline
            var area = 0f
            for (i in outline.indices) {
                val a = outline[i]
                val b = outline[(i + 1) % outline.size]
                val c = outline[(i + 2) % outline.size]
                assertTrue((b - a).cross(c - b).z > 0f)
                area += a.cross(b).z * 0.5f
            }
            assertEquals(if (mist) 0.779296875f else 0.875f, area, 1e-6f)
            for (i in texture.pixels.indices) {
                val p = texture.pixels[i]
                // Black is neutral for additive light. Mist uses straight alpha.
                if ((if (mist) p ushr 24 else p and 0xffffff) == 0) continue
                for (level in 0..3) {
                    val w = texture.width shr level
                    val dx = ((i % texture.width) shr level) + 0.5f - w / 2f
                    val dy = ((i / texture.width) shr level) + 0.5f - w / 2f
                    // Intersect the bilinear footprint with the original unit quad.
                    val x = minOf(0.5f, (abs(dx) + 1f) / w)
                    val y = minOf(0.5f, (abs(dy) + 1f) / w)
                    assertTrue("$key mip $level", y <= card.halfHeight && x + y <= card.diagonal)
                }
            }
        }
    }

    @Test fun coalescedLakePreservesTheOriginalInterpolatedVertexColour() {
        val original = (0..12).map { it / 12f }
        val compact = LakeShimmer.axis
        assertEquals(6, compact.size)
        assertTrue(original.containsAll(compact))
        fun sample(axis: List<Float>, x: Float, z: Float): Float {
            fun cell(v: Float) = axis.indexOfLast { it <= v }.coerceAtMost(axis.lastIndex - 1)
            val i = cell(x)
            val j = cell(z)
            fun colour(k: Int, l: Int): Int {
                fun edge(t: Float) = if (axis === original) sm(0f, 0.14f, t) * (1f - sm(0.86f, 1f, t))
                    else LakeShimmer.edge(t)
                return (255f * edge(axis[k]) * edge(axis[l])).roundToInt()
            }
            val u = (x - axis[i]) / (axis[i + 1] - axis[i])
            val v = (z - axis[j]) / (axis[j + 1] - axis[j])
            val b = colour(i + 1, j)
            val c = colour(i, j + 1)
            return if (u + v < 1f) (1f - u - v) * colour(i, j) + u * b + v * c
                else (u + v - 1f) * colour(i + 1, j + 1) + (1f - v) * b + (1f - u) * c
        }
        for (i in 0..96) for (j in 0..96) {
            val x = i / 96f
            val z = j / 96f
            assertEquals(sample(original, x, z), sample(compact, x, z), 0.0001f)
        }
    }
}
