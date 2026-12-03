package com.emmah.inshape.data

import com.emmah.inshape.R
import com.emmah.inshape.testContext
import com.emmah.inshape.ui.UiException
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class JournalWorkoutCompletionTest {
    private lateinit var db: JournalDatabase
    private lateinit var repo: JournalRepository

    @Before fun setup() {
        db = createTestDatabase()
        repo = createTestRepository(db)
    }

    @After fun close() = db.close()

    @Test fun timedVisitsCountOnceEvenBelowOneMinuteAndLoseAttendanceIfTimeIsCleared() = runBlocking {
        repo.updatePreferences(Preferences(shareWorkouts = true))
        val id = repo.startWorkout(StartSource.Empty)
        val end = repo.clock.instant().plusSeconds(20).toString()
        repeat(2) { repo.finishWorkout(id, WorkoutTiming(end = end), confirmCurrentTiming = true) }
        val saved = repo.snapshot().history.single()
        assertEquals(20L, saved.row.durationSeconds)
        assertEquals(0, saved.performedCount)
        assertTrue(saved.qualifiesForAttendance)
        assertTrue(repo.snapshot().checkIns.isEmpty())
        assertTrue(db.journal().outbox().isEmpty())

        repo.correctWorkout(id, saved.row.revision, saved.row.title, saved.row.journalDate, "", WorkoutTiming(clearTimes = true))
        assertFalse(repo.snapshot().history.single().qualifiesForAttendance)

        val past = repo.createPastWorkout("2026-11-10", "Gym")
        repo.finishWorkout(past, WorkoutTiming(clearTimes = true, durationSeconds = 1800))
        assertTrue(repo.snapshot().workout(past)!!.qualifiesForAttendance)
    }

    @Test fun finishingAnExerciseRecordsValuesExplicitlyEnteredEvenWhenTheyMatchSuggestions() = runBlocking {
        val press = Exercise(name = "Leg press")
        repo.saveExercise(press)
        val workout = repo.startWorkout(StartSource.Empty)
        val item = repo.addExercise(workout, press.id)
        val id = repo.addSet(item)
        val dao = db.journal()
        dao.put(dao.sets().first { it.id == id }.copy(rawLoad = "20", suggestedLoad = "20"))
        repo.saveSetDraft(id, "20", "10")
        repo.markItemDone(item, null)
        val saved = repo.snapshot().workout(workout)!!.items.single()
        assertEquals("DONE", saved.row.disposition)
        assertEquals(10, saved.completedSets.single().reps)
        assertEquals("20", saved.completedSets.single().load)
        assertNull(saved.row.quickCompletedAt)
        assertEquals(workout, repo.snapshot().active?.row?.id)
    }

    @Test fun durationStillCountsAfterRemovingOrUndoingTheLastSet() = runBlocking {
        val exercise = Exercise(name = "Bike")
        repo.saveExercise(exercise)
        for (remove in listOf(true, false)) {
            val id = repo.startWorkout(StartSource.Empty)
            val item = repo.addExercise(id, exercise.id)
            val set = repo.addSet(item)
            repo.saveSetDraft(set, reps = "10")
            repo.markItemDone(item, 300)
            repo.finishWorkout(id, WorkoutTiming(clearTimes = true))
            val before = requireNotNull(repo.snapshot().workout(id))
            assertNull(before.items.single().row.quickCompletedAt)
            val edit = RecordedWorkoutEdit(
                before.row.title,
                before.row.journalDate,
                before.row.note,
                null,
                listOf(RecordedSetEdit(set, item, removed = remove, undone = !remove)),
                emptyMap(),
                emptyList(),
                emptySet()
            )
            repo.saveRecordedWorkout(id, before.row.revision, edit)
            val saved = requireNotNull(repo.snapshot().workout(id))
            assertTrue(saved.items.single().completedSets.isEmpty())
            assertEquals(300L, saved.items.single().row.durationSeconds)
            assertEquals(1, saved.performedCount)
            assertTrue(saved.qualifiesForAttendance)
        }
    }

    @Test fun switchingExercisesKeepsDraftsAndAnInvalidDraftRollsBackAllResults() = runBlocking {
        val press = Exercise(name = "Leg press")
        val pulldown = Exercise(name = "Pulldown")
        repo.saveExercise(press)
        repo.saveExercise(pulldown)
        val id = repo.startWorkout(StartSource.Empty)
        val first = repo.addExercise(id, press.id)
        val second = repo.addExercise(id, pulldown.id)
        val removed = repo.addExercise(id, press.id)
        repo.removeItem(removed)
        assertTrue(runCatching { repo.selectWorkoutItem(id, removed) }.exceptionOrNull() is UiException)
        val firstSet = repo.addSet(first)
        val secondSet = repo.addSet(second)
        val dao = db.journal()
        dao.put(dao.sets().single { it.id == firstSet }.copy(rawLoad = "20", suggestedLoad = "20"))
        repo.saveSetDraft(firstSet, reps = "10")
        repo.selectWorkoutItem(id, second)
        repo.saveSetDraft(secondSet, load = "12,")
        assertEquals(second, repo.snapshot().active?.currentItem()?.row?.id)
        val end = repo.clock.instant().plusSeconds(30).toString()
        val failure = runCatching { repo.finishWorkout(id, WorkoutTiming(end = end)) }.exceptionOrNull() as InvalidWorkoutInput
        assertEquals(secondSet, failure.setId)
        assertEquals(R.string.invalid_load, failure.text)
        assertTrue(dao.sets().all { it.completedAt == null })
        assertEquals(id, repo.snapshot().active?.row?.id)

        repo.selectWorkoutItem(id, first)
        assertEquals(listOf(first, second), repo.snapshot().active?.items?.map { it.row.id })
        assertEquals("10", repo.snapshot().active?.currentItem()?.sets?.single()?.rawReps)
        repo.saveSetDraft(secondSet, load = "12,5")
        repo.finishWorkout(id, WorkoutTiming(end = end))
        val workout = repo.snapshot().history.single()
        assertEquals(listOf("INCOMPLETE", "INCOMPLETE"), workout.items.map { it.row.disposition })
        assertNull(workout.items.first().completedSets.single().load)
        assertEquals(10, workout.items.first().completedSets.single().reps)
        assertEquals("12.5", workout.items.last().completedSets.single().load)
    }

    @Test fun finishingValidatesAndSavesEnteredExerciseMinutesWithoutCompletingTheMovement() = runBlocking {
        val exercise = Exercise(name = "Bike")
        repo.saveExercise(exercise)
        val id = repo.startWorkout(StartSource.Empty)
        val item = repo.addExercise(id, exercise.id)
        val key = "duration:$item"
        val start = repo.clock.instant()
        repo.saveEditorDraft(EditorDraft(key, "duration", "0", start.toString()))
        val failure = runCatching { repo.finishLiveWorkout(id, start.plusSeconds(900)) }.exceptionOrNull() as InvalidWorkoutInput
        assertEquals(item, failure.itemId)
        assertNull(failure.setId)
        assertEquals(id, repo.snapshot().active?.row?.id)
        assertEquals("0", repo.snapshot().drafts.single().payload)

        repo.saveEditorDraft(EditorDraft(key, "duration", "10", start.toString()))
        assertTrue(repo.finishLiveWorkout(id, start.plusSeconds(900)))
        val snapshot = repo.snapshot()
        val saved = snapshot.history.single()
        assertEquals(1, saved.performedCount)
        assertEquals(0, saved.doneCount)
        assertEquals(600L, saved.items.single().row.durationSeconds)
        assertFalse(saved.row.timedVisit)
        assertTrue(snapshot.drafts.isEmpty())
    }

    @Test fun reopeningOldActiveSessionRequiresTimingReviewWithoutStartingAgain() = runBlocking {
        val id = repo.startWorkout(StartSource.Empty)
        val nextDay =
            JournalRepository(
                db,
                Clock.fixed(Instant.parse("2026-11-14T08:00:00Z"), ZoneId.of("Europe/Helsinki")),
                testContext()
            )
        assertEquals(id, nextDay.snapshot().active!!.row.id)
        assertTrue(nextDay.snapshot().active!!.row.timingNeedsReview)
        assertEquals("2026-11-13", nextDay.snapshot().active!!.row.journalDate)
    }

    @Test fun finishingIsIdempotentAndRepeatingResetsPerformedState() = runBlocking {
        val exercise = Exercise(name = "Mobility", category = "Mobility", basis = "duration")
        repo.saveExercise(exercise)
        val id = repo.startWorkout(StartSource.Empty)
        val item = repo.addExercise(id, exercise.id)
        repo.markItemDone(item, 300)
        val timing =
            WorkoutTiming(end = "2026-11-13T09:00:00Z", durationSeconds = 1080, acknowledged = true)
        repo.finishWorkout(id, timing)
        repo.finishWorkout(id, timing)
        assertEquals(1, repo.snapshot().workouts.count { it.state == "COMPLETED" })
        val repeated = repo.startWorkout(StartSource.Repeat(id))
        assertNotEquals(id, repeated)
        assertFalse(repo.snapshot().workout(repeated)!!.hasPerformedWork)
        assertNull(repo.snapshot().workout(repeated)!!.items.single().row.durationSeconds)
    }

    @Test fun finishingPreservesNotesSavedByAnotherEditor() = runBlocking {
        val id = repo.startWorkout(StartSource.Empty)
        val timing = WorkoutTiming(end = "2026-11-13T09:00:00Z", acknowledged = true)
        repo.saveWorkoutNote(id, "Newer note")
        val result = runCatching { repo.finishWorkout(id, timing, note = "Draft note", expectedNote = "") }
        assertTrue(result.exceptionOrNull() is IllegalArgumentException)
        val active = requireNotNull(repo.snapshot().workout(id))
        assertEquals("ACTIVE", active.row.state)
        assertEquals("Newer note", active.row.note)

        repo.finishWorkout(id, timing, note = "Reviewed note", expectedNote = "Newer note")
        repo.finishWorkout(id, timing, note = "Stale note", expectedNote = "")
        assertEquals("Reviewed note", repo.snapshot().history.single().row.note)
    }

    @Test fun recordsInferredLiveTimingAndFiltersCompletedJournalDates() = runBlocking {
        val id = repo.startWorkout(StartSource.Empty)
        assertEquals(
            R.string.empty_workout_save,
            (
                runCatching {
                    repo.finishWorkout(id, WorkoutTiming(clearTimes = true))
                }.exceptionOrNull() as? UiException
                )?.text
        )
        repo.saveWorkoutNote(id, "Training notes")
        val before = repo.snapshot()
        listOf(WorkoutTiming(end = "2026-11-13T08:00:00Z"), WorkoutTiming(clearTimes = true, durationSeconds = 0)).forEach {
            assertTrue(runCatching { repo.finishWorkout(id, it) }.exceptionOrNull() is IllegalArgumentException)
        }
        assertEquals(before, repo.snapshot())

        val later = JournalRepository(db, Clock.fixed(repo.clock.instant().plusSeconds(1_800), repo.clock.zone), testContext())
        later.finishWorkout(id, WorkoutTiming(journalDate = "2026-11-12"), confirmCurrentTiming = true)
        val saved = requireNotNull(later.snapshot().workout(id)).row
        assertEquals("2026-11-12", saved.journalDate)
        assertEquals(later.clock.instant().toString(), saved.end)
        assertEquals(1_800L, saved.durationSeconds)
        assertEquals("INTERVAL", saved.durationSource)
        assertTrue(saved.timingConfirmed)
        later.correctWorkout(
            id,
            saved.revision,
            saved.title,
            saved.journalDate,
            "Corrected note",
            WorkoutTiming(saved.start, saved.end, saved.durationSeconds, acknowledged = true)
        )
        assertEquals("INTERVAL", later.snapshot().history.single().row.durationSource)

        val past = LocalDate.parse(saved.journalDate)
        val today = LocalDate.now(later.clock)
        assertEquals(listOf(id), later.observeWorkouts(DateRange(past, past)).first().map { it.row.id })
        assertTrue(later.observeWorkouts(DateRange(today, today)).first().isEmpty())
    }

    @Test fun resumingPreviousDayRequiresTimingReviewAndCanClearOldTimes() = runBlocking {
        val id = repo.startWorkout(StartSource.Empty)
        repo.saveWorkoutNote(id, "Recorded yesterday")
        val nextDay = JournalRepository(db, Clock.fixed(repo.clock.instant().plusSeconds(86_400), repo.clock.zone), testContext())
        assertEquals(id, nextDay.startWorkout(StartSource.Empty))
        assertTrue(db.journal().workouts().single().timingNeedsReview)
        assertEquals(
            R.string.review_resumed_timing,
            (
                runCatching {
                    nextDay.finishWorkout(id, WorkoutTiming(end = nextDay.clock.instant().toString()), confirmCurrentTiming = true)
                }.exceptionOrNull() as? UiException
                )?.text
        )
        nextDay.finishWorkout(id, WorkoutTiming(clearTimes = true, acknowledged = true))
        val saved = nextDay.snapshot().history.single().row
        assertEquals("2026-11-13", saved.journalDate)
        assertNull(saved.start)
        assertNull(saved.end)
        assertNull(saved.durationSeconds)
        assertEquals("UNKNOWN", saved.durationSource)
        assertFalse(saved.timingConfirmed)
        assertFalse(saved.timingNeedsReview)
    }
}
