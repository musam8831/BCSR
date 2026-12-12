package org.pide.bcsr

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.pide.bcsr.core.content.CatalogueItem
import java.io.File
import java.util.Locale

/** One tap on mood 3 and energy 3, then Skip (the tap that saves without a context tag). */
internal fun ComposeTestRule.skipCheckIn(app: Context) {
    onNodeWithContentDescription(app.getString(R.string.scale_value, app.getString(R.string.mood), 3)).performClick()
    onNodeWithContentDescription(app.getString(R.string.scale_value, app.getString(R.string.energy), 3)).performClick()
    onNodeWithText(app.getString(R.string.skip)).performScrollTo().performClick()
}

/** Rows of the `label` table (without the header), read through the user's own export (FR-25). */
private fun labelRows(app: BcsrApp): List<String> {
    val f = app.container!!.store.exportTo(File(app.cacheDir, "label-test.csv"))
    val lines = f.readLines().also { f.delete() }
    return lines.drop(lines.indexOf("## label") + 2).takeWhile { !it.startsWith("## ") }
}

/** Placeholder item: no scripture, only labelled stand-ins (AGENTS.md §2). Shape follows content/schema/catalogue.schema.json. */
private fun item(id: String, state: String, en: String, ur: String) = Json.parseToJsonElement(
    """{"id":"$id","states":["$state"],"title":{"en":"$en","ur":"$ur"},"arabic":"ARABIC-PLACEHOLDER-$id",
    "transliteration":{"en":"translit-$id"},"translation":{"en":"English-$id","ur":"Urdu-$id","source":"Source-$id"},
    "reference":{"kind":"quran","surah":2,"ayah_from":255,"ayah_to":257},"verification":{"status":"approved"}}""",
).let { CatalogueItem(id, setOf(state), "approved", it as JsonObject) }

/** UX-02 on an emulator (T-M5-010): AC-FR-13 (≤ 3 taps, stored fields) and the notification opening the check-in. */
@RunWith(AndroidJUnit4::class)
class CheckInUiTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val app = ApplicationProvider.getApplicationContext<BcsrApp>()
    private fun s(id: Int) = app.getString(id)

    @Before fun freshOnboardedStore() {
        app.startFresh()
        app.container!!.settings().onboarded = true
    }

    @After fun clean() = app.startFresh()

    private fun chip(label: Int, v: Int) = compose.onNodeWithContentDescription(app.getString(R.string.scale_value, s(label), v))

    /** Tap 1 mood, tap 2 energy, tap 3 a context: saved with valence, energy, tag and time. */
    @Test fun threeTapsSaveMoodEnergyAndContext() {
        val before = System.currentTimeMillis()
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.onNodeWithText(s(R.string.how_am_i)).performClick()
            chip(R.string.mood, 4).performClick()
            chip(R.string.energy, 2).performClick()
            compose.onNodeWithText(s(R.string.state_worry)).performScrollTo().performClick()
            compose.onNodeWithText(s(R.string.no_item)).assertIsDisplayed() // recommendation screen: nothing approved yet
        }
        val row = labelRows(app).single().split(",")
        assertTrue(row[0].toLong() >= before)
        assertEquals(listOf("4", "2", "CS-02", "EMA"), row.drop(1))
    }

    /** Skipping the context is still the third tap, and it stores no tag rather than a guessed one. */
    @Test fun skipSavesWithoutATag() {
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.onNodeWithText(s(R.string.how_am_i)).performClick()
            compose.onNodeWithText(s(R.string.skip)).assertIsNotEnabled() // mood and energy first
            compose.skipCheckIn(app)
        }
        assertEquals(listOf("3", "3", "", "EMA"), labelRows(app).single().split(",").drop(1))
    }

    /** Mood and energy picked before a rotation are still picked after it (AG-12 should-fix). */
    @Test fun selectionSurvivesRecreate() {
        ActivityScenario.launch(MainActivity::class.java).use { sc ->
            compose.onNodeWithText(s(R.string.how_am_i)).performClick()
            chip(R.string.mood, 4).performClick()
            chip(R.string.energy, 2).performClick()
            sc.recreate()
            compose.onNodeWithText(s(R.string.skip)).assertIsEnabled()
        }
    }

    /** singleTop: a notification tapped while the app is open arrives through onNewIntent. */
    @Test fun notificationWhileOpenShowsCheckIn() {
        ActivityScenario.launch(MainActivity::class.java).use { sc ->
            compose.onNodeWithText(s(R.string.how_am_i)).assertIsDisplayed()
            sc.onActivity { it.startActivity(Intent(app, MainActivity::class.java).putExtra(EXTRA_OPEN_CHECK_IN, true)) } // singleTop → onNewIntent
            compose.waitUntil(5_000) { runCatching { compose.onNodeWithText(s(R.string.checkin_title)).assertIsDisplayed() }.isSuccess }
        }
    }

    /** UX-02: the notification opens the check-in, not Home. */
    @Test fun notificationIntentOpensCheckIn() {
        val intent = Intent(app, MainActivity::class.java).putExtra(EXTRA_OPEN_CHECK_IN, true)
        ActivityScenario.launch<MainActivity>(intent).use {
            compose.onNodeWithText(s(R.string.checkin_title)).assertIsDisplayed()
        }
    }
}

