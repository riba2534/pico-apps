package com.riba2534.iphoneduo.model

import kotlin.math.*

data class Point(val x: Float, val y: Float, val z: Float) {
    operator fun plus(b: Point) = Point(x + b.x, y + b.y, z + b.z)
    operator fun minus(b: Point) = Point(x - b.x, y - b.y, z - b.z)
    operator fun times(s: Float) = Point(x * s, y * s, z * s)
    infix fun dot(b: Point) = x * b.x + y * b.y + z * b.z
    infix fun cross(b: Point) = Point(y * b.z - z * b.y, z * b.x - x * b.z, x * b.y - y * b.x)
    fun length() = sqrt(this dot this)
    fun unit(): Point = length().let { if (it > 1e-6f && it.isFinite()) this * (1f / it) else ORIGIN }
    fun finite() = x.isFinite() && y.isFinite() && z.isFinite()

    companion object {
        val ORIGIN = Point(0f, 0f, 0f)
        val UP = Point(0f, 1f, 0f)
        val RIGHT = Point(1f, 0f, 0f)
        val FORWARD = Point(0f, 0f, -1f)
    }
}

data class Rotation(val x: Float, val y: Float, val z: Float, val w: Float) {
    fun unit(): Rotation {
        val n = sqrt(x * x + y * y + z * z + w * w)
        return if (n.isFinite() && n > 1e-6f) Rotation(x / n, y / n, z / n, w / n) else IDENTITY
    }
    fun inverse() = Rotation(-x, -y, -z, w)
    operator fun times(b: Rotation) = Rotation(
        w * b.x + x * b.w + y * b.z - z * b.y,
        w * b.y - x * b.z + y * b.w + z * b.x,
        w * b.z + x * b.y - y * b.x + z * b.w,
        w * b.w - x * b.x - y * b.y - z * b.z,
    ).unit()
    fun apply(v: Point): Point {
        val q = Point(x, y, z)
        val a = (q cross v) * 2f
        return v + a * w + (q cross a)
    }

    companion object {
        val IDENTITY = Rotation(0f, 0f, 0f, 1f)
        fun axis(axis: Point, angle: Float): Rotation {
            val v = axis.unit() * sin(angle / 2f)
            return Rotation(v.x, v.y, v.z, cos(angle / 2f)).unit()
        }
        fun between(from: Point, to: Point): Rotation {
            val a = from.unit()
            val b = to.unit()
            val dot = a dot b
            if (dot < -.9999f) {
                val other = if (abs(a.x) < .8f) Point.RIGHT else Point.UP
                return axis(a cross other, PI.toFloat())
            }
            val normal = a cross b
            return Rotation(normal.x, normal.y, normal.z, 1f + dot).unit()
        }
    }
}

data class Pose(val point: Point, val rotation: Rotation = Rotation.IDENTITY) {
    fun inverse() = rotation.inverse().let { Pose(it.apply(point * -1f), it) }
    operator fun times(b: Pose) = Pose(point + rotation.apply(b.point), rotation * b.rotation)
}

enum class Finish(val label: String, val assetKey: String) {
    WHITE("星光白", "Star_White"), NIGHT("夜空色", "Night_Sky"),
}

enum class Display(val label: String) {
    LOCK("锁屏"), HOME("主屏"), PHOTO("壁纸"), OFF("息屏"),
}

enum class Viewpoint(val label: String, val yaw: Float, val pitch: Float, val zoom: Float, val fold: Float) {
    FRONT("展开正面", 0f, 0f, 2f, 180f),
    CAMERAS("双摄特写", 166f, -12f, 2.7f, 153f),
    CAMERA_MACRO("双摄微距", 177f, -13f, 3f, 163f),
    HINGE("铰链特写", -90f, 13f, 2.7f, 110f),
    HINGE_MACRO("铰链微距", -148f, -11f, 2.7f, 110f),
    PORT("底部接口", 3f, -76f, 3f, 7f),
    GALLERY("展厅全景", 0f, 0f, 1f, 128f),
    RESET("原尺寸复位", 0f, 0f, 1f, 180f),
}

object DuoSize {
    const val OPEN_WIDTH = 0.1646f
    const val CLOSED_WIDTH = 0.0841f
    const val HEIGHT = 0.1178f
    const val OPEN_THICKNESS = 0.0052f
    const val CLOSED_THICKNESS = 0.0113f
    const val BEND_HALF = 0.0055f
    const val PIVOT_Z = 0.00294f
    const val SCREEN_SWITCH = 32f

    fun foldAngle(degrees: Float) = ((180f - degrees.coerceIn(0f, 180f)) * (PI / 360.0)).toFloat()
    fun scale(value: Float) = if (value.isFinite()) value.coerceIn(1f, 3f) else 1f
    fun screens(angle: Float, requested: Display): Pair<Display, Display> =
        if (angle >= SCREEN_SWITCH) requested to Display.OFF else Display.OFF to requested

    fun leaf(angle: Float, left: Boolean): Pose {
        val q = Rotation.axis(Point.UP, angle * if (left) 1f else -1f)
        val pivot = Point(0f, 0f, PIVOT_Z)
        return Pose(pivot - q.apply(pivot), q)
    }

    /** Circular bend tangent to each rigid leaf, with the same positions and normals at both seams. */
    fun bend(p: Point, normal: Point, angle: Float): Pair<Point, Point> {
        if (angle < 0.0001f) return p to normal
        val t = (p.x / BEND_HALF).coerceIn(-1f, 1f) * angle
        val radius = BEND_HALF / tan(angle) + PIVOT_Z - p.z
        val centerZ = PIVOT_Z + BEND_HALF / sin(angle)
        val position = Point(radius * sin(t), p.y, centerZ - radius * cos(t))
        return position to Rotation.axis(Point.UP, -t).apply(normal)
    }
}

/** Attaches the object to the input pose at its current relative offset. */
class Grab(source: Pose, exhibit: Pose) {
    private val offset = source.inverse() * exhibit
    fun follow(source: Pose) = source * offset
}

class TwoHandGrab(left: Point, right: Point, private val exhibit: Pose, private val initialScale: Float) {
    private val center = (left + right) * .5f
    private val span = right - left
    fun follow(left: Point, right: Point): Pair<Pose, Float> {
        val delta = right - left
        val rotation = Rotation.between(span, delta)
        val scale = DuoSize.scale(initialScale * (delta.length() / span.length().coerceAtLeast(.05f)))
        val pivot = (left + right) * .5f
        return Pose(pivot + rotation.apply(exhibit.point - center) * (scale / initialScale), rotation * exhibit.rotation) to scale
    }
}

fun rayHits(source: Pose, center: Point, radius: Float): Boolean {
    val delta = center - source.point
    val direction = source.rotation.apply(Point.FORWARD)
    val distance = delta dot direction
    return delta.length() <= radius || (distance in 0f..6f && (delta - direction * distance).length() <= radius)
}
