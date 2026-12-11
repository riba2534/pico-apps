package com.riba2534.stardrift

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioAssetsTest {
    private val assets = File("src/main/assets")

    @Test fun everySynthesizedSoundHasAnUncompressedMonoPcmHeader() {
        val names = setOf("engine_loop", "drift_loop", "bgm_loop", "boost", "charge_1", "charge_2",
            "charge_3", "count_beep", "go_beep", "lap", "finish", "hit", "pad_boost")
        val files = assets.resolve("audio").listFiles()!!.filter { it.extension == "wav" }
        assertEquals(names, files.map { it.nameWithoutExtension }.toSet())
        for (file in files) {
            val bytes = file.readBytes()
            assertEquals("RIFF", String(bytes, 0, 4))
            assertEquals("WAVE", String(bytes, 8, 4))
            val data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            assertEquals(1, data.getShort(20).toInt())
            assertEquals(1, data.getShort(22).toInt())
            assertEquals(22050, data.getInt(24))
            assertEquals(16, data.getShort(34).toInt())
            assertEquals(bytes.size - 44, data.getInt(40))
            assertTrue(file.name, (44 until bytes.size step 2).any { data.getShort(it).toInt() != 0 })
        }
        assertFalse(assets.resolve("box.usdz").exists())
    }
}
