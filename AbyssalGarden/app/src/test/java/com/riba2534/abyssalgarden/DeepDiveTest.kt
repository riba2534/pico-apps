package com.riba2534.abyssalgarden

import com.riba2534.abyssalgarden.garden.*
import com.riba2534.abyssalgarden.garden.ControllerSide.*
import com.riba2534.abyssalgarden.garden.WhaleSong.Stage.*
import com.riba2534.abyssalgarden.render.BinaryMeshLoader
import com.riba2534.abyssalgarden.render.CellDisplay
import com.riba2534.abyssalgarden.render.ReefCell
import com.riba2534.abyssalgarden.render.ReefVisibility
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Test

class DeepDiveTest {
    private val assets = File("src/main/assets/abyssal")
    private fun asset(name: String) = File(assets, "$name.bin").readBytes()
    private val field by lazy { CollisionField.fromBytes(asset("sdf_collision"), asset("obstacles")) }

    @Test fun guidedTourAcrossRealWorld() {
        val spline = TourSpline()
        val swim = SwimPhysics(collisionField = field)
        swim.guidedYaw = true
        swim.setTourEnabled(true)
        var maxYaw = 0f
        var worst = 0f
        var worstAt = 0f
        var closest = Float.POSITIVE_INFINITY
        repeat(10800) {
            val prev = swim.gardenYaw
            swim.step(1f/90, SwimInput(), spline = spline)
            maxYaw = maxOf(maxYaw, abs(wrapAngle(swim.gardenYaw-prev))*90f)
            val err = (swim.position-spline.sampleAtTime(swim.tourTimeSec).position).length()
            if (err > worst) { worst = err; worstAt = swim.tourTimeSec }
            closest = minOf(closest, field.obstacleClearance(swim.position), -field.sample(swim.position)-0.55f)
            if (it % 90 == 0 && err > 0.4f) println("Route error t=${swim.tourTimeSec} err=$err pos=${swim.position}")
        }
        println("Tour maxYaw=$maxYaw worst=$worst t=$worstAt closest=$closest")
        assertTrue(maxYaw < 0.51f)
        assertTrue(worst < 0.5f)
        assertTrue(closest > -0.03f)
        swim.step(1f/90, SwimInput(forward = 0.5f), spline = spline)
        assertTrue(swim.tourCancelledByInputThisStep)
    }

    @Test fun glideFromSanctuaryThroughRealHatch() {
        val swim = SwimPhysics(collisionField = field)
        val song = WhaleSong()
        val dt = 1f/30
        val idle = SwimInput()
        song.start(true)
        swim.jumpToViewpoint(Viewpoints.buildAll().first().copy(position = WhaleSong.sanctuary))
        fun hint() = song.description(swim.position, Vec3.FORWARD, Vec3.RIGHT)
        assertTrue(hint().contains("按扳机"))
        song.probe(swim.position)
        repeat(150) { song.step(dt, swim.position) }
        assertEquals(SECOND, song.stage)
        assertFalse(hint().contains("再次探测"))
        song.probe(swim.position)
        repeat(150) { song.step(dt, swim.position) }
        assertEquals(SECOND, song.stage)
        song.toggleFollow()
        fun travel(frames: Int) {
            repeat(frames) {
                swim.step(dt, idle, assistedVelocity = song.assistedVelocity(swim.position, idle))
                song.step(dt, swim.position)
                if (it % 90 == 0) println("Glide t=${it/30} ${song.stage} waypoint=${song.waypoint} eye=${swim.position}")
            }
        }
        travel(180)
        assertTrue((swim.position - WhaleSong.second).length() < 0.8f)
        assertTrue(song.assisted && hint().contains("再次探测"))
        song.probe(swim.position)
        assertTrue(hint().contains("等待"))
        travel(150)
        assertEquals(GUIDE, song.stage)
        assertTrue((song.fix!! - WhaleSong.hold).length() < 0.002f)
        song.toggleFollow()
        assertNull(song.assistedVelocity(swim.position, SwimInput(vertical = -0.5f)))
        assertFalse(song.following)
        song.toggleFollow()
        travel(1170)
        assertEquals(REPLY, song.stage)
        assertTrue(song.inHold(swim.position))
        assertFalse(song.following)
        assertTrue(field.clearLine(WhaleSong.ship(10f), WhaleSong.hold))
        assertFalse(field.clearLine(WhaleSong.hold, WhaleSong.hold + Viewpoints.SHIPWRECK_ROTATION.rotate(Vec3(10f,0f,0f))))
    }

