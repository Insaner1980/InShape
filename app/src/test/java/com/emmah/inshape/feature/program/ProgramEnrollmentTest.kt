package com.emmah.inshape.feature.program

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.emmah.inshape.data.Exercise
import com.emmah.inshape.data.JournalDatabase
import com.emmah.inshape.data.JournalRepository
import com.emmah.inshape.data.StartSource
import com.emmah.inshape.data.WorkoutTiming
import com.emmah.inshape.testContext
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ProgramEnrollmentTest {
    private suspend fun withProgramRepository(test: suspend (JournalRepository, ProgramCatalog) -> Unit) {
        val context = testContext()
        val db = Room.inMemoryDatabaseBuilder(context, JournalDatabase::class.java).build()
        try {
            val repo = JournalRepository(db, Clock.systemUTC(), context)
            val catalog = context.assets.open("programs/beginner_fi_v1.json").bufferedReader().use { ProgramCatalog.read(it.readText()) }
            test(repo, catalog)
        } finally {
            db.close()
        }
    }

    @Test fun alternativeUsesOnlyItsOwnRepetitionsFromWorkoutsUpToTheEditedDay() = runBlocking {
        withProgramRepository { repo, catalog ->
            val program = catalog.programs.single()
            val crunch = program.sessions.single().exercises.single { it.exerciseId == "machine_crunch" }.copy(preparedReps = 15)
            val day = program.sessions.single().withExercises(listOf(crunch))
            val alternative = crunch.alternatives.single()
            val exercise = Exercise(name = alternative.name)
            repo.saveExercise(exercise)
            for ((date, reps) in listOf("2026-11-10" to "8", "2026-11-20" to "12")) {
                val past = repo.createPastWorkout(date, exercise.name)
                val item = repo.addExercise(past, exercise.id)
                val set = repo.snapshot().sets.firstOrNull { it.itemId == item }?.id ?: repo.addSet(item)
                repo.saveSetDraft(set, reps = reps)
                repo.setSetCompleted(set, true)
                repo.finishWorkout(past, WorkoutTiming(clearTimes = true))
            }
            val choices = mapOf(crunch.exerciseId to null)
            repo.enrollProgram(catalog.schemaVersion, program.copy(sessions = listOf(day)), choices)
            val visit =
                ProgramVisit(
                    requireNotNull(repo.snapshot().programEnrollment),
                    day,
                    day.mode,
                    choices = choices,
                    sequence = program.sequence
                )
            for (chosen in listOf(null, exercise.id)) {
                val workout = repo.startWorkout(StartSource.Program(visit))
                val active = requireNotNull(repo.snapshot().active)
                repo.db.journal().put(active.row.copy(journalDate = "2026-11-15"))
                val original = active.items.single()
                assertEquals(15, original.sets.first().suggestedReps)
                val replacement = repo.useProgramAlternative(original.row.id, crunch, alternative, chosen)
                val sets = repo.snapshot().sets.filter { it.itemId == replacement }.sortedBy { it.position }
                assertEquals(2, sets.size)
                assertTrue(sets.all { it.plannedReps?.let { range -> range.min == 6 && range.max == 10 && range.perSide } == true })
                val expected = chosen?.let { 8 }
                assertEquals(expected, sets.first().suggestedReps)
                assertEquals(expected?.toString().orEmpty(), sets.first().rawReps)
                assertNull(sets.last().suggestedReps)
                repo.discardActiveWorkout(workout)
            }
        }
    }

    @Test fun durationMovementStartsWithItsPreparedMinutesAndNoRecordedWork() = runBlocking {
        withProgramRepository { repo, catalog ->
            val program = catalog.programs.single()
            val exercise = Exercise(name = "Crosstrainer", basis = "duration")
            val slot = personalProgramSlot(exercise, 1, ProgramReps(1, 1, false)).copy(preparedDurationMinutes = 3)
            val day = program.sessions.single().withExercises(listOf(slot))
            repo.saveProgramDays(catalog, program.id, listOf(day), emptyList(), listOf(exercise))
            val saved = repo.snapshot().programDayOverrides.single()
            val choices = mapOf(slot.exerciseId to exercise.id)
            repo.enrollProgram(catalog.schemaVersion, program.copy(sessions = listOf(saved.day)), choices, expectedOverride = saved)
            val visit = ProgramVisit(
                requireNotNull(repo.snapshot().programEnrollment),
                saved.day,
                day.mode,
                choices = choices,
                sequence = program.sequence,
                expectedOverride = saved
            )
            val id = repo.startWorkout(StartSource.Program(visit))
            val item = requireNotNull(repo.snapshot().workout(id)).items.single()
            assertEquals(180L, item.row.targetDurationSeconds)
            assertTrue(item.sets.isEmpty())
            assertTrue(!item.hasPerformedWork)
        }
    }

    @Test fun aThirtyMinuteProgramVisitCountsWithoutConsumingTheScheduledDay() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, JournalDatabase::class.java).build()
        try {
            val start = Instant.parse("2026-11-20T12:00:00Z")
            val repo = JournalRepository(db, Clock.fixed(start, ZoneOffset.UTC), testContext())
            val catalog = ProgramCatalog.read(context.assets.open("programs/beginner_fi_v1.json").bufferedReader().use { it.readText() })
            val program = catalog.programs.first()
            val day = program.sessions.first()
            val choices = day.exercises.associate { it.exerciseId to null }
            repo.enrollProgram(catalog.schemaVersion, program, choices)
            val enrollment = requireNotNull(repo.snapshot().programEnrollment)
            val visit = ProgramVisit(enrollment, day, ProgramVisitMode.STANDARD, choices = choices, sequence = program.sequence)
            val id = repo.startWorkout(StartSource.Program(visit))
            assertEquals(7, repo.snapshot().active?.items?.size)
            assertTrue(repo.finishLiveWorkout(id, start.plusSeconds(1800)))
            val snapshot = repo.snapshot()
            val saved = snapshot.history.single()
            assertEquals(1800L, saved.row.durationSeconds)
            assertTrue(saved.qualifiesForAttendance)
            assertEquals(0, saved.performedCount)
            assertTrue(saved.items.all { it.completedSets.isEmpty() })
            assertTrue(snapshot.checkIns.isEmpty())
            assertEquals(enrollment, snapshot.programEnrollment)
        } finally {
            db.close()
        }
    }

    @Test fun personalDaysUseLocalIdentityAndRejectStaleChangesWithoutTouchingTheWorkout() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, JournalDatabase::class.java).build()
        try {
            val repo = JournalRepository(db, Clock.systemUTC(), testContext())
            val packaged = ProgramCatalog.read(context.assets.open("programs/beginner_fi_v1.json").bufferedReader().use { it.readText() })
            val program = packaged.archivedPrograms.first { it.sessions.size >= 2 }
            val catalog = packaged.copy(programs = listOf(program))
            val first = program.sessions.first { it.id == program.sequence.first() }
            val second = program.sessions.first { it.id != first.id }
            val copied = catalog.programs.flatMap { it.sessions }.flatMap { it.exercises }.first { it.alternatives.isNotEmpty() }
            val local = Exercise(name = copied.name)
            val personal = personalProgramSlot(local, 3, ProgramReps(9, 13, true))
            val edited = first.withExercises(listOf(personal, copied))
            val other = second.withExercises(second.exercises.takeLast(1))
            assertEquals(listOf(other.exercises.single().exerciseId), other.miniExerciseIds)
            assertTrue(personal.exerciseId in edited.miniExerciseIds)
            assertEquals(program, catalog.personalProgram(program.id, emptyList()))
            repo.saveProgramDays(catalog, program.id, listOf(edited), emptyList(), listOf(local))
            val initial = repo.snapshot().programDayOverrides
            val effective = requireNotNull(catalog.personalProgram(program.id, initial))
            assertEquals(second, effective.sessions.first { it.id == second.id })
            val choices = edited.exercises.associate { it.exerciseId to it.localExerciseId }
            assertThrows(com.emmah.inshape.ui.UiException::class.java) {
                runBlocking { repo.enrollProgram(catalog.schemaVersion, program, emptyMap()) }
            }
            repo.enrollProgram(catalog.schemaVersion, effective, choices, expectedOverride = initial.single())
            val enrollment = requireNotNull(repo.snapshot().programEnrollment)
            val oldVisit = ProgramVisit(
                enrollment,
                edited,
                ProgramVisitMode.STANDARD,
                choices = choices,
                sequence = program.sequence,
                expectedOverride = initial.single()
            )
            val revised = edited.withExercises(listOf(copied, personal))
            repo.saveProgramDays(catalog, program.id, listOf(revised, other), initial, emptyList())
            val revisedRows = repo.snapshot().programDayOverrides
            assertEquals(2, revisedRows.size)
            assertEquals(enrollment, repo.snapshot().programEnrollment)
            assertThrows(com.emmah.inshape.ui.UiException::class.java) {
                runBlocking { repo.startWorkout(StartSource.Program(oldVisit)) }
            }
            val stray = Exercise(name = "Peruttu")
            val stale = edited.withExercises(listOf(personalProgramSlot(stray, 1, ProgramReps(1, 1, false))))
            assertThrows(com.emmah.inshape.ui.UiException::class.java) {
                runBlocking { repo.saveProgramDays(catalog, program.id, listOf(stale), initial, listOf(stray)) }
            }
            assertTrue(repo.snapshot().exercises.none { it.id == stray.id })
            val visit = oldVisit.copy(day = revised, expectedOverride = revisedRows.single { it.dayId == first.id })
            val workoutId = repo.startWorkout(StartSource.Program(visit))
            val workout = requireNotNull(repo.snapshot().workout(workoutId))
            assertEquals(listOf(copied, personal), workout.items.map { it.row.plan?.sourceSlot })
            assertEquals(local.id, workout.items.last().row.exerciseId)
            assertEquals(3, workout.items.last().sets.size)
            assertEquals(9..13, workout.items.last().sets.first().plannedReps!!.let { it.min..it.max })
            repo.saveProgramDays(catalog, program.id, listOf(first), revisedRows, emptyList())
            assertEquals(workout, repo.snapshot().workout(workoutId))
            assertEquals(other.id, repo.snapshot().programDayOverrides.single().dayId)
        } finally {
            db.close()
        }
    }

    @Test fun savedSetsBecomeEditableDefaultsForProgramAndFreeWorkouts() = runBlocking {
        withProgramRepository { repo, catalog ->
            val program = catalog.programs.single()
            val day = program.sessions.single()
            val exercise = Exercise(name = day.exercises.first().name)
            repo.saveExercise(exercise)
            val free = repo.startWorkout(StartSource.Empty)
            val item = repo.addExercise(free, exercise.id)
            val values = listOf("20" to "10", "20" to "10", "25" to "8")
            for ((load, reps) in values) {
                val set = repo.addSet(item)
                repo.saveSetDraft(set, load, reps)
                repo.setSetCompleted(set, true)
            }
            repo.finishWorkout(free, WorkoutTiming(clearTimes = true))

            val selection = day.exercises.associate { slot ->
                slot.exerciseId to exercise.id.takeIf { slot == day.exercises.first() }
            }
            repo.enrollProgram(catalog.schemaVersion, program, selection)
            val state = repo.snapshot()
            val choices = state.programLinks.associate { it.catalogExerciseId to it.exerciseId }
            val visit = ProgramVisit(requireNotNull(state.programEnrollment), day, day.mode, choices = choices, sequence = program.sequence)
            val workout = repo.startWorkout(StartSource.Program(visit))
            val sets = requireNotNull(repo.snapshot().active).items.first().sets
            assertEquals(values, sets.map { it.rawLoad to it.rawReps })
            assertTrue(sets.all { it.completedAt == null && it.load == null && it.reps == null })
            repo.saveSetDraft(sets.last().id, "27.5", "9")
            repo.setSetCompleted(sets.last().id, true)
            repo.finishWorkout(workout, WorkoutTiming(clearTimes = true))

            val next = repo.startWorkout(StartSource.Empty)
            repo.addExercise(next, exercise.id)
            val nextItem = requireNotNull(repo.snapshot().active).items.single()
            assertEquals(values.take(2) + ("27.5" to "9"), nextItem.sets.map { it.rawLoad to it.rawReps })
            assertTrue(nextItem.completedSets.isEmpty())
            val otherMachine = Exercise(name = exercise.name)
            repo.saveExercise(otherMachine)
            val otherItem = repo.addExercise(next, otherMachine.id)
            assertTrue(requireNotNull(repo.snapshot().active).items.single { it.row.id == otherItem }.sets.isEmpty())
            assertEquals(values, requireNotNull(repo.snapshot().workout(free)).items.single().sets.map { it.rawLoad to it.rawReps })
        }
    }

    @Test fun performedMiniAdvancesOnceAndAFreeVisitDoesNotConsumeADay() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, JournalDatabase::class.java).build()
        try {
            val repo = JournalRepository(db, Clock.fixed(Instant.parse("2026-11-20T12:00:00Z"), ZoneOffset.UTC), testContext())
            val catalog = ProgramCatalog.read(context.assets.open("programs/beginner_fi_v1.json").bufferedReader().use { it.readText() })
            val program = catalog.archivedPrograms.last()
            val first = program.sessions.first()
            repo.enrollProgram(catalog.schemaVersion, program, first.exercises.associate { it.exerciseId to null })
            val enrollment = requireNotNull(repo.snapshot().programEnrollment)
            val mini = first.exercises.filter { it.exerciseId in first.miniExerciseIds }
            val links = repo.snapshot().programLinks.associate { it.catalogExerciseId to it.exerciseId }
            val visit = ProgramVisit(
                enrollment,
                first,
                ProgramVisitMode.SHORT,
                1,
                mini.associate { it.exerciseId to links[it.exerciseId] },
                program.sequence
            )
            val id = repo.startWorkout(StartSource.Program(visit))
            assertEquals(id, repo.startWorkout(StartSource.Empty))
            val workout = requireNotNull(repo.snapshot().workout(id))
            assertEquals(4, workout.items.size)
            assertEquals(mini.map { it.exerciseId }, workout.items.map { it.row.plan?.catalogExerciseId })
            assertNull(workout.items.first().sets.single().reps)
            val set = workout.items.first().sets.single()
            assertEquals(10..12, set.plannedReps!!.let { it.min..it.max })
            repo.saveSetDraft(set.id, "40", "12")
            repo.setSetCompleted(set.id, true)
            val timing = WorkoutTiming(end = "2026-11-20T12:01:00Z")
            repo.finishWorkout(id, timing)
            repo.finishWorkout(id, timing)
            assertEquals(1, repo.snapshot().programEnrollment?.nextDayIndex)
            val free = repo.startWorkout(StartSource.Empty)
            assertNull(repo.snapshot().workout(free)?.row?.program)
            repo.finishWorkout(free, timing, "Short visit", expectedNote = "")
            assertEquals(1, repo.snapshot().programEnrollment?.nextDayIndex)
            assertTrue(repo.snapshot().history.single { it.row.id == id }.hasPerformedWork)
        } finally {
            db.close()
        }
    }
}
