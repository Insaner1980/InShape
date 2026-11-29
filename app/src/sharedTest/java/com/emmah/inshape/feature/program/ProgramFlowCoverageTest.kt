package com.emmah.inshape.feature.program

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.emmah.inshape.AppContainer
import com.emmah.inshape.JournalViewModel
import com.emmah.inshape.R
import com.emmah.inshape.RedesignInteractionFixture
import com.emmah.inshape.TestViewport
import com.emmah.inshape.data.Exercise
import com.emmah.inshape.data.StartSource
import com.emmah.inshape.demo.DemoFixtures
import com.emmah.inshape.feature.library.exerciseDisplayName
import com.emmah.inshape.navigation.AppNavigation
import com.emmah.inshape.quantity
import com.emmah.inshape.ui
import com.emmah.inshape.ui.theme.InShapeTheme
import java.time.Clock
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ProgramFlowCoverageTest : RedesignInteractionFixture() {
    @Test fun firstProgramEnrollsInOneTapOnANarrowScreen() = verifyOneTapEnrollment(0, 320, 1f)

    @Test fun secondProgramEnrollsInOneTapWithLargeText() = verifyOneTapEnrollment(1, 390, 2f)

    @Test fun thirdProgramEnrollsInOneTapOnANarrowScreenWithLargeText() = verifyOneTapEnrollment(2, 320, 2f)

    @Test fun restoresHeadingAndUsesSavedTitle() {
        val app = createContainer()
        val catalog = app.programs
        val (program, replacement) = catalog.programs
        val day = program.sessions.first()
        val replacementDay = replacement.sessions.first()
        runBlocking {
            app.storageReady.await()
            val repository = app.repository
            repository.enrollProgram(catalog.schemaVersion, program, day.exercises.associate { it.exerciseId to null })
            val initial = repository.snapshot()
            val enrollment = checkNotNull(initial.programEnrollment)
            val choices = initial.programLinks.associate { it.catalogExerciseId to it.exerciseId }
            repository.startWorkout(
                StartSource.Program(ProgramVisit(enrollment, day, day.mode, choices = choices, sequence = program.sequence))
            )
            repository.enrollProgram(
                catalog.schemaVersion,
                replacement,
                replacementDay.exercises.associate {
                    it.exerciseId to null
                },
                expectedEnrollment = enrollment
            )
        }
        val restoration = StateRestorationTester(compose)
        restoration.setContent { ProgramTestViewport(390, 1f) { AppNavigation(app) } }
        val headingNodes = compose.onAllNodesWithText(day.name, useUnmergedTree = true)
        awaitWrite { headingNodes.fetchSemanticsNodes().isNotEmpty() }
        restoration.emulateSavedInstanceStateRestore()
        awaitWrite { headingNodes.fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(program.name, useUnmergedTree = true).assertDoesNotExist()
        assertEquals(replacement.id, snapshot().programEnrollment?.programId)

        runBlocking {
            val row = checkNotNull(app.repository.snapshot().active).row
            val source = checkNotNull(row.program)
            app.database.journal().put(row.copy(title = "Oma treeni", program = source.copy(catalogVersion = catalog.schemaVersion + 1)))
        }
        awaitWrite { headingNodes.fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithTag("active-workout-card").assertExists()
        compose.onNodeWithText("Oma treeni", useUnmergedTree = true).assertExists()
    }

    @Test fun libraryShowsTheSelectedProgramOnceAboveTheOtherProgramsAndRoutines() {
        val app = createContainer()
        val (first, second) = app.programs.programs
        compose.setContent { ProgramTestViewport(390, 1f) { AppNavigation(app) } }
        val library = compose.onNode(hasText(ui(R.string.library)) and hasClickAction())
        awaitWrite { compose.onAllNodesWithText(ui(R.string.start_workout)).fetchSemanticsNodes().isNotEmpty() }
        library.performSemanticsAction(SemanticsActions.OnClick) { check(it()) }
        awaitWrite { compose.onAllNodesWithText(first.name).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(ui(R.string.own_program)).assertDoesNotExist()
        compose.onNodeWithText(ui(R.string.no_routines)).assertExists()
        click(first.name)
        click(ui(R.string.use_program))
        awaitWrite { compose.onAllNodesWithText(ui(R.string.review_program_workout)).fetchSemanticsNodes().isNotEmpty() }

        library.performSemanticsAction(SemanticsActions.OnClick) { check(it()) }
        awaitWrite { compose.onAllNodesWithText(ui(R.string.own_program)).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(1, compose.onAllNodesWithText(first.name).fetchSemanticsNodes().size)
        compose.onNodeWithText(ui(R.string.own_routines)).assertExists()
        click(first.name)
        compose.onNodeWithText(ui(R.string.review_program_workout)).assertExists()
        compose.onNodeWithContentDescription(ui(R.string.back)).performClick()
        click(second.name)
        assertEquals(first.id, snapshot().programEnrollment?.programId)
        click(ui(R.string.use_program))
        awaitWrite { snapshot().programEnrollment?.programId == second.id }
        assertNull(snapshot().active)
    }

    @Test fun choosingAFreeWorkoutFromTodayPreservesTheSelectedProgram() {
        val app = createContainer()
        val program = app.programs.programs.first()
        val day = program.sessions.first()
        runBlocking {
            app.storageReady.await()
            app.repository.enrollProgram(app.programs.schemaVersion, program, day.exercises.associate { it.exerciseId to null })
        }
        compose.setContent { ProgramTestViewport(390, 1f) { AppNavigation(app) } }
        awaitWrite { compose.onAllNodesWithText(ui(R.string.other_routine)).fetchSemanticsNodes().isNotEmpty() }
        click(ui(R.string.other_routine))
        click(ui(R.string.empty_workout))
        awaitWrite { compose.onAllNodesWithTag("active-workout-card").fetchSemanticsNodes().isNotEmpty() }
        assertNull(snapshot().active?.row?.program)
        assertEquals(program.id, snapshot().programEnrollment?.programId)
        compose.onNodeWithText(ui(R.string.other_routine)).assertDoesNotExist()
    }

    private fun verifyOneTapEnrollment(index: Int, width: Int, fontScale: Float) {
        val app = createContainer()
        val program = app.programs.programs[index]
        val day = program.sessions.first { it.id == program.sequence.first() }
        enrollFromLibrary(app, program.name, width, fontScale)
        val state = snapshot()
        assertEquals(program.id, state.programEnrollment?.programId)
        compose.onNodeWithText(day.name).assertExists()
        compose.onNodeWithText(program.name).assertDoesNotExist()
        assertEquals(day.exercises.map { it.exerciseId }.toSet(), state.programLinks.map { it.catalogExerciseId }.toSet())
        assertNull(state.active)
        click(ui(R.string.start_workout))
        awaitWrite {
            snapshot().active?.items?.size == day.exercises.size &&
                compose.onAllNodesWithTag("active-workout-card").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("active-workout-card").assertExists()
        compose.onNodeWithText(program.name, useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithText(day.name, useUnmergedTree = true).assertExists()
        compose.onNodeWithText(ui(R.string.finish)).assertDoesNotExist()
    }

    @Test fun preparedProgramTracksActualsAndTimerOnlyVisitsThenCancelsFromToday() {
        val clock = object : Clock() {
            @Volatile var time = DemoFixtures.clock.instant()
            override fun instant() = time
            override fun getZone(): ZoneId = DemoFixtures.clock.zone
            override fun withZone(zone: ZoneId): Clock = fixed(time, zone)
        }
        val app = createContainer(clock)
        val program = app.programs.programs.first()
        val day = program.sessions.first()
        enrollFromLibrary(app, program.name, 320, 2f)
        click(ui(R.string.review_program_workout))
        prepareFirstMovement(day)
        click(ui(R.string.start_workout))
        awaitWrite { compose.onAllNodesWithTag("active-workout-card").fetchSemanticsNodes().isNotEmpty() }
        val active = requireNotNull(snapshot().active)
        assertTrue(active.items.first().sets.all { it.rawLoad == "12.5" && it.rawReps == "11" && it.completedAt == null })
        compose.onNodeWithText("00:00", useUnmergedTree = true).assertExists()
        clock.time = clock.time.plusSeconds(2)
        compose.mainClock.advanceTimeBy(1_100)
        compose.onNodeWithText("00:02", useUnmergedTree = true).assertExists()
        compose.onNodeWithText(ui(R.string.cancel_active_workout)).assertDoesNotExist()
        val card = compose.onNodeWithTag("active-workout-card")
        card.performScrollTo().performClick()
        val second = active.items[1]
        val firstName = active.items.first().row.name.exerciseDisplayName(context)
        val secondName = second.row.name.exerciseDisplayName(context)
        selectMovement(secondName)
        enterActual(ui(R.string.unit_kg), "23,5")
        enterActual(ui(R.string.reps), "8")
        selectMovement(firstName)
        clock.time = clock.time.plusSeconds(28)
        click(ui(R.string.finish_and_save_workout))
        awaitWrite {
            snapshot().history.size == 1 && compose.onAllNodesWithText(ui(R.string.add_check_in)).fetchSemanticsNodes().isNotEmpty()
        }
        val recorded = snapshot().history.single()
        assertEquals(active.row.id, recorded.row.id)
        assertEquals(30L, recorded.row.durationSeconds)
        assertTrue(recorded.checkIns.isEmpty())
        assertTrue(recorded.items.first().completedSets.isEmpty())
        val actual = recorded.items.single { it.row.id == second.row.id }.completedSets.single()
        assertEquals("23.5", actual.load)
        assertEquals(8, actual.reps)
        val nextDay = snapshot().programEnrollment?.nextDayIndex

        compose.onNodeWithContentDescription(ui(R.string.back)).performClick()
        click(ui(R.string.start_workout))
        awaitWrite { compose.onAllNodesWithTag("active-workout-card").fetchSemanticsNodes().isNotEmpty() }
        val timedId = requireNotNull(snapshot().active).row.id
        clock.time = clock.time.plusSeconds(20)
        card.performScrollTo().performClick()
        click(ui(R.string.finish_and_save_workout))
        awaitWrite {
            snapshot().history.size == 2 && compose.onAllNodesWithText(ui(R.string.add_check_in)).fetchSemanticsNodes().isNotEmpty()
        }
        val timed = snapshot().history.single { it.row.id == timedId }
        assertEquals(20L, timed.row.durationSeconds)
        assertEquals(0, timed.performedCount)
        assertTrue(timed.qualifiesForAttendance)
        assertTrue(timed.checkIns.isEmpty())
        assertEquals(nextDay, snapshot().programEnrollment?.nextDayIndex)

        compose.onNodeWithContentDescription(ui(R.string.back)).performClick()
        click(ui(R.string.start_workout))
        awaitWrite { compose.onAllNodesWithTag("active-workout-card").fetchSemanticsNodes().isNotEmpty() }
        val cancelledId = requireNotNull(snapshot().active).row.id
        card.performScrollTo().performTouchInput { longClick() }
        click(ui(R.string.continue_action))
        assertEquals(cancelledId, snapshot().active?.row?.id)
        card.performTouchInput { longClick() }
        click(ui(R.string.cancel_active_workout))
        awaitWrite { snapshot().active == null }
        val result = snapshot()
        assertEquals(program.id, result.programEnrollment?.programId)
        assertEquals(nextDay, result.programEnrollment?.nextDayIndex)
        assertEquals("12.5", result.programDayOverrides.single().day.exercises.first().preparedLoad)
        assertEquals(setOf(recorded.row.id, timedId), result.history.map { it.row.id }.toSet())
        assertEquals(2, result.history.count { it.qualifiesForAttendance })
    }

    private fun prepareFirstMovement(day: ProgramDay) {
        compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().let { assertTrue(it.isEmpty()) }
        val first = day.exercises.first()
        click(first.name)
        val exercises = snapshot().exercises
        compose.onNodeWithContentDescription(ui(R.string.view_named_movement_guide, first.name)).performScrollTo().performClick()
        compose.onNodeWithText(first.instruction).assertExists()
        compose.onNodeWithContentDescription(ui(R.string.back)).performClick()
        assertEquals(exercises, snapshot().exercises)
        compose.onAllNodes(hasText(ui(R.string.prepared_load, ui(R.string.unit_kg))) and hasSetTextAction())
            .onFirst().performScrollTo().performTextReplacement("12,5")
        compose.onAllNodes(hasText(ui(R.string.prepared_reps, day.exercises.first().target.range)) and hasSetTextAction())
            .onFirst().performScrollTo().performTextReplacement("11")
        click(ui(R.string.save_preparation))
        awaitWrite { snapshot().programDayOverrides.isNotEmpty() }
        assertNull(snapshot().active)
        click(ui(R.string.review_program_workout))
        click(day.exercises.first().name)
        compose.onNodeWithText("11").assertExists()
        compose.onNodeWithContentDescription(ui(R.string.back)).performClick()
    }

    @Test fun lastPreparationRowCanBeCorrectedWhenHiddenAndClearedAfterReload() {
        val app = createContainer()
        val program = app.programs.programs.first()
        val day = program.sessions.first()
        val hidden = day.exercises.last { it.exerciseId !in day.miniExerciseIds }
        runBlocking {
            app.storageReady.await()
            app.repository.enrollProgram(app.programs.schemaVersion, program, day.exercises.associate { it.exerciseId to null })
        }
        compose.setContent { ProgramTestViewport(320, 2f) { AppNavigation(app) } }
        awaitWrite { compose.onAllNodesWithText(ui(R.string.review_program_workout)).fetchSemanticsNodes().isNotEmpty() }
        click(ui(R.string.review_program_workout))
        click(hidden.name)
        val label = ui(R.string.prepared_reps, hidden.target.range)
        enter(label, "0")
        openMode(ui(R.string.standard_workout))
        val short =
            ui(R.string.short_workout_mode_with_sets, ui(R.string.program_mode_short), quantity(R.plurals.short_sets_per_exercise, 1))
        click(short)
        compose.onNodeWithText(hidden.name).assertDoesNotExist()
        click(ui(R.string.save_preparation))
        compose.onNodeWithText(ui(R.string.invalid_reps)).assertExists()
        assertTrue(snapshot().programDayOverrides.isEmpty())
        enter(label, "13")
        click(ui(R.string.save_preparation))
        awaitWrite {
            snapshot().programDayOverrides.singleOrNull()?.day?.exercises?.last { it.exerciseId == hidden.exerciseId }?.preparedReps == 13
        }
        assertEquals(ProgramVisitMode.SHORT, snapshot().programDayOverrides.single().day.mode)
        assertNull(snapshot().active)

        click(ui(R.string.review_program_workout))
        openMode(short)
        click(ui(R.string.standard_workout))
        click(hidden.name)
        compose.onNodeWithText("13").assertExists()
        enter(label, "")
        click(ui(R.string.save_preparation))
        awaitWrite { snapshot().programDayOverrides.single().day.mode == ProgramVisitMode.STANDARD }
        assertTrue(snapshot().programDayOverrides.single().day.exercises.all { it.preparedReps == null && it.preparedLoad == null })
    }

    @Test fun equipmentSetupUsesTheChosenExerciseOnANarrowScreen() {
        val app = createContainer()
        val template = app.programs.programs.first()
        val program = template.copy(sessions = template.sessions.map { it.copy(mode = ProgramVisitMode.SHORT) })
        val slots = program.sessions.first().exercises
        val slot = slots.first()
        val exercise = Exercise(name = "Test machine", nickname = "Gym set-up")
        runBlocking {
            app.storageReady.await()
            app.repository.saveExercise(exercise)
        }
        val state = snapshot()
        val enrolled = AtomicBoolean()
        compose.setContent {
            val vm = viewModel<JournalViewModel> { JournalViewModel(app) }
            ProgramTestViewport(320, 1f) {
                ProgramSetupScreen(program, state, vm, true, {}, { enrolled.set(true) }, {})
            }
        }

        click(slot.name)
        compose.waitUntil(10_000) { compose.onAllNodesWithText(exercise.name).fetchSemanticsNodes().isNotEmpty() }
        click(exercise.name)
        compose.onNodeWithText(exercise.nickname).assertExists()
        click(ui(R.string.use_program))
        awaitWrite { enrolled.get() && snapshot().programEnrollment?.programId == program.id }
        val links = snapshot().programLinks
        assertTrue(links.any { it.catalogExerciseId == slot.exerciseId && it.exerciseId == exercise.id })
        assertEquals(slots.map { it.exerciseId }.toSet(), links.map { it.catalogExerciseId }.toSet())
    }

    @Test fun shortWorkoutPreparationSavesTheSelectedSetCount() {
        val app = createContainer()
        val program = app.programs.programs.first()
        runBlocking { enrollWithoutExerciseLinks(app, program) }
        val state = snapshot()
        var saved = false
        compose.setContent {
            val vm = viewModel<JournalViewModel> { JournalViewModel(app) }
            InShapeTheme {
                ProgramSetupScreen(program, state, vm, false, {}, { saved = true }, {})
            }
        }

        openMode(ui(R.string.standard_workout))
        val short =
            ui(R.string.short_workout_mode_with_sets, ui(R.string.program_mode_short), quantity(R.plurals.short_sets_per_exercise, 2))
        click(short)
        compose.onNodeWithText(short).assertExists()
        click(ui(R.string.save_preparation))
        awaitWrite { saved }
        val prepared = snapshot().programDayOverrides.single().day
        assertEquals(ProgramVisitMode.SHORT, prepared.mode)
        assertEquals(2, prepared.shortSets)
        assertNull(snapshot().active)
    }

    @Test fun changingWeekDirectlyPreservesPreparationAndDayRotation() {
        val app = createContainer()
        val program = app.programs.programs.first()
        val day = program.sessions.first()
        runBlocking {
            enrollWithoutExerciseLinks(app, program)
            val enrollment = checkNotNull(app.repository.snapshot().programEnrollment)
            app.repository.setProgramWeek(enrollment.id, program.durationWeeks)
        }
        val state = snapshot()
        compose.setContent {
            val vm = viewModel<JournalViewModel> { JournalViewModel(app) }
            val current by vm.snapshot.collectAsState()
            InShapeTheme { ProgramSetupScreen(program, current ?: state, vm, false, {}, {}, {}) }
        }

        val first = day.exercises.first()
        compose.onNodeWithText(ui(R.string.program_week, program.durationWeeks, program.durationWeeks)).assertExists()
        click(first.name)
        enter(ui(R.string.prepared_reps, first.target.range), "11")
        openWeek(program.durationWeeks, program.durationWeeks)
        click(ui(R.string.program_week, 2, program.durationWeeks))
        awaitWrite { snapshot().programEnrollment?.phaseWeek == 2 }
        openWeek(2, program.durationWeeks)
        click(ui(R.string.program_week, 1, program.durationWeeks))
        awaitWrite { snapshot().programEnrollment?.phaseWeek == 1 }
        val enrollment = checkNotNull(snapshot().programEnrollment)
        assertEquals(state.programEnrollment?.id, enrollment.id)
        assertEquals(state.programEnrollment?.nextDayIndex, enrollment.nextDayIndex)
        click(ui(R.string.save_preparation))
        awaitWrite { snapshot().programDayOverrides.singleOrNull()?.day?.exercises?.first()?.preparedReps == 11 }
        assertEquals(1, snapshot().programEnrollment?.phaseWeek)
    }

    private fun enrollFromLibrary(app: AppContainer, programName: String, width: Int, fontScale: Float) {
        compose.setContent { ProgramTestViewport(width, fontScale) { AppNavigation(app, initialRoute = "Library") } }
        awaitWrite { compose.onAllNodesWithText(programName).fetchSemanticsNodes().isNotEmpty() }
        click(programName)
        click(ui(R.string.use_program))
        awaitWrite { compose.onAllNodesWithText(ui(R.string.review_program_workout)).fetchSemanticsNodes().isNotEmpty() }
    }

    private suspend fun enrollWithoutExerciseLinks(app: AppContainer, program: TrainingProgram) {
        val day = program.sessions.first()
        app.storageReady.await()
        app.repository.enrollProgram(app.programs.schemaVersion, program, day.exercises.associate { it.exerciseId to null })
    }

    private fun enter(label: String, value: String) {
        compose.onNode(hasText(label) and hasSetTextAction()).performScrollTo().performTextReplacement(value)
    }

    private fun selectMovement(name: String) {
        val label = ui(R.string.start_pending_exercise, name)
        val action = SemanticsMatcher(label) { it.config.getOrNull(SemanticsActions.OnClick)?.label == label }
        compose.onNode(action).performScrollTo().performClick()
        val options = hasContentDescription(ui(R.string.named_options, name))
        awaitWrite { compose.onAllNodes(options).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun enterActual(label: String, value: String) {
        compose.onAllNodes((hasText(label) or hasContentDescription(label)) and hasSetTextAction())
            .onFirst().performScrollTo().performTextReplacement(value)
    }

    private fun openMode(selected: String) {
        compose.onNodeWithContentDescription("${ui(R.string.program_workout_mode)}, $selected").performScrollTo().performClick()
    }

    private fun openWeek(week: Int, total: Int) {
        val label = "${ui(R.string.change_program_week)}, ${ui(R.string.program_week, week, total)}"
        compose.onNodeWithContentDescription(label).performScrollTo().performClick()
    }
}

@Composable
private fun ProgramTestViewport(widthDp: Int, fontScale: Float, content: @Composable () -> Unit) {
    TestViewport(widthDp, fontScale) { InShapeTheme { content() } }
}