    @Test fun bloomExitNeedsExplicitConsentAndKeepsRealHeadDirection() {
        for (hz in listOf(30,60,72,90)) {
            val song = WhaleSong()
            val swim = SwimPhysics(collisionField = field)
            val dt = 1f/hz
            val yaw = swim.gardenYaw
            val idle = SwimInput()
            fun go(seconds: Int) {
                repeat(seconds*hz) {
                    swim.step(dt, idle, assistedVelocity = song.assistedVelocity(swim.position,idle))
                    song.step(dt,swim.position)
                    assertEquals(yaw,swim.gardenYaw,.0001f)
                }
            }
            song.start(false)
            song.probe(swim.position)
            go(4)
            song.toggleFollow()
            go(6)
            song.probe(swim.position)
            go(4)
            song.toggleFollow()
            go(29)
            val p=swim.position
            assertEquals(REPLY,song.stage)
            assertEquals(WhaleSong.Cue.AGAIN,song.tap(RIGHT,p))
            assertTrue(song.description(p, Vec3.FORWARD, Vec3.RIGHT).contains("铜灯"))
            go(5)
            song.tap(LEFT,p)
            song.step(1.111f,p)
            song.tap(RIGHT,p)
            song.step(1.377f,p)
            assertEquals(WhaleSong.Cue.COMPLETE,song.tap(LEFT,p))
            go(3)
            assertEquals(p,swim.position)
            assertFalse(song.following)
            assertTrue(song.canExit(p))
            assertTrue(song.description(p,Vec3.FORWARD,Vec3.RIGHT).contains("出舱"))
            assertTrue(field.clearLine(p,WhaleSong.ship(8.5f)))
            song.toggleFollow(p)
            assertNull(song.assistedVelocity(p,SwimInput(strafe=.3f)))
            assertFalse(song.following)
            song.toggleFollow(p)
            go(2)
            song.suspendMovement()
            assertTrue(song.canExit(swim.position))
            song.toggleFollow(swim.position)
            go(16)
            assertTrue((swim.position-WhaleSong.overlook).length()<.46f)
            assertFalse(song.following)
            assertFalse(song.canExit(swim.position))
            assertEquals(BLOOM,song.stage)
            assertEquals(1f,song.signal)
        }
    }

    @Test fun pauseSteerAndReplayOnTheWayToOpenWater() {
        val start = Viewpoints.buildAll(WorldMeta.fromBytes(asset("world_meta"))).first()
        val school = BinaryMeshLoader.records("fish",asset("fish_schools")).takeLast(2)
        val view = Vec3(-19f,0f,-17f).normalized()
        val right = view cross Vec3.UP
        for (hz in listOf(30,60,72,90)) {
            val dt = 1f/hz
            val swim = SwimPhysics(start,field)
            val song = WhaleSong()
            var reference: Vec3? = null
            for (tier in DetailTier.entries) for (interrupted in listOf(false,true)) {
                var shown = false
                val fish = ReefCell(school[0],school[1],0,138f,start.position) { _, initial ->
                    if (initial) shown = true
                    CellDisplay { shown = it }
                }
                swim.jumpToViewpoint(start)
                swim.slowSwim = interrupted
                song.start(interrupted)
                assertEquals(0,song.mistakes)
                assertNull(song.fix)
                assertEquals(0f,song.signal)
                fun run(frames: Int, input: SwimInput = SwimInput()) {
                    repeat(frames) {
                        val p = swim.position
                        swim.step(dt,input,assistedVelocity = song.assistedVelocity(p,input))
                        song.step(dt,swim.position)
                        fish.update(swim.position,tier,view)
                        if (song.stage == BLOOM) {
                            assertEquals(0f,swim.lastCollisionStrength,.0001f)
                            assertTrue((p-swim.position).length() <= 4.21f*dt)
                            assertEquals(start.yaw,swim.gardenYaw,.0001f)
                        }
                    }
                }
                song.probe(swim.position)
                run(4*hz)
                song.toggleFollow()
                run(6*hz)
                song.probe(swim.position)
                run(4*hz)
                song.toggleFollow()
                run(29*hz)
                assertEquals(REPLY,song.stage)
                song.tap(LEFT,swim.position)
                run((hz * if (interrupted) 1.34 else .86).toInt())
                song.tap(if (interrupted) LEFT else RIGHT,swim.position)
                run((hz * if (interrupted) .86 else 1.34).toInt())
                assertEquals(WhaleSong.Cue.COMPLETE,song.tap(LEFT,swim.position))
                song.toggleFollow(swim.position)
                if (interrupted) {
                    run(7*hz)
                    song.suspendMovement()
                    swim.stopVelocity()
                    val paused = swim.position
                    run(hz)
                    assertEquals(paused,swim.position)
                    song.toggleFollow(paused)
                    run(2*hz)
                    val before = swim.position
                    run(hz/3,SwimInput(strafe=.36f))
                    assertFalse(song.following)
                    run(hz)
                    assertTrue(((swim.position-before) dot right) > .04f)
                    assertTrue(song.canExit(swim.position))
                    song.toggleFollow(swim.position)
                    assertTrue(song.following)
                    assertNotEquals(WhaleSong.hold,song.destination)
                }
                run(18*hz)
                assertFalse(song.following)
                assertFalse(song.canExit(swim.position))
                assertTrue(shown)
                val stop = swim.position
                assertTrue((stop-WhaleSong.overlook).length() < .46f)
                for (eye in listOf(stop-right*.032f,stop+right*.032f)) {
                    assertTrue(field.clearLine(eye,eye+view*18f))
                }
                if (reference == null) reference = stop
                assertTrue((stop-reference).length() < .04f)
                song.leave()
                swim.stopVelocity()
                run(2*hz)
                assertEquals(stop,swim.position)
            }
        }
    }

