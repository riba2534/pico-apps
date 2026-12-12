package com.riba2534.abyssalgarden

import com.riba2534.abyssalgarden.garden.DetailTier
import com.riba2534.abyssalgarden.garden.LeviathanOrbit
import com.riba2534.abyssalgarden.garden.TourSpline
import com.riba2534.abyssalgarden.garden.Vec3
import com.riba2534.abyssalgarden.garden.Viewpoints
import com.riba2534.abyssalgarden.render.AbymPayload
import com.riba2534.abyssalgarden.render.BinaryMeshLoader
import com.riba2534.abyssalgarden.render.CellDisplay
import com.riba2534.abyssalgarden.render.ReefCell
import com.riba2534.abyssalgarden.render.ReefVisibility
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.*
import org.junit.Test

class ReefReliefTest {
    private fun records(asset: String) = BinaryMeshLoader.records(asset,
        File("src/main/assets/abyssal/$asset.bin").readBytes())

    private fun AbymPayload.vertices(check: (FloatArray) -> Unit) {
        val raw = ByteBuffer.wrap(rawBytes).order(ByteOrder.LITTLE_ENDIAN)
        val v = FloatArray(strideBytes / 4)
        repeat(vertexCount) { i ->
            for (j in v.indices) v[j] = raw.getFloat(vertexByteOffset + i * strideBytes + j * 4)
            check(v)
        }
    }

    @Test fun farLeavesRetainEndpointsStipesAndWaveSeeds() {
        val parts = records("kelp_core")
        assertEquals(221946, parts.filterNot { it.distant }.sumOf { it.indexCount / 3 })
        assertEquals(36, parts.count { it.distant })
        for ((i, far) in parts.withIndex()) {
            if (!far.distant) continue
            val near = parts[i-1]
            assertFalse(near.distant)
            fun anchors(mesh: AbymPayload): List<Int> = buildList {
                mesh.vertices { v ->
                    val stem = abs(v[6] * 12f - 1f) < .01f
                    if (stem || (abs(v[10]) == 1f && (v[11] == 0f || v[11] == 1f)))
                        add(v.contentHashCode())
                }
            }
            assertEquals(anchors(near), anchors(far))
            assertTrue(far.indexCount < near.indexCount)
            val point = Vec3(near.centerX,near.centerY,near.centerZ)
            val cell = ReefCell(near,far,0,132f,point,45f) { _,_ -> CellDisplay {} }
            fun count(d: Float) = cell.update(point + Vec3(near.halfX+d,0f,0f),DetailTier.HIGH,Vec3.ZERO)
            cell.apply { if (deferredTriangles > 0) prepareAlternate() }
            assertEquals(near.indexCount/3,count(44.9f))
            assertEquals(far.indexCount/3,count(45.1f))
            assertEquals(far.indexCount/3,count(40.1f))
            assertEquals(near.indexCount/3,count(39.9f))
            assertEquals(near.indexCount/3, cell.update(point,DetailTier.HIGH,Vec3.FORWARD))
        }
    }

    @Test fun wormCrownsStayInTheOriginalReefCells() {
        val roots = mutableMapOf<Float, Int>()
        for ((asset, cells) in listOf("reef_micro_core" to 5, "reef_micro_extra" to 4)) {
            val parts = records(asset)
            assertEquals(cells * 2, parts.size)
            parts.forEachIndexed { i, mesh ->
                assertEquals(i % 2 == 1, mesh.distant)
                assertTrue(mesh.vertexCount <= 65535 && mesh.indexCount <= 30000 * 3)
                assertEquals(mesh.indexCount * 2, mesh.indexByteLength)
                val indices = ByteBuffer.wrap(mesh.rawBytes).order(ByteOrder.LITTLE_ENDIAN)
                indices.position(mesh.indexByteOffset)
                repeat(mesh.indexCount) {
                    assertTrue((indices.short.toInt() and 65535) < mesh.vertexCount)
                }
                if (!mesh.distant) mesh.vertices { v ->
                    if (v[6] == 9f / 12f) {
                        val seed = v[7]
                        // Each refined vane has a single root at the shaft.
                        val root = v[10] == 2.6f && v[8] == .815f
                        roots[seed] = (roots[seed] ?: 0) + if (root) 1 else 0
                    }
                }
            }
        }
        // Four worms per colony. The distant sites retain the original ribbon.
        assertEquals(mapOf(0 to 77, 144 to 23, 180 to 8), roots.values.groupingBy { it }.eachCount())
    }

