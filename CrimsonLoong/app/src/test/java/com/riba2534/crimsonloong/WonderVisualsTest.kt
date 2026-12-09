package com.riba2534.crimsonloong

import com.riba2534.crimsonloong.core.AmbientWonderChoreography
import com.riba2534.crimsonloong.core.BoltSegmentSample
import com.riba2534.crimsonloong.core.CraneSample
import com.riba2534.crimsonloong.core.DragonTrack
import com.riba2534.crimsonloong.core.FilmBeats
import com.riba2534.crimsonloong.core.GlowMoteSample
import com.riba2534.crimsonloong.core.NearLeafSample
import com.riba2534.crimsonloong.core.ProceduralTextureData
import com.riba2534.crimsonloong.core.ProceduralWonderTextures
import com.riba2534.crimsonloong.core.RainStreakSample
import com.riba2534.crimsonloong.core.TerrainMeshRefiner
import com.riba2534.crimsonloong.core.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32
import java.util.zip.DeflaterOutputStream
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

class WonderVisualsTest {

    private fun assetFile(relPath: String): File {
        val candidates = listOf(
            File("src/main/assets/$relPath"),
            File("app/src/main/assets/$relPath"),
        )
        return candidates.firstOrNull { it.exists() } ?: candidates[0]
    }

    @Test
    fun allProceduralWonderTexturesHaveCleanSoftEdgesHighContrastAndExportPreviews() {
        val all = ProceduralWonderTextures.generateAll()
        assertEquals(17, all.size)

        val previewDirProp = System.getProperty("crimson.exportTexDir") ?: System.getenv("CRIMSON_EXPORT_TEX_DIR")
        val previewDir = if (!previewDirProp.isNullOrBlank()) File(previewDirProp).apply { mkdirs() } else null

        for ((name, tex) in all) {
            assertEquals("pixel count mismatch for $name", tex.width * tex.height, tex.pixels.size)

            // Verify non-flat dynamic range (every texture has real structure in effective visual output)
            var minLum = 255
            var maxLum = 0
            var maxAlpha = 0
            for (p in tex.pixels) {
                val a = (p ushr 24) and 0xFF
                val r = (p ushr 16) and 0xFF
                val g = (p ushr 8) and 0xFF
                val b = p and 0xFF
                val rawLum = (r * 3 + g * 6 + b) / 10
                val visLum = if (tex.straightAlpha) (rawLum * a) / 255 else rawLum
                if (visLum < minLum) minLum = visLum
                if (visLum > maxLum) maxLum = visLum
                if (a > maxAlpha) maxAlpha = a
            }
            assertTrue("$name should have rich visual contrast (range=${maxLum - minLum})", maxLum - minLum >= 40)
            assertTrue("$name should have visible opacity (maxAlpha=$maxAlpha)", maxAlpha >= 180)

            // Verify additive radial sprites decay cleanly to exact black (0,0,0) on all 4 borders -> ZERO square card cutoff!
            if (name in setOf("supernova_core", "supernova_starburst", "plasma_vortex", "lantern_halo", "rain_streak")) {
                assertBorderLuminanceNearZero(tex, maxAllowed = 3)
            }

            // Verify straight-alpha sprites decay to alpha=0 on outer borders -> ZERO hard card cutoff!
            if (name in setOf("ink_mist", "water_ripple_ring")) {
                assertBorderAlphaNearZero(tex, maxAllowed = 4)
            }

            // Verify flame_plume & frost_plume dissolve cleanly to alpha=0 at far tip (top row y=0)
            if (name in setOf("flame_plume", "frost_plume")) {
                for (x in 0 until tex.width) {
                    val topAlpha = (tex.pixels[x] ushr 24) and 0xFF
                    assertTrue("$name top tip must dissolve to alpha=0 (got $topAlpha at x=$x)", topAlpha <= 3)
                }
            }

            // Verify seamless horizontal tiling on periodic scroll/surface textures (wrap gradient matches interior)
            if (name in setOf("flame_scroll", "frost_scroll", "waterfall_flow", "emerald_lake_albedo", "rock_moss_blended")) {
                var sumWrap = 0L
                var sumMid = 0L
                val midX = tex.width / 2
                for (y in 0 until tex.height) {
                    val row = y * tex.width
                    val left = tex.pixels[row]
                    val right = tex.pixels[row + tex.width - 1]
                    sumWrap += abs(((left ushr 16) and 0xFF) - ((right ushr 16) and 0xFF)) +
                        abs(((left ushr 8) and 0xFF) - ((right ushr 8) and 0xFF)) +
                        abs((left and 0xFF) - (right and 0xFF))
                    val mL = tex.pixels[row + midX - 1]
                    val mR = tex.pixels[row + midX]
                    sumMid += abs(((mL ushr 16) and 0xFF) - ((mR ushr 16) and 0xFF)) +
                        abs(((mL ushr 8) and 0xFF) - ((mR ushr 8) and 0xFF)) +
                        abs((mL and 0xFF) - (mR and 0xFF))
                }
                val avgWrap = sumWrap.toFloat() / (tex.height * 3f)
                val avgMid = sumMid.toFloat() / (tex.height * 3f)
                assertTrue(
                    "$name wrap seam ($avgWrap) must match interior gradient ($avgMid)",
                    avgWrap <= avgMid * 1.85f + 4.0f,
                )
            }

            // Verify rock_moss_blended harmonizes in warm sandstone-lichen luminance (NOT dark flat green!)
            if (name == "rock_moss_blended") {
                var sumR = 0L; var sumG = 0L; var sumB = 0L
                for (p in tex.pixels) {
                    sumR += (p ushr 16) and 0xFF
                    sumG += (p ushr 8) and 0xFF
                    sumB += p and 0xFF
                }
                val n = tex.pixels.size.toFloat()
                val avgR = sumR / n
                val avgG = sumG / n
                val avgB = sumB / n
                assertTrue("rock_moss_blended avgR=$avgR should stay warm limestone-harmonized (>110)", avgR > 110f)
                assertTrue("rock_moss_blended avgG=$avgG should not overwhelm red into stark turf green", avgG - avgR < 18f)
                assertTrue("rock_moss_blended avgB=$avgB should remain balanced", avgB > 65f)
            }

            if (previewDir != null) {
                writePngPreview(tex, File(previewDir, "$name.png"))
            }
        }
    }

