package com.riba2534.crimsonloong

import org.junit.Assert.*
import org.junit.Test

class TrackingLogTest {
    @Test fun trackingDetailsAreCompiledOnlyIntoDebug() {
        // Check compiled constants without initializing the Android scene singleton.
        val code = requireNotNull(javaClass.getResourceAsStream("CrimsonApp.class")).use {
            it.readBytes().toString(Charsets.ISO_8859_1)
        }
        for (detail in listOf("Anchored HMD pos=", "pitchSin=", "lStick=(", "rStick=(", "trig=(", "grip=(")) {
            assertEquals(detail, BuildConfig.DEBUG, detail in code)
        }
        for (metric in listOf("First 3D update buildTimeMs=", "CrimsonFrames", "Controller link state:")) {
            assertTrue(metric, metric in code)
        }
    }
}
