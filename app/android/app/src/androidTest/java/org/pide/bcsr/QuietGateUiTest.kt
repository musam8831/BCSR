package org.pide.bcsr

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.pide.bcsr.core.inference.ContextState
import org.pide.bcsr.core.inference.StateEstimate
import org.pide.bcsr.core.policy.salahTimes
import java.time.LocalDate
import java.time.LocalTime

/**
 * TC-FR-21-04 on an emulator (T-M5-008): the real notification path, with the real Adhan Salah times for the default city,
 * shows nothing inside quiet hours or a Salah window, and shows one neutral check-in at a free time.
 * Real phones and OEM background limits stay with T-M5-014.
 */
@RunWith(AndroidJUnit4::class)
class QuietGateUiTest {
    private val app = ApplicationProvider.getApplicationContext<BcsrApp>()
    private val nm = app.getSystemService(NotificationManager::class.java)
    private val day = LocalDate.of(2026, 12, 12)
    private val worry = StateEstimate(ContextState.PASSIVE.associateWith { if (it == ContextState.WORRY) 0.8 else 0.04 }, "t")

    @Before fun fresh() {
        app.startFresh()
        InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(app.packageName, Manifest.permission.POST_NOTIFICATIONS)
        nm.cancelAll()
        // positive control: without the permission every "silent" assertion below would pass for the wrong reason
        assertEquals(PackageManager.PERMISSION_GRANTED, app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS))
    }

    @After fun clean() {
        nm.cancelAll()
        app.startFresh()
    }

    private fun tryPost(at: java.time.LocalDateTime) =
        postCheckInIfAllowed(app, app.container!!.settings(), worry, at, System.currentTimeMillis())

    /** notify() posts asynchronously, so wait briefly (up to 2 s) for the expected count before reading. */
    private fun shown(count: Int): Array<android.service.notification.StatusBarNotification> {
        repeat(20) { if (nm.activeNotifications.size >= count) return nm.activeNotifications; Thread.sleep(100) }
        return nm.activeNotifications
    }

    private fun assertSilentAt(at: java.time.LocalDateTime) {
        assertFalse("posted at $at", tryPost(at))
        assertEquals(0, nm.activeNotifications.size)
        assertEquals(0, app.container!!.settings().checkInsSentToday) // a blocked prompt never counts toward the cap
    }

    @Test fun quietHoursShowNothing() {
        assertSilentAt(day.atTime(23, 30))
        assertSilentAt(day.atTime(3, 0))
    }

    @Test fun salahWindowShowsNothing() {
        val s = app.container!!.settings()
        salahTimes(day, s.city, asr = s.asr).forEach { t ->
            assertSilentAt(day.atTime(t)) // at the call
            assertSilentAt(day.atTime(t).plusMinutes(10)) // inside the 15-minute buffer after it
            assertSilentAt(day.atTime(t).minusMinutes(10)) // and before it
            assertSilentAt(day.atTime(t).plusMinutes(14)) // just inside the buffer edge
        }
    }

    @Test fun freeTimePostsOneNeutralCheckIn() {
        val free = day.atTime(LocalTime.of(10, 0)) // after sunrise and before Dhuhr in every season
        assertTrue(tryPost(free))
        val n = shown(1).single().notification
        assertEquals(app.getString(R.string.notif_text), n.extras.getString(Notification.EXTRA_TEXT)) // a question, no feeling named
        assertEquals(Notification.VISIBILITY_PRIVATE, n.visibility)
        assertEquals(1, app.container!!.settings().checkInsSentToday)
        assertFalse(tryPost(free.plusMinutes(1))) // the minimum gap now holds the next one back
        assertEquals(1, shown(1).size)
    }

    @Test fun dailyCapShowsNothingMore() {
        app.container!!.settings().checkInsSentToday = DAILY_CAP
        assertFalse(tryPost(day.atTime(10, 0)))
        assertEquals(0, nm.activeNotifications.size)
    }
}