    @Test
    fun realTerrainHolesAreSealedSentinelsFilteredAndClothFlutterWeightsBounded() {
        val cliffFile = assetFile("meshes/rock_cliff.cmesh")
        val mossFile = assetFile("meshes/rock_moss.cmesh")
        val clothFile = assetFile("meshes/arch_cloth.cmesh")
        val pineFile = assetFile("meshes/flora_pine.cinst")
        if (!cliffFile.exists()) return

        val cliff = TerrainMeshRefiner.parseRawCMesh(cliffFile.readBytes())
        val moss = TerrainMeshRefiner.parseRawCMesh(mossFile.readBytes())
        val report = TerrainMeshRefiner.patchCliffHolesAndWinding(cliff, moss)

        assertTrue("Expected real cliff holes sealed (>= 7), got ${report.holesSealed}", report.holesSealed >= 7)
        assertTrue("Expected added patch triangles >= 12, got ${report.trianglesAdded}", report.trianglesAdded >= 12)
        assertTrue("Expected flipped cliff triangles fixed >= 20, got ${report.flippedTrianglesFixed}", report.flippedTrianglesFixed >= 20)
        assertEquals("No small true cliff holes should remain unpatched", 0, report.remainingSmallTrueHoles)
        assertEquals(cliff.indexCount + report.trianglesAdded * 3, report.patchedCliff.indexCount)

        // Verify moss UV harmonization keeps finite UVs and matching vertex count
        val harmMoss = TerrainMeshRefiner.harmonizeMossMesh(moss)
        assertEquals(moss.vertexCount, harmMoss.vertexCount)
        assertEquals(moss.indexCount, harmMoss.indexCount)

        // Verify sentinel rows (y=-900, scale=0) are completely stripped from flora_pine.cinst
        val pinesAll = TerrainMeshRefiner.filterCInstRecords(pineFile.readBytes(), stride = 1)
        assertEquals("942 raw pine rows minus 16 sentinels = 926 valid pines", 926, pinesAll.size)
        for (rec in pinesAll) {
            assertTrue("Pine Y must be above -100m, got ${rec.pos.y}", rec.pos.y > 0f)
            assertTrue("Pine scale must be positive", rec.scale.x > 0.05f && rec.scale.y > 0.05f)
        }

        // Verify arch_cloth per-component top-anchored wind flutter weights
        val cloth = TerrainMeshRefiner.parseRawCMesh(clothFile.readBytes())
        val flutter = TerrainMeshRefiner.analyzeClothFlutterWeights(cloth)
        assertEquals(cloth.vertexCount, flutter.vertexCount)
        assertTrue("Expected >= 100 distinct banner/curtain cloth pieces, got ${flutter.componentCount}", flutter.componentCount >= 100)
        var pinnedCount = 0
        var movingCount = 0
        for (w in flutter.flutterWeight) {
            assertTrue("Flutter weight must be finite & bounded [0, 1.5], got $w", w.isFinite() && w in 0f..1.5f)
            if (w <= 0.01f) pinnedCount++
            if (w >= 0.30f) movingCount++
        }
        assertTrue("Top attachment vertices must stay pinned (got $pinnedCount)", pinnedCount >= 200)
        assertTrue("Hanging banner bodies must flutter freely (got $movingCount)", movingCount >= 500)
    }

