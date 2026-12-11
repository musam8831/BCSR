package org.pide.bcsr

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** AC-FR-02 / AC-FR-26 (T-M5-009): when the worker may store sensing events. */
class SensingGateTest {
    @Test fun pauseStopsCollection() {
        assertTrue(shouldCollect(consented = true, paused = false))
        assertFalse(shouldCollect(consented = true, paused = true)) // AC-FR-26
    }

    @Test fun declinedDisclosureNeverCollects() {
        assertFalse(shouldCollect(consented = false, paused = false)) // AC-FR-02
        assertFalse(shouldCollect(consented = false, paused = true))
    }
}
