package com.riba2534.crimsonloong

import com.riba2534.crimsonloong.core.ProceduralWonderTextures
import com.riba2534.crimsonloong.core.WonderPack
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class WonderPackTest {
    @Test fun packedTexturesMatchTheGenerator() {
        val target = File("src/main/assets", WonderPack.FILE)
        val maps = ProceduralWonderTextures.generateAll()
        if (System.getenv("CRIMSON_BAKE") == "1") WonderPack.write(target.outputStream(), maps)
        val packed = WonderPack.read(target.inputStream())
        assertEquals(maps.keys, packed.keys)
        maps.forEach { (key, source) ->
            val img = packed.getValue(key)
            assertEquals(source.width, img.width)
            assertEquals(source.height, img.height)
            assertEquals(source.straightAlpha, img.straightAlpha)
            assertArrayEquals(key, source.pixels, img.pixels)
        }
    }
}
