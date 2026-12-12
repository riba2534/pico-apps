package com.riba2534.abyssalgarden.render

import com.riba2534.abyssalgarden.garden.DetailTier
import com.riba2534.abyssalgarden.garden.Vec3

/** Visibility is the only operation permitted after an upload. */
fun interface CellDisplay {
    fun show(visible: Boolean)
}

/** One eye-centred selection for both views. Bounds include the full animation
 * envelope. The SDK keeps ownership of per-eye frustum clipping. */
class ReefCell(
    part: AbymPayload,
    distant: AbymPayload?,
    private val tier: Int,
    private val range: Float,
    entryEye: Vec3,
    private val closeLimit: Float = 33f,
    private val create: (AbymPayload, Boolean) -> CellDisplay,
) {
    private val center = Vec3(part.centerX, part.centerY, part.centerZ)
    private val half = Vec3(part.halfX, part.halfY, part.halfZ)
    private val nearTris = part.indexCount / 3
    private val farTris = (distant?.indexCount ?: 0) / 3
    private val levels = arrayOfNulls<CellDisplay>(2)
    private var pending: AbymPayload? = null
    val deferredTriangles: Int get() = (pending?.indexCount ?: 0)/3
    private val entryDistanceSq = distanceSq(entryEye)
    private val nearSq = closeLimit * closeLimit
    private val enterSq = (closeLimit-5f)*(closeLimit-5f)
    private val preloadNearSq = (closeLimit+5f)*(closeLimit+5f)
    private val preloadFarSq = (closeLimit-10f)*(closeLimit-10f)
    private var close = distant == null || entryDistanceSq <= nearSq
    private var selection = if (close) 1 else 2
    private var visible = true
    var uploadPriority = 0
        private set

    init {
        // Upload the correct representation immediately, also behind the
        // head. Keep only the alternative's bytes until approaching its band.
        levels[selection-1] = create(if (close) part else checkNotNull(distant), true)
        val other = if (close) distant else part
        if (other != null) {
            // Large RawMesh creations block the update thread. Only defer
            // small, isolated uploads outside the entry prefetch band.
            if (other.vertexCount > 4000 || entryDistanceSq in preloadFarSq..preloadNearSq) {
                levels[if (other.distant) 1 else 0] = create(other, false)
            } else {
                pending = BinaryMeshLoader.compact(other)
            }
        }
    }

    private fun distanceSq(eye: Vec3): Float {
        val x = (kotlin.math.abs(eye.x - center.x) - half.x).coerceAtLeast(0f)
        val y = (kotlin.math.abs(eye.y - center.y) - half.y).coerceAtLeast(0f)
        val z = (kotlin.math.abs(eye.z - center.z) - half.z).coerceAtLeast(0f)
        return x*x + y*y + z*z
    }

    fun update(eye: Vec3, detail: DetailTier, forward: Vec3): Int {
        val d2 = distanceSq(eye)
        val limit = if (visible) range + 6 else range
        // The union of both eye frusta lies inside this inflated forward
        // half space. Include the complete animated AABB plus a turn margin.
        val extent = kotlin.math.abs(forward.x)*half.x + kotlin.math.abs(forward.y)*half.y +
            kotlin.math.abs(forward.z)*half.z
        val depth = (center.x-eye.x)*forward.x + (center.y-eye.y)*forward.y + (center.z-eye.z)*forward.z
        // Never clip the forward hemisphere. Preserve head translation and
        // another 8–12 degrees behind it for fast turns and late latching.
        visible = tier <= detail.index && d2 < limit * limit && depth + extent + 0.22f +
            kotlin.math.sqrt(d2) * (if (visible) 0.21f else 0.14f) >= 0f
        close = farTris == 0 || d2 <= if (close) nearSq else enterSq
        // Prioritise the visible foreground after a jump. While swimming,
        // start ten metres before the switch, even behind the head.
        val wanted = if (close) 1 else 2
        val missing = levels[wanted-1] == null
        val approaching = if (close) d2 > preloadFarSq else d2 < preloadNearSq
        uploadPriority = when {
            tier > detail.index || pending == null -> 0
            visible && missing -> if (close) 4 else 3
            missing -> 2
            approaching -> 1
            else -> 0
        }
        // Retain the resident representation until the new one can draw.
        val next = if (!visible) 0 else if (missing) 3-wanted else wanted
        if (selection != next) {
            if (selection != 0) checkNotNull(levels[selection-1]).show(false)
            if (next != 0) checkNotNull(levels[next-1]).show(true)
            selection = next
        }
        return when (next) {
            0 -> 0
            1 -> nearTris
            else -> farTris
        }
    }

    fun prepareAlternate() {
        val payload = checkNotNull(pending)
        levels[if (payload.distant) 1 else 0] = create(payload, false)
        pending = null
    }
}

class ReefVisibility(val cells: List<ReefCell>, entryEye: Vec3) {
    var enabledCellTriangles = 0
        private set
    var enabledCells = 0
        private set
    private var lastEye = entryEye
    private var detail: DetailTier? = null
    private var lastForward = Vec3.ZERO

    var pendingCount = 0
        private set
    var visibleFallbacks = 0
        private set

    fun applyDetailTier(tier: DetailTier) = updateCells(lastEye, tier, lastForward, allowUpload = false)

    fun updateCells(eye: Vec3, tier: DetailTier, forward: Vec3, allowUpload: Boolean = true) {
        val previous = lastEye
        if (pendingCount == 0 && detail == tier && (previous-eye).lengthSq() < 0.01f &&
            (forward-lastForward).lengthSq() < 0.0004f) return
        lastForward = forward
        detail = tier
        lastEye = eye
        enabledCellTriangles = 0
        enabledCells = 0
        pendingCount = 0
        visibleFallbacks = 0
        var candidate: ReefCell? = null
        for (cell in cells) {
            val tris = cell.update(eye, tier, forward)
            if (tris > 0) enabledCells++
            enabledCellTriangles += tris
            if (cell.uploadPriority > 0) pendingCount++
            if (cell.uploadPriority >= 3) visibleFallbacks++
            if (cell.uploadPriority > (candidate?.uploadPriority ?: 0)) candidate = cell
        }
        // Never upload the entire backlog on a view change. Re-evaluate
        // visibility next frame even if the diver has stopped swimming.
        if (allowUpload) candidate?.prepareAlternate()
    }
}
