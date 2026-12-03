package com.emmah.inshape

import android.view.KeyEvent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isNotEnabled
import androidx.compose.ui.test.isOn
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.test.espresso.Espresso.pressBack
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.emmah.inshape.data.BodyObservation
import com.emmah.inshape.data.CheckIn
import com.emmah.inshape.data.EditorDraft
import com.emmah.inshape.data.WorkoutEntity
import com.emmah.inshape.demo.DemoFixtures
import com.emmah.inshape.feature.checkin.BODY_HEIGHT
import com.emmah.inshape.feature.checkin.BODY_WIDTH
import com.emmah.inshape.feature.checkin.CheckInDraft
import com.emmah.inshape.feature.checkin.bodyArtwork
import com.emmah.inshape.feature.workout.TimingDraft
import com.emmah.inshape.health.HealthCapability
import com.emmah.inshape.ui.theme.monthTitle
import kotlinx.coroutines.CompletableDeferred
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RedesignInteractionTest : RedesignInteractionFixture() {
    @Test fun todayStartSheetStartsTheChosenRoutine() {
        launch("HistoryNovember", "Today")
        click(ui(R.string.other_routine))
        compose.onNodeWithText(ui(R.string.empty_workout)).assertExists()
        compose.onNode(hasText("Liikkuvuutta kotona") and hasClickAction())
            .performSemanticsAction(SemanticsActions.OnClick) { check(it()) }
        awaitWrite {
            snapshot().active?.row?.title == "Liikkuvuutta kotona" &&
                compose.onAllNodesWithTag("active-workout-card").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("active-workout-card").assertExists()
        compose.onNodeWithText(ui(R.string.finish_and_save_workout)).assertDoesNotExist()
    }

    @Test fun emptyWorkoutOffersToAddAnExercise() {
        launch("Empty", "Today") { app ->
            app.repository.startWorkout(com.emmah.inshape.data.StartSource.Empty)
        }
        compose.onNodeWithTag("active-workout-card").performScrollTo().performClick()
        compose.onNodeWithText(ui(R.string.no_exercises)).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Your plan is complete").assertDoesNotExist()
        compose.onNodeWithText("Saved automatically").assertDoesNotExist()
        click(ui(R.string.add_exercise))
        compose.onNodeWithText(ui(R.string.find_exercise)).assertExists()
    }

    @Test fun todayWithOnlyTheSuggestedRoutineOmitsTheRoutinesSection() {
        launch("TodayStrength", "Today")
        compose.onNodeWithText(ui(R.string.next_up)).assertExists()
        compose.onNodeWithText(ui(R.string.routines)).assertDoesNotExist()
    }

    @Test fun todayKeepsALongRoutineNameAndStartsThatRoutineAtLargeText() {
        val title = "Kolme lyhyttä kokovartalotreeniä"
        launch("TodayStrength", "Today", viewportWidthDp = 320, fontScale = 2f) { app ->
            val routine = app.repository.snapshot().routines.single()
            app.database.journal().put(routine.copy(title = title))
        }
        val heading = hasText(title) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)
        val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        compose.onNode(heading).performScrollTo().assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertEquals(title, layouts.single().layoutInput.text.text)
        assertEquals(false, layouts.single().hasVisualOverflow)
        compose.onNodeWithText(ui(R.string.last_workout)).assertDoesNotExist()

        click(ui(R.string.start_workout))
        awaitWrite { snapshot().active?.row?.sourceRoutineId == DemoFixtures.routineId }
    }

    @Test fun repeatedSaveFailureKeepsRetryAvailable() {
        launch("Empty", "Today")
        val attempts = java.util.concurrent.atomic.AtomicInteger()
        journalViewModel.write {
            if (attempts.incrementAndGet() <= 2) throw java.io.IOException("Storage is full.")
        }
        repeat(2) { failure ->
            compose.waitUntil(10_000) {
                attempts.get() == failure + 1 && compose.onAllNodesWithText(ui(R.string.retry)).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText(ui(R.string.save_failed)).assertIsDisplayed()
            click(ui(R.string.retry))
        }
        compose.waitUntil(10_000) { journalViewModel.saveState.value == SaveState.Saved }
        compose.onNodeWithText(ui(R.string.retry)).assertDoesNotExist()
        compose.onNodeWithText("Saved automatically").assertDoesNotExist()
    }

    @Test fun staleTimingDraftCanBeReviewedAndSavedWithoutLosingEdits() {
        val saveLabel = ui(R.string.save_correction)
        val id = DemoFixtures.activeId
        launch("ActiveWorkoutPartiallyDone", "timing/$id/correct") { app ->
            val row = app.repository.snapshot().workout(id)!!.row
            val draft =
                TimingDraft(
                    "Recovered title", row.journalDate, "Recovered note", row.journalDate,
                    "", row.journalDate, "", "2", true, row.revision
                )
            app.repository.saveEditorDraft(EditorDraft("timing:$id", "timing", Json.encodeToString(draft), app.clock.instant().toString()))
            app.repository.saveWorkoutNote(id, "Newer saved note")
        }
        compose.onNodeWithText(saveLabel).assertIsNotEnabled()
        compose.onNodeWithText(ui(R.string.note_text, "Newer saved note")).performScrollTo().assertIsDisplayed()
        click(ui(R.string.keep_draft))
        val release = CompletableDeferred<Unit>()
        journalViewModel.write { release.await() }
        try {
            click(saveLabel)
            compose.onNodeWithText(saveLabel).assertIsNotEnabled()
            compose.onNodeWithText(ui(R.string.workout_note)).assertIsNotEnabled()
        } finally {
            release.complete(Unit)
        }
        compose.waitUntil(30_000) { snapshot().workout(id)!!.row.title == "Recovered title" }
        assertEquals("Recovered note", snapshot().workout(id)!!.row.note)
        assertEquals(120L, snapshot().workout(id)!!.row.durationSeconds)
        assertEquals(null, snapshot().drafts.find { it.id == "timing:$id" })
    }

    @Test fun goalCanBeOffWhileHeldRemindersResumeAndExpand() {
        grantNotificationPermission()
        launch("SettingsConfigured", "Settings") { app ->
            val preferences = app.repository.snapshot().preferences
            app.repository.updatePreferences(preferences.copy(remindersEnabled = true, remindersHeld = true))
        }
        repeat(3) {
            val previousGoal = snapshot().preferences.weeklyGoal
            compose.onNodeWithContentDescription(
                ui(R.string.decrease_goal)
            ).performScrollTo().performClick()
            awaitWrite { snapshot().preferences.weeklyGoal != previousGoal }
        }
        compose.waitUntil { snapshot().preferences.weeklyGoal == null }
        compose.waitUntil {
            compose.onAllNodes(isNotEnabled() and androidx.compose.ui.test.hasContentDescription(ui(R.string.decrease_goal)))
                .fetchSemanticsNodes().size == 1
        }
        compose.onNodeWithContentDescription(ui(R.string.decrease_goal)).assertIsNotEnabled()
        compose.onNodeWithContentDescription(ui(R.string.increase_goal)).performClick()
        awaitWrite { snapshot().preferences.weeklyGoal == 1 }
        val reminderSwitch = hasContentDescription(ui(R.string.enable_workout_reminders))
        compose.onNode(reminderSwitch).performScrollTo().assertIsOff()
        compose.onNode(reminderSwitch).performSemanticsAction(SemanticsActions.OnClick) { check(it()) }
        awaitWrite {
            !snapshot().preferences.remindersHeld && snapshot().preferences.remindersEnabled &&
                compose.onAllNodes(reminderSwitch and isOn()).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNode(reminderSwitch).performScrollTo().performSemanticsAction(SemanticsActions.OnClick) { check(it()) }
        awaitWrite {
            !snapshot().preferences.remindersEnabled && compose.onAllNodesWithText(ui(R.string.time)).fetchSemanticsNodes().isEmpty()
        }
        compose.onNode(reminderSwitch).performSemanticsAction(SemanticsActions.OnClick) { check(it()) }
        awaitWrite {
            snapshot().preferences.remindersEnabled && compose.onAllNodesWithText(ui(R.string.time)).fetchSemanticsNodes().size == 1
        }
    }

    @Test fun unavailableHealthSettingsKeepsExistingOptOutAvailable() {
        launch("Empty", "Settings") { app ->
            app.repository.updatePreferences(app.repository.snapshot().preferences.copy(readHeartRate = true))
        }
        compose.onNodeWithText(ui(R.string.not_available_on_phone)).performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription(ui(HealthCapability.HEART.label)).performScrollTo().assertIsOff().assertIsNotEnabled()
        compose.onNodeWithText(ui(R.string.health_disable_access)).performScrollTo().performClick()
        awaitWrite { !snapshot().preferences.readHeartRate }
        compose.onNodeWithContentDescription(ui(HealthCapability.HEART.label)).assertDoesNotExist()
    }

    @Test fun savingACompletedSetCorrectionClosesTheDialog() {
        launch("ActiveWorkoutPartiallyDone", "workout/${DemoFixtures.activeId}")
        val setId = DemoFixtures.id("active:set:4:0")
        compose.onNodeWithContentDescription(ui(R.string.correct_set_value, ui(R.string.reps), 1)).performScrollTo().performClick()
        val title = compose.onNodeWithText(ui(R.string.correct_set_number, 1))
        title.assertIsDisplayed()
        compose.onNode(hasText(ui(R.string.reps)) and hasSetTextAction() and hasAnyAncestor(isDialog()))
            .performTextReplacement("12")
        compose.onNode(hasText(ui(R.string.update)) and hasAnyAncestor(isDialog()))
            .assertIsDisplayed().performClick()
        compose.waitUntil(10_000) {
            snapshot().sets.any { it.id == setId && it.reps == 12 && it.completedAt != null } &&
                compose.onAllNodesWithText(ui(R.string.correct_set_number, 1)).fetchSemanticsNodes().isEmpty()
        }
    }

    @Test fun longWorkoutExerciseHeadingKeepsItsFullName() {
        launch("ActiveWorkoutPartiallyDone", "workout/${DemoFixtures.activeId}")
        val name = ui(R.string.exercise_chest_press)
        compose.onNodeWithContentDescription(ui(R.string.reopen_named, name)).performScrollTo().performClick()
        val heading = hasText(name) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)
        compose.waitUntil(10_000) { compose.onAllNodes(heading).fetchSemanticsNodes().isNotEmpty() }
        val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        compose.onNode(heading).performScrollTo().assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertEquals(name, layouts.single().layoutInput.text.text)
        assertEquals(false, layouts.single().hasVisualOverflow)
    }

    @Test fun workoutNoteSetCompletionReopeningSwapAndSkipStayConnected() {
        launch("ActiveWorkoutPartiallyDone", "workout/${DemoFixtures.activeId}")
        val exerciseName = ui(R.string.exercise_lat_pulldown)
        compose.onNode(hasText(exerciseName) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
            .performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription(ui(R.string.undo_set_number, 2)).assertIsOn()
        compose.onNodeWithContentDescription(ui(R.string.complete_set_number, 3)).assertIsOff()
        fun exerciseMenu(action: String) {
            val active = snapshot().active!!
            val current = active.items.first { it.row.id == active.row.currentItemId }
            val label = ui(R.string.named_options, current.row.name)
            compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription(label).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithContentDescription(label).performScrollTo().performClick()
            click(action)
        }
        exerciseMenu(ui(R.string.add_note))
        compose.onNodeWithText(ui(R.string.note)).assertExists()
        compose.onNodeWithText(
            ui(R.string.note)
        ).performScrollTo().performTextReplacement("Keep shoulders down")
        compose.onNodeWithContentDescription(ui(R.string.complete_set_number, 3)).performScrollTo().performClick()
        markExerciseDone()
        val original = DemoFixtures.id("active:item:4")
        awaitWrite { snapshot().items.find { it.id == original }?.disposition == "DONE" }
        assertEquals("Keep shoulders down", snapshot().items.first { it.id == original }.note)
        val reopen = ui(R.string.reopen_named, ui(R.string.exercise_lat_pulldown))
        compose.waitUntil(5_000) { compose.onAllNodesWithContentDescription(reopen).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription(reopen).performScrollTo().performClick()
        awaitWrite { snapshot().active?.row?.currentItemId == original }
        exerciseMenu(ui(R.string.swap_exercise))
        click(ui(R.string.exercise_assisted_pull_up))
        awaitWrite { snapshot().items.any { it.alternativeOf == original } }
        val replacement = snapshot().active!!.row.currentItemId
        exerciseMenu(ui(R.string.skip_for_now))
        awaitWrite { snapshot().active!!.row.currentItemId != replacement }
        val skipped = snapshot().active!!.row.currentItemId
        exerciseMenu(ui(R.string.skip_for_now))
        awaitWrite {
            snapshot().active?.items?.last()?.row?.id == skipped && snapshot().active?.row?.currentItemId != skipped
        }
        click(ui(R.string.review_finish_workout))
        compose.waitUntil(10_000) { snapshot().drafts.any { it.id == "finish:${DemoFixtures.activeId}" } }
        compose.onNodeWithText(ui(R.string.save_workout)).assertIsDisplayed()
    }

    @Test fun editingCheckInNotePreservesLegacyLevelsAndObservedInstant() {
        val id = DemoFixtures.activeId
        val observed = "2026-11-13T09:14:23.456Z"
        launch("CheckInAfter", "checkin/$id/AFTER") { app ->
            val check = com.emmah.inshape.data.CheckIn(
                workoutId = id,
                phase = "AFTER",
                effort = 7,
                observedAt = observed,
                zoneId = "Europe/Helsinki"
            )
            app.repository.saveCheckIn(
                check,
                listOf(com.emmah.inshape.data.BodyObservation(check.id, "left_knee", pain = 3, stiffness = null))
            )
        }
        compose.onNodeWithText(ui(R.string.effort_right)).assertIsSelected()
        compose.onNodeWithText(ui(R.string.pain) + " " + ui(R.string.body_level_mild).lowercase()).assertExists()
        if (compose.onAllNodesWithText(ui(R.string.note)).fetchSemanticsNodes().isEmpty()) {
            click(ui(R.string.energy_and_notes))
        }
        compose.onNodeWithText(ui(R.string.note)).performScrollTo().performTextReplacement("After stretching")
        click(ui(R.string.save))
        compose.waitUntil(10_000) { snapshot().checkIns.any { it.workoutId == id && it.note == "After stretching" } }
        val check = snapshot().checkIns.first { it.workoutId == id && it.phase == "AFTER" }
        assertEquals(7, check.effort)
        assertEquals(observed, check.observedAt)
        val area = snapshot().observations.single { it.checkInId == check.id }
        assertEquals(3, area.pain)
        assertEquals(null, area.stiffness)
    }

    private fun launchAfterCheckIn(prepare: suspend (AppContainer, CheckIn, CheckIn) -> Unit) {
        val id = DemoFixtures.activeId
        launch("CheckInAfter", "checkin/$id/AFTER") { app ->
            val data = app.repository.snapshot()
            val before = data.checkIns.single { it.workoutId == id && it.phase == "BEFORE" }
            val after = data.checkIns.single { it.workoutId == id && it.phase == "AFTER" }
            prepare(app, before, after)
        }
    }

    @Test fun afterCheckInSavesIndependentSymptomsAndEnergy() {
        val id = DemoFixtures.activeId
        launchAfterCheckIn { app, before, after ->
            app.repository.saveCheckIn(before, listOf(BodyObservation(before.id, "left_knee", pain = 2)))
            app.repository.saveCheckIn(after.copy(energy = null), emptyList())
        }
        click(ui(R.string.effort_hard))
        click(ui(R.string.yes))
        click(ui(R.string.body_back))
        click(ui(R.string.pick_from_list))
        compose.onNode(hasScrollAction() and hasAnyAncestor(isDialog())).performScrollToNode(hasText(ui(R.string.region_left_knee)))
        click(ui(R.string.region_left_knee))
        compose.onNodeWithText(ui(R.string.before)).assertExists()
        fun selectLevel(kind: Int, level: Int) {
            val group = hasContentDescription(ui(R.string.body_area_metric, ui(kind), ui(R.string.region_left_knee)))
            compose.onNode(hasText(ui(level)) and hasClickAction() and hasAnyAncestor(group))
                .performScrollTo()
                .performClick()
        }
        selectLevel(R.string.pain, R.string.body_level_medium)
        selectLevel(R.string.stiffness, R.string.body_level_mild)
        click(ui(R.string.done))
        compose.onNodeWithText(
            ui(R.string.pain) + " " + ui(R.string.body_level_medium).lowercase() + "  " +
                ui(R.string.stiffness).lowercase() + " " + ui(R.string.body_level_mild).lowercase()
        ).assertExists()

        click(ui(R.string.energy_and_notes))
        click(ui(R.string.energy_low))
        compose.onNodeWithText(ui(R.string.energy_low)).assertIsSelected()
        click(ui(R.string.energy_low))
        click(ui(R.string.energy_good))
        click(ui(R.string.save))
        awaitWrite {
            snapshot().checkIns.any { it.workoutId == id && it.phase == "AFTER" && it.effort == 8 && it.energy == "GOOD" }
        }
        val data = snapshot()
        val checkIn = data.checkIns.single { it.workoutId == id && it.phase == "AFTER" }
        val area = data.observations.single { it.checkInId == checkIn.id }
        assertEquals("left_knee", area.region)
        assertEquals(5, area.pain)
        assertEquals(2, area.stiffness)
    }

    @Test fun mapOpensAnEmptyAreaAndCanRecordOnlyStiffness() {
        val id = DemoFixtures.activeId
        launchAfterCheckIn { app, _, after -> app.repository.saveCheckIn(after, emptyList()) }
        click(ui(R.string.yes))
        val knee = bodyArtwork(back = false).single { it.id == "left_knee" }.bounds
        val map = compose.onNodeWithContentDescription(ui(R.string.body_area_map))
        fun tapKnee() {
            map.performScrollTo().performTouchInput {
                val scale = minOf(width / BODY_WIDTH, height / BODY_HEIGHT)
                click(
                    Offset(
                        (width - BODY_WIDTH * scale) / 2 + knee.centerX() * scale,
                        (height - BODY_HEIGHT * scale) / 2 + knee.centerY() * scale
                    )
                )
            }
        }

        tapKnee()
        val done = compose.onNodeWithText(ui(R.string.done))
        done.performScrollTo().assertIsNotEnabled()
        pressBack()
        compose.onNodeWithText(ui(R.string.region_left_knee)).assertDoesNotExist()

        tapKnee()
        val stiffness = hasContentDescription(ui(R.string.body_area_metric, ui(R.string.stiffness), ui(R.string.region_left_knee)))
        compose.onNode(hasText(ui(R.string.body_level_medium)) and hasClickAction() and hasAnyAncestor(stiffness))
            .performScrollTo().performClick()
        done.performScrollTo().assertIsEnabled().performClick()
        click(ui(R.string.save))
        awaitWrite {
            val data = snapshot()
            val after = data.checkIns.single { it.workoutId == id && it.phase == "AFTER" }
            data.observations.singleOrNull { it.checkInId == after.id }?.stiffness == 5
        }
        val after = snapshot().checkIns.single { it.workoutId == id && it.phase == "AFTER" }
        val area = snapshot().observations.single { it.checkInId == after.id }
        assertEquals("left_knee", area.region)
        assertEquals(null, area.pain)
    }

    @Test fun removingCheckInAreasRequiresConfirmationAndPreservesOtherPhases() {
        val id = DemoFixtures.activeId
        launchAfterCheckIn { app, before, after ->
            app.repository.saveCheckIn(before, listOf(BodyObservation(before.id, "neck", pain = 2)))
            app.repository.saveCheckIn(
                after,
                listOf(BodyObservation(after.id, "left_knee", pain = 3), BodyObservation(after.id, "right_knee", stiffness = 2))
            )
        }
        click(ui(R.string.no))
        click(ui(R.string.cancel))
        compose.onNodeWithText(ui(R.string.region_right_knee)).assertExists()
        if (compose.onAllNodesWithContentDescription(
                ui(R.string.remove_named, ui(R.string.region_right_knee))
            ).fetchSemanticsNodes().isEmpty()
        ) {
            click(ui(R.string.region_right_knee))
        }
        compose.onNodeWithContentDescription(ui(R.string.remove_named, ui(R.string.region_right_knee))).performScrollTo().performClick()
        click(ui(R.string.no))
        compose.onNodeWithText(quantity(R.plurals.remove_areas_question, 1)).assertExists()
        click(ui(R.string.remove))
        click(ui(R.string.save))
        compose.waitUntil(10_000) {
            val data = snapshot()
            val after = data.checkIns.single { it.workoutId == id && it.phase == "AFTER" }
            data.observations.none { it.checkInId == after.id }
        }
        val data = snapshot()
        val before = data.checkIns.single { it.workoutId == id && it.phase == "BEFORE" }
        assertEquals(2, data.observations.single { it.checkInId == before.id }.pain)
    }

    @Test fun checkInCanKeepLegacyDraftTextWithoutOverwritingTheWorkoutNote() {
        val id = DemoFixtures.activeId
        launch("CheckInAfter", "checkin/$id/AFTER") { app ->
            val checkIn: CheckIn = app.repository.snapshot().checkIns.single { it.workoutId == id && it.phase == "AFTER" }
            val draft = CheckInDraft(checkIn, emptyList(), "Older draft text", "13 Nov 2026")
            app.repository.saveWorkoutNote(id, "Current workout note")
            app.repository.saveEditorDraft(EditorDraft("checkin:$id:AFTER", "checkin", Json.encodeToString(draft), checkIn.observedAt))
        }
        compose.onNodeWithText(ui(R.string.save)).assertIsNotEnabled()
        click(ui(R.string.keep_draft_check_in_note))
        click(ui(R.string.save))
        compose.waitUntil(10_000) { snapshot().checkIns.any { it.workoutId == id && it.note.contains("Older draft text") } }
        assertEquals("Current workout note", snapshot().workout(id)?.row?.note)
    }

    @Test fun legacyBodyAreaNoteCanBeClearedAndReplaced() {
        launchAfterCheckIn { app, _, after ->
            app.repository.saveCheckIn(after, listOf(BodyObservation(after.id, "left_knee", pain = 2, note = "Old note")))
        }
        click(ui(R.string.region_left_knee))
        val field = compose.onNode(hasSetTextAction() and hasText(ui(R.string.body_area_note)))
        field.performScrollTo().performTextReplacement("")
        field.assertExists().performTextReplacement("Updated note")
        click(ui(R.string.done))
        click(ui(R.string.save))
        compose.waitUntil(10_000) {
            snapshot().observations.any { it.region == "left_knee" && it.note == "Updated note" }
        }
    }

    @Test fun repeatedPastWorkoutConfirmationCreatesOneDraft() {
        launch("HistoryNovember", "History")
        val release = CompletableDeferred<Unit>()
        journalViewModel.write { release.await() }
        try {
            compose.onNodeWithContentDescription(ui(R.string.add_past_workout)).performClick()
            compose.onNodeWithText(ui(R.string.workout_name)).performTextReplacement("Evening session")
            val confirm = checkNotNull(
                compose.onNodeWithText(ui(R.string.continue_action)).fetchSemanticsNode().config[SemanticsActions.OnClick].action
            )
            compose.runOnIdle {
                confirm()
                confirm()
            }
            releaseWrites(release)

            compose.onNodeWithText("Evening session").assertIsDisplayed()
            val drafts = snapshot().workouts.filter { it.title == "Evening session" && it.state == "DRAFT" }
            assertEquals(1, drafts.size)
            assertEquals(java.time.LocalDate.now(DemoFixtures.clock).toString(), drafts.single().journalDate)
        } finally {
            release.complete(Unit)
        }
    }

    @Test fun pastWorkoutSavesDurationAndNoteFromTheFirstEditor() {
        launch("HistoryNovember", "History")
        compose.onNodeWithContentDescription(ui(R.string.add_past_workout)).performClick()
        compose.onNodeWithText(ui(R.string.workout_name)).performTextReplacement("Recovery session")
        click(ui(R.string.continue_action))
        val duration = ui(R.string.duration)
        compose.waitUntil(10_000) { compose.onAllNodes(hasText(duration) and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
        click(duration)
        compose.onNode(hasSetTextAction() and hasText(ui(R.string.minutes))).performTextReplacement("32")
        click(ui(R.string.done))
        compose.onNode(hasSetTextAction() and hasText(ui(R.string.note))).performScrollTo().performTextReplacement("A light recovery day")
        if (compose.onAllNodesWithText(ui(R.string.save_workout)).fetchSemanticsNodes().isEmpty()) {
            InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            compose.waitUntil(5_000) { compose.onAllNodesWithText(ui(R.string.save_workout)).fetchSemanticsNodes().isNotEmpty() }
        }
        click(ui(R.string.save_workout))
        compose.waitUntil(10_000) { snapshot().history.any { it.row.title == "Recovery session" } }
        val workout = snapshot().history.single { it.row.title == "Recovery session" }
        assertEquals(1_920L, workout.row.durationSeconds)
        assertEquals("A light recovery day", workout.row.note)
        assertEquals(null, workout.row.start)
        compose.waitUntil(10_000) {
            compose.onAllNodesWithContentDescription(ui(R.string.workout_options)).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText(ui(R.string.save_correction)).assertDoesNotExist()
    }

    @Test fun pastWorkoutRecoversUnfinishedLegacyTimingWithItsNoteAndDuration() {
        val date = "2026-11-12"
        // Resume through the same route used by an unfinished historic workout.
        val testId = DemoFixtures.id("legacy-past-timing")
        launch("HistoryNovember", "workout/$testId") { app ->
            val now = app.clock.instant().toString()
            val row = WorkoutEntity(
                id = testId, title = "Recovery session", kind = "PAST", state = "DRAFT", activeKey = null,
                journalDate = date, zoneId = app.clock.zone.id, createdAt = now, modifiedAt = now
            )
            app.repository.db.journal().insertWorkout(row)
            val draft = TimingDraft(row.title, date, "Recovered note", date, "18:00", date, "", "32", false, row.revision)
            app.repository.saveEditorDraft(EditorDraft("timing:$testId", "timing", Json.encodeToString(draft), now))
        }
        click(ui(R.string.save_workout))
        compose.waitUntil(10_000) { snapshot().history.any { it.row.id == testId } }
        val saved = snapshot().history.single { it.row.id == testId }.row
        assertEquals(1_920L, saved.durationSeconds)
        assertEquals("Recovered note", saved.note)
        assertEquals(null, saved.start)
        assertEquals(null, saved.end)
    }

    @Test fun completedCheckInSaveDoesNotPopTheWorkoutWhenCheckInWasClosed() {
        launch("ActiveWorkoutPartiallyDone", "Today")
        compose.onNodeWithTag("active-workout-card").performScrollTo().performClick()
        click(ui(R.string.add_check_in))
        val release = CompletableDeferred<Unit>()
        journalViewModel.write { release.await() }
        try {
            if (compose.onAllNodesWithText(ui(R.string.note)).fetchSemanticsNodes().isEmpty()) click(ui(R.string.energy_and_notes))
            compose.onNodeWithText(ui(R.string.note)).performScrollTo().performTextReplacement("Ready to lift")
            click(ui(R.string.save))
            compose.onNodeWithText(ui(R.string.save)).assertIsNotEnabled()
            compose.onNodeWithContentDescription(ui(R.string.back)).performClick()
            compose.onNodeWithText(ui(R.string.finish_and_save_workout)).assertIsDisplayed()
            releaseWrites(release)

            compose.onNodeWithText(ui(R.string.finish_and_save_workout)).assertIsDisplayed()
            val checkIn = snapshot().checkIns.single { it.workoutId == DemoFixtures.activeId && it.phase == "BEFORE" }
            assertEquals("Ready to lift", checkIn.note)
        } finally {
            release.complete(Unit)
        }
    }

    @Test fun historyDatePickerAndLibraryFiltersRemainReachable() {
        launch("HistoryNovember", "History")
        click(java.time.YearMonth.of(2026, 11).monthTitle())
        compose.onNodeWithText(ui(R.string.select_month)).assertExists()
        val monthLabels = context.resources.getStringArray(R.array.history_months)
        compose.onNode(hasText(monthLabels[11]) and hasClickAction()).assertIsNotEnabled()
        compose.onNodeWithContentDescription(ui(R.string.previous_year)).performClick()
        compose.onNode(hasText(monthLabels[11]) and hasClickAction()).assertIsEnabled()
        compose.onNodeWithContentDescription(ui(R.string.next_year)).performClick()
        compose.onNode(hasText(monthLabels[10]) and hasClickAction()).performClick()
        compose.onNodeWithText(ui(R.string.select_month)).assertDoesNotExist()
        compose.onNodeWithContentDescription(ui(R.string.next_month)).performScrollTo().performClick()
        compose.onNodeWithText(ui(R.string.no_workouts_period)).assertExists()
        compose.onAllNodesWithText(ui(R.string.library)).onLast().performClick()
        click(ui(R.string.exercises))
        compose.onNodeWithContentDescription(
            ui(R.string.search_exercises)
        ).performTextReplacement(ui(R.string.exercise_lat_pulldown))
        compose.onNode(hasText(ui(R.string.exercise_lat_pulldown)) and !hasSetTextAction()).assertExists()
        compose.onNodeWithContentDescription(ui(R.string.favorites_only)).performClick()
        compose.onNode(
            hasText(ui(R.string.exercise_lat_pulldown)) and !hasSetTextAction()
        ).assertExists().performClick()
        compose.onNodeWithContentDescription(ui(R.string.favorite)).assertExists()
    }

    private fun releaseWrites(release: CompletableDeferred<Unit>) {
        val drained = CompletableDeferred<Unit>()
        journalViewModel.write { drained.complete(Unit) }
        release.complete(Unit)
        awaitWrite { drained.isCompleted }
    }
}