    @Test
    fun recessedDragonThroatNeverProtrudesThroughLowerJawAtAnyRoarAngle() {
        val jawFile = assetFile("meshes/dragon_head_jaw.cmesh")
        if (!jawFile.exists()) return
        val jaw = TerrainMeshRefiner.parseRawCMesh(jawFile.readBytes())
        val stride = if (jaw.hasTangent) 48 else 32
        val vb = ByteBuffer.wrap(jaw.vertexBytes).order(ByteOrder.LITTLE_ENDIAN)

        // New recessed throat furnace placement in headInner space (matches WorldSceneBuilder & DynamicDragonRenderer)
        val throatCenterY = -0.233f * 2.75f // -0.64075
        val throatCenterZ = -0.298f * 2.75f // -0.8195
        val throatRadiusY = 0.35f * 2.75f * 0.72f // 0.693
        val throatMinY = throatCenterY - throatRadiusY // -1.334

        // Pivot of jawRoot in headInner space: (0, -0.30*2.75, -0.55*2.75)
        val pivotY = -0.30f * 2.75f
        val pivotZ = -0.55f * 2.75f

        for (jawOpen in floatArrayOf(0.0f, 0.45f, 1.0f)) {
            val angle = jawOpen * 0.66f
            val ca = cos(angle); val sa = sin(angle)
            var minJawOuterYNearThroat = Float.POSITIVE_INFINITY
            for (i in 0 until jaw.vertexCount) {
                val b = i * stride
                val lx = vb.getFloat(b)
                val ly = vb.getFloat(b + 4)
                val lz = vb.getFloat(b + 8)
                val wy = pivotY + (ly * ca - lz * sa)
                val wz = pivotZ + (ly * sa + lz * ca)
                if (abs(lx) < 1.3f && wz in (throatCenterZ - 1.1f)..(throatCenterZ + 1.1f)) {
                    minJawOuterYNearThroat = min(minJawOuterYNearThroat, wy)
                }
            }
            assertTrue(
                "Throat bottom ($throatMinY) must stay well above lower-jaw chin floor ($minJawOuterYNearThroat) at jaw=$jawOpen",
                throatMinY > minJawOuterYNearThroat + 0.45f,
            )
        }
    }

