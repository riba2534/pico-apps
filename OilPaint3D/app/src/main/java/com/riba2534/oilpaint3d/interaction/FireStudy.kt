package com.riba2534.oilpaint3d.interaction

import com.riba2534.oilpaint3d.oil.*
import kotlin.math.*

enum class StudyStep { GOLD, TRACE, SEAL, FLOW, MISSED, COMPLETE }
enum class StudioAction { ENTER, GOLD, TRACE, REVERSE, UNDO, BRIDGE, LEFT, RIGHT, RETRY, RETURN, AGAIN, FREE, ANGLE, PILES, WINDOW }

/** Physical samples and assisted strokes both enter through trace(). Positions are
 * in the canvas plane, in metres. No scene entity or device pose goes into a save. */
class FireStudy {
    data class Mark(val xy: Vec2, val pressure: Float)
    class Line(val marks: List<Mark>) {
        val direction = if (marks.last().xy.x > marks.first().xy.x) 1f else -1f
        val pressure = marks.map { it.pressure }.average().toFloat()
    }
    val lines = mutableListOf<Line>()
    val wet = mutableListOf<Mark>()
    var step = StudyStep.GOLD
        private set
    var edition = 0
        private set
    var active = false
        private set
    var undos = 0
        private set
    var attempts = 0
        private set
    var savedRevision = 0
        private set
    var hint = ""
        private set
    var cursor: Vec3? = null
        private set
    var running = false
        private set
    var elapsed = 0f
        private set
    var steer = 0f
        private set
    val lateral = FloatArray(3)
    private var hasFinalPositions = false
    var caught = 0
        private set
    private var assistedTime = -1f
    private var backwards = false
    val assisting get() = assistedTime >= 0f
    private var releaseRequired = true
    private var blockedStroke = false
    private var held = false
    private var next = 0
    val bay get() = if (edition == 1) -AutumnTerrain.BAY_OFFSET else AutumnTerrain.BAY_OFFSET
    val bayName get() = if (bay < 0f) "左湾" else "右湾"
    val direction get() = if (wet.size > 1) sign(wet.last().xy.x - wet.first().xy.x) else lines.lastOrNull()?.direction ?: 0f
    val pressure get() = wet.lastOrNull()?.pressure ?: lines.lastOrNull()?.pressure ?: 0f
    val color get() = when (edition) {
        1 -> Rgb(1f, .48f, .16f)
        2 -> Rgb(1f, .85f, .39f)
        else -> Rgb(1f, .69f, .12f)
    }

    fun guide(row: Int, t: Float) = Vec2(.038f + .308f * t,
        -.079f - .077f * row + .022f * sin(t * 5.2f + edition * .8f + row * .44f))
    fun enter() { active = true; interrupt() }
    fun leave() { active = false; interrupt() }
    fun interrupt() {
        assistedTime = -1f
        wet.clear()
        held = false
        blockedStroke = false
        releaseRequired = true
        cursor = null
        hint = ""
    }

    fun dip() {
        if (!active || step != StudyStep.GOLD) return
        step = StudyStep.TRACE
        savedRevision++
        hint = "已蘸金，沿亮线一笔画到底"
    }

    fun trace(point: Vec2, force: Float) {
        if (!active || step != StudyStep.TRACE || blockedStroke) return
        if (abs(point.x) > .41f || abs(point.y) > .31f || !point.x.isFinite() || !point.y.isFinite() ||
            !force.isFinite() || force !in .22f..1f) return miss()
        val last = wet.lastOrNull()
        if (last == null) {
            wet.add(Mark(point, force))
            hint = ""
            return
        }
        val delta = point - last.xy
        val distance = delta.length()
        if (distance < .003f) return
        if (distance > .138f) return miss()
        val count = ceil(distance / .009f).toInt()
        if (wet.size + count > 128) return miss()
        for (i in 1..count) {
            val t = i.toFloat() / count
            wet.add(Mark(last.xy + delta * t, lerp(last.pressure, force, t)))
        }
    }

    private fun miss() {
        blockedStroke = true
        wet.clear()
        hint = "笔尖离开了亮线，松开重试"
    }

    private fun matches(row: Int, marks: List<Mark>): Boolean {
        if (marks.size !in 2..128 || abs(marks.first().xy.x - marks.last().xy.x) < .244f) return false
        var covered = 0
        var outside = 0f
        var total = 0f
        for ((i, mark) in marks.withIndex()) {
            if (mark.pressure !in .22f..1f || mark.xy.x !in -.41f.. .41f || mark.xy.y !in -.31f.. .31f) return false
            val d = if (i == 0) 0f else (mark.xy - marks[i - 1].xy).length()
            if (d > .0091f) return false
            total += d
            val t = clamp01((mark.xy.x - .038f) / .308f)
            if ((guide(row, t) - mark.xy).length() <= .027f) {
                covered = covered or (1 shl (t * 20f).toInt().coerceAtMost(19))
            } else outside += d
        }
        return Integer.bitCount(covered) >= 16 && outside <= total * .10f
    }