    @Test fun curledCrownsDoNotCullTheirNeighboursEarlyOnEitherLeg() {
        val route = TourSpline()
        val start = route.sampleAtTime(0f).position
        // These two tiles used to lose a few centimetres of coverage when
        // replacing the ribbon by individual vanes. Both contain other life.
        val visible = mutableSetOf<String>()
        fun tile(asset: String, index: Int, tier: Int): ReefCell {
            val meshes = records(asset)
            return ReefCell(meshes[index], meshes[index + 1], tier, 86f, start) { _, shown ->
                if (shown) visible.add(asset)
                CellDisplay { if (it) visible.add(asset) else visible.remove(asset) }
            }
        }
        val cells = listOf(tile("reef_micro_core", 2, 0), tile("reef_micro_extra", 6, 1))
        val visibility = ReefVisibility(cells, start)
        for (frame in 0..3396) {
            val pose = route.sampleAtTime(frame / 30f)
            val forward = Vec3(sin(pose.yaw), 0f, -cos(pose.yaw))
            visibility.updateCells(pose.position, DetailTier.HIGH, forward)
            when (frame) {
                1429, 3249 -> assertTrue("core at frame $frame", "reef_micro_core" in visible)
                3396 -> assertTrue("extra at frame $frame", "reef_micro_extra" in visible)
            }
        }
    }

    @Test fun opticalDepthAndBubbleSupportAreBakedIntoTheShippedGeometry() {
        fun curve(x:Float): Float {
            val t=x.coerceIn(0f,1f)
            return t*t*(3-2*t)
        }
        var particles = 0
        records("bubbles").forEach { mesh -> mesh.vertices { v ->
            val radius = .9f + .07f * curve((v[7]-.04f)/.18f)
            assertEquals(radius+.001f,abs(v[10]),.00001f)
            assertEquals(abs(v[10]),abs(v[11]))
            particles++
        } }
        assertEquals(1417*4,particles)
        assertTrue(records("glints").size>1)
        var dense = 0
        val patrol = List(920) { LeviathanOrbit.evaluate(it * .1f).position }
        var feathered = 0
        records("god_rays").forEach { mesh -> mesh.vertices { v ->
            val d = v[9]
            assertTrue(d in 0f..0.92f)
            val trans = if (d==.92f) 0f else v[7]*curve(d/.2f)*curve((1-d)/.72f)*
                Math.pow(2.0,.011*v[1]).toFloat()
            val gain = if (v[8] == .24795334f && (d == .29f || d == .43f)) {
                val point = Vec3(v[0], v[1], v[2])
                val distance = patrol.minOf { (it - point).length() }
                feathered++
                .12f + .88f * curve((distance - 6.5f) / 2.8f)
            } else 1f
            assertEquals(trans * gain, v[12], .00001f)
            if (v[12]>.1f) dense++
        } }
        assertEquals(38, feathered) // Includes four copies at the cell boundary.
        assertTrue(dense>1000)
    }

