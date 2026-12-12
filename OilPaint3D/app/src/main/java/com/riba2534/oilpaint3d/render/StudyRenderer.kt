package com.riba2534.oilpaint3d.render

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.resource.Material
import com.riba2534.oilpaint3d.interaction.FireStudy
import com.riba2534.oilpaint3d.interaction.StudyStep
import com.riba2534.oilpaint3d.oil.*
import com.riba2534.oilpaint3d.scene.AuroraCabinBuilder
import com.riba2534.oilpaint3d.scene.SharedOilMaterials
import kotlin.math.*

/** Shared world-space geometry, one simulation and one set of bounds for both eyes. */
class StudyRenderer(parent: Entity, shared: SharedOilMaterials) {
    private class Batch(parent: Entity, name: String, material: Material, val capacity: Int, ridge: Boolean = false) {
        val data = StrokeMeshBuilder(capacity)
        init {
            data.expandBounds(0f, 120f, -30f, 60f, 155f, 70f)
            if (ridge) writeRidges(data, null, null, 0f) else pad()
        }
        private val mesh = RawMeshFactory.create(data, name, dynamic = true)
        val entity = ModelEntity(mesh, material).also {
            it.enabled = false
            parent.addChild(it)
        }
        fun pad() {
            while (data.vertexCount < capacity * 4) data.addDab(Vec3.ZERO, Vec3.UP, Vec3.RIGHT,
                Vec3.FORWARD, 0f, 0f, 0, black, black, alreadyLinear = true)
        }
        fun upload() { entity.enabled = RawMeshFactory.updateDynamicVertices(mesh, data) }
    }

    private val reflections = Batch(parent, "water_reflections", shared.solidOpaque, 3 * 28)
    private var paintVersion = -1
    private var paintWasWet = false
    private val raised = Batch(parent, "gold_ridges", shared.solidOpaque, 300, true)
    private val brush = Batch(parent, "gold_routes", shared.impastoMasked, 128)
    private val light = Batch(parent, "studio_lights", shared.glowAdditive, 40)

