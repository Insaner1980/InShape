package com.emmah.inshape.feature.program

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.emmah.inshape.JournalViewModel
import com.emmah.inshape.R
import com.emmah.inshape.RedesignInteractionFixture
import com.emmah.inshape.TestViewport
import com.emmah.inshape.data.Exercise
import com.emmah.inshape.data.ProgramExerciseLink
import com.emmah.inshape.ui
import com.emmah.inshape.ui.theme.InShapeTheme
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ProgramDayEditorCoverageTest : RedesignInteractionFixture() {
    @Test fun editedCatalogMovementKeepsItsMetadataAndDayRequiresAMovement() {
        val exited = AtomicBoolean()
        val slot = openSingleMovementEditor(390) { exited.set(true) }

        val save = compose.onNode(hasText(ui(R.string.save_program)) and hasClickAction())
        val remove = ui(R.string.remove_named, slot.name)
        click(remove)
        save.assertIsNotEnabled()
        click(ui(R.string.editor_undo))
        compose.onNodeWithText(remove).assertExists()
        click(ui(R.string.edit_sets))
        enter(ui(R.string.sets), "4")
        enter(ui(R.string.maximum_reps), "18")
        click(ui(R.string.save_program))
        awaitWrite { exited.get() && snapshot().programDayOverrides.isNotEmpty() }
        val edited = snapshot().programDayOverrides.single().day.exercises.single()
        assertEquals(slot.copy(sets = 4, target = slot.target.copy(max = 18)), edited)
    }

    @Test fun editedDayPersistsValidPersonalTargetsAtLargeText() {
        val name = "Personal test row"
        val exited = AtomicBoolean()
        val slot = openSingleMovementEditor(390) { exited.set(true) }

        val remove = ui(R.string.remove_named, slot.name)
        click(remove)
        click(ui(R.string.add_exercise))
        enter(ui(R.string.search_exercises), name)
        click(ui(R.string.editor_create_named, name))
        enter(ui(R.string.minimum_reps), "15")
        compose.onNodeWithText(ui(R.string.editor_bad_targets)).assertExists()
        compose.onNode(hasText(ui(R.string.add_exercise)) and hasClickAction()).assertIsNotEnabled()
        enter(ui(R.string.maximum_reps), "16")
        enter(ui(R.string.sets), "3")
        click(ui(R.string.add_exercise))
        click(ui(R.string.edit_sets))
        enter(ui(R.string.sets), "4")
        click(ui(R.string.save_program))
        awaitWrite { exited.get() && snapshot().programDayOverrides.isNotEmpty() }
        val saved = snapshot()
        val personal = saved.programDayOverrides.single().day.exercises.single()
        assertEquals(saved.exercises.single { it.name == name }.id, personal.localExerciseId)
        assertEquals(4, personal.sets)
        assertEquals(ProgramReps(15, 16, false), personal.target)
    }

    @Test fun readdedMovementFieldsMatchSavedTargetsOnNarrowScreenWithLargeText() {
        val exercise = Exercise(name = "Fixture personal row")
        val exited = AtomicBoolean()
        openSingleMovementEditor(320, exercise) { exited.set(true) }
        val remove = ui(R.string.remove_named, exercise.name)

        click(ui(R.string.edit_sets))
        enter(ui(R.string.sets), "4")
        enter(ui(R.string.minimum_reps), "0")
        click(remove)
        click(ui(R.string.editor_undo))
        inputField(ui(R.string.sets)).assertTextContains("4")
        inputField(ui(R.string.minimum_reps)).assertTextContains("0")
        enter(ui(R.string.minimum_reps), "9")
        click(remove)

        click(ui(R.string.add_exercise))
        enter(ui(R.string.search_exercises), exercise.name)
        compose.onNode(hasText(exercise.name) and !hasSetTextAction() and hasClickAction()).performScrollTo().performClick()
        enter(ui(R.string.sets), "6")
        enter(ui(R.string.minimum_reps), "10")
        enter(ui(R.string.maximum_reps), "16")
        click(ui(R.string.add_exercise))
        inputField(ui(R.string.sets)).assertTextContains("6")
        inputField(ui(R.string.minimum_reps)).assertTextContains("10")
        inputField(ui(R.string.maximum_reps)).assertTextContains("16")

        click(ui(R.string.save_program))
        awaitWrite { exited.get() }
        val saved = snapshot().programDayOverrides.single().day.exercises.single()
        assertEquals(exercise.id, saved.localExerciseId)
        assertEquals(6, saved.sets)
        assertEquals(ProgramReps(10, 16, false), saved.target)
    }

    @Test fun continuingAfterDiscardPromptPreservesDraftAtNarrowLargeText() {
        var exited = false
        val slot = openSingleMovementEditor(320) { exited = true }

        click(ui(R.string.remove_named, slot.name))
        click(ui(R.string.cancel))
        click(ui(R.string.editor_continue))
        compose.onNodeWithText(ui(R.string.editor_undo)).assertExists()
        compose.runOnIdle { assertFalse(exited) }
        click(ui(R.string.cancel))
        click(ui(R.string.discard))
        compose.runOnIdle { assertTrue(exited) }
        assertTrue(snapshot().programDayOverrides.isEmpty())
    }

    @Test fun pickerBlocksLinkedDuplicatesAndCanAddAnExistingExercise() {
        val app = createContainer()
        val catalog = app.programs
        val day = catalog.programs.first().withSingleDayMovement().sessions.single()
        val linked = Exercise(name = "Fixture linked movement")
        val available = Exercise(name = "Fixture side bridge")
        val links = listOf(ProgramExerciseLink(day.exercises.single().exerciseId, linked.id))
        var added: Pair<ProgramSlot, Exercise?>? = null
        compose.setContent {
            InShapeTheme {
                ProgramMovementPicker(catalog, links, listOf(linked, available), day, {}) { slot, created ->
                    added = slot to created
                }
            }
        }

        enter(ui(R.string.search_exercises), linked.name)
        compose.onNodeWithText(ui(R.string.already_added)).assertExists()
        compose.onNodeWithText(ui(R.string.editor_create_named, linked.name)).assertDoesNotExist()
        compose.onNode(hasText(linked.name) and hasText(ui(R.string.already_added)) and hasClickAction()).assertIsNotEnabled()
        click(ui(R.string.all))
        compose.onNode(hasText(ui(R.string.library)) and hasClickAction() and hasAnyAncestor(isPopup())).performClick()
        enter(ui(R.string.search_exercises), available.name)
        compose.onNode(hasText(available.name) and !hasSetTextAction() and hasClickAction()).performScrollTo().performClick()
        click(ui(R.string.add_exercise))
        compose.runOnIdle {
            val (slot, created) = checkNotNull(added)
            assertNull(created)
            assertEquals(available.id, slot.localExerciseId)
            assertEquals(ProgramReps(8, 12, false), slot.target)
        }
    }

    @Test fun pickerShowsOneChestPressAcrossLibraryAndCatalog() {
        val catalog = createContainer().programs
        val day = catalog.programs.single().sessions.single()
        val press = Exercise(name = "Rintaprässi")
        compose.setContent {
            TestViewport(320, 2f) {
                InShapeTheme { ProgramMovementPicker(catalog, emptyList(), listOf(press), day, {}) { _, _ -> } }
            }
        }
        enter(ui(R.string.search_exercises), "Rinta")
        compose.onNode(hasText(press.name) and hasClickAction()).assertIsNotEnabled()
        compose.onNodeWithText("Rintapunnerrus laitteessa").assertDoesNotExist()
    }

    @Test fun pickerCopiesTheCatalogPrescriptionWithoutCreatingAnExercise() {
        val catalog = createContainer().programs
        val day = catalog.programs.first().withSingleDayMovement().sessions.single()
        val slot = catalog.movementSlots.first { it.exerciseId == "dead_bug" }
        var added: Pair<ProgramSlot, Exercise?>? = null
        compose.setContent {
            InShapeTheme {
                ProgramMovementPicker(catalog, emptyList(), emptyList(), day, {}) { chosen, create ->
                    added = chosen to create
                }
            }
        }

        click(ui(R.string.all))
        compose.onNode(hasText(ui(R.string.catalog_exercises)) and hasClickAction() and hasAnyAncestor(isPopup())).performClick()
        enter(ui(R.string.search_exercises), slot.name)
        compose.onNode(
            hasText(slot.name) and !hasSetTextAction() and hasClickAction()
        ).performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(slot to null, added)
        }
    }

    private fun openSingleMovementEditor(width: Int, exercise: Exercise? = null, onExit: () -> Unit): ProgramSlot {
        val app = createContainer()
        val program = app.programs.programs.first().withSingleDayMovement()
        val catalog = app.programs.copy(programs = listOf(program))
        val day = program.sessions.single()
        val slot = exercise?.let { personalProgramSlot(it, 2, ProgramReps(8, 12, false)) } ?: day.exercises.single()
        runBlocking {
            app.storageReady.await()
            if (exercise != null) {
                val editedDay = day.withExercises(listOf(slot))
                app.repository.saveProgramDays(catalog, program.id, listOf(editedDay), emptyList(), listOf(exercise))
            }
        }
        val state = snapshot()
        compose.setContent {
            val vm = viewModel<JournalViewModel> { JournalViewModel(app) }
            TestViewport(width, 2f) {
                InShapeTheme {
                    ProgramDayEditor(catalog, program.id, day.id, state, vm, onExit)
                }
            }
        }
        return slot
    }

    private fun inputField(label: String) = compose.onNode(hasText(label) and hasSetTextAction())

    private fun enter(label: String, value: String) {
        inputField(label).performScrollTo().performTextReplacement(value)
    }

    private fun TrainingProgram.withSingleDayMovement(): TrainingProgram {
        val day = sessions.first()
        val slot = day.exercises.first()
        return copy(
            sequence = listOf(day.id),
            sessions = listOf(day.copy(miniExerciseIds = listOf(slot.exerciseId), exercises = listOf(slot)))
        )
    }
}
