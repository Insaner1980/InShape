package com.emmah.inshape.feature.workout

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.emmah.inshape.AppContainer
import com.emmah.inshape.JournalViewModel
import com.emmah.inshape.R
import com.emmah.inshape.data.Exercise
import com.emmah.inshape.data.StartSource
import com.emmah.inshape.data.newId
import com.emmah.inshape.ui.theme.DarkColors
import com.emmah.inshape.ui.theme.InShapeTheme
import com.emmah.inshape.ui.theme.LightColors
import com.emmah.inshape.ui.theme.ThemeMode
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class SetRowTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val databaseName = "set-row-${newId()}.db"
    private lateinit var container: AppContainer

    @After fun cleanup() {
        if (::container.isInitialized) {
            compose.activityRule.scenario.close()
            container.close()
            container.context.deleteDatabase(databaseName)
            container.storageRoot.deleteRecursively()
        }
    }

    @Test fun undoAfterSavedLogUsesSavedDraft() = assertSavedDraft(width = 390, fontScale = 1f)

    @Test fun undoAfterSavedLogUsesSavedDraftAt320Dp() = assertSavedDraft(width = 320, fontScale = 1f)

    @Test fun undoAfterSavedLogUsesSavedDraftAtLargeFontScale() = assertSavedDraft(width = 390, fontScale = 2f)

    @Test fun undoAfterSavedCorrectionUsesSavedDraftAt320DpAndLargeFontScale() =
        assertSavedDraft(width = 320, fontScale = 2f, initiallyCompleted = true)

    private fun assertSavedDraft(width: Int, fontScale: Float, initiallyCompleted: Boolean = false) {
        val dark = fontScale > 1f
        val palette = if (dark) DarkColors else LightColors
        container = AppContainer(compose.activity.applicationContext, databaseName = databaseName)
        val repo = container.repository
        val setId = runBlocking {
            val exercise = Exercise(name = "Fixture leg press")
            repo.saveExercise(exercise)
            val workoutId = repo.startWorkout(StartSource.Empty)
            val itemId = repo.addExercise(workoutId, exercise.id)
            repo.addSet(itemId).also { id ->
                repo.saveSetDraft(id, "35", "8")
                if (initiallyCompleted) repo.setSetCompleted(id, true)
            }
        }
        compose.setContent {
            val vm = viewModel { JournalViewModel(container) }
            val snapshot by vm.snapshot.collectAsStateWithLifecycle()
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                InShapeTheme(if (dark) ThemeMode.Dark else ThemeMode.Light) {
                    Box(Modifier.width(width.dp)) {
                        snapshot?.sets?.singleOrNull()?.let { SetRow(it, 1, "kg", vm, highlighted = it.completedAt == null) }
                    }
                }
            }
        }
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("35")).fetchSemanticsNodes().isNotEmpty() }
        assertNumberColor(if (initiallyCompleted) palette.textSecondary else palette.currentSetText)
        runBlocking {
            val row = repo.snapshot().sets.single()
            require(row.id == setId)
            container.database.journal().put(
                row.copy(
                    rawLoad = "42",
                    rawReps = "12",
                    loadEntered = true,
                    repsEntered = true,
                    load = "42",
                    reps = 12,
                    completedAt = container.clock.instant().toString()
                )
            )
        }
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("42")).fetchSemanticsNodes().isNotEmpty() }
        assertNumberColor(palette.textSecondary)
        compose.onNodeWithContentDescription(container.context.getString(R.string.undo_set_number, 1)).performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size == 2 }
        assertNumberColor(palette.currentSetText)
        compose.onNode(hasText("42") and hasSetTextAction()).performTextReplacement("42")
        compose.waitUntil(10_000) { runBlocking { repo.snapshot().sets.single().loadEntered } }
        compose.onNode(hasText("12") and hasSetTextAction()).performTextReplacement("13")
        compose.waitUntil(10_000) {
            runBlocking { repo.snapshot().sets.single().let { it.rawLoad == "42" && it.rawReps == "13" } }
        }
    }

    private fun assertNumberColor(expected: Color) {
        val pixels = compose.onNodeWithText("1", useUnmergedTree = true).captureToImage().toPixelMap()
        assertTrue(
            "Set number should use $expected",
            (0 until pixels.height).any { y ->
                (0 until pixels.width).any { x -> pixels[x, y] == expected }
            }
        )
    }
}