    fun lift(): Boolean {
        val success = step == StudyStep.TRACE && !blockedStroke && matches(lines.size, wet)
        if (success) {
            lines.add(Line(wet.toList()))
            if (lines.size == 3) step = StudyStep.SEAL
            savedRevision++
            hint = if (step == StudyStep.SEAL) "三道金脊已合，去溪桥引流" else "金脊已留在布上"
        } else if (wet.isNotEmpty()) miss()
        wet.clear()
        blockedStroke = false
        return success
    }

    /** Accessible one-hand alternative. Aim a ray at the actual moving point
     * on the linen over time. No result is awarded until trace + lift accept it. */
    fun assist(reverse: Boolean) {
        if (!active || step != StudyStep.TRACE || assisting) return
        interrupt()
        backwards = reverse
        assistedTime = 0f
        hint = "辅助描线中，撤销可停笔"
    }

    fun paintAlong(frame: CanvasFrame, dt: Float) {
        if (!assisting) return
        assistedTime += clamp(dt, 0f, .05f)
        val fraction = clamp01(assistedTime / 3.6f)
        val t = if (backwards) 1f - fraction else fraction
        val p = guide(lines.size, t)
        val target = frame.point(p.x, p.y)
        val hit = frame.hit(frame.station, target - frame.station) ?: return interrupt()
        cursor = target + frame.normal * .012f
        trace(hit, .46f + .4f * sin(t * PI.toFloat()))
        hint = "辅助描线中，撤销可停笔"
        if (fraction == 1f) {
            lift()
            interrupt()
        }
    }

    fun undo() {
        if (assisting || wet.isNotEmpty()) {
            interrupt()
            hint = "已停笔，沿亮线重试"
            return
        }
        interrupt()
        if (lines.isEmpty()) return
        lines.removeAt(lines.lastIndex)
        step = StudyStep.TRACE
        resetWater()
        undos++
        savedRevision++
        hint = "已撤销上一笔"
    }

    fun startWater() {
        if (!active || (step != StudyStep.SEAL && step != StudyStep.MISSED && step != StudyStep.FLOW)) return
        resetWater()
        step = StudyStep.FLOW
        savedRevision++
    }

    fun again() {
        if (step != StudyStep.COMPLETE) return
        interrupt()
        resetWater()
        edition = (edition + 1) % 3
        lines.clear()
        step = StudyStep.GOLD
        undos = 0
        attempts = 0
        savedRevision++
    }

    private fun resetWater() {
        elapsed = 0f; steer = 0f; running = false
        next = 0; caught = 0; lateral.fill(0f)
        hasFinalPositions = false
        hint = ""
    }

    fun direct(value: Float) {
        if (!active || step != StudyStep.FLOW || !value.isFinite()) return
        if (!running) attempts++
        running = true
        steer = clamp(value, -1f, 1f)
    }

    fun progress(i: Int) = clamp01((elapsed - i * 1.2f) / 6f)
    fun course(i: Int, t: Float, side: Float): Float {
        val line = lines[i]
        val at = clamp01(t) * line.marks.lastIndex
        val a = at.toInt()
        val y = lerp(line.marks[a].xy.y, line.marks[min(a + 1, line.marks.lastIndex)].xy.y, at - a)
        val curl = ((y + .079f + .077f * i) * 1.6f).coerceIn(-.046f, .046f)
        // The central piles straddle the centreline by only a few millimetres.
        // Keep three distinct routes until past both. Steering previously pulled
        // two lanes onto one pile's clearance limit and then released them at once.
        val lane = laneCenter(i)
        val bend = .046f * sin(8f * t + .2f * i)
        return lerp(lane + curl * line.pressure + bend, side, smoothstep(.39f, 1f, t))
    }

    private fun laneCenter(i: Int) = when (i) {
        0 -> -.47f
        1 -> -.23f
        else -> .265f
    }

    fun streamPoint(water: AutumnTerrain, i: Int, t: Float): Vec3 {
        val side = if (running || step != StudyStep.FLOW) lateral[i] else bay
        val route = course(i, t, side)
        return water.flowPoint(lerp(.466f, AutumnTerrain.BAY_U, t), route, laneCenter(i))
    }

