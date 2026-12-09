package com.riba2534.oilpaint3d

import com.riba2534.oilpaint3d.audio.SpatialAudioMath
import com.riba2534.oilpaint3d.interaction.AutumnVortexState
import com.riba2534.oilpaint3d.oil.*
import com.riba2534.oilpaint3d.render.BrushAtlas
import com.riba2534.oilpaint3d.render.StrokeMeshBuilder
import com.riba2534.oilpaint3d.scene.AuroraCabinBuilder
import com.riba2534.oilpaint3d.scene.AuroraSceneBuilder
import com.riba2534.oilpaint3d.scene.AutumnSceneBuilder
import com.riba2534.oilpaint3d.scene.WandererBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.util.zip.CRC32
import java.util.zip.Deflater
import kotlin.math.abs

class OilPaintWonderTest {

    @Test
    fun brushAtlasPreservesZeroBlackFringeCreamBleedAndRichImpastoDetail() {
        // Curved brushes 3 and 7 MUST bend oppositely (fixes legacy same-direction bend bug)
        assertTrue("cell 3 bends right (+)", BrushShape.bendForCell(3) > 0.2f)
        assertTrue("cell 7 bends left (-)", BrushShape.bendForCell(7) < -0.2f)

        val cellSz = 128
        val raw = BrushAtlas.renderPixelsSync(impastoCellSize = cellSz, glowCellSize = 64)
        assertEquals(cellSz * BrushAtlas.COLS, raw.impastoWidth)
        assertEquals(cellSz * BrushAtlas.ROWS, raw.impastoHeight)

        var transparentCount = 0
        var opaqueCount = 0
        for (px in raw.impastoPixels) {
            val a = (px ushr 24) and 0xFF
            if (a == 0) {
                transparentCount++
                assertEquals(
                    "every transparent pixel must keep exact warm cream edge-bleed RGB (zero black fringe!)",
                    BrushAtlas.EDGE_BLEED_TRANSPARENT,
                    px,
                )
            } else {
                opaqueCount++
                assertEquals("passing impasto pixels stay binary A=255 for 100% brightness", 0xFF, a)
            }
        }
        assertTrue("atlas contains both stroke interior ($opaqueCount) and margin ($transparentCount)", opaqueCount > 10_000 && transparentCount > 10_000)

        // Verify every one of the 8 cells shows tangible bristle/ridge luminance spread inside the stroke
        for (cell in 0 until 8) {
            val ox = (cell % BrushAtlas.COLS) * cellSz
            val oy = (cell / BrushAtlas.COLS) * cellSz
            var minLuma = 255
            var maxLuma = 0
            var cellOpaque = 0
            for (y in 0 until cellSz) {
                val rowOff = (oy + y) * raw.impastoWidth + ox
                for (x in 0 until cellSz) {
                    val px = raw.impastoPixels[rowOff + x]
                    if (((px ushr 24) and 0xFF) == 0xFF) {
                        cellOpaque++
                        val r = (px ushr 16) and 0xFF
                        val g = (px ushr 8) and 0xFF
                        val b = px and 0xFF
                        val luma = (r * 3 + g * 6 + b) / 10
                        if (luma < minLuma) minLuma = luma
                        if (luma > maxLuma) maxLuma = luma
                    }
                }
            }
            assertTrue("cell $cell has healthy paint fill ($cellOpaque)", cellOpaque > cellSz * cellSz / 7)
            assertTrue("cell $cell shows crisp bristle/impasto ridge contrast ($minLuma..$maxLuma)", maxLuma - minLuma >= 18)
        }

        // Glow atlas cell 6 star twinkle center is bright & corners fall to 0
        val gSz = 64
        val c6Center = raw.glowPixels[(gSz + gSz / 2) * raw.glowWidth + (2 * gSz + gSz / 2)] and 0xFF
        val c6Corner = raw.glowPixels[(gSz + 1) * raw.glowWidth + (2 * gSz + 1)] and 0xFF
        assertTrue("glow cell 6 star center bright ($c6Center)", c6Center > 190)
        assertTrue("glow cell 6 corner soft zero ($c6Corner)", c6Corner <= 5)
    }

