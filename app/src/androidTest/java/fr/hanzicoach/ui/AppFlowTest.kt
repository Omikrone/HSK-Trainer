package fr.hanzicoach.ui

import android.content.pm.ActivityInfo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.hanzicoach.MainActivity
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class AppFlowTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Before fun resetPersonalData() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        context.deleteDatabase("hanzi-coach.db")
        File(context.filesDir, "datastore/user_settings.preferences_pb").delete()
    }

    @Test fun onboardingStartsAndRestoresAnActiveSession() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            compose.waitUntil(25_000) { compose.onAllNodes(hasText("Bienvenue dans Hanzi Coach")).fetchSemanticsNodes().isNotEmpty() }
            scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
            compose.waitUntil(10_000) { compose.onAllNodes(hasText("Bienvenue dans Hanzi Coach")).fetchSemanticsNodes().isNotEmpty() }
            compose.onNode(hasScrollAction()).performScrollToIndex(3)
            compose.onNodeWithText("Faire le diagnostic").assertIsDisplayed()
            scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
            compose.waitUntil(10_000) { compose.onAllNodes(hasScrollAction()).fetchSemanticsNodes().isNotEmpty() }
            compose.onNode(hasScrollAction()).performScrollToIndex(3)
            compose.onNodeWithText("Passer pour le moment").performClick()
            compose.waitUntil(10_000) { compose.onAllNodes(hasText("Séance quotidienne")).fetchSemanticsNodes().isNotEmpty() }
            compose.waitUntil(25_000) { runCatching { compose.onNodeWithText("Commencer").assertIsEnabled() }.isSuccess }
            compose.onNodeWithText("Commencer").performClick()
            compose.waitUntil(10_000) { compose.onAllNodes(hasText("Quel caractère correspond à…")).fetchSemanticsNodes().isNotEmpty() }
            scenario.recreate()
            compose.waitUntil(10_000) { compose.onAllNodes(hasText("Quel caractère correspond à…")).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Quel caractère correspond à…").assertIsDisplayed()
            assertTrue(scenario.state.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED))
        }
    }
}