    @Test fun bloomLooksAtLivingCoralWithoutTurningEitherEye() {
        val hull = records("shipwreck").single()
        val b = ByteBuffer.wrap(hull.rawBytes).order(ByteOrder.LITTLE_ENDIAN)
        val points = ArrayList<Vec3>()
        val ids = ArrayList<Int>()
        hull.vertices { v ->
            points.add(Vec3(v[0],v[1],v[2]))
            ids.add((v[6]*12+.5f).toInt())
        }
        val rot = Viewpoints.SHIPWRECK_ROTATION
        val inv = com.riba2534.abyssalgarden.garden.Quat(-rot.x,-rot.y,-rot.z,rot.w)
        val ray = inv.rotate(Vec3(-19f,0f,-17f).normalized())
        val right = inv.rotate(Vec3(17f,0f,-19f).normalized())
        for (h in listOf(-.2f,0f,.2f)) for (x in listOf(-.032f,0f,.032f)) {
            val eye=Vec3(.01804f,-2.2926f,2.78697f)+right*x+inv.rotate(Vec3.UP)*h
            b.position(hull.indexByteOffset)
            fun index() = if (hull.indexByteLength==hull.indexCount*2) b.short.toInt() and 65535 else b.int
            var nearest=Float.POSITIVE_INFINITY
            var material=-1
            repeat(hull.indexCount/3) {
                val i=index()
                val a=points[i]
                val e=points[index()]-a
                val f=points[index()]-a
                val normal=ray cross f
                val det=e dot normal
                if (abs(det)<1e-8f) return@repeat
                val s=eye-a
                val q=s cross e
                val u=(s dot normal)/det
                val v=(ray dot q)/det
                val d=(f dot q)/det
                if (u>=0 && v>=0 && u+v<=1 && d>0 && d<nearest) {
                    nearest=d
                    material=ids[i]
                }
            }
            // At the centre the coral now has a shaded skeleton (4) and
            // separate live cups (5). Check the illuminated tips as well
            // as the first surface, for both eyes at each seated height.
            assertTrue(material == 4 || material == 5)
            assertTrue(nearest in 1.5f..2.35f)
            val hit = eye + ray * nearest
            assertTrue(points.indices.count {
                ids[it] == 5 && (points[it] - hit).lengthSq() < .22f*.22f
            } >= 60)
        }
    }

    @Test fun timberReliefAndTwinDeadlights() {
        val ports = intArrayOf(0,0)
        val rings = List(2) { mutableSetOf<Int>() }
        val grain = mutableSetOf<Int>()
        val hull = records("shipwreck").single()
        assertTrue(hull.vertexCount < 65536 && hull.indexCount <= 82364 * 3)
        hull.vertices { v ->
            if (abs(v[1]+1.2f)<.21f && v[2] in -1.90f..-1.86f && abs(abs(v[0])-.92f)<.18f &&
                abs(v[6]*12-7)<.01f && v[8] in .60f..<.73f) {
                // Use the glass response without selecting any lantern note.
                assertTrue(v[7] < .92f && (1..3).all { abs(v[7]*4-it) > .38f })
                val side = if (v[0]<0) 0 else 1
                ports[side]++
                rings[side] += (v[2]*1000).toInt()
            }
            if (v[7]==.12f && v[9]<.60f && v[2] in -1.85f..-1.82f) grain += (v[8]*100).toInt()
        }
        assertArrayEquals(intArrayOf(201,201), ports)
        assertTrue(rings[0] == rings[1] && rings[0].size == 6)
        assertTrue(grain.size >= 24)
    }

    @Test fun liveCoralReachesBothSidesOfTheHatch() {
        val fans=intArrayOf(0,0)
        val body=intArrayOf(0,0)
        records("shipwreck").single().vertices { v ->
            if (abs(v[6]*12f-5)<.01f && v[2] in 1.5f..4.8f && v[1] in -2.5f..-.7f) {
                assertTrue(abs(v[0])>1.05f)
                assertTrue(v[8] < .6f)
                fans[if (v[0]<0) 0 else 1]++
            }
            // The cabinet's oxidized trim also uses the porous surface.
            if (abs(v[6]*12f-4)<.01f && v[7]!=.043f) {
                assertTrue(v[7]==.166f || v[7]==.229f)
                assertTrue(abs(v[0])>1.05f)
                body[if (v[0]<0) 0 else 1]++
            }
        }
        assertTrue(fans[0]>400 && fans[0]==fans[1])
        assertTrue(body[0]>fans[0] && body[0]==body[1])
    }

    @Test fun whaleEyesAreEmbeddedOnBothFlanks() {
        val eyes = intArrayOf(0,0)
        var noseRadius = 0f
        records("leviathan").single().vertices { v ->
            if (abs(abs(v[10]-.5f)-.26f)<.014f && abs(v[11]-.157f)<.006f) {
                assertEquals((13.5f-v[2])/28f,v[9],.00001f)
                eyes[if (v[0]<0) 0 else 1]++
            }
            if (v[2] in 13.42f..13.45f) noseRadius = maxOf(noseRadius,abs(v[0]))
        }
        assertTrue(eyes[0] >= 40 && eyes[0]==eyes[1])
        assertTrue(noseRadius > .34f)
    }
}