    fun update(study: FireStudy, scene: SceneId, canvas: CanvasFrame, water: AutumnTerrain?,
               eye: Vec3, clock: Float, frame: Int) {
        val studio = scene == SceneId.AURORA && eye.distanceTo(canvas.center) < 7f
        val brook = scene == SceneId.AUTUMN && water != null && study.active &&
            study.step >= StudyStep.FLOW && eye.distanceTo(Vec3(5f, 1f, -15f)) < 20f
        val hasPaint = studio && (study.lines.isNotEmpty() || study.wet.isNotEmpty())
        if ((!studio || study.lines.isEmpty()) && reflections.entity.selfEnabled) reflections.entity.enabled = false
        if (!hasPaint && raised.entity.selfEnabled) raised.entity.enabled = false
        if (!studio && !brook) {
            if (brush.entity.selfEnabled) brush.entity.enabled = false
            if (light.entity.selfEnabled) light.entity.enabled = false
            return
        }
        val changed = paintVersion != study.savedRevision || paintWasWet != study.wet.isNotEmpty()
        if (!changed && frame % 3 != 0 && study.cursor == null && !study.running && light.entity.selfEnabled) return
        paintWasWet = study.wet.isNotEmpty()
        paintVersion = study.savedRevision
        val b = brush.data
        val l = light.data
        b.clearForRewrite()
        l.clearForRewrite()
        if (studio) {
            val fire = .86f + .14f * sin(clock * 9.3f) + .08f * sin(clock * 16.7f + 1.1f)
            if (study.lines.isNotEmpty() && (changed || !reflections.entity.selfEnabled)) {
                // Reveal the fjord one opaque band at a time under the gold. Width
                // and broken colour follow the painted pressure and direction.
                val pool = reflections.data
                pool.clearForRewrite()
                for ((row, line) in study.lines.withIndex()) for (i in 0 until 28) {
                    val t = (i + .5f) / 28f
                    val pigment = line.marks[(line.marks.lastIndex * t).roundToInt()]
                    val x = .009f + t * .38f
                    val tone = .82f + .16f * sin(i * 2.7f + row * .72f)
                    val river = Rgb(.085f, .25f, .34f).mix(Rgb(.18f, .64f, .63f),
                        pigment.pressure * (.39f + .32f * cos(i * .50f + 2f * line.direction)))
                    pool.addDab(canvas.point(x, -.058f - row * .096f, .001f + i * .000004f),
                        -canvas.up, canvas.right, canvas.normal, .014f, .097f, 0,
                        river * tone, Rgb(.057f, .12f, .24f) * tone)
                }
                reflections.pad()
                reflections.upload()
            }
            if (hasPaint && (changed || paintWasWet || frame % 5 == 0 || !raised.entity.selfEnabled)) {
                writeRidges(raised.data, canvas, study, fire)
                raised.upload()
            }
            // Light is attached to the left selvedge, metal rim and wet surface.
            val warm = Rgb(.28f, .092f, .017f) * fire
            l.addDab(canvas.point(-.29f, 0f, .006f), canvas.up, canvas.right, canvas.normal,
                .30f, .63f, 5, warm, warm * .42f, alreadyLinear = true)
            AuroraCabinBuilder.reflectAurora(b, l, canvas.northWindow, study.direction, study.pressure, clock)
            val view = (eye - canvas.center).normalized()
            val sheen = canvas.point((view.dot(canvas.right) * .6f - .16f).coerceIn(-.33f, .33f), .318f, .006f)
            l.addDab(sheen, canvas.right, canvas.up, canvas.normal, .022f, .13f, 5, warm, warm * 3f, alreadyLinear = true)
            for ((row, line) in study.lines.withIndex()) for (j in 0..25) {
                val t = j / 25f
                val mark = line.marks[(line.marks.lastIndex * t).roundToInt()]
                val x = .035f + t * .319f
                val y = -.055f - .096f * row + .038f * sin(j * 2.38f + row)
                val hue = Rgb(.06f, .44f, .57f).mix(Rgb(.49f, .81f, .69f), .5f + .45f * sin(31f * x))
                b.addDab(canvas.point(x, y, .00122f + j * .000003f), canvas.right, canvas.up, canvas.normal,
                    .013f, .034f + .027f * mark.pressure, (j + row) % 4, hue, hue * .53f)
            }
            if (study.active) {
                if (study.step == StudyStep.GOLD) {
                    val d = .135f + .023f * sin(5f * clock)
                    l.addDab(canvas.gold + canvas.normal * .05f, canvas.up, canvas.right, canvas.normal, d, d,
                        6, study.color, study.color * 1.3f)
                }
                if (study.step == StudyStep.TRACE || study.step == StudyStep.GOLD) {
                    for (i in 0..20) {
                        val xy = study.guide(study.lines.size, i / 20f)
                        val d = if (i == 0 || i == 20) .022f else .011f
                        b.addDab(canvas.point(xy.x, xy.y, .0017f), canvas.up, canvas.right, canvas.normal,
                            d, d, 5, Rgb(.16f, .42f, .43f), Rgb(1f, .98f, .85f))
                    }
                }
                study.cursor?.let {
                    val tip = it + canvas.normal * .002f
                    val shaft = (canvas.right * .64f - canvas.up * .82f + canvas.normal).normalized()
                    val side = (shaft cross canvas.normal).normalized()
                    b.addDab(tip + shaft * .075f, shaft, side, canvas.normal, .016f, .15f, 6, study.color, Rgb(.38f, .14f, .038f))
                    b.addDab(tip + shaft * .016f, shaft, side, canvas.normal, .018f, .037f, 1, white, study.color)
                    l.addDab(it, canvas.up, canvas.right, canvas.normal, .045f, .045f, 4, study.color, white)
                }
            }
            if (study.step == StudyStep.COMPLETE) {
                for (i in 0 until study.caught) {
                    val p = canvas.point(.21f + i * .059f, -.041f, .005f)
                    b.addDab(p, canvas.up, canvas.right, canvas.normal, .051f, .046f, 4, study.color, Rgb(1f, .37f, .06f))
                }
            }
        } else if (water != null) {
            for (i in 0..2) {
                var last = study.streamPoint(water, i, 0f)
                val line = study.lines[i]
                for (j in 1..30) {
                    val p = study.streamPoint(water, i, j / 30f)
                    val d = p - last
                    // Broken glints leave water visible between marks. Shorten
                    // and soften the stroke by the eye instead of drawing a cable.
                    val mid = (p + last) * .5f
                    val fade = smoothstep(.58f, 2f, mid.distanceTo(eye))
                    val mix = .5f + .5f * sin(2.4f * j + 1.41f * i)
                    b.addSurfaceDab(mid, water.streamNormal, d, .018f + .001f * i,
                        (.036f + .036f * line.pressure) * fade, d.length() * (.63f + .27f * mix) * fade,
                        if (j % 4 == 0) 2 else 6, study.color * (.78f + .19f * mix), white)
                    last = p
                }
                val progress = if (study.step == StudyStep.FLOW) study.progress(i) else 1f
                val leaf = study.streamPoint(water, i, progress) + water.streamNormal * (.016f + .002f * i)
                val axis = Vec3(cos(clock + i), 0f, sin(clock + i))
                b.addSurfaceDab(leaf, water.streamNormal, axis, 0f, .34f, .45f, 4,
                    Rgb(1f, .22f, .04f), study.color)
                val toEye = (eye - leaf).normalized()
                l.addDab(leaf, Vec3.UP, (Vec3.UP cross toEye).normalized(), toEye, .45f, .5f, 6, study.color, white)
            }
            val goal = water.flowPoint(AutumnTerrain.BAY_U, study.bay)
            val tint = if (study.step == StudyStep.COMPLETE) Rgb(.12f, 1f, .68f) else study.color
            for (i in 0..25) {
                val a = i * TAU / 26f
                val p = goal + Vec3(cos(a), 0f, sin(a)) * .63f
                b.addSurfaceDab(p, water.streamNormal, Vec3(-sin(a), 0f, cos(a)), .008f, .105f,
                    .24f, 1, tint, white)
            }
            val toEye = (eye - goal).normalized()
            val across = (Vec3.UP cross toEye).normalized()
            for (i in 0..3) {
                val p = goal + Vec3.UP * (.37f + .55f * i) + across * (.11f * sin(clock + i))
                l.addDab(p, Vec3.UP, across, toEye, .42f, 1.2f, i, tint, tint * .64f)
            }
        }
        if (b.vertexCount > 0) { brush.pad(); brush.upload() }
        else if (brush.entity.selfEnabled) brush.entity.enabled = false
        light.pad()
        light.upload()
    }