    @Test fun wrongAnswersMissedBeatAndReplayWithOneController() {
        val song = WhaleSong()
        val hold = WhaleSong.hold
        fun listen() {
            repeat(450) { song.step(0.01f,hold) }
            assertEquals(REPLY, song.stage)
        }
        fun begin(single: Boolean) {
            song.start(single)
            song.probe(WhaleSong.sanctuary)
            song.step(5f, WhaleSong.sanctuary)
            song.probe(WhaleSong.second)
            song.step(5f, WhaleSong.second)
            assertEquals(GUIDE, song.stage)
            listen()
        }
        begin(false)
        assertEquals(WhaleSong.Cue.AGAIN, song.tap(RIGHT,hold))
        listen()
        assertEquals(WhaleSong.Cue.LOW, song.tap(LEFT,hold))
        assertEquals(WhaleSong.Cue.AGAIN, song.step(2f,hold))
        listen()
        assertEquals(2, song.mistakes)
        song.tap(LEFT,hold)
        song.step(0.86f,hold)
        song.tap(RIGHT,hold)
        song.step(1.34f,hold)
        assertEquals(WhaleSong.Cue.COMPLETE, song.tap(LEFT,hold))
        song.step(3f,hold)
        assertEquals(1f, song.signal)
        begin(true)
        assertEquals(WhaleSong.Cue.HIGH, song.tap(LEFT,hold))
        song.step(1.34f,hold)
        song.tap(LEFT,hold)
        song.step(0.86f,hold)
        assertEquals(WhaleSong.Cue.COMPLETE, song.tap(LEFT,hold))
        song.leave()
        assertEquals(FREE,song.stage)
        assertEquals(0f,song.signal)
    }

    @Test fun movingWhaleCrossesTwoWavesAndReplacementDoesNotDropEcho() {
        val sonar = SonarSystem()
        val echoes = mutableListOf<SonarEchoEvent>()
        val hits = mutableListOf<SonarEchoEvent>()
        assertTrue(sonar.trigger(LEFT,Vec3.ZERO,false))
        assertTrue(sonar.trigger(RIGHT,Vec3.ZERO,false))
        repeat(150) {
            if (it == 40) assertTrue(sonar.trigger(LEFT,Vec3.ZERO,false))
            val p = Vec3(if (it < 46) 26f else 14f,0f,0f)
            sonar.step(0.02f, emptyArray(), echoes, p, Vec3(18f,0f,0f))
            hits += echoes.filter { e -> e.kind == SonarEchoKind.LEVIATHAN }
            if (it == 46) assertEquals(2,hits.size)
        }
        assertEquals(3,hits.size)
        assertEquals(setOf(LEFT,RIGHT),hits.take(2).map { it.sourceSide }.toSet())
        assertTrue(hits.all { it.pan == -0.8f })
    }