/** UX-03 item card and the library on an emulator (T-M5-010): AC-FR-18 and AC-FR-20 with placeholder items. */
@RunWith(AndroidJUnit4::class)
class LibraryUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val app = ApplicationProvider.getApplicationContext<BcsrApp>()
    private fun s(id: Int) = app.getString(id)
    private val a = item("DUA-1", "CS-02", "Title one", "عنوان ایک")
    private val b = item("DUA-2", "CS-06", "Title two", "عنوان دو")

    @Before fun freshStore() = app.startFresh()

    @After fun clean() = app.startFresh()

    private fun withLocale(tag: String, content: @androidx.compose.runtime.Composable () -> Unit) = compose.setContent {
        val cfg = Configuration(LocalConfiguration.current).apply { setLocale(Locale.forLanguageTag(tag)) }
        // a Column, as BcsrUi has: bare siblings would overlap and a click would hit the wrong one
        CompositionLocalProvider(LocalConfiguration provides cfg) { MaterialTheme { Column(Modifier.verticalScroll(rememberScrollState())) { content() } } }
    }

    /** AC-FR-18: Arabic, labelled transliteration, translation with its source, and the reference from the catalogue fields. */
    @Test fun cardShowsArabicTransliterationTranslationAndReference() {
        withLocale("en") { ItemCard(app.container!!, a) }
        listOf("Title one", "ARABIC-PLACEHOLDER-DUA-1", s(R.string.transliteration_aid), "translit-DUA-1", "English-DUA-1", "Source-DUA-1", "Qur'an 2:255–257")
            .forEach { compose.onNodeWithText(it).assertIsDisplayed() }
    }

    /** AC-FR-18: the selected language decides the translation and the title. */
    @Test fun cardFollowsTheAppLanguage() {
        withLocale("ur") { ItemCard(app.container!!, a) }
        compose.onNodeWithText("Urdu-DUA-1").assertIsDisplayed()
        compose.onNodeWithText("عنوان ایک").assertIsDisplayed()
        compose.onNodeWithText("English-DUA-1").assertDoesNotExist()
    }

    /** AC-FR-20: browse by situation, search in English or Urdu, and favourites that survive a restart. */
    @Test fun browseSearchAndFavouritesPersist() {
        withLocale("en") { Library(app.container!!, {}, listOf(a, b)) }
        compose.onNodeWithText("Title one").assertExists(); compose.onNodeWithText("Title two").assertExists()
        compose.onNodeWithText(s(R.string.state_sleepless)).performScrollTo().performClick() // situation CS-06
        compose.onNodeWithText("Title one").assertDoesNotExist(); compose.onNodeWithText("Title two").assertExists()
        compose.onNodeWithText(s(R.string.state_sleepless)).performScrollTo().performClick() // off again
        compose.onNode(hasSetTextAction()).performTextInput("ایک") // Urdu word in a title
        compose.onNodeWithText("Title one").assertExists(); compose.onNodeWithText("Title two").assertDoesNotExist()
        compose.onNodeWithText(s(R.string.save_favourite)).performScrollTo().performClick() // favourite DUA-1
        assertEquals(setOf("DUA-1"), app.container!!.store.favourites())
        app.openContainer() // reads the store from disk again; same process, so a restart is only approximated (T-M5-014 for a real one)
        assertEquals(setOf("DUA-1"), app.container!!.store.favourites())
    }

    @Test fun savedFilterListsOnlyFavourites() {
        app.container!!.store.setFavourite("DUA-2", true)
        withLocale("en") { Library(app.container!!, {}, listOf(a, b)) }
        compose.onNodeWithText(s(R.string.saved_only)).performScrollTo().performClick()
        compose.onNodeWithText("Title two").assertExists(); compose.onNodeWithText("Title one").assertDoesNotExist()
        assertEquals(1, compose.onAllNodesWithText(s(R.string.saved)).fetchSemanticsNodes().size) // its toggle reads "Saved"
    }
}
