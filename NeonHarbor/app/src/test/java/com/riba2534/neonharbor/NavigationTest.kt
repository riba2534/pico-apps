package com.riba2534.neonharbor

import org.junit.Assert.*
import org.junit.Test

class NavigationTest {
    private val nav = Navigation()

    @Test fun queuedHideCannotDefeatPauseEvenAfterOpeningMap() {
        nav.resolve(false, 3, true)
        for (hands in 0..3) {
            nav.requested = Panel.MAP
            nav.resolve(false, hands, true)
            // Queue pause and hide before the next scene tick.
            nav.requested = Panel.HIDDEN
            assertTrue(nav.resolve(true, hands, true))
            assertEquals(Panel.TIP, nav.requested)
            assertFalse(nav.canHide)
            nav.resolve(false, hands, true)
            assertEquals(Panel.TIP, nav.requested)
        }
    }

    @Test fun onlyTwoFreshControllersCanKeepBothPanelsHidden() {
        for (hands in 0..2) {
            nav.resolve(false, 3, true)
            nav.requested = Panel.HIDDEN
            nav.resolve(false, 3, true)
            assertEquals(Panel.HIDDEN, nav.requested)
            assertTrue(nav.resolve(false, hands, true))
            assertEquals(Panel.TIP, nav.requested)
            nav.requested = Panel.HIDDEN
            nav.resolve(false, hands, true)
            assertEquals(Panel.TIP, nav.requested)
        }
    }

    @Test fun focusRecenterAndTimeoutAlwaysRecoverNavigation() {
        nav.resolve(false, 3, true)
        nav.requested = Panel.HIDDEN
        nav.resolve(false, 3, true)
        nav.interrupt()
        nav.requested = Panel.HIDDEN
        assertTrue(nav.resolve(false, 3, true))
        assertEquals(Panel.TIP, nav.requested)
        nav.requested = Panel.HIDDEN
        nav.resolve(false, 3, false)
        assertEquals(Panel.TIP, nav.requested)
        nav.requested = Panel.MAP
        nav.resolve(true, 0, false)
        assertEquals(Panel.MAP, nav.requested)
    }

    @Test fun brakeAndNeutralPreventCarryingHeldStickAcrossRecovery() {
        val input = Input()
        input.push(1,0,0f,0f,0f)
        nav.resolve(false,3,true)
        input.push(7,Key.LEFT,.7f,1f,.8f)
        nav.interrupt()
        if (nav.resolve(false,3,input.fresh(7))) input.clear()
        input.push(10,Key.LEFT,.7f,1f,.8f)
        assertEquals(0,input.take(10))
        assertFalse(input.live)
        assertEquals(0f,input.forward,0f)
        input.push(11,0,0f,0f,0f)
        input.push(12,0,0f,.66f,0f)
        input.take(12)
        assertTrue(input.live)
        assertEquals(.66f,input.forward,0f)
        assertFalse(input.fresh(270_000_013L))
    }
}