    @Test
    fun ambientWonderCranesRainNearFieldAndForkedLightningAreFiniteAndChapterGated() {
        // 1) Cranes active in dusk, gracefully dismissed at peak storm
        val cranes = Array(AmbientWonderChoreography.CRANE_COUNT) { CraneSample() }
        val duskVis = AmbientWonderChoreography.sampleCranes(wallTime = 12.5f, stormMix = 0f, out = cranes)
        assertEquals(1f, duskVis, 1e-4f)
        assertTrue(cranes.all { it.visible && it.pos.y > 25f && it.forward.length() in 0.99f..1.01f })

        val stormVis = AmbientWonderChoreography.sampleCranes(wallTime = 45.0f, stormMix = 1.0f, out = cranes)
        assertEquals(0f, stormVis, 1e-4f)
        assertTrue(cranes.none { it.visible })

        // 2) Storm rain off in dusk, active in storm/duel, cleared cleanly after BLAST
        assertEquals(0f, AmbientWonderChoreography.rainIntensityAt(4f, 0f), 1e-4f)
        assertTrue(AmbientWonderChoreography.rainIntensityAt(45f, 1f) > 0.95f)
        assertEquals(0f, AmbientWonderChoreography.rainIntensityAt(FilmBeats.BLAST + 1.0f, 1f), 1e-4f)

        val viewer = Vec3(0f, 14f, 68f)
        val rain = Array(AmbientWonderChoreography.RAIN_STREAK_COUNT) { RainStreakSample() }
        AmbientWonderChoreography.sampleRainStreaks(wallTime = 42.3f, viewerWorldPos = viewer, gust = 1.1f, rainIntensity = 1f, out = rain)
        for (r in rain) {
            val mid = (r.top + r.bottom) * 0.5f
            assertTrue("Rain streak must clear viewer nose >= 1.1m", mid.distanceTo(viewer) >= 1.05f)
            assertTrue("Rain must fall downward (top.y > bottom.y)", r.top.y > r.bottom.y)
        }

        // 3) Near-field tumbling leaves & golden motes
        val leaves = Array(AmbientWonderChoreography.NEAR_LEAF_COUNT) { NearLeafSample() }
        AmbientWonderChoreography.sampleNearLeaves(wallTime = 18.2f, viewerWorldPos = viewer, gust = 0.6f, out = leaves)
        assertTrue(leaves.all { it.pos.distanceTo(viewer) >= 1.25f && it.halfSize in 0.05f..0.20f })

        val motes = Array(AmbientWonderChoreography.NEAR_MOTE_COUNT) { GlowMoteSample() }
        AmbientWonderChoreography.sampleNearMotes(wallTime = 18.2f, viewerWorldPos = viewer, stormMix = 0f, fireHeat = 0.8f, out = motes)
        assertTrue(motes.any { it.alpha > 0.25f })

        // 4) Dual-dragon ambient aura sparks using real track if present
        val redFile = assetFile("meshes/dragon_anim_red.canm")
        val whiteFile = assetFile("meshes/dragon_anim_white.canm")
        if (redFile.exists() && whiteFile.exists()) {
            val redPose = DragonTrack.parse(redFile.readBytes()).sample(64.5f)
            val whitePose = DragonTrack.parse(whiteFile.readBytes()).sample(64.5f)
            val aura = Array(AmbientWonderChoreography.DRAGON_AURA_TOTAL) { GlowMoteSample() }
            AmbientWonderChoreography.sampleDragonAura(wallTime = 64.5f, redPose = redPose, whitePose = whitePose, out = aura)
            assertTrue("Red aura should emit sparks", aura.take(AmbientWonderChoreography.DRAGON_AURA_RED_COUNT).any { it.alpha > 0.2f })
            assertTrue("White aura should emit frost crystals", aura.drop(AmbientWonderChoreography.DRAGON_AURA_RED_COUNT).any { it.alpha > 0.2f })
        }

        // 5) Multi-branch forked lightning generator
        val boltSegs = Array(AmbientWonderChoreography.BOLT_MAX_SEGMENTS) { BoltSegmentSample() }
        val countSingle = AmbientWonderChoreography.generateForkedBolt(
            start = Vec3(0f, 82f, -18f),
            end = Vec3(-12f, 22f, -24f),
            wallTime = 49.55f,
            activeEnv = 0.95f,
            thickBoost = 1.0f,
            extraArcCount = 0,
            out = boltSegs,
        )
        assertEquals("10 main + 4*4 forks = 26 segments", 26, countSingle)
        val countClash = AmbientWonderChoreography.generateForkedBolt(
            start = Vec3(4f, 70f, -15f),
            end = Vec3(0f, 32f, -21f),
            wallTime = 65.2f,
            activeEnv = 0.9f,
            thickBoost = 1.15f,
            extraArcCount = 2,
            out = boltSegs,
        )
        assertEquals("26 base + 2*6 clash side-arcs = 38 segments", 38, countClash)
        assertTrue(boltSegs.all { it.active && it.glowRadius > it.coreRadius * 2.5f && it.start.distanceTo(it.end) > 0.1f })
    }