    @Test
    fun wandererBuilderProducesPivotedCloakAndDriftFreeLantern() {
        val aurora = WandererBuilder.build(SceneId.AURORA)
        assertTrue("cloak solid present", aurora.cloakSolid.vertexCount > 200)
        assertTrue("cloak dabs richly layered", aurora.cloakDabs.vertexCount > 1000)
        assertTrue("cloak top sits near local pivot y=0", abs(aurora.cloakSolid.maxY) < 0.15f)
        assertTrue("cloak hem drapes downward near -1.1m", aurora.cloakSolid.minY < -0.95f)

        val glow = aurora.lanternGlow
        val pool = aurora.lanternSnowPool
        assertNotNull("aurora wanderer has pivoted lantern glow", glow)
        assertNotNull("aurora wanderer has separate grounded snow light pool", pool)
        val gc = glow!!.boundsCenter()
        assertTrue("lantern glow centered around local (0,0,0) for zero pivot drift: $gc", gc.length() < 0.25f)
        assertTrue("snow light pool stays near ground y~0.1", pool!!.boundsCenter().y in 0.0f..0.3f)

        val autumn = WandererBuilder.build(SceneId.AUTUMN)
        assertNull("autumn wanderer has no lantern glow", autumn.lanternGlow)
        assertNull("autumn wanderer has no lantern snow pool", autumn.lanternSnowPool)
    }

    @Test
    fun auroraCabinAtelierAndDynamicWonderPoolsMaintainExactVertexCountsAndClearance() {
        val terrain = AuroraTerrain(gridSize = 97)
        val cabin = AuroraCabinBuilder.build(terrain)
        assertTrue("cabin solid geometry enriched", cabin.solid.vertexCount > 1500)
        assertTrue("cabin strokes richly painted", cabin.strokes.vertexCount > 8000)
        assertTrue("cabin translucent frosted windows built", cabin.translucentFrost.vertexCount > 40)
        assertTrue("sleeping breathing ginger cat built", cabin.catSolid.vertexCount > 100 && cabin.catStrokes.vertexCount > 100)
        assertEquals("6 dynamic cabin candle flames registered", 6, cabin.candlePositions.size)

        // NE quilt bed & NW painter's easel colliders block overlaps while leaving insideVp & north sprint clear
        val bedOverlap = terrain.resolveCollisions(terrain.cabin.x + 1.95f, terrain.cabin.z - 1.86f, 0.32f)
        assertTrue("NE quilt bed collider pushes player clear", abs(bedOverlap.x - (terrain.cabin.x + 1.95f)) + abs(bedOverlap.y - (terrain.cabin.z - 1.86f)) > 0.2f)
        val easelOverlap = terrain.resolveCollisions(terrain.cabin.x - 1.35f, terrain.cabin.z - 1.48f, 0.32f)
        assertTrue("NW easel collider pushes player clear", abs(easelOverlap.x - (terrain.cabin.x - 1.35f)) + abs(easelOverlap.y - (terrain.cabin.z - 1.48f)) > 0.2f)

        // Verify all 3 new Aurora dynamic wonder pools preserve exact fixed vertex counts & finite positions
        val skySeeds = AuroraSceneBuilder.buildSkyWonderSeeds()
        val skyBuilder = StrokeMeshBuilder(AuroraSceneBuilder.SKY_WONDER_QUADS)
        for (t in floatArrayOf(0f, 3.7f, 11.2f)) {
            AuroraSceneBuilder.updateSkyWonder(skyBuilder, skySeeds, t, initial = t == 0f)
            assertEquals("sky wonder exact vertex count", AuroraSceneBuilder.SKY_WONDER_QUADS * 4, skyBuilder.vertexCount)
            assertAllFinite(skyBuilder)
        }

        val hearthSeeds = AuroraSceneBuilder.buildHearthSeeds()
        val hearthBuilder = StrokeMeshBuilder(AuroraSceneBuilder.HEARTH_DUST_QUADS)
        for ((eye, t) in listOf(terrain.spawn to 0f, (terrain.cabin + Vec3(1.2f, 1.5f, 0f)) to 4.2f)) {
            AuroraSceneBuilder.updateHearthAndIceDust(
                hearthBuilder, hearthSeeds, terrain, cabin.fireCenter, cabin.candlePositions,
                eyePos = eye, lampPos = eye, time = t, initial = t == 0f,
            )
            assertEquals("hearth & ice dust exact vertex count", AuroraSceneBuilder.HEARTH_DUST_QUADS * 4, hearthBuilder.vertexCount)
            assertAllFinite(hearthBuilder)
        }

        val smokeBuilder = StrokeMeshBuilder(AuroraSceneBuilder.SMOKE_STEAM_QUADS)
        for ((eye, t) in listOf(terrain.spawn to 0f, (terrain.cabin + Vec3(1f, 1.4f, 0f)) to 6.5f)) {
            AuroraSceneBuilder.updateSmokeAndSteam(smokeBuilder, cabin.chimneyTop, cabin.mugSteamOrigin, eye, t, initial = t == 0f)
            assertEquals("chimney smoke & mug steam exact vertex count", AuroraSceneBuilder.SMOKE_STEAM_QUADS * 4, smokeBuilder.vertexCount)
            assertAllFinite(smokeBuilder)
        }
    }

