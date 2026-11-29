package com.emmah.inshape.feature.history

import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.espresso.Espresso.pressBack
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.emmah.inshape.R
import com.emmah.inshape.RedesignInteractionFixture
import com.emmah.inshape.data.JournalSnapshot
import com.emmah.inshape.data.StartSource
import com.emmah.inshape.data.Workout
import com.emmah.inshape.data.WorkoutEntity
import com.emmah.inshape.data.WorkoutTiming
import com.emmah.inshape.demo.DemoFixtures
import com.emmah.inshape.ui
import com.emmah.inshape.ui.theme.DarkColors
import com.emmah.inshape.ui.theme.Dimens
import com.emmah.inshape.ui.theme.ThemeMode
import com.emmah.inshape.ui.theme.longDate
import com.emmah.inshape.ui.theme.monthTitle
import com.emmah.inshape.ui.theme.shortDate
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WorkoutHistoryCoverageTest : RedesignInteractionFixture() {
    @Test fun todayRingTurnsIntoAnInkDiscAfterRecording() {
        launch("Empty", "History") { it.themeSettings.set(ThemeMode.Dark) }
        val today = LocalDate.now(DemoFixtures.clock)
        val todayLabel = ", " + ui(R.string.today_lowercase)
        fun dayPixels(description: String) =
            compose.onNodeWithContentDescription(description).performScrollTo().captureToImage().toPixelMap()

        val before = dayPixels(ui(R.string.day_workout_status, today.longDate(), ui(R.string.no_workout), todayLabel))
        val middle = before.height / 2
        assertTrue((0 until before.width / 2).any { x -> before[x, middle] == DarkColors.currentSet })
        assertTrue((before.width / 2 until before.width).any { x -> before[x, middle] == DarkColors.currentSet })

        journalViewModel.write {
            val id = createPastWorkout(today.toString(), "Recorded workout")
            finishWorkout(id, WorkoutTiming(durationSeconds = 1200, clearTimes = true))
        }
        val recorded = ui(R.string.day_workout_status, today.longDate(), ui(R.string.workout_recorded), todayLabel)
        compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription(recorded).fetchSemanticsNodes().isNotEmpty() }
        val after = dayPixels(recorded)
        assertTrue((0 until after.width).none { x -> after[x, middle] == DarkColors.currentSet })
        assertTrue((0 until after.width).count { x -> after[x, middle] == DarkColors.ink } > after.height / 3)
    }

    @Test fun selectedPastDateAndBlankNameCreateADraftWithoutReplacingLiveWorkout() {
        var activeId: String? = null
        launch("Empty", "History") { app ->
            activeId = app.repository.startWorkout(StartSource.Empty)
        }
        val today = LocalDate.now(DemoFixtures.clock)
        val yesterday = today.minusDays(1)
        fun openAddWorkoutFromDate(date: LocalDate) {
            compose.onNodeWithContentDescription(
                ui(R.string.day_workout_status, date.longDate(), ui(R.string.no_workout), "")
            ).performScrollTo().performClick().assertIsSelected()
            compose.onNodeWithContentDescription(ui(R.string.add_past_workout)).performClick()
        }

        openAddWorkoutFromDate(yesterday)
        compose.onNode(hasSetTextAction() and hasText(ui(R.string.workout_name))).performTextReplacement("")
        click(ui(R.string.continue_action))
        awaitWrite { snapshot().workouts.any { it.state == "DRAFT" } }

        val draft = snapshot().workouts.single { it.state == "DRAFT" }
        assertEquals(ui(R.string.workout), draft.title)
        assertEquals(yesterday.toString(), draft.journalDate)
        assertEquals(activeId, snapshot().active?.row?.id)

        compose.onNodeWithContentDescription(ui(R.string.back)).performClick()
        openAddWorkoutFromDate(today.plusDays(1))
        compose.onNode(hasText(ui(R.string.workout_date)) and hasText(today.shortDate())).assertExists()
        click(ui(R.string.workout_date))
        val earlier = yesterday.minusDays(1)
        compose.onNode(hasClickAction() and hasText(earlier.longDate())).performClick()
        click(ui(R.string.done))
        compose.onNode(hasText(ui(R.string.workout_date)) and hasText(earlier.shortDate())).assertExists()
    }

    @Test fun todayWeekOpensAnEarlierMonthAndReturnsToTheLiveTimer() {
        val clock = Clock.fixed(Instant.parse("2026-11-01T09:15:00Z"), DemoFixtures.clock.zone)
        val yesterday = LocalDate.now(clock).minusDays(1)
        var activeId: String? = null
        launch("Empty", "Today", clock) { app ->
            for (title in listOf("Morning visit", "Evening visit")) {
                val id = app.repository.createPastWorkout(yesterday.toString(), title)
                app.repository.finishWorkout(id, WorkoutTiming(durationSeconds = 1200, clearTimes = true))
            }
            activeId = app.repository.startWorkout(StartSource.Empty)
        }
        val emptyDay = yesterday.minusDays(1)
        compose.onNodeWithContentDescription(ui(R.string.day_workout_status, emptyDay.longDate(), ui(R.string.no_workout), ""))
            .performScrollTo().performClick()
        compose.onNodeWithText(ui(R.string.no_workouts_period)).performScrollTo().assertExists()
        compose.onNodeWithText("Morning visit").assertDoesNotExist()
        pressBack()

        val attendance = ui(R.string.workout_recorded)
        compose.onNodeWithContentDescription(ui(R.string.day_workout_status, yesterday.longDate(), attendance, ""))
            .performScrollTo().performClick()
        val dateCell = compose.onNodeWithContentDescription(ui(R.string.day_workout_status, yesterday.longDate(), attendance, ""))
        dateCell.assertIsSelected()
        compose.onNodeWithText(YearMonth.from(yesterday).monthTitle()).assertExists()
        compose.onNodeWithText("Morning visit").assertExists()
        compose.onNodeWithText("Evening visit").assertExists()

        compose.onNodeWithContentDescription(ui(R.string.add_past_workout)).performClick()
        click(ui(R.string.continue_action))
        awaitWrite { snapshot().workouts.any { it.state == "DRAFT" } }
        assertEquals(yesterday.toString(), snapshot().workouts.single { it.state == "DRAFT" }.journalDate)
        compose.onNodeWithContentDescription(ui(R.string.back)).performClick()
        dateCell.assertIsSelected()
        pressBack()
        compose.onNodeWithText(ui(R.string.resume_workout)).assertExists()
        assertEquals(activeId, snapshot().active?.row?.id)
    }

    @Test fun timedVisitOffersFeedbackAndPreservesOnlyAnExplicitRating() {
        val id = DemoFixtures.id("timed-feedback")
        launch("Empty", "detail/$id") { app ->
            val timestamp = app.clock.instant().toString()
            app.database.journal().insertWorkout(
                WorkoutEntity(
                    id = id,
                    title = "Timer visit",
                    state = "COMPLETED",
                    activeKey = null,
                    journalDate = LocalDate.now(app.clock).toString(),
                    zoneId = app.clock.zone.id,
                    durationSeconds = 20,
                    durationSource = "MANUAL",
                    createdAt = timestamp,
                    modifiedAt = timestamp,
                    timedVisit = true
                )
            )
        }
        compose.onNodeWithText(ui(R.string.note_only_workout)).assertDoesNotExist()
        click(ui(R.string.add_check_in))
        click(ui(R.string.skip))
        assertTrue(snapshot().checkIns.none { it.workoutId == id })

        click(ui(R.string.add_check_in))
        click(ui(R.string.effort_right))
        click(ui(R.string.save))
        awaitWrite { snapshot().checkIns.any { it.workoutId == id && it.effort == 6 } }
        assertEquals("AFTER", snapshot().checkIns.single { it.workoutId == id }.phase)
        click(ui(R.string.after_workout))
        compose.onNodeWithText(ui(R.string.effort_right)).assertIsSelected()
    }

    @Test fun savesWorkoutBeforeOpeningCheckInAt320Dp() = verifySaveBeforeCheckIn(320, 1f)

    @Test fun savesWorkoutBeforeOpeningCheckInAt200PercentFontScale() = verifySaveBeforeCheckIn(390, 2f)

    @Test fun savesWorkoutBeforeOpeningCheckInAt320DpAnd200PercentFontScale() = verifySaveBeforeCheckIn(320, 2f)

    private fun verifySaveBeforeCheckIn(width: Int, fontScale: Float) {
        val id = DemoFixtures.id("november:11")
        launch("HistoryNovember", "detail/$id", viewportWidthDp = width, fontScale = fontScale)
        val previousTitle = checkNotNull(snapshot().workout(id)).row.title
        val newTitle = "Edit kept after check-in"
        val prompt = ui(R.string.save_workout_before_check_in)
        val checkInTitle = ui(R.string.check_in_after_question)
        enter(R.string.workout_name, newTitle)

        click(ui(R.string.after_workout))
        compose.onNodeWithText(prompt).assertExists()
        compose.onNodeWithText(checkInTitle).assertDoesNotExist()
        click(ui(R.string.cancel))
        compose.onNode(hasSetTextAction() and hasText(newTitle)).assertExists()
        assertEquals(previousTitle, snapshot().workout(id)?.row?.title)

        click(ui(R.string.after_workout))
        click(ui(R.string.save_and_continue))
        awaitWrite { snapshot().workout(id)?.row?.title == newTitle }
        compose.onNodeWithText(checkInTitle).assertExists()
        click(ui(R.string.effort_hard))
        click(ui(R.string.save))
        awaitWrite { snapshot().workout(id)?.checkIns?.any { it.phase == "AFTER" && it.effort == 8 } == true }

        compose.onNode(hasSetTextAction() and hasText(newTitle)).assertExists()
        compose.onNodeWithText(ui(R.string.saved_values_changed)).assertDoesNotExist()
        assertEquals(newTitle, snapshot().workout(id)?.row?.title)
    }

    @Test fun repeatSavesEditedWorkoutAt320Dp() = verifyRepeatEditedWorkout(320, 1f, saveChanges = true)

    @Test fun repeatDiscardsEditsAt200PercentFontScale() = verifyRepeatEditedWorkout(390, 2f, saveChanges = false)

    @Test fun repeatSavesEditedWorkoutAt320DpAnd200PercentFontScale() = verifyRepeatEditedWorkout(320, 2f, saveChanges = true)

    private fun verifyRepeatEditedWorkout(width: Int, fontScale: Float, saveChanges: Boolean) {
        val id = DemoFixtures.id("november:11")
        launch("HistoryNovember", "detail/$id", viewportWidthDp = width, fontScale = fontScale)
        val original = checkNotNull(snapshot().workout(id))
        val newTitle = "Edited workout to repeat"
        enter(R.string.workout_name, newTitle)

        fun requestRepeat() {
            compose.onNodeWithContentDescription(ui(R.string.workout_options)).performClick()
            click(ui(R.string.repeat_workout))
        }

        requestRepeat()
        compose.onNodeWithText(ui(R.string.save_workout_before_repeat)).assertIsDisplayed()
        compose.onNodeWithText(ui(R.string.cancel)).assertIsDisplayed()
        val save = ui(R.string.save_and_continue)
        val discard = ui(R.string.discard_and_repeat)
        compose.onNodeWithText(save).assertIsDisplayed()
        compose.onNodeWithText(discard).assertIsDisplayed()
        assertNull(snapshot().active)
        click(ui(R.string.cancel))
        compose.onNode(hasSetTextAction() and hasText(newTitle)).assertExists()
        assertEquals(original, snapshot().workout(id))

        if (!saveChanges) enter(R.string.workout_name, "")
        requestRepeat()
        if (!saveChanges) compose.onNodeWithText(save).assertIsNotEnabled()
        click(if (saveChanges) save else discard)
        awaitWrite { snapshot().active?.row?.sourceWorkoutId == id }
        val repeated = snapshot()
        val expectedTitle = if (saveChanges) newTitle else original.row.title
        assertEquals(expectedTitle, repeated.workout(id)?.row?.title)
        assertEquals(expectedTitle, repeated.active?.row?.title)
    }

    @Test fun recordedWorkoutCanKeepADurationWithoutExactTimes() {
        val id = DemoFixtures.id("november:4")
        launch("HistoryNovember", "History")
        val original = checkNotNull(snapshot().workout(id))
        val dateLabel = LocalDate.parse(original.row.journalDate).longDate()
        compose.onNodeWithContentDescription(ui(R.string.day_workout_status, dateLabel, ui(R.string.workout_recorded), ""))
            .performScrollTo().performClick()
        click(original.row.title)
        click(ui(R.string.workout_time_and_duration))
        click(ui(R.string.times_unknown))
        enter(R.string.duration_minutes, "34")
        enter(R.string.workout_note, "Exact start and finish forgotten")
        click(ui(R.string.save))
        awaitWrite { snapshot().workout(id)?.row?.durationSeconds == 34 * 60L }

        val corrected = checkNotNull(snapshot().workout(id))
        assertNull(corrected.row.start)
        assertNull(corrected.row.end)
        assertEquals("Exact start and finish forgotten", corrected.row.note)
        assertEquals(original.items.map { it.completedSets }, corrected.items.map { it.completedSets })
    }

    @Test fun todayOpensInlineSetsAndSavesAllEditsTogether() {
        val id = DemoFixtures.id("november:11")
        launch("HistoryNovember", "Today") { app ->
            val exercise = app.repository.snapshot().workout(id)!!.items.last { it.completedSets.isNotEmpty() }
            exercise.sets.forEach { app.database.journal().deleteSet(it.id) }
        }
        val before = snapshot()
        val original = checkNotNull(before.workout(id))
        val press = original.items.first { it.completedSets.isNotEmpty() }
        val empty = original.items.last { it.row.durationSeconds == null && it.sets.isEmpty() }
        click(original.row.title)
        enter(R.string.workout_name, "Eilinen salitreeni")
        val photo = compose.onNodeWithContentDescription(ui(R.string.exercise_photo))
        photo.assertDoesNotExist()
        click(press.row.name)
        compose.waitUntil(5_000) { photo.isDisplayed() }
        click(press.row.name)
        photo.assertDoesNotExist()
        click(press.row.name)
        val reps = hasSetTextAction() and hasText(ui(R.string.reps))
        val weight = hasSetTextAction() and hasText(ui(R.string.unit_kg))
        val firstFieldTop = compose.onAllNodes(weight).onFirst().getUnclippedBoundsInRoot().top
        val photoBottom = photo.getUnclippedBoundsInRoot().bottom
        assertTrue(firstFieldTop.value - photoBottom.value >= Dimens.innerSmall.value - 1f)
        compose.onAllNodes(weight)[2].performScrollTo().performTextReplacement("27,5")
        click(empty.row.name)
        compose.waitUntil(5_000) { photo.isDisplayed() }
        assertTrue(compose.onAllNodes(weight).fetchSemanticsNodes().isEmpty())
        click(ui(R.string.add_set))
        compose.onNode(weight).performScrollTo().performTextReplacement("15")
        compose.onNode(reps).performScrollTo().performTextReplacement("0")
        click(ui(R.string.save))
        compose.waitUntil(10_000) { compose.onAllNodes(hasText(ui(R.string.invalid_reps))).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(original, snapshot().workout(id))
        compose.onNode(reps).performScrollTo().performTextReplacement("8")
        assertEquals(original, snapshot().workout(id))
        compose.onNodeWithText(ui(R.string.save)).assertIsDisplayed()
        click(ui(R.string.save))
        awaitWrite { snapshot().workout(id)?.row?.title == "Eilinen salitreeni" }
        val after = snapshot()
        val saved = checkNotNull(after.workout(id))
        assertEquals("27.5", saved.items.single { it.row.id == press.row.id }.completedSets[2].load)
        assertEquals(press.completedSets[2].completedAt, saved.items.single { it.row.id == press.row.id }.completedSets[2].completedAt)
        assertEquals(8, saved.items.single { it.row.id == empty.row.id }.completedSets.single().reps)
        assertEquals(original.row.end, saved.items.single { it.row.id == empty.row.id }.completedSets.single().completedAt)
        assertRecordedWorkoutEditScope(before, after, original, saved)
        compose.onNodeWithText("Eilinen salitreeni").performScrollTo().assertIsDisplayed()
    }

    @Test fun backDiscardsSetAndMetadataEditsAndDeleteStillRequiresConfirmation() {
        val id = DemoFixtures.id("november:11")
        launch("HistoryNovember", "Today")
        val original = checkNotNull(snapshot().workout(id))
        click(original.row.title)
        enter(R.string.workout_note, "discard this")
        click(original.items.first { it.completedSets.isNotEmpty() }.row.name)
        click(ui(R.string.add_set))
        compose.onNodeWithContentDescription(ui(R.string.back)).performClick()
        click(ui(R.string.discard))
        assertEquals(original, snapshot().workout(id))
        click(original.row.title)
        click(ui(R.string.delete_workout))
        compose.onNodeWithText(ui(R.string.delete_workout_question)).assertExists()
        click(ui(R.string.cancel))
        assertNotNull(snapshot().workout(id))
        click(ui(R.string.delete_workout))
        click(ui(R.string.delete))
        awaitWrite { snapshot().workout(id) == null }
        assertTrue(snapshot().history.isNotEmpty())
    }

    @Test fun replaceRecordedExerciseFromLibraryAndKeepOtherWorkoutsIntact() {
        val id = DemoFixtures.id("november:11")
        launch("HistoryNovember", "Today") { app ->
            val workout = requireNotNull(app.repository.snapshot().workout(id))
            val press = workout.items.first { it.completedSets.isNotEmpty() }.row
            val other = workout.items.last().row
            app.database.journal().put(workout.row.copy(currentItemId = press.id))
            app.database.journal().put(other.copy(alternativeOf = press.id))
        }
        val before = snapshot()
        val original = requireNotNull(before.workout(id))
        val press = original.items.first { it.completedSets.isNotEmpty() }
        val extra = before.exercises.single { it.name == "Avustettu leuanveto" }
        click(original.row.title)
        val remove = compose.onNodeWithContentDescription(ui(R.string.remove_named, press.row.name))
        remove.performScrollTo().performClick()
        click(ui(R.string.cancel))
        remove.performScrollTo().performClick()
        click(ui(R.string.remove))
        compose.onNodeWithText(press.row.name).assertDoesNotExist()
        chooseMovement("Avustettu", extra.name)
        click(ui(R.string.add_set))
        enter(R.string.reps, "0")
        click(ui(R.string.save))
        compose.waitUntil(10_000) { compose.onAllNodes(hasText(ui(R.string.invalid_reps))).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(before, snapshot())
        enter(R.string.reps, "9")
        click(ui(R.string.save))
        awaitWrite { snapshot().workout(id)?.items?.any { it.row.exerciseId == extra.id } == true }
        val after = snapshot()
        val saved = requireNotNull(after.workout(id))
        assertTrue(saved.items.none { it.row.id == press.row.id })
        assertTrue(after.sets.none { it.itemId == press.row.id })
        assertNull(saved.row.currentItemId)
        assertNull(saved.items.single { it.row.id == original.items.last().row.id }.row.alternativeOf)
        assertEquals(9, saved.items.last().completedSets.single().reps)
        assertRecordedWorkoutEditScope(before, after, original, saved)
    }

    @Test fun catalogMovementCanBeDiscardedThenAddedToAnEmptyRecordedWorkout() {
        val id = DemoFixtures.id("november:11")
        launch("HistoryNovember", "Today") { app ->
            val items = requireNotNull(app.repository.snapshot().workout(id)).items
            items.forEach { app.database.journal().deleteItem(it.row.id) }
        }
        val before = snapshot()
        val title = requireNotNull(before.workout(id)).row.title
        val movement = "Pallof-punnerrus taljassa"
        click(title)
        chooseMovement("Penkkipunnerrus käsi", "Penkkipunnerrus käsipainoilla")
        compose.onNodeWithContentDescription(ui(R.string.back)).performClick()
        click(ui(R.string.discard))
        assertEquals(before, snapshot())
        click(title)
        chooseMovement("Pallof", movement)
        click(ui(R.string.save))
        awaitWrite { snapshot().workout(id)?.items?.size == 1 }
        val saved = snapshot()
        val item = requireNotNull(saved.workout(id)).items.single()
        assertEquals(movement, item.row.name)
        assertTrue(item.hasPerformedWork)
        assertEquals(item.row.exerciseId, saved.exercises.single { it.name == movement }.id)
        assertEquals(item.row.exerciseId, saved.programLinks.single { it.catalogExerciseId == "pallof_press" }.exerciseId)
        assertEquals(before.programEnrollment, saved.programEnrollment)
    }

    @Test fun recordedKneeExtensionKeepsItsOwnSetsAlongsideTheLegacyCurl() {
        val workoutId = DemoFixtures.id("november:11")
        val legacyName = "Reiden koukistus istuen"
        val curlId = DemoFixtures.id(legacyName)
        val extensionName = "Polven ojennus istuen"
        launch("HistoryNovember", "Today") { app ->
            val dao = app.database.journal()
            val curl = dao.exercises().single { it.id == curlId }.copy(name = legacyName)
            dao.put(curl)
            val item = dao.items().single { it.workoutId == workoutId && it.exerciseId == curlId }
            dao.put(item.copy(name = legacyName))
        }
        val before = requireNotNull(snapshot().workout(workoutId))
        val curl = before.items.single { it.row.exerciseId == curlId }
        click(before.row.title)
        compose.onNodeWithText("Polven koukistus istuen").performScrollTo().assertIsDisplayed()
        chooseMovement("Polven ojennus", extensionName)
        click(ui(R.string.add_set))
        enter(R.string.unit_kg, "15")
        enter(R.string.reps, "8")
        click(ui(R.string.save))
        awaitWrite { snapshot().workout(workoutId)?.items?.size == before.items.size + 1 }
        val saved = requireNotNull(snapshot().workout(workoutId))
        assertEquals(curl, saved.items.single { it.row.exerciseId == curlId })
        val extension = saved.items.single { it.row.name == extensionName }
        assertTrue(extension.row.exerciseId != curlId)
        assertEquals("15", extension.completedSets.single().load)
        assertEquals(8, extension.completedSets.single().reps)
    }

    private fun assertRecordedWorkoutEditScope(before: JournalSnapshot, after: JournalSnapshot, original: Workout, saved: Workout) {
        val editedId = original.row.id
        assertEquals(original.row.revision + 1, saved.row.revision)
        assertEquals(before.exercises, after.exercises)
        assertEquals(before.history.filterNot { it.row.id == editedId }, after.history.filterNot { it.row.id == editedId })
    }

    private fun chooseMovement(query: String, name: String) {
        click(ui(R.string.add_exercise))
        compose.onNodeWithContentDescription(ui(R.string.find_exercise)).performTextReplacement(query)
        click(name)
    }

    private fun enter(label: Int, value: String) {
        compose.onNode(hasSetTextAction() and hasText(ui(label))).performScrollTo().performTextReplacement(value)
    }
}