    @Test fun bothMotorsReceiveTheDelayedRipple() {
        val haptic = HapticChoreographer()
        val pulses = mutableListOf<HapticPulse>()
        val delayed = mutableListOf<ControllerSide>()
        haptic.triggerSonarLaunch(LEFT)
        haptic.triggerSonarLaunch(RIGHT)
        repeat(30) {
            haptic.step(0.01f,0f,0f,0f,false,false,pulses)
            delayed += pulses.filter { it.frequencyHz == 240 }.map { it.side }
        }
        assertEquals(listOf(LEFT,RIGHT), delayed)
    }

    @Test fun slowSwimAndSixDegreeSnapPivot() {
        val swim = SwimPhysics()
        swim.slowSwim = true
        repeat(60) { swim.step(1f/60,SwimInput(forward = 1f)) }
        assertEquals(1.25f,swim.speed,0.001f)
        swim.stopVelocity()
        val anchor = Vec3(0.19f,1.52f,0.44f)
        val room = Vec3(0.4f,-0.77f,0.32f)
        fun xf() = WorldStageTransform.fromCamera(swim.position, swim.gardenYaw, anchor, 0.3f)
        val eye = xf().stageToGardenPos(anchor+room)
        assertEquals(room.length(), (eye-swim.position).length(), 1e-5f)
        swim.step(1f/60, SwimInput(snapTurnDeltaRad = 0.523599f), trackedOffset = xf().stageToGardenDir(room))
        assertTrue((xf().stageToGardenPos(anchor+room)-eye).length() < 1e-5f)
    }

    @Test fun rimAndTentacleRootsCoincideAndMetadataMatchesAllBells() {
        val world = WorldMeta.fromBytes(asset("world_meta"))
        assertEquals(7, world.vents.size)
        assertEquals(38, world.bells.size)
        val heads = mutableSetOf<Float>()
        var roots = 0
        for (name in listOf("jellyfish","jellyfish_bg")) {
            val data = asset(name)
            val b = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
            for (mesh in BinaryMeshLoader.records(name,data)) {
                val rim = mutableSetOf<Pair<Float,Vec3>>()
                repeat(mesh.vertexCount) { i ->
                    b.position(mesh.vertexByteOffset + mesh.strideBytes*i)
                    val p = Vec3(b.float,b.float,b.float)
                    b.position(b.position()+16)
                    val phase = b.float
                    val part = b.float
                    val v = b.float
                    if (part == 0f && v == 1f) rim.add(phase to p)
                    if (part > 0.9f && v == 0f) {
                        assertTrue(phase to p in rim)
                        roots++
                    }
                    if (part == 0f && v == 0f) {
                        val match = world.phases.indexOfFirst { it == phase }
                        assertTrue(match >= 0)
                        val center = world.bells[match]
                        assertEquals(center.x,p.x,1e-5f)
                        assertEquals(center.z,p.z,1e-5f)
                        heads += phase
                    }
                }
            }
        }
        assertEquals(38, heads.size)
        assertEquals(38*(12*4+6*2), roots)
    }

    @Test fun schoolsRetainSameIndividualsAtBothDistances() {
        val raw = asset("fish_schools")
        val layouts = BinaryMeshLoader.records("schools",raw)
        val bytes = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(26,layouts.size)
        fun seeds(m: com.riba2534.abyssalgarden.render.AbymPayload) = (0 until m.vertexCount).map {
            bytes.getFloat(m.vertexByteOffset + it*m.strideBytes + 28)
        }.toSet()
        var count = 0
        for ((near,far) in layouts.chunked(2)) {
            val ids = seeds(near)
            assertEquals(ids,seeds(far))
            assertEquals(ids.size*54*3,near.indexCount)
            assertEquals(ids.size*9*3,far.indexCount)
            count += ids.size
        }
        assertEquals(1488,count)
        // Match the vertex shader's phase and formation hashes. Unrestricted
        // random seeds can place neighbours on top of each other.
        fun hash(seed: Float): Float {
            val x = kotlin.math.sin(seed*127.1f)*43758.5453f
            return x-kotlin.math.floor(x)
        }
        for (mesh in layouts.takeLast(2)) {
            assertEquals(48,seeds(mesh).size)
            val step = mesh.strideBytes * (mesh.vertexCount / 48)
            repeat(48) { fish ->
                val p = mesh.vertexByteOffset + fish*step
                val seed = bytes.getFloat(p+28)
                assertEquals(.5f,hash(seed),.035f)
                assertEquals(if (fish%2 == 0) .26f else .74f,hash(seed+.37f),.15f)
                assertEquals(if (fish/2%2 == 0) .22f else .78f,hash(seed+.71f),.15f)
                assertEquals((fish+.5f)/48f,bytes.getFloat(p+44),1e-6f)
                val radius = bytes.getFloat(p+40)
                // The steepest point of the vertical wave has slope 6.6/(.6*R).
                assertTrue(6.6f < .6f*radius)
                assertEquals(1.9f,bytes.getFloat(p+32)*radius,.0001f)
            }
        }
    }