    fun tick(dt: Float) {
        if (!running || !active || step != StudyStep.FLOW) return
        elapsed += clamp(dt, 0f, .05f)
        for (i in next..2) {
            val t = progress(i)
            if (t == 0f) continue
            val line = lines[i]
            val wind = sin(4.5f * t + i + edition) * (.10f + .04f * edition)
            val target = steer * .68f + wind + line.direction * .08f
            lateral[i] = damp(lateral[i], target, 1.22f + line.pressure, dt)
            if (t == 1f) {
                if (inBay(lateral[i])) caught++
                next++
            }
        }
        if (next == 3) {
            running = false
            hasFinalPositions = true
            step = if (caught >= 2) StudyStep.COMPLETE else StudyStep.MISSED
            savedRevision++
        }
    }

    /** Returns true only when the study owns this hand. The trigger must be released
     * after a HUD click, tracking loss, pivot, scene transition or pigment pickup. */
    fun input(scene: SceneId, frame: CanvasFrame, origin: Vec3, dir: Vec3, force: Float, valid: Boolean,
              water: AutumnTerrain? = null): Boolean {
        if (assisting) return true
        val inStudio = scene == SceneId.AURORA && origin.distanceTo(frame.center) < 1.85f
        val atWater = scene == SceneId.AUTUMN && step == StudyStep.FLOW &&
            hypot(origin.x - AutumnTerrain.BRIDGE_CENTER.x, origin.z - AutumnTerrain.BRIDGE_CENTER.y) <= 10f
        if (!active || !valid || (!inStudio && !atWater)) {
            if (held || cursor != null || !releaseRequired) interrupt()
            return false
        }
        val pressed = force >= .28f
        if (force < .12f) releaseRequired = false
        if (releaseRequired) return true
        if (atWater) {
            if (pressed) water?.baySteering(origin, dir)?.let { direct(it) }
            return true
        }
        val p = frame.hit(origin, dir)
        cursor = p?.let { frame.point(it.x, it.y, .013f) }
        if (pressed && !held) {
            if (frame.aimedAt(frame.undo, origin, dir)) {
                undo()
                return true
            }
            if (step == StudyStep.GOLD && frame.aimedAt(frame.gold, origin, dir)) {
                dip()
                releaseRequired = true
                return true
            }
        }
        if (step == StudyStep.TRACE) {
            if (pressed && p != null) trace(p, force)
            else if (pressed && held && wet.isNotEmpty()) miss()
            else if (!pressed && held) lift()
        }
        held = pressed
        return true
    }

    private fun inBay(offset: Float) = abs(offset - bay) <= .29f

    fun encode(): String = buildString {
        val version = if (hasFinalPositions) 2 else 1
        append("$version,$edition,${step.name},$undos,$attempts,$caught")
        if (hasFinalPositions) for (offset in lateral) append(",$offset")
        for (line in lines) {
            append('|')
            append(line.marks.joinToString(";") { "${it.xy.x},${it.xy.y},${it.pressure}" })
        }
    }

    companion object {
        fun restore(data: String?): FireStudy = runCatching {
            require(data != null && data.length <= 24000)
            val parts = data.split('|')
            require(parts.size in 1..4)
            val h = parts.first().split(',')
            require((h.size == 6 && h[0] == "1") || (h.size == 9 && h[0] == "2"))
            FireStudy().apply {
                edition = h[1].toInt().also { require(it in 0..2) }
                step = StudyStep.valueOf(h[2])
                undos = h[3].toInt().coerceAtLeast(0)
                attempts = h[4].toInt().coerceAtLeast(0)
                caught = h[5].toInt().also { require(it in 0..3) }
                for (entry in parts.drop(1)) {
                    val marks = entry.split(';').map {
                        val a = it.split(',')
                        Mark(Vec2(a[0].toFloat(), a[1].toFloat()), a[2].toFloat())
                    }
                    require(matches(lines.size, marks))
                    lines.add(Line(marks))
                }
                require(when (step) {
                    StudyStep.GOLD -> lines.isEmpty()
                    StudyStep.TRACE -> lines.size < 3
                    else -> lines.size == 3
                })
                val settled = step == StudyStep.MISSED || step == StudyStep.COMPLETE
                if (settled) require((step == StudyStep.COMPLETE) == (caught >= 2))
                if (step == StudyStep.FLOW) resetWater()
                if (h[0] == "2") {
                    require(settled)
                    for (i in lateral.indices) lateral[i] = h[6 + i].toFloatOrNull() ?: Float.NaN
                    hasFinalPositions = lateral.all { it.isFinite() && abs(it) <= 1f } &&
                        lateral.count { inBay(it) } == caught
                }
                if (settled && !hasFinalPositions) {
                    // V1 only recorded a count. Keep its encoding and revision
                    // untouched. Spread hits and misses on opposite banks.
                    for (i in lateral.indices) lateral[i] = (if (i < caught) bay else -bay) + (i - 1) * .15f
                }
            }
        }.getOrElse { FireStudy() }
    }
}
