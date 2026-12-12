import com.riba2534.oilpaint3d.render.*
import com.riba2534.oilpaint3d.scene.*
import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.math.*

fun main(args: Array<String>) = runBlocking {
    val dir = File(args.single()).also { it.mkdirs() }
    val archive = PaintArchive(save = { File(dir, it).outputStream() }, log = ::println)
    val atlas = BrushAtlas.renderPixelsSync()
    archive.pixels("impasto", 2048 * 1024) { atlas.impastoPixels }
    archive.pixels("glow", 1024 * 512) { atlas.glowPixels }
    val snow = AuroraSceneBuilder.prepare(archive)
    archive.pixels("veil", 4096 * 1024) { veil(AuroraSceneBuilder.buildAuroraVeilStrokes(), atlas.glowPixels) }
    val ground = GroundPaint.auroraTerrainUnderpainting(snow.terrain)
    archive.pixels("snow", 1024 * 1024) { ground }
    val forest = AutumnSceneBuilder.prepare(archive)
    val leaves = GroundPaint.autumnTerrainUnderpainting(forest.terrain)
    archive.pixels("leaves", 1024 * 1024) { leaves }
    Unit
}

// Unwrap the original 2,314 brush quads into the upper hemisphere, accumulating
// in linear light. Keep the dynamic rays, meteors and waves in stereo geometry.
private fun veil(mesh: StrokeMeshBuilder, brushes: IntArray): IntArray {
    val w = 4096
    val h = w / 4
    val radiance = FloatArray(w * h * 3)
    val x = FloatArray(3)
    val y = FloatArray(3)
    val lut = FloatArray(256) { (it / 255f).pow(2.2f) }
    for (t in 0 until mesh.indexCount step 3) {
        val idx = IntArray(3) { mesh.indices[t + it] }
        for (k in 0..2) {
            val i = idx[k] * 3
            val px = mesh.pos[i]
            val py = mesh.pos[i + 1]
            val pz = mesh.pos[i + 2]
            val scale = w / (2f * PI.toFloat())
            x[k] = atan2(pz, px) * scale
            if (x[k] > x[0] + w / 2) x[k] -= w
            if (x[k] < x[0] - w / 2) x[k] += w
            y[k] = atan2(hypot(px, pz), py) * scale
        }
        val det = (y[1] - y[2]) * (x[0] - x[2]) + (x[2] - x[1]) * (y[0] - y[2])
        if (abs(det) < 1e-6f) continue
        for (j in max(0, y.min().toInt())..min(h - 1, y.max().toInt())) {
            for (i in floor(x.min()).toInt()..ceil(x.max()).toInt()) {
                val dx = i + 0.5f - x[2]
                val dy = j + 0.5f - y[2]
                val a = ((y[1] - y[2]) * dx + (x[2] - x[1]) * dy) / det
                val b = ((y[2] - y[0]) * dx + (x[0] - x[2]) * dy) / det
                val c = 1 - a - b
                if (minOf(a, b, c) < 0f) continue
                fun sample(data: FloatArray, stride: Int, channel: Int) = data[idx[0] * stride + channel] * a +
                    data[idx[1] * stride + channel] * b + data[idx[2] * stride + channel] * c
                val u = (sample(mesh.uv, 2, 0) * 1024).toInt()
                val v = ((1f - sample(mesh.uv, 2, 1)) * 512).toInt()
                val intensity = brushes[v * 1024 + u] and 255
                val gain = lut[intensity] * (intensity / 255f)
                val dst = (j * w + (i and (w - 1))) * 3
                for (ch in 0..2) radiance[dst + ch] += sample(mesh.col, 4, ch) * gain
            }
        }
    }
    fun channel(i: Int) = ((1f - exp(-radiance[i] * .68f)).pow(1f / 2.2f) * 255).roundToInt()
    return IntArray(w * h) { i ->
        (channel(i * 3) shl 16) or (channel(i * 3 + 1) shl 8) or channel(i * 3 + 2)
    }
}