    @Test fun teleportSpreadsUploadsWithoutDroppingVisibleCells() {
        // Feed the actual multi-level scene to the runtime scheduler. Only
        // the SDK mesh upload and entity.enabled are replaced by counters.
        val start = WhaleSong.sanctuary
        val cells = mutableListOf<ReefCell>()
        val visible = mutableMapOf<String, Int>()
        val uploaded = mutableSetOf<String>()
        var streaming = false
        for (file in assets.listFiles()!!.filter { it.extension == "bin" &&
            it.nameWithoutExtension !in setOf("world_meta","obstacles","sdf_collision") }) {
            val parts = BinaryMeshLoader.records(file.name, file.readBytes())
            for ((index, far) in parts.withIndex()) {
                if (!far.distant) continue
                val near = parts[index-1]
                val limit = if (file.name == "kelp_core.bin") 45f else 33f
                cells += ReefCell(near, far, 2, 1000f, start, limit) { mesh, show ->
                    assertTrue("Uploaded twice: ${mesh.name}", uploaded.add(mesh.name))
                    if (streaming) assertTrue(mesh.vertexCount <= 4000)
                    val display = CellDisplay { enabled ->
                        if (enabled) assertNull(visible.put(near.name, mesh.indexCount / 3))
                        else assertNotNull(visible.remove(near.name))
                    }
                    if (show) display.show(true)
                    display
                }
            }
        }
        val visibility = ReefVisibility(cells, start)
        assertEquals(101, cells.size)
        assertEquals(48, cells.count { it.deferredTriangles != 0 })
        // At the sanctuary, only two micro-reef alternates are deferred.
        assertEquals(117863 + 5445 + 3555, cells.sumOf { it.deferredTriangles })
        val initial = uploaded.size
        streaming = true
        visibility.applyDetailTier(DetailTier.LOW)
        assertTrue(visible.isEmpty())
        visibility.applyDetailTier(DetailTier.HIGH)
        assertEquals(initial, uploaded.size)
        // A zero forward vector disables rear culling. Every cell must keep
        // exactly one visible mesh, even on the first frame after teleport.
        val turn = TourSpline().sampleAtTime(28f).position
        for (eye in listOf(start, turn, WhaleSong.hold, start, turn, WhaleSong.hold)) {
            val before = uploaded.size
            repeat(cells.size+2) {
                val previous = uploaded.size
                visibility.updateCells(eye, DetailTier.HIGH, Vec3.ZERO)
                assertTrue(uploaded.size - previous in 0..1)
                assertEquals(cells.size, visible.size)
                assertEquals(visible.values.sum(), visibility.enabledCellTriangles)
            }
            assertEquals(0,visibility.pendingCount)
            assertEquals(0,visibility.visibleFallbacks)
            val count = uploaded.size - before
            println("Upload budget eye=$eye new=$count visible=${visible.size}")
            if (before == initial && eye == turn) assertTrue(count > 1)
        }
        assertTrue(uploaded.size > initial)
    }

