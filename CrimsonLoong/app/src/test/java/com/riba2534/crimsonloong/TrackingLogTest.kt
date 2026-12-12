package com.riba2534.crimsonloong

import org.junit.Assert.*
import org.junit.Test

class TrackingLogTest {
    private fun constants(name: String) =
        requireNotNull(javaClass.getResourceAsStream("$name.class")).use {
            it.readBytes().toString(Charsets.ISO_8859_1)
        }

    @Test fun trackingDetailsAreCompiledOnlyIntoDebug() {
        // Check compiled constants without initializing the Android scene singleton.
        val code = constants("CrimsonApp")
        for (detail in listOf("Anchored HMD pos=", "pitchSin=", "lStick=(", "rStick=(", "trig=(", "grip=(")) {
            assertEquals(detail, BuildConfig.DEBUG, detail in code)
        }
    }

    @Test fun onlyDebugIncludesControllerActionsAndTrialResults() {
        val code = constants("CrimsonApp")
        for (detail in listOf(
            "First 3D update buildTimeMs=", "CrimsonFrames", "Controller link state:",
            "Trial start t=", "Trial exit score=", "Trial beat=", "Trial paused for tracking",
            "Action panelVisible=", "Action selectViewpoint=", "Action jumpChapter=", "Action togglePlay",
            "Miracle roar power=", "Miracle thunder dual=", "Stage focus changed:", "Lifecycle ON_PAUSE",
        )) {
            assertEquals(detail, BuildConfig.DEBUG, detail in code)
        }
    }

    @Test fun frameSerializationAndStartupTimingAreDebugOnly() {
        assertEquals(BuildConfig.DEBUG, "endNs=" in constants("core/UpdateWindow"))
        assertEquals(BuildConfig.DEBUG, "grove trees=" in constants("render/GroveRenderer"))
        assertEquals(BuildConfig.DEBUG, "Built Crimson Loong world in " in constants("render/WorldSceneBuilder"))
        // The texture worker is compiled into the coroutine body.
        assertEquals(BuildConfig.DEBUG, "decodeWorkerMs=" in constants("render/PbrMaterialFactory\$warmTextures\$2"))
        assertEquals(BuildConfig.DEBUG, "Tracking started:" in constants("content/HomeStageKt"))
    }

    @Test fun releaseWarningsOmitExceptionText() {
        val code = constants("audio/ScoreAudio")
        assertTrue("SoundPool init failed" in code)
        assertEquals(BuildConfig.DEBUG, "SoundPool init failed: " in code)
        assertEquals(BuildConfig.DEBUG, "Audio sync warning: " in code)
    }
}