    companion object {
        private val black = Rgb(0f, 0f, 0f)
        private val white = Rgb(1f, .94f, .66f)

        /** Three connected strips, fixed topology. Both sides share the raised crest.
         * A 1–3 mm pressure ridge ends at the last sample without bridging strokes. */
        internal fun writeRidges(mesh: StrokeMeshBuilder, frame: CanvasFrame?, game: FireStudy?, fire: Float) {
            mesh.clearForRewrite()
            for (row in 0..2) {
                val marks = game?.lines?.getOrNull(row)?.marks ?: game?.wet?.takeIf { game.lines.size == row }
                val n = frame?.normal ?: Vec3.UP
                val color = game?.color ?: black
                val crest = color.mix(white, .65f * fire)
                for (j in 0..127) {
                    val m = marks?.getOrNull(min(j, marks.lastIndex))
                    val p = if (m == null || frame == null) Vec3.ZERO else frame.point(m.xy.x, m.xy.y, .00165f)
                    val width = if (m == null || frame == null) Vec3.ZERO else
                        frame.up * ((.003f + m.pressure * .008f) * (.94f + .12f * sin(j * 1.6f + row)))
                    val tip = p + n * (.001f + .002f * (m?.pressure ?: 0f))
                    val start = mesh.vertexCount
                    fun vertex(v: Vec3, c: Rgb) = mesh.addVertex(v.x, v.y, v.z, n.x, n.y, n.z, 0f, 0f, c)
                    vertex(p - width, color * .56f)
                    vertex(tip, crest)
                    vertex(p + width, color)
                    if (j > 0) for (i in start..start + 1) mesh.addQuadIndices(i - 3, i, i + 1, i - 2)
                }
            }
        }
    }
}