    @Test
    fun craneKinematicsStayOrthonormalAndAlternateFlappingWithSoaringGlides() {
        val cranes = Array(AmbientWonderChoreography.CRANE_COUNT) { CraneSample() }
        var minWing = Float.POSITIVE_INFINITY
        var maxWing = Float.NEGATIVE_INFINITY
        var glideSamples = 0
        for (step in 0 until 80) {
            val t = step * 0.12f
            AmbientWonderChoreography.sampleCranes(wallTime = t, stormMix = 0f, out = cranes)
            for (c in cranes) {
                assertTrue(c.visible)
                assertEquals("forward must be unit", 1f, c.forward.length(), 1e-3f)
                assertEquals("right must be unit", 1f, c.right.length(), 1e-3f)
                assertEquals("up must be unit", 1f, c.up.length(), 1e-3f)
                assertTrue("forward perp right", abs(c.forward.dot(c.right)) < 1e-2f)
                assertTrue("forward perp up", abs(c.forward.dot(c.up)) < 1e-2f)
                assertTrue("right perp up", abs(c.right.dot(c.up)) < 1e-2f)
                if (c.wingAngleRad < minWing) minWing = c.wingAngleRad
                if (c.wingAngleRad > maxWing) maxWing = c.wingAngleRad
                if (abs(c.wingAngleRad - 0.08f) < 0.02f) glideSamples++
            }
        }
        assertTrue("Cranes must actively beat wings downward (< -0.35 rad), min=$minWing", minWing < -0.35f)
        assertTrue("Cranes must actively beat wings upward (> +0.35 rad), max=$maxWing", maxWing > 0.35f)
        assertTrue("Cranes must include serene thermal glide phases, got $glideSamples", glideSamples >= 50)
    }

    @Test
    fun forkedLightningDeactivatesCleanlyWhenEnvelopeDropsAndHandlesZeroLengthSafely() {
        val boltSegs = Array(AmbientWonderChoreography.BOLT_MAX_SEGMENTS) { BoltSegmentSample() }
        val active = AmbientWonderChoreography.generateForkedBolt(
            start = Vec3(0f, 60f, -10f),
            end = Vec3(5f, 15f, -18f),
            wallTime = 10.2f,
            activeEnv = 0.85f,
            thickBoost = 1.0f,
            extraArcCount = 1,
            out = boltSegs,
        )
        assertEquals(32, active)
        // Turning off must deactivate EVERY previously active segment cleanly
        val idle = AmbientWonderChoreography.generateForkedBolt(
            start = Vec3(0f, 60f, -10f),
            end = Vec3(5f, 15f, -18f),
            wallTime = 10.3f,
            activeEnv = 0.0f,
            thickBoost = 1.0f,
            extraArcCount = 0,
            out = boltSegs,
        )
        assertEquals(0, idle)
        assertTrue(boltSegs.none { it.active })
    }

    @Test
    fun cliffPatcherWithMossRespectsMossCutoutsAndOnlyPatchesTrueMissingRockHoles() {
        val cliffFile = assetFile("meshes/rock_cliff.cmesh")
        val mossFile = assetFile("meshes/rock_moss.cmesh")
        if (!cliffFile.exists() || !mossFile.exists()) return
        val cliff = TerrainMeshRefiner.parseRawCMesh(cliffFile.readBytes())
        val moss = TerrainMeshRefiner.parseRawCMesh(mossFile.readBytes())
        val withMoss = TerrainMeshRefiner.patchCliffHolesAndWinding(cliff, moss)
        val withoutMoss = TerrainMeshRefiner.patchCliffHolesAndWinding(cliff, null)
        // Passing moss topology must prevent patching over valid moss cutout patches!
        assertTrue(
            "Moss-aware patching (${withMoss.trianglesAdded} tris) must add strictly fewer triangles than naive cliff-only (${withoutMoss.trianglesAdded})",
            withMoss.trianglesAdded < withoutMoss.trianglesAdded,
        )
        assertTrue("Moss-aware patching must still seal real cliff holes (>= 7)", withMoss.holesSealed >= 7)
    }

    private fun assertBorderLuminanceNearZero(tex: ProceduralTextureData, maxAllowed: Int) {
        fun lum(p: Int): Int {
            val r = (p ushr 16) and 0xFF
            val g = (p ushr 8) and 0xFF
            val b = p and 0xFF
            return max(r, max(g, b))
        }
        for (x in 0 until tex.width) {
            assertTrue("${tex.name} top border not black at x=$x", lum(tex.pixels[x]) <= maxAllowed)
            assertTrue("${tex.name} bottom border not black at x=$x", lum(tex.pixels[(tex.height - 1) * tex.width + x]) <= maxAllowed)
        }
        for (y in 0 until tex.height) {
            assertTrue("${tex.name} left border not black at y=$y", lum(tex.pixels[y * tex.width]) <= maxAllowed)
            assertTrue("${tex.name} right border not black at y=$y", lum(tex.pixels[y * tex.width + tex.width - 1]) <= maxAllowed)
        }
    }

