package org.pide.bcsr.core.sensing

import org.junit.Assert.assertEquals
import org.junit.Test
import org.pide.bcsr.core.features.DeviceEvent
import java.time.LocalDateTime
import java.time.ZoneId

class NightScreenTest {
    @Test fun countsOnlyNightScreenOns() {
        val zone = ZoneId.systemDefault()
        fun ts(hour: Int): Long =
            LocalDateTime.of(2026, 11, 16, hour, 0).atZone(zone).toInstant().toEpochMilli()
        val events = listOf(
            DeviceEvent(ts(2), DeviceEvent.Type.SCREEN_ON),
            DeviceEvent(ts(14), DeviceEvent.Type.SCREEN_ON),
            DeviceEvent(ts(3), DeviceEvent.Type.UNLOCK),
        )
        val start = ts(0)
        val got = SensingCollector.nightScreenMinutes(events, start, 24 * 3_600_000L, ts(23))
        assertEquals(5.0, got, 0.0) // one night SCREEN_ON × 5 min proxy
    }
}
