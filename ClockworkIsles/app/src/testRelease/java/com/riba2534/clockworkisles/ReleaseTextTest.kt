package com.riba2534.clockworkisles

import org.junit.Assert.assertFalse
import org.junit.Test

class ReleaseTextTest {
    @Test fun noAtlasAtStartup() {
        assertFalse(PREPARE_INK)
        assertFalse(InkState().enabled)
    }
}
