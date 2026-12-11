package org.pide.bcsr

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Privacy Center on an emulator (T-M5-009): AC-FR-26 pause survives a restart, AC-FR-25 delete-all returns to onboarding. */
@RunWith(AndroidJUnit4::class)
class PrivacyUiTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val app = ApplicationProvider.getApplicationContext<BcsrApp>()
    private fun s(id: Int) = app.getString(id)

    @Before fun freshOnboardedStore() {
        app.startFresh()
        app.container!!.settings().onboarded = true
    }

    @After fun clean() = app.startFresh()

    private fun openPrivacy() = ActivityScenario.launch(MainActivity::class.java).also {
        compose.onNodeWithText(s(R.string.privacy)).performClick()
        compose.onNodeWithText(s(R.string.what_we_store)).assertIsDisplayed()
    }

    /** AC-FR-01 / AC-FR-02: declining notifications and Usage Access still finishes onboarding; Home and check-ins work. */
    @Test fun decliningPermissionsLeavesAppUsable() {
        app.container!!.settings().onboarded = false
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.onNodeWithText(s(R.string.next)).performClick() // welcome
            compose.onNodeWithText(s(R.string.next)).performClick() // how it works
            compose.onNodeWithText(s(R.string.not_now)).performClick() // notifications
            compose.onNodeWithText(s(R.string.usage_title)).assertIsDisplayed() // disclosure shown, nothing granted
            compose.onNodeWithText(s(R.string.not_now)).performClick() // Usage Access
            compose.onNodeWithText(s(R.string.next)).performScrollTo().performClick() // city, Asr, quiet hours
            compose.onNodeWithText(s(R.string.start)).performScrollTo().performClick() // research info
            compose.onNodeWithText(s(R.string.how_am_i)).assertIsDisplayed()
            assertTrue(!app.container!!.settings().sensingConsented) // AC-FR-02: no sensing
            compose.onNodeWithText(s(R.string.how_am_i)).performClick()
            compose.onNodeWithText(s(R.string.save)).performScrollTo().performClick()
            compose.onNodeWithText(s(R.string.no_item)).assertIsDisplayed() // check-in completes; empty approved catalogue
        }
    }

    private fun appops(mode: String) {
        val ui = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().uiAutomation
        android.os.ParcelFileDescriptor.AutoCloseInputStream(ui.executeShellCommand("appops set ${app.packageName} GET_USAGE_STATS $mode"))
            .use { it.readBytes() } // wait for the command to finish
    }

    /**
     * AC-FR-02: the user tapped Not now but then turned on Usage Access in Settings anyway. Even so, a real worker run
     * stores no sensing events, because consent is checked first (AG-12 on PR #43). Retention still runs.
     */
    @Test fun workerWithoutConsentStoresNoSensing() = kotlinx.coroutines.runBlocking {
        app.container!!.settings().sensingConsented = false
        appops("allow")
        try {
            assertTrue(org.pide.bcsr.core.sensing.hasUsageAccess(app)) // the access check alone would not stop it
            val result = androidx.work.testing.TestListenableWorkerBuilder<CheckInWorker>(app).build().doWork()
            assertEquals(androidx.work.ListenableWorker.Result.success(), result)
            val counts = app.container!!.store.counts()
            assertEquals(0L, counts["usage_event"]); assertEquals(0L, counts["device_event"])
            assertEquals(0L, counts["feature_window"]); assertEquals(0L, counts["state_estimate"])
        } finally {
            appops("default")
        }
    }

    /** AC-FR-26: the pause is stored, so it still holds when the store is opened again after a restart. */
    @Test fun pauseSurvivesRestart() {
        openPrivacy().use {
            compose.onNode(isToggleable()).performScrollTo().performClick()
            compose.waitForIdle()
            assertTrue(app.container!!.settings().paused)
        }
        app.openContainer() // a new container reads the store from disk, as after a process restart
        assertTrue(app.container!!.settings().paused)
    }

    /** AC-FR-25: delete-all with the two confirmations empties the store and returns to onboarding. */
    @Test fun deleteAllReturnsToOnboarding() {
        app.container!!.store.putSetting("city", "KARACHI")
        openPrivacy().use {
            compose.onNodeWithText(s(R.string.delete_all)).performScrollTo().performClick()
            compose.onNodeWithText(s(R.string.continue_)).performClick()
            compose.onNode(hasSetTextAction()).performTextInput("delete ") // case and spaces ignored (AG-12)
            compose.onNode(hasText(s(R.string.delete_all)) and hasAnyAncestor(isDialog())).performClick()
            compose.onNodeWithText(s(R.string.welcome_title)).assertIsDisplayed()
        }
        assertEquals(0L, app.container!!.store.counts().values.sum())
    }
}