    @Test
    fun autumnStreamBridgeAndDynamicBirdsDustMaintainExactVertexCountsAndWalkability() {
        val terrain = AutumnTerrain(gridSize = 97)
        val bridgeVp = terrain.viewpoints.firstOrNull { it.id == "bridge" }
        assertNotNull("curated 清溪木桥 viewpoint present", bridgeVp)

        // Bridge viewpoint sits clear of tree collisions
        val resolvedVp = terrain.resolveCollisions(bridgeVp!!.x, bridgeVp.z, WandererLocomotion.PLAYER_RADIUS)
        assertEquals(bridgeVp.x, resolvedVp.x, 0.02f)
        assertEquals(bridgeVp.z, resolvedVp.y, 0.02f)

        // Bridge deck rises cleanly above the brook water and triggers wood footstep surface!
        val bc = AutumnTerrain.BRIDGE_CENTER
        assertTrue("bridge center recognized as bridge", terrain.isOnBridge(bc.x, bc.y))
        assertTrue("bridge center triggers wood footsteps", terrain.isOnWoodSurface(bc.x, bc.y))
        assertFalse("spawn trail is leaf carpet, not wood", terrain.isOnWoodSurface(terrain.spawn.x, terrain.spawn.z))
        val deckH = terrain.heightAt(bc.x, bc.y)
        val waterH = terrain.streamWaterHeightAt(bc.x, bc.y)
        assertTrue("arched bridge deck ($deckH) sits cleanly above brook water ($waterH)", deckH > waterH + 0.55f)

        // Stream flows naturally downhill from WNW spring (u=0) to SE woodland basin (u=1)
        val (pStart, _) = terrain.sampleStream(0f)
        val (pEnd, _) = terrain.sampleStream(1f)
        assertTrue(
            "stream flows downhill from spring to basin",
            terrain.streamWaterHeightAt(pStart.x, pStart.y) > terrain.streamWaterHeightAt(pEnd.x, pEnd.y) + 1.5f,
        )

        // Verify both new Autumn dynamic wonder pools preserve exact fixed vertex counts & finite positions
        val birdSeeds = AutumnSceneBuilder.buildBirdSeeds()
        val streamSeeds = AutumnSceneBuilder.buildStreamDriftSeeds()
        val livingBuilder = StrokeMeshBuilder(AutumnSceneBuilder.AUTUMN_LIVING_QUADS)
        for (t in floatArrayOf(0f, 5.4f, 18.9f)) {
            AutumnSceneBuilder.updateLivingStreamAndBirds(livingBuilder, birdSeeds, streamSeeds, terrain, t, initial = t == 0f)
            assertEquals("birds & stream drift exact vertex count", AutumnSceneBuilder.AUTUMN_LIVING_QUADS * 4, livingBuilder.vertexCount)
            assertAllFinite(livingBuilder)
        }
        val nearestBird = AutumnSceneBuilder.nearestBirdPosition(birdSeeds, 5.4f, terrain.spawn)
        assertTrue("nearest soaring bird position finite & elevated", nearestBird.isFinite() && nearestBird.y > 4f)

        val dustSeeds = List(AutumnSceneBuilder.SUNBEAM_DUST_COUNT + AutumnSceneBuilder.STREAM_CAUSTIC_COUNT) { id ->
            val r = OilHash.hash4(id * 1.97f + 41f)
            val q = OilHash.hash4(id * 3.11f + 7f)
            AutumnSceneBuilder.FallingLeafSeed(r.x, r.y, r.z, r.w, q.x, q.y, q.z, q.w)
        }
        val dustBuilder = StrokeMeshBuilder(AutumnSceneBuilder.AUTUMN_DUST_QUADS)
        val activeVortex = AutumnVortexState(active = true, center = terrain.spawn, strength = 0.85f, sweepDir = Vec3.FORWARD, spinPhase = 2.4f)
        for ((vortex, t) in listOf(null to 0f, activeVortex to 3.2f)) {
            AutumnSceneBuilder.updateSunbeamDustAndCaustics(dustBuilder, dustSeeds, terrain, terrain.spawn, t, initial = t == 0f, vortexState = vortex)
            assertEquals("sunbeam dust & stream caustics exact vertex count", AutumnSceneBuilder.AUTUMN_DUST_QUADS * 4, dustBuilder.vertexCount)
            assertAllFinite(dustBuilder)
        }
    }

