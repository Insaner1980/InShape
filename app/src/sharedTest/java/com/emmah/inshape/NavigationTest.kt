package com.emmah.inshape

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.emmah.inshape.data.newId
import com.emmah.inshape.demo.DemoFixtures
import com.emmah.inshape.navigation.AppNavigation
import com.emmah.inshape.ui.theme.DarkColors
import com.emmah.inshape.ui.theme.InShapeTheme
import com.emmah.inshape.ui.theme.ThemeMode
import com.emmah.inshape.ui.theme.longDate
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NavigationTest {
    @get:Rule val compose = createComposeRule()
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val databaseName = "navigation-${newId()}.db"
    private val container = AppContainer(context, DemoFixtures.clock, databaseName, integrationsEnabled = false)

    @After fun cleanup() {
        container.close()
        context.deleteDatabase(databaseName)
        context.deleteDatabase("music-$databaseName")
        container.storageRoot.deleteRecursively()
    }

    @Test fun mainTabsAndSettingsRemainReachable() {
        compose.setContent { InShapeTheme { AppNavigation(container) } }
        compose.waitUntil(30_000) {
            compose.onAllNodesWithContentDescription(ui(R.string.settings)).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription(ui(R.string.settings)).performClick()
        compose.onNodeWithText("Avustajan asetukset").assertDoesNotExist()
        compose.onNodeWithContentDescription(ui(R.string.back)).performClick()
        compose.onAllNodesWithText(ui(R.string.history)).onLast().performClick()
        compose.onNodeWithText(ui(R.string.progress)).performClick()
        compose.onNodeWithText(ui(R.string.workouts_per_week)).assertExists()
        compose.onNodeWithText(ui(R.string.calendar)).performClick()
        listOf(R.string.history, R.string.library, R.string.today).map { ui(it) }.forEach { label ->
            compose.onAllNodesWithText(label).onLast().performClick()
            compose.onAllNodesWithText(label).onFirst().assertExists()
        }
    }

    @Test fun entryActionsOpenMusicAndBringAnActiveWorkoutToFinishingWithoutSavingIt() {
        val entry = mutableStateOf<Pair<String, Long>?>(null)
        val entryWorkout = mutableStateOf<String?>(null)
        compose.setContent {
            InShapeTheme {
                AppNavigation(container, entryAction = entry.value, entryWorkoutId = entryWorkout.value, consumeEntry = {
                    entry.value = null
                })
            }
        }
        compose.waitUntil(30_000) {
            compose.onAllNodesWithText(ui(R.string.start_workout)).fetchSemanticsNodes().isNotEmpty()
        }
        var sequence = 0L
        fun send(action: String, workoutId: String? = null) {
            compose.runOnIdle {
                entryWorkout.value = workoutId
                entry.value = action to ++sequence
            }
            compose.waitUntil(30_000) { compose.runOnIdle { entry.value == null } }
        }

        send(MainActivity.OPEN_FINISH)
        compose.onNodeWithText(ui(R.string.start_workout)).assertExists()
        assertNull(runBlocking { container.repository.snapshot().active })

        send(MainActivity.OPEN_MUSIC)
        compose.onNodeWithText(ui(R.string.choose_music_folder)).assertExists()
        send("unknown-action")
        compose.onNodeWithText(ui(R.string.start_workout)).assertExists()

        send(MainActivity.START_OR_RESUME)
        compose.waitUntil(30_000) {
            compose.waitForIdle()
            runBlocking { container.repository.snapshot().active != null }
        }
        val activeId = runBlocking { requireNotNull(container.repository.snapshot().active).row.id }
        send(MainActivity.OPEN_FINISH, "old-workout")
        compose.onNodeWithText(ui(R.string.fix_time)).assertDoesNotExist()
        send(MainActivity.OPEN_FINISH, activeId)
        compose.onNodeWithText(ui(R.string.fix_time)).assertExists()
        val journal = runBlocking { container.repository.snapshot() }
        assertEquals(activeId, journal.active?.row?.id)
        assertTrue(journal.history.isEmpty())
    }

    @Test fun todayWeekShowsARedRingAtStandardAndAccessibleSizes() {
        val layouts = listOf(390 to 1f, 320 to 1f, 390 to 2f, 320 to 2f)
        val layout = mutableStateOf(layouts.first())
        compose.setContent {
            val (width, scale) = layout.value
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
                InShapeTheme(ThemeMode.Dark) { Box(Modifier.width(width.dp)) { AppNavigation(container) } }
            }
        }
        val day = ui(
            R.string.day_workout_status,
            LocalDate.now(container.clock).longDate(),
            ui(R.string.no_workout),
            ", " + ui(R.string.today_lowercase)
        )
        compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription(day).fetchSemanticsNodes().isNotEmpty() }
        for (size in layouts) {
            compose.runOnIdle { layout.value = size }
            val pixels = compose.onNodeWithContentDescription(day).performScrollTo().captureToImage().toPixelMap()
            val center = pixels.width / 2
            val hasRing = (0 until pixels.height).any { y ->
                pixels[center, y] == DarkColors.surface &&
                    (0 until center).any { x -> pixels[x, y] == DarkColors.currentSet } &&
                    (center + 1 until pixels.width).any { x -> pixels[x, y] == DarkColors.currentSet }
            }
            assertTrue("Expected today's red outline at $size", hasRing)
        }
    }

    @Test fun libraryKeepsManualCreationOnBothTabs() {
        val sizes = listOf(320 to 1f, 390 to 2f, 320 to 2f)
        val size = mutableStateOf(sizes.first())
        compose.setContent {
            val (width, fontScale) = size.value
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                InShapeTheme { Box(Modifier.width(width.dp)) { AppNavigation(container, initialRoute = "Library") } }
            }
        }
        val newRoutine = ui(R.string.new_routine)
        compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription(newRoutine).fetchSemanticsNodes().isNotEmpty() }
        for (layout in sizes) {
            compose.runOnIdle { size.value = layout }
            compose.onNodeWithContentDescription(newRoutine).assertExists()
            compose.onNodeWithContentDescription("Avustaja").assertDoesNotExist()
            compose.onNode(hasText(ui(R.string.exercises)) and hasClickAction()).performClick()
            compose.onNodeWithContentDescription(ui(R.string.new_exercise)).assertExists()
            compose.onNodeWithContentDescription("Avustaja").assertDoesNotExist()
            compose.onNode(hasText(ui(R.string.training_plans)) and hasClickAction()).performClick()
        }
    }
}