    private fun assertBorderAlphaNearZero(tex: ProceduralTextureData, maxAllowed: Int) {
        fun alpha(p: Int): Int = (p ushr 24) and 0xFF
        for (x in 0 until tex.width) {
            assertTrue("${tex.name} top border alpha > $maxAllowed at x=$x", alpha(tex.pixels[x]) <= maxAllowed)
            assertTrue("${tex.name} bottom border alpha > $maxAllowed at x=$x", alpha(tex.pixels[(tex.height - 1) * tex.width + x]) <= maxAllowed)
        }
        for (y in 0 until tex.height) {
            assertTrue("${tex.name} left border alpha > $maxAllowed at y=$y", alpha(tex.pixels[y * tex.width]) <= maxAllowed)
            assertTrue("${tex.name} right border alpha > $maxAllowed at y=$y", alpha(tex.pixels[y * tex.width + tex.width - 1]) <= maxAllowed)
        }
    }

    private fun writePngPreview(tex: ProceduralTextureData, outFile: File) {
        writeRgbaPng(tex.width, tex.height, tex.pixels, outFile)
        // For straight-alpha sprites, also write a dark-backed composite preview so visual inspection sees exact VR appearance!
        if (tex.straightAlpha) {
            val cpx = IntArray(tex.pixels.size)
            for (i in tex.pixels.indices) {
                val p = tex.pixels[i]
                val a = ((p ushr 24) and 0xFF) / 255f
                val r = ((p ushr 16) and 0xFF)
                val g = ((p ushr 8) and 0xFF)
                val b = (p and 0xFF)
                val bg = 20 // deep dusk slate backdrop
                val cr = (r * a + bg * (1f - a)).toInt().coerceIn(0, 255)
                val cg = (g * a + (bg + 4) * (1f - a)).toInt().coerceIn(0, 255)
                val cb = (b * a + (bg + 12) * (1f - a)).toInt().coerceIn(0, 255)
                cpx[i] = (0xFF shl 24) or (cr shl 16) or (cg shl 8) or cb
            }
            writeRgbaPng(tex.width, tex.height, cpx, File(outFile.parentFile, "${tex.name}_on_dark.png"))
        }
    }

    private fun writeRgbaPng(width: Int, height: Int, argbPixels: IntArray, file: File) {
        fun chunk(out: DataOutputStream, type: String, data: ByteArray) {
            out.writeInt(data.size)
            val tb = type.toByteArray(Charsets.US_ASCII)
            out.write(tb)
            out.write(data)
            val crc = CRC32().apply { update(tb); update(data) }.value.toInt()
            out.writeInt(crc)
        }
        val ihdr = ByteArrayOutputStream(13).apply {
            DataOutputStream(this).use { d ->
                d.writeInt(width); d.writeInt(height)
                d.writeByte(8) // bit depth
                d.writeByte(6) // RGBA
                d.writeByte(0); d.writeByte(0); d.writeByte(0)
            }
        }.toByteArray()
        val idat = ByteArrayOutputStream().apply {
            DeflaterOutputStream(this).use { z ->
                val row = ByteArray(1 + width * 4)
                for (y in 0 until height) {
                    row[0] = 0
                    var off = 1
                    val base = y * width
                    for (x in 0 until width) {
                        val p = argbPixels[base + x]
                        row[off++] = ((p ushr 16) and 0xFF).toByte()
                        row[off++] = ((p ushr 8) and 0xFF).toByte()
                        row[off++] = (p and 0xFF).toByte()
                        row[off++] = ((p ushr 24) and 0xFF).toByte()
                    }
                    z.write(row)
                }
            }
        }.toByteArray()
        DataOutputStream(file.outputStream().buffered()).use { out ->
            out.write(byteArrayOf(137.toByte(), 80, 78, 71, 13, 10, 26, 10))
            chunk(out, "IHDR", ihdr)
            chunk(out, "IDAT", idat)
            chunk(out, "IEND", ByteArray(0))
        }
    }
}