    @Test
    fun spatialAudioProximityAttenuationAndStereoPanWorkNaturally() {
        // Hearth crackle peaks beside fireplace indoors, softens outdoors, zero far away
        val nearFire = SpatialAudioMath.hearthProximityGain(1.1f, indoors = true)
        val midRoom = SpatialAudioMath.hearthProximityGain(3.8f, indoors = true)
        val doorway = SpatialAudioMath.hearthProximityGain(4.0f, indoors = false)
        val farOut = SpatialAudioMath.hearthProximityGain(20.0f, indoors = false)
        assertTrue("hearth loud beside fire ($nearFire)", nearFire > 0.75f)
        assertTrue("hearth warmer indoors than outside ($midRoom > $doorway)", midRoom > doorway)
        assertEquals("hearth silent far outdoors", 0f, farOut, 1e-5f)
        assertEquals("NaN distance safely zero", 0f, SpatialAudioMath.hearthProximityGain(Float.NaN, true), 1e-5f)

        // Brook babble strong on wooden bridge, tapers smoothly to 0 beyond 24.5m
        val onBridge = SpatialAudioMath.streamProximityGain(1.5f)
        val midWoods = SpatialAudioMath.streamProximityGain(12.0f)
        val farWoods = SpatialAudioMath.streamProximityGain(28.0f)
        assertTrue("stream vivid on bridge ($onBridge)", onBridge > 0.70f)
        assertTrue("stream fades monotonically", onBridge > midWoods && midWoods > farWoods)
        assertEquals("stream silent beyond 24.5m", 0f, farWoods, 1e-5f)

        // Head-tracked stereo L/R panning
        val listener = Vec3(0f, 1.5f, 0f)
        val rightAxis = Vec3(1f, 0f, 0f)
        val panLeft = SpatialAudioMath.stereoPan(listener, rightAxis, Vec3(-5f, 1.5f, 0f))
        val panRight = SpatialAudioMath.stereoPan(listener, rightAxis, Vec3(5f, 1.5f, 0f))
        val panAhead = SpatialAudioMath.stereoPan(listener, rightAxis, Vec3(0f, 1.5f, -5f))
        assertEquals(-1f, panLeft, 1e-4f)
        assertEquals(1f, panRight, 1e-4f)
        assertEquals(0f, panAhead, 1e-4f)
        val (lL, lR) = SpatialAudioMath.stereoVolumes(0.8f, panLeft)
        val (rL, rR) = SpatialAudioMath.stereoVolumes(0.8f, panRight)
        assertTrue("left source louder in left ear ($lL > $lR)", lL > lR * 1.8f)
        assertTrue("right source louder in right ear ($rR > $rL)", rR > rL * 1.8f)
    }

