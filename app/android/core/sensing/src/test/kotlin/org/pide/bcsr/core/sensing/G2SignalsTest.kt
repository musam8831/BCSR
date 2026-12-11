package org.pide.bcsr.core.sensing

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pins D-016 / G2 §2 so FR-05 cannot silently turn on. */
class G2SignalsTest {
    @Test fun usageAndScreenEnabled() = assertTrue(G2Signals.USAGE_AND_SCREEN)

    @Test fun notificationCountsRemainOff() = assertFalse(G2Signals.NOTIFICATION_COUNTS)

    @Test fun activityRemainsOptionalFlag() = assertTrue(G2Signals.ACTIVITY_OPTIONAL)
}
