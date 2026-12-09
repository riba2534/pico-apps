package com.riba2534.iphoneduo.model

import kotlin.math.PI
import kotlin.math.atan2

private const val PANEL_DISTANCE = 1.10f
private const val PANEL_WIDTH = .50f
private const val PANEL_HEIGHT = .265f
private const val PANEL_GAP = .043f

/** Normalized projection coordinates, measured as meters per meter of viewing depth. */
internal data class ViewBounds(val left: Float, val right: Float, val bottom: Float, val top: Float) {
    fun intersects(other: ViewBounds) = left < other.right && right > other.left && bottom < other.top && top > other.bottom
}

internal data class PanelPlacement(val center: Point, val scale: Float, val area: ViewBounds)

internal fun phoneProjection(camera: Pose, phone: Pose, angle: Float, zoom: Float): ViewBounds? {
    val local = camera.inverse() * phone
    val fold = DuoSize.foldAngle(angle)
    var left = Float.POSITIVE_INFINITY
    var right = Float.NEGATIVE_INFINITY
    var bottom = Float.POSITIVE_INFINITY
    var top = Float.NEGATIVE_INFINITY
    var inFront = false
    var behind = false
    for (sign in listOf(-1f, 1f)) {
        val leaf = DuoSize.leaf(fold, left = sign < 0)
        for (x in listOf(0f, sign * .0845f)) for (y in listOf(-.060f, .060f)) for (z in listOf(-.0086f, .0031f)) {
            val worldLeaf = leaf.point + leaf.rotation.apply(Point(x, y, z))
            val p = local.point + local.rotation.apply(worldLeaf * zoom)
            val depth = -p.z
            if (depth <= .035f) {
                behind = true
                continue
            }
            inFront = true
            val px = p.x / depth
            val py = p.y / depth
            left = minOf(left, px)
            right = maxOf(right, px)
            bottom = minOf(bottom, py)
            top = maxOf(top, py)
        }
    }
    if (!inFront) return null
    if (behind) return ViewBounds(-10f, 10f, -10f, 10f)
    return ViewBounds(left, right, bottom, top)
}

/** Keeps the complete attachment clear of the exhibit, including distant objects behind the panel. */
internal fun placeControls(phone: ViewBounds?, collapsed: Boolean): PanelPlacement? {
    val screen = ViewBounds(-.57f, .63f, -.373f, .354f)
    val safePhone = phone?.let { ViewBounds(it.left - PANEL_GAP, it.right + PANEL_GAP, it.bottom - PANEL_GAP, it.top + PANEL_GAP) }
    val preferredX = -.018f
    val preferredY = -.245f
    for (scale in listOf(1f, .86f, .72f)) {
        val halfWidth = (if (collapsed) .135f else PANEL_WIDTH) * scale / (2f * PANEL_DISTANCE)
        val halfHeight = (if (collapsed) .053f else PANEL_HEIGHT) * scale / (2f * PANEL_DISTANCE)
        val candidates = listOf(
            preferredX to preferredY,
            preferredX to ((safePhone?.bottom ?: preferredY) - halfHeight),
            -.37f to -.175f,
            .41f to -.175f,
            -.37f to .19f,
            .41f to .19f,
            preferredX to ((safePhone?.top ?: preferredY) + halfHeight),
        )
        for ((x, y) in candidates) {
            val cx = x.coerceIn(screen.left + halfWidth, screen.right - halfWidth)
            val cy = y.coerceIn(screen.bottom + halfHeight, screen.top - halfHeight)
            val panel = ViewBounds(cx - halfWidth, cx + halfWidth, cy - halfHeight, cy + halfHeight)
            if (safePhone == null || !safePhone.intersects(panel)) {
                return PanelPlacement(Point(cx * PANEL_DISTANCE, cy * PANEL_DISTANCE, -PANEL_DISTANCE), scale, panel)
            }
        }
    }
    return null
}

internal fun exhibitionPose(view: Viewpoint, head: Pose, fold: Float, zoom: Float): Pose {
    val closed = (1f - fold / 105f).coerceIn(0f, 1f)
    val autoYaw = if (view == Viewpoint.RESET || view == Viewpoint.PORT) closed * 90f else 0f
    val toRadians = PI.toFloat() / 180f
    val turn = Rotation.axis(Point.RIGHT, view.pitch * toRadians) * Rotation.axis(Point.UP, (view.yaw + autoYaw) * toRadians)
    val target = when (view) {
        Viewpoint.CAMERAS -> Point(.037f, .027f, -.006f)
        Viewpoint.CAMERA_MACRO -> {
            val cameraLeaf = DuoSize.leaf(DuoSize.foldAngle(fold), false)
            cameraLeaf.point + cameraLeaf.rotation.apply(Point(.054f, .044f, -.008f))
        }
        Viewpoint.HINGE_MACRO -> Point(0f, .008f, .004f)
        Viewpoint.PORT -> Point(0f, -.053f, .043f)
        else -> Point(0f, 0f, .044f * (1f - fold / 180f))
    }
    val focus = when (view) {
        Viewpoint.FRONT -> Point(0f, .092f, -.78f)
        Viewpoint.CAMERAS -> Point(.085f, .137f, -.83f)
        Viewpoint.CAMERA_MACRO -> Point(.097f, .068f, -.56f)
        Viewpoint.HINGE -> Point(0f, .112f, -.99f)
        Viewpoint.HINGE_MACRO -> Point(.244f, .025f, -.62f)
        Viewpoint.PORT -> Point(0f, .08f, -.80f)
        Viewpoint.GALLERY -> Point(0f, .10f, -1.42f)
        Viewpoint.RESET -> Point(0f, .082f, -.62f - .16f * (zoom - 1f))
    }
    return head * Pose(focus - turn.apply(target * zoom), turn)
}

internal data class TableSurface(val center: Point, val width: Float, val depth: Float)

/** Only a usable surface in front of the wearer may replace the current placement. */
internal fun nearestTable(head: Pose, tables: Iterable<TableSurface>): TableSurface? {
    val forward = head.rotation.apply(Point.FORWARD)
    val horizontal = Point(forward.x, 0f, forward.z).unit()
    return tables.filter { table ->
        val distance = table.center - head.point
        val range = Point(distance.x, 0f, distance.z).length()
        table.center.finite() && table.width >= .22f && table.depth >= .14f &&
            range in .17f..2.5f && distance.y in -1.45f..-.07f && (distance dot horizontal) >= range * .30f
    }.minByOrNull { (it.center - head.point).length() }
}

internal fun hoverAtTable(head: Pose, table: TableSurface): Pose {
    val face = head.point - table.center
    val rotation = Rotation.axis(Point.UP, atan2(face.x, face.z)) * Rotation.axis(Point.RIGHT, -.53f)
    return Pose(table.center + Point(0f, .094f, 0f), rotation)
}
