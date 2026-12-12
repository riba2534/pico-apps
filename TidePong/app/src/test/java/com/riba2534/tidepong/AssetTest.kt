package com.riba2534.tidepong

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Arrays
import kotlin.math.*

class AssetTest {
    private val root = File("src/main/assets")
    private fun binary(name: String) =
        ByteBuffer.wrap(File(root,"$name.bay").readBytes()).order(ByteOrder.LITTLE_ENDIAN)

    @Test fun meshesAreCompleteAndHaveAccurateBounds() {
        val parts = root.listFiles()!!.filter { it.extension=="bay" }
        assertEquals(17,parts.size)
        var triangles = 0
        var vertices = 0
        for (f in parts) {
            val b = binary(f.nameWithoutExtension)
            assertEquals(0x31594142,b.int)
            val tex = String(b.array(),4,12,Charsets.US_ASCII).trimEnd('\u0000')
            assertTrue(File(root,"$tex.png").isFile)
            b.position(16)
            val n = b.int
            val count = b.int
            assertEquals(0,count%3)
            assertEquals(48+48*n+4*count,b.capacity())
            val low = FloatArray(3) { b.float }
            val high = FloatArray(3) { b.float }
            val a = FloatArray(3) { Float.MAX_VALUE }
            val z = FloatArray(3) { -Float.MAX_VALUE }
            repeat(n) {
                repeat(3) { axis ->
                    val x = b.float
                    a[axis] = min(a[axis],x)
                    z[axis] = max(z[axis],x)
                }
                repeat(9) { assertTrue(b.float.isFinite()) }
            }
            assertArrayEquals(low,a,.000001f)
            assertArrayEquals(high,z,.000001f)
            repeat(count) { assertTrue(b.int in 0 until n) }
            triangles += count/3
            vertices += n
        }
        println("assets=${parts.size} vertices=$vertices triangles=$triangles")
        assertTrue(triangles in 30000..65000)
    }

    @Test fun colliderAndRenderedBladeBallTableAndNetMatchInMetres() {
        val blade = binary("blade")
        val ball = binary("ball")
        assertEquals(BLADE,blade.getFloat(36).toDouble(),1e-7)
        assertEquals(HALF,blade.getFloat(44).toDouble(),1e-7)
        assertEquals(RADIUS,ball.getFloat(40).toDouble(),1e-7)
        val table = binary("table")
        fun exists(test: (Double,Double,Double)->Boolean) = (0 until table.getInt(16)).any {
            val i = 48+it*48
            test(table.getFloat(i).toDouble(),table.getFloat(i+4).toDouble(),table.getFloat(i+8).toDouble())
        }
        assertTrue(exists { x,y,z -> abs(x-WIDTH)<1e-6 && abs(y-HEIGHT)<1e-6 && abs(z-END)<1e-6 })
        assertTrue(exists { _,y,z -> abs(y-NET)<1e-6 && abs(z)<.002 })
        val grip = binary("grip")
        assertEquals(-.182,grip.getFloat(28).toDouble(),.0001)
    }

    @Test fun ballStampSharesTheSurfaceAndBatFitsTheMotionBounds() {
        for (name in listOf("ball","grip","blade")) {
            val b = binary(name)
            for (v in 0 until b.getInt(16)) {
                val at = 48+v*48
                val x = b.getFloat(at).toDouble()
                val y = b.getFloat(at+4).toDouble()
                val z = b.getFloat(at+8).toDouble()
                when (name) {
                    "ball" -> assertEquals(RADIUS,sqrt(x*x+y*y+z*z),1e-7)
                    "grip" -> assertTrue(y in -.182001..0.0 && hypot(x,z)<.022)
                    "blade" -> assertTrue(sqrt(x*x+y*y+z*z)<.080)
                }
            }
        }
    }

    @Test fun iconLayersAndFallbackUseStandardSrgbWithoutEmbeddedProfiles() {
        val res = File("src/main/res")
        val icons = (0..2).flatMap { listOf("drawable/icon_3d_layer_$it.png","drawable/icon_3d_sdf_$it.png") } +
            "mipmap-xxxhdpi/ic_spatial_launcher.png"
        val hashes = icons.map { name ->
            val bytes = File(res,name).readBytes()
            val png = ByteBuffer.wrap(bytes)
            assertEquals(0x89504e47.toInt(),png.int)
            assertEquals(1024,png.getInt(16))
            assertEquals(1024,png.getInt(20))
            assertEquals(6,png.get(25).toInt())
            png.position(8)
            var tags = 0
            while (png.hasRemaining()) {
                val size = png.int
                val chunk = ByteArray(4).also { png.get(it) }.toString(Charsets.US_ASCII)
                assertNotEquals("iCCP",chunk)
                if (chunk=="sRGB") {
                    assertEquals(1,size)
                    assertEquals(1,png.get(png.position()).toInt())
                    tags++
                }
                png.position(png.position()+size+4) // 数据与校验码
            }
            assertEquals(if (name.contains("sdf")) 0 else 1,tags)
            Arrays.hashCode(bytes)
        }
        assertEquals(7,hashes.distinct().size)
    }

    @Test fun impactSamplesAreDistinctMonoPcm() {
        val sizes = mutableSetOf<Int>()
        for (name in listOf("wood","bat","mesh")) {
            val b = ByteBuffer.wrap(File(root,"$name.wav").readBytes()).order(ByteOrder.LITTLE_ENDIAN)
            assertEquals(1,b.getShort(22).toInt())
            assertEquals(44100,b.getInt(24))
            assertEquals(16,b.getShort(34).toInt())
            sizes += b.capacity()
        }
        assertEquals(3,sizes.size)
    }
}