    @Test fun bronzeLanternsHaveTwoDistinctPitchInlaysAndFullBases() {
        val raw = asset("shipwreck")
        val ship = BinaryMeshLoader.records("ship",raw).single()
        val bytes = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        val copper = mutableMapOf<Int,Int>()
        val inlays = mutableMapOf<Int,MutableSet<Int>>()
        val panels = mutableListOf<Float>()
        for (i in 0 until ship.vertexCount) {
            val offset = ship.vertexByteOffset + i*ship.strideBytes
            fun read(at: Int) = bytes.getFloat(offset+at)
            val material = (read(24)*12+.5f).toInt()
            val id = (read(28)*4+.5f).toInt()
            if (material == 3 && read(36) < .6f && read(28) > .5f) panels.add(read(4))
            if (material != 7 || id !in 1..3) continue
            if (read(32) < .60f) copper[id] = (copper[id] ?: 0)+1
            if (read(32) > .75f) inlays.getOrPut(id) { mutableSetOf() }.add(if (read(32)>.9f) 1 else 0)
        }
        for (id in 1..3) {
            assertTrue(copper.getValue(id) >= 300)
            assertEquals(setOf(0,1),inlays.getValue(id))
        }
        val edges = panels.distinct().sorted()
        assertEquals(14,edges.size)
        // Each overlap yields two edges 12 mm apart, no open light slot.
        for (joint in 0 until 6) assertEquals(.012f,edges[joint*2+2]-edges[joint*2+1],.0001f)
    }

    @Test fun trebleActivatesUpperPairEvenWhenReplayingInReverseOrder() {
        val song = WhaleSong()
        for (round in 0..1) {
            song.start(false)
            song.probe(WhaleSong.sanctuary)
            song.step(5f,WhaleSong.sanctuary)
            song.probe(WhaleSong.second)
            song.step(5f,WhaleSong.second)
            val notes = mutableListOf<Float>()
            repeat(460) {
                val cue = song.step(.01f,WhaleSong.hold)
                if (cue == WhaleSong.Cue.HIGH || cue == WhaleSong.Cue.LOW) notes += song.signal
            }
            assertEquals(if (round == 0) listOf(-1f,-2.5f,-3f) else listOf(-1.5f,-2f,-3.5f),notes)
            assertEquals(REPLY,song.stage)
        }
    }

    @Test fun onlyFloatingRocksMayBobEvenIfTextureVFlips() {
        val source = File("../shader-project/Sources/Assets/abyssal_solid_vert.glsl").readText()
        assertFalse(source.contains("uv0.y"))
        val offsets = mutableSetOf<Float>()
        for (name in listOf("shipwreck","whale_tail","rocks_static","rocks_floating","corals","vents")) {
            val raw = asset(name)
            val bytes = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
            for (mesh in BinaryMeshLoader.records(name,raw)) {
                for (i in 0 until mesh.vertexCount) {
                    val start = mesh.vertexByteOffset + i*mesh.strideBytes
                    val type = (bytes.getFloat(start+24)*12+.5f).toInt()
                    val amp = if (type == 1) (bytes.getFloat(start+40)-1f).coerceAtLeast(0f) else 0f
                    if (name == "rocks_floating") {
                        assertTrue(amp in 0.139f..0.401f)
                        offsets.add(amp)
                    } else assertEquals(0f,amp)
                }
            }
        }
        assertTrue(offsets.size > 5)
    }

    @Test fun validatePackedGeometry() {
        var near = 0
        var far = 0
        var triangles = 0
        for (f in assets.listFiles()!!.filter { it.extension == "bin" && it.nameWithoutExtension !in setOf("world_meta","obstacles","sdf_collision") }) {
            val raw = f.readBytes()
            val buf = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
            var previous = 0
            for (part in BinaryMeshLoader.records(f.name, raw)) {
                assertTrue(part.vertexCount > 0 && part.indexCount % 3 == 0)
                if (part.distant) {
                    assertTrue(part.indexCount < previous)
                    val compact = BinaryMeshLoader.compact(part)
                    assertEquals(part.vertexCount,compact.vertexCount)
                    assertEquals(part.indexCount,compact.indexCount)
                    assertTrue(compact.distant && compact.rawBytes.size < raw.size)
                    far++
                } else near++
                previous = part.indexCount
                triangles += part.indexCount/3
                buf.position(part.vertexByteOffset)
                repeat(part.vertexByteLength / 4) { assertTrue(buf.float.isFinite()) }
                buf.position(part.indexByteOffset)
                val small = part.indexByteLength == part.indexCount * 2
                repeat(part.indexCount) {
                    val index = if (small) buf.short.toInt() and 65535 else buf.int
                    assertTrue(index in 0 until part.vertexCount)
                }
            }
        }
        println("Geometry near=$near far=$far uploadedTris=$triangles")
        assertTrue(near > 100 && far >= 30)
    }
}