    /**
     * Opt-in offline visual inspection exporter: when `-Doilpaint.exportAtlasDir=/path` is passed,
     * renders the FULL 512px production BrushAtlas (2048x1024 impasto + 1024x512 glow) into a
     * composite `atlas_check.png` over dark slate & warm canvas backdrops for human/agent pixel audit!
     */
    @Test
    fun exportProductionAtlasPngWhenRequested() {
        val dirPath = System.getProperty("oilpaint.exportAtlasDir")
            ?: System.getenv("OILPAINT_EXPORT_ATLAS_DIR")
            ?: return
        val outDir = File(dirPath).apply { mkdirs() }
        val raw = BrushAtlas.renderPixelsSync(impastoCellSize = 512, glowCellSize = 256)

        // Composite sheet (2048 x 1560):
        // - Top (2048x1024): all 8 ultra-HD 512px impasto cells composited over dark-slate checkerboard
        // - Bottom-left (1024x512): GlowAtlas 1024x512 tinted aurora-emerald/warm-gold on black
        // - Bottom-right (1024x512): RAW unmasked RGB of impasto atlas proving A=0 exterior is warm cream (#EEEAE2), ZERO black!
        val outW = raw.impastoWidth
        val gap = 24
        val outH = raw.impastoHeight + gap + raw.glowHeight
        val argb = IntArray(outW * outH) { 0xFF161E28.toInt() }

        for (y in 0 until raw.impastoHeight) {
            val rowOff = y * outW
            for (x in 0 until outW) {
                val px = raw.impastoPixels[rowOff + x]
                val a = (px ushr 24) and 0xFF
                val checker = (((x / 32) + (y / 32)) and 1) == 0
                val bg = if (checker) 0xFF1A2230.toInt() else 0xFF243042.toInt()
                argb[rowOff + x] = if (a == 0xFF) px else bg
            }
        }

        // Crisp 2px grid borders separating all 8 512px cells
        val gridCol = 0xFF6BB8CC.toInt()
        for (c in 1..3) {
            val gx = c * 512
            for (y in 0 until raw.impastoHeight) {
                argb[y * outW + gx - 1] = gridCol
                argb[y * outW + gx] = gridCol
            }
        }
        for (x in 0 until outW) {
            argb[511 * outW + x] = gridCol
            argb[512 * outW + x] = gridCol
        }

        val glowY0 = raw.impastoHeight + gap
        for (y in 0 until raw.glowHeight) {
            val srcOff = y * raw.glowWidth
            val dstOff = (glowY0 + y) * outW
            for (x in 0 until raw.glowWidth) {
                val v = raw.glowPixels[srcOff + x] and 0xFF
                val cell = (y / 256) * 4 + (x / 256)
                val rr = if (cell < 4) (v * 0.28f).toInt() else v
                val gg = if (cell < 4) v else (v * 0.88f).toInt()
                val bb = if (cell < 4) (v * 0.72f).toInt() else (v * 0.45f).toInt()
                argb[dstOff + x] = (0xFF shl 24) or (rr shl 16) or (gg shl 8) or bb
            }
        }

        val bleedX0 = raw.glowWidth
        for (y in 0 until raw.glowHeight) {
            val srcOff = (y * 2) * raw.impastoWidth
            val dstOff = (glowY0 + y) * outW + bleedX0
            for (x in 0 until raw.glowWidth) {
                val px = raw.impastoPixels[srcOff + x * 2]
                argb[dstOff + x] = (0xFF shl 24) or (px and 0x00FFFFFF)
            }
        }

        val outFile = File(outDir, "atlas_check.png")
        writeRgbPng(outFile, outW, outH, argb)
        assertTrue("exported atlas_check.png exists", outFile.exists() && outFile.length() > 50_000)
    }

    private fun writeRgbPng(file: File, width: Int, height: Int, argb: IntArray) {
        val rawBytes = ByteArray(height * (1 + width * 3))
        var dst = 0
        for (y in 0 until height) {
            rawBytes[dst++] = 0 // PNG filter: None
            val rowOff = y * width
            for (x in 0 until width) {
                val px = argb[rowOff + x]
                rawBytes[dst++] = ((px ushr 16) and 0xFF).toByte()
                rawBytes[dst++] = ((px ushr 8) and 0xFF).toByte()
                rawBytes[dst++] = (px and 0xFF).toByte()
            }
        }
        val deflater = Deflater(Deflater.DEFAULT_COMPRESSION)
        deflater.setInput(rawBytes)
        deflater.finish()
        val idatOut = ByteArrayOutputStream(rawBytes.size / 4)
        val tmp = ByteArray(16384)
        while (!deflater.finished()) {
            val count = deflater.deflate(tmp)
            idatOut.write(tmp, 0, count)
        }
        deflater.end()

        fun writeChunk(dos: DataOutputStream, type: String, payload: ByteArray) {
            dos.writeInt(payload.size)
            val tBytes = type.toByteArray(Charsets.US_ASCII)
            dos.write(tBytes)
            dos.write(payload)
            val crc = CRC32().apply { update(tBytes); update(payload) }.value
            dos.writeInt(crc.toInt())
        }

        val ihdr = ByteArrayOutputStream(13).apply {
            DataOutputStream(this).apply {
                writeInt(width)
                writeInt(height)
                writeByte(8) // 8-bit RGB
                writeByte(2) // color type RGB
                writeByte(0); writeByte(0); writeByte(0)
            }
        }.toByteArray()

        file.outputStream().buffered().use { fos ->
            DataOutputStream(fos).use { dos ->
                dos.write(byteArrayOf(137.toByte(), 80, 78, 71, 13, 10, 26, 10))
                writeChunk(dos, "IHDR", ihdr)
                writeChunk(dos, "IDAT", idatOut.toByteArray())
                writeChunk(dos, "IEND", ByteArray(0))
            }
        }
    }

    private fun assertAllFinite(b: StrokeMeshBuilder) {
        val vc = b.vertexCount
        for (i in 0 until vc * 3) {
            assertTrue("pos[$i] must be finite", b.pos[i].isFinite())
            assertTrue("nrm[$i] must be finite", b.nrm[i].isFinite())
        }
        for (i in 0 until vc * 4) {
            assertTrue("col[$i] must be finite", b.col[i].isFinite())
        }
    }
}
