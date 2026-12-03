package com.emmah.inshape.data

import android.content.Context
import androidx.room.withTransaction
import com.emmah.inshape.R
import com.emmah.inshape.feature.program.ProgramCatalog
import com.emmah.inshape.feature.program.ProgramDay
import com.emmah.inshape.feature.program.ProgramSlot
import com.emmah.inshape.feature.program.ProgramVisit
import com.emmah.inshape.feature.program.ProgramVisitMode
import com.emmah.inshape.feature.program.localExerciseId
import com.emmah.inshape.health.HealthSharing
import com.emmah.inshape.ui.UiException
import com.emmah.inshape.ui.requireUi
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val LEGACY_CHEST_PRESS_NAME = "Rintapunnerrus laitteessa"
private const val CHEST_PRESS_NAME = "Rintaprässi"
private const val CHEST_PRESS_CATALOG_ID = "machine_chest_press"

// One transaction coordinator owns the journal aggregate and its related writes.
@Suppress("LargeClass", "TooManyFunctions")
class JournalRepository(val db: JournalDatabase, val clock: Clock, private val context: Context) {
    internal val healthSharingLock = Mutex()
    private val dao = db.journal()
    private fun now() = clock.instant().toString()
    suspend fun snapshot(): JournalSnapshot = db.withTransaction {
        val today = LocalDate.now(clock).toString()
        val workouts = dao.workouts().map {
            if (it.state == "ACTIVE" &&
                it.journalDate != today
            ) {
                it.copy(timingNeedsReview = true)
            } else {
                it
            }
        }
        JournalSnapshot(
            dao.exercises(),
            dao.photos(),
            dao.routines(),
            dao.routineItems(),
            workouts,
            dao.items(),
            dao.sets(),
            dao.checkIns(),
            dao.observations(),
            dao.preferences() ?: Preferences(), dao.drafts(), dao.healthStates(), dao.outbox(),
            dao.programEnrollment(), dao.programLinks(), dao.programDayOverrides()
        )
    }
    val changes: Flow<JournalSnapshot> = db.invalidationTracker.createFlow(
        "Exercise",
        "PhotoAsset",
        "Routine",
        "RoutineItem",
        "WorkoutEntity",
        "SessionItem",
        "SessionSet",
        "CheckIn",
        "BodyObservation",
        "Preferences",
        "EditorDraft",
        "HealthShareState",
        "HealthOutbox",
        "ProgramEnrollment",
        "ProgramExerciseLink",
        "ProgramDayOverride"
    ).map {
        snapshot()
    }
    fun observeWorkout(id: String): Flow<Workout?> = changes.map { it.workout(id) }
    fun observeActiveWorkout(): Flow<Workout?> = changes.map { it.active }
    fun observeWorkouts(range: DateRange): Flow<List<Workout>> = changes.map { it.historyIn(range) }
    fun observeExercises(query: ExerciseQuery): Flow<List<Exercise>> = changes.map { s ->
        s.exercises.filter {
            !it.archived &&
                (
                    query.text.isBlank() ||
                        listOf(it.name, it.nickname, it.equipmentName).any { name ->
                            name.contains(query.text, true)
                        }
                    ) &&
                (query.category == null || it.category == query.category) &&
                (query.location == null || it.location == query.location) &&
                (!query.favoritesOnly || it.favorite)
        }
    }
    suspend fun saveExercise(exercise: Exercise, draftId: String = "exercise:${exercise.id}", preserveFavorite: Boolean = false): String =
        db.withTransaction {
            requireUi(exercise.name.isNotBlank(), R.string.exercise_name_required)
            requireUi(
                exercise.alternatives.distinct().size == exercise.alternatives.size &&
                    exercise.id !in exercise.alternatives,
                R.string.distinct_alternatives
            )
            val exercises = dao.exercises()
            val ids = exercises.map { it.id }.toSet()
            requireUi(exercise.alternatives.all { it in ids }, R.string.alternative_missing)
            requireUi(exercise.links.all { validExerciseLink(it.url) }, R.string.invalid_web_address)
            val existingFavorite = if (preserveFavorite) exercises.find { it.id == exercise.id }?.favorite else null
            dao.put(exercise.copy(favorite = existingFavorite ?: exercise.favorite))
            dao.deleteDraft(draftId)
            exercise.id
        }
    internal suspend fun ensureLibraryDefaults(catalog: ProgramCatalog) = db.withTransaction {
        updatePersonalWorkoutTitles(catalog)
        mergeLegacyChestPress()
        val saved = dao.exercises()
        for (exercise in gymExercises) {
            if (saved.none { it.id == exercise.id || it.name.trim().equals(exercise.name, ignoreCase = true) }) {
                dao.put(exercise)
            }
        }
    }

    private suspend fun mergeLegacyChestPress() {
        val exercises = dao.exercises()
        val old = exercises.filter { !it.archived && it.name.equals(LEGACY_CHEST_PRESS_NAME, ignoreCase = true) }
        val kept = exercises.firstOrNull { !it.archived && it.name.equals(CHEST_PRESS_NAME, ignoreCase = true) }
            ?: old.singleOrNull()?.copy(name = CHEST_PRESS_NAME)?.also { dao.put(it) }
        val duplicates = old.filter { kept != null && it.id != kept.id && it.equipmentId == kept.equipmentId && it.basis == kept.basis }
        val removedIds = duplicates.map { it.id }.toSet()
        if (kept != null && duplicates.isNotEmpty()) {
            mergeChestPressRecords(kept, duplicates, removedIds)
        }
        mergeChestPressProgramDays(kept?.id, removedIds)
    }

    private suspend fun mergeChestPressRecords(kept: Exercise, duplicates: List<Exercise>, removedIds: Set<String>) {
        for (item in dao.items().filter { it.exerciseId in removedIds }) {
            dao.put(item.copy(exerciseId = kept.id, name = kept.name))
        }
        for (item in dao.routineItems().filter { it.exerciseId in removedIds }) dao.put(item.copy(exerciseId = kept.id))
        for (photo in dao.photos().filter { it.exerciseId in removedIds }) dao.put(photo.copy(exerciseId = kept.id))
        if (!kept.favorite && duplicates.any { it.favorite }) dao.put(kept.copy(favorite = true))
        for (link in dao.programLinks().filter { it.exerciseId in removedIds }) dao.put(link.copy(exerciseId = kept.id))
        for (duplicate in duplicates) {
            dao.deleteExerciseLinks(duplicate.id)
            dao.put(duplicate.copy(archived = true))
        }
        for (exercise in dao.exercises().filter { it.alternatives.any(removedIds::contains) }) {
            val updated = exercise.alternatives.map { if (it in removedIds) kept.id else it }
            dao.put(exercise.copy(alternatives = updated.distinct().filter { it != exercise.id }))
        }
    }

    private suspend fun mergeChestPressProgramDays(keptId: String?, removedIds: Set<String>) {
        val keptSlotKey = keptId?.let { "local_$it" }
        val linkedPress = dao.programLinks().singleOrNull { it.catalogExerciseId == CHEST_PRESS_CATALOG_ID }
        for (record in dao.programDayOverrides()) {
            val slots = record.day.exercises.map { slot ->
                updateChestPressSlot(slot, keptId, keptSlotKey, removedIds)
            }
            val localPress = slots.firstOrNull { it.exerciseId == keptSlotKey }
            val catalogPress = slots.firstOrNull { it.exerciseId == CHEST_PRESS_CATALOG_ID }
            val duplicate = catalogPress?.takeIf {
                localPress != null && (it.preferredExerciseId ?: linkedPress?.exerciseId) == keptId
            }
            val merged = slots.filterNot { it == duplicate }.distinctBy { it.exerciseId }
            if (merged != record.day.exercises) {
                val keys = record.day.exercises.zip(slots).associate { (before, after) ->
                    before.exerciseId to if (after == duplicate) requireNotNull(localPress).exerciseId else after.exerciseId
                }
                val mini = record.day.miniExerciseIds.map { keys.getValue(it) }.distinct()
                dao.put(record.copy(day = record.day.copy(miniExerciseIds = mini, exercises = merged)))
            }
        }
    }

    private fun updateChestPressSlot(slot: ProgramSlot, keptId: String?, keptSlotKey: String?, removedIds: Set<String>): ProgramSlot =
        slot.copy(
            exerciseId = keptSlotKey?.takeIf { slot.localExerciseId in removedIds } ?: slot.exerciseId,
            name = if (slot.name.equals(LEGACY_CHEST_PRESS_NAME, ignoreCase = true) &&
                (slot.localExerciseId ?: slot.preferredExerciseId)?.let { it == keptId || it in removedIds } != false
            ) {
                CHEST_PRESS_NAME
            } else {
                slot.name
            },
            preferredExerciseId = if (slot.preferredExerciseId in removedIds) keptId else slot.preferredExerciseId,
            alternatives = slot.alternatives.map { alt ->
                if (alt.exerciseId == CHEST_PRESS_CATALOG_ID && alt.name == LEGACY_CHEST_PRESS_NAME) {
                    alt.copy(name = CHEST_PRESS_NAME, label = alt.label.replace(LEGACY_CHEST_PRESS_NAME, CHEST_PRESS_NAME))
                } else {
                    alt
                }
            }
        )

    private suspend fun updatePersonalWorkoutTitles(catalog: ProgramCatalog) {
        val programId = "rauhallinen-aloitus"
        val dayId = "A"
        val currentName = catalog.program(programId)?.sessions?.find { it.id == dayId }?.name ?: return
        val oldName = "Koko vartalo laitteilla"
        if (currentName == oldName) return
        for (workout in dao.workoutsWithTitle(oldName)) {
            val source = workout.program ?: continue
            if (source.programId == programId && source.day == dayId && source.catalogVersion == catalog.schemaVersion) {
                dao.put(workout.copy(title = currentName))
            }
        }
        for (record in dao.programDayOverrides()) {
            val matchesProgramDay = record.programId == programId && record.dayId == dayId && record.catalogVersion == catalog.schemaVersion
            if (matchesProgramDay && record.day.name == oldName) {
                dao.put(record.copy(day = record.day.copy(name = currentName)))
            }
        }
    }

    suspend fun setExerciseFavorite(id: String, favorite: Boolean) = db.withTransaction {
        val exercise = dao.exercises().first { it.id == id }
        dao.put(exercise.copy(favorite = favorite))
    }
    suspend fun archiveExercise(id: String) = db.withTransaction {
        dao.put(
            dao.exercises().first {
                it.id ==
                    id
            }.copy(archived = true)
        )
    }
    suspend fun saveRoutine(routine: Routine, items: List<RoutineItem>, draftId: String = "routine:${routine.id}"): String =
        db.withTransaction {
            requireUi(routine.title.isNotBlank(), R.string.routine_name_required)
            requireUi(routine.durationMinutes == null || routine.durationMinutes > 0, R.string.positive_duration)
            validateRoutineGroups(items)
            items.forEach { item ->
                requireUi(item.durationSeconds == null || item.durationSeconds > 0, R.string.positive_duration)
                item.sets.forEach { set ->
                    requireUi(set.reps == null || set.plannedReps == null, R.string.exact_reps_or_range)
                    if (set.load != null ||
                        set.reps != null
                    ) {
                        validatedSetValues(set.load ?: "", set.reps?.toString() ?: "")
                    }
                }
            }
            dao.put(
                routine.copy(
                    revision =
                        (dao.routines().find { it.id == routine.id }?.revision ?: 0) + 1
                )
            )
            dao.clearRoutineItems(routine.id)
            items.forEachIndexed { index, item ->
                dao.put(item.copy(routineId = routine.id, position = index))
            }
            dao.deleteDraft(draftId)
            routine.id
        }
    suspend fun duplicateRoutine(id: String): String = db.withTransaction {
        val routine = dao.routines().first { it.id == id }
        val copy = routine.copy(id = newId(), title = context.getString(R.string.routine_copy, routine.title), revision = 1)
        saveRoutine(
            copy,
            dao.routineItems().filter {
                it.routineId == id
            }.map { it.copy(id = newId(), routineId = copy.id) }
        )
    }
    suspend fun removeRoutine(id: String) = dao.deleteRoutine(id)

    suspend fun saveProgramDays(
        catalog: ProgramCatalog,
        programId: String,
        edited: List<ProgramDay>,
        expected: List<ProgramDayOverride>,
        created: List<Exercise>
    ) = db.withTransaction {
        val base = requireNotNull(catalog.program(programId))
        val current = dao.programDayOverrides()
        val exercises = dao.exercises().associateBy { it.id }
        val used = edited.flatMap { day -> day.exercises.mapNotNull { it.localExerciseId } }.toSet()
        val added = created.filter { it.id in used }
        require(added.distinctBy { it.id }.size == added.size && edited.distinctBy { it.id }.size == edited.size)
        added.forEach { exercise ->
            require(exercise.id !in exercises && !exercise.archived && exercise.name.isNotBlank())
            saveExercise(exercise)
        }
        edited.forEach { day ->
            val original = base.sessions.single { it.id == day.id }
            val prior = expected.singleOrNull {
                it.catalogVersion == catalog.schemaVersion && it.programId == programId && it.dayId == day.id
            }
            verifyProgramDay(current, catalog.schemaVersion, programId, day.id, prior)
            val record = ProgramDayOverride(catalog.schemaVersion, programId, day.id, day)
            record.validate(exercises.keys + added.map { it.id })
            val previousLocalIds = prior?.day?.exercises.orEmpty().mapNotNull { it.localExerciseId }
            val newlySelected = day.exercises.mapNotNull { it.localExerciseId } - previousLocalIds.toSet()
            requireUi(newlySelected.none { exercises[it]?.archived == true }, R.string.exercise_changed_choices)
            if (day == original) dao.deleteProgramDayOverride(catalog.schemaVersion, programId, day.id) else dao.put(record)
        }
    }

    private fun verifyProgramDay(
        overrides: List<ProgramDayOverride>,
        version: Int,
        programId: String,
        dayId: String,
        expected: ProgramDayOverride?
    ) {
        val stored = overrides.singleOrNull { it.catalogVersion == version && it.programId == programId && it.dayId == dayId }
        requireUi(stored == expected, R.string.program_day_changed)
    }

    suspend fun enrollProgram(
        catalogVersion: Int,
        program: com.emmah.inshape.feature.program.TrainingProgram,
        choices: Map<String, String?>,
        expectedEnrollment: ProgramEnrollment? = null,
        expectedOverride: ProgramDayOverride? = null
    ) = db.withTransaction {
        requireUi(dao.programEnrollment() == expectedEnrollment, R.string.program_changed_equipment)
        val day = program.sessions.first { it.id == program.sequence.first() }
        verifyProgramDay(dao.programDayOverrides(), catalogVersion, program.id, day.id, expectedOverride)
        requireUi(expectedOverride == null || expectedOverride.day == day, R.string.program_day_changed)
        resolveProgramChoices(day.exercises, choices)
        dao.put(ProgramEnrollment(programId = program.id, catalogVersion = catalogVersion, baselineDate = LocalDate.now(clock).toString()))
    }

    suspend fun saveProgramPreparation(catalog: ProgramCatalog, visit: ProgramVisit) = db.withTransaction {
        val current = dao.programEnrollment()
        requireUi(current?.copy(phaseWeek = visit.enrollment.phaseWeek) == visit.enrollment, R.string.program_day_changed)
        requireUi(visit.slots.all { it.exerciseId in visit.choices }, R.string.choose_equipment_each)
        val selected = visit.day.exercises.filter { it.exerciseId in visit.choices }
        val resolved = resolveProgramChoices(selected, visit.choices)
        val prepared = visit.day.copy(
            mode = visit.mode,
            shortSets = visit.shortSets,
            exercises = visit.day.exercises.map { slot ->
                if (slot.exerciseId in resolved) slot.copy(preferredExerciseId = resolved.getValue(slot.exerciseId)) else slot
            }
        )
        saveProgramDays(catalog, visit.enrollment.programId, listOf(prepared), listOfNotNull(visit.expectedOverride), emptyList())
    }

    suspend fun setProgramWeek(id: String, week: Int, durationWeeks: Int = 8) = db.withTransaction {
        val enrollment = dao.programEnrollment()
        requireUi(enrollment?.id == id && week in 1..durationWeeks, R.string.program_changed)
        dao.put(enrollment.copy(phaseWeek = week))
    }

    private suspend fun resolveProgramChoices(
        slots: List<com.emmah.inshape.feature.program.ProgramSlot>,
        choices: Map<String, String?>
    ): Map<String, String> {
        requireUi(choices.keys == slots.map { it.exerciseId }.toSet(), R.string.choose_equipment_each)
        val existing = dao.exercises().associateBy { it.id }
        return slots.associate { slot ->
            val selected = choices.getValue(slot.exerciseId)
            requireUi(slot.localExerciseId == null || selected == slot.localExerciseId, R.string.exercise_changed_choices)
            val exercise = if (selected == null) {
                com.emmah.inshape.feature.program.newProgramExercise(slot).also { dao.put(it) }
            } else {
                existing[selected]?.takeUnless { it.archived } ?: throw UiException(R.string.exercise_changed_choices)
            }
            if (slot.localExerciseId == null) dao.put(ProgramExerciseLink(slot.exerciseId, exercise.id))
            slot.exerciseId to exercise.id
        }
    }

    suspend fun startWorkout(source: StartSource): String = db.withTransaction {
        val data = snapshot()
        data.active?.let {
            if (it.row.journalDate !=
                LocalDate.now(clock).toString()
            ) {
                dao.put(it.row.copy(timingNeedsReview = true))
            }
            return@withTransaction it.row.id
        }
        val routine = (source as? StartSource.Routine)?.let { selected ->
            data.routines.first {
                it.id ==
                    selected.id
            }
        }
        val repeated = (source as? StartSource.Repeat)?.let { selected ->
            data.workout(selected.id)
                ?: throw UiException(R.string.workout_missing)
        }
        requireUi(repeated == null || repeated.row.state == "COMPLETED", R.string.repeat_saved_only)
        val visit = (source as? StartSource.Program)?.visit
        val program = visit?.let {
            verifyProgramDay(
                data.programDayOverrides,
                it.enrollment.catalogVersion,
                it.enrollment.programId,
                it.day.id,
                it.expectedOverride
            )
            requireUi(it.expectedOverride == null || it.expectedOverride.day == it.day, R.string.program_day_changed)
            requireUi(
                data.programEnrollment == it.enrollment && it.day.id == it.sequence.getOrNull(it.enrollment.nextDayIndex),
                R.string.program_day_changed
            )
            ProgramWorkoutSource(
                it.enrollment.id,
                it.enrollment.programId,
                it.enrollment.catalogVersion,
                it.day.id,
                it.enrollment.nextDayIndex,
                it.sequence.size,
                it.mode.name
            )
        }
        val time = ZonedDateTime.now(clock)
        val timestamp = time.toInstant().toString()
        val row = WorkoutEntity(
            title = visit?.day?.name ?: routine?.title ?: repeated?.row?.title ?: context.getString(R.string.workout),
            sourceRoutineId = routine?.id,
            sourceWorkoutId = repeated?.row?.id,
            journalDate = time.toLocalDate().toString(),
            start = timestamp,
            zoneId = time.zone.id,
            startOffset = time.offset.id,
            createdAt = timestamp,
            modifiedAt = timestamp,
            program = program
        )
        dao.insertWorkout(row)
        if (routine != null) addRoutineItems(row.id, data.routineItems.filter { it.routineId == routine.id }, data.history)
        if (visit != null) addProgramItems(row.id, visit, data.history)
        copyWorkoutItems(repeated, row)
        val latest = dao.workouts().first { it.id == row.id }
        dao.put(latest.copy(currentItemId = dao.items().firstOrNull { it.workoutId == row.id }?.id))
        row.id
    }

    private suspend fun addRoutineItems(workoutId: String, plans: List<RoutineItem>, history: List<Workout>) {
        plans.sortedBy { it.position }.forEach { plan ->
            val itemId = addExercise(workoutId, plan.exerciseId, allowArchived = true)
            val item = dao.items().first { it.id == itemId }
            dao.put(
                item.copy(
                    note = plan.note,
                    targetDurationSeconds = plan.durationSeconds,
                    mode = plan.mode,
                    plan = plan.plan
                )
            )
            val recorded = if (plan.mode == "SETS") previousPerformance(history, item)?.savedTargets.orEmpty() else emptyList()
            if (plan.sets.isEmpty()) addRecordedSets(itemId, recorded)
            plan.sets.forEachIndexed { index, target ->
                val last = recorded.getOrNull(index)
                val load = target.load ?: last?.load
                val reps = target.reps ?: last?.reps
                dao.put(
                    SessionSet(
                        itemId = itemId,
                        position = index,
                        suggestedLoad = load,
                        suggestedReps = reps,
                        plannedReps = target.plannedReps,
                        rawLoad = load.orEmpty(),
                        rawReps = reps?.toString().orEmpty()
                    )
                )
            }
        }
    }

    private suspend fun addProgramItems(workoutId: String, visit: ProgramVisit, history: List<Workout>) {
        val slots = visit.slots
        val links = resolveProgramChoices(slots, visit.choices)
        slots.forEach { slot ->
            val itemId = addExercise(workoutId, links.getValue(slot.exerciseId), allowArchived = false)
            val item = item(itemId)
            dao.put(
                item.copy(
                    note = slot.instruction,
                    targetDurationSeconds = if (item.mode == "DURATION") slot.preparedDurationMinutes?.times(60L) else null,
                    plan = ExercisePlan(
                        restSeconds = slot.restSeconds,
                        catalogExerciseId = slot.exerciseId,
                        originalCatalogExerciseId = slot.exerciseId,
                        slotKey = "${visit.day.id}:${slot.exerciseId}",
                        optional = slot.optional,
                        sourceSlot = slot
                    )
                )
            )
            if (item.mode != "DURATION") addProgramSets(item, slot, visit, history)
        }
    }

    private suspend fun addProgramSets(item: SessionItem, slot: ProgramSlot, visit: ProgramVisit, history: List<Workout>) {
        val previous = previousPerformance(history, item)
        val recorded = previous?.savedTargets.orEmpty()
        val oldSlot = previous?.row?.plan?.sourceSlot
        val previousMode = history.firstOrNull { it.row.id == previous?.row?.workoutId }?.row?.program?.mode
        val sameMode = previousMode == null || previousMode == visit.mode.name
        val sameSetCount = oldSlot == null || oldSlot.sets == slot.sets
        val useRecordedCount = sameMode && sameSetCount && recorded.isNotEmpty()
        val count = if (useRecordedCount && visit.mode == ProgramVisitMode.STANDARD) recorded.size else visit.setCount(slot.sets)
        repeat(count) { index ->
            val last = recorded.getOrNull(index)
            val load = if (slot.preparedLoad != oldSlot?.preparedLoad) slot.preparedLoad else last?.load ?: slot.preparedLoad
            val reps = if (slot.preparedReps != oldSlot?.preparedReps || (oldSlot != null && slot.target != oldSlot.target)) {
                slot.preparedReps
            } else {
                last?.reps ?: slot.preparedReps
            }
            dao.put(
                SessionSet(
                    itemId = item.id,
                    position = index,
                    suggestedLoad = load,
                    suggestedReps = reps,
                    rawLoad = load.orEmpty(),
                    rawReps = reps?.toString().orEmpty(),
                    plannedReps = PlannedReps(slot.target.min, slot.target.max, slot.target.perSide)
                )
            )
        }
    }

    private suspend fun copyWorkoutItems(repeated: Workout?, row: WorkoutEntity) {
        repeated?.items?.filter { it.row.disposition != "SKIPPED" }?.forEachIndexed { i, old ->
            val item = old.row.copy(
                id = newId(),
                workoutId = row.id,
                position = i,
                disposition = "PLANNED",
                alternativeOf = null,
                quickCompletedAt = null,
                durationSeconds = null,
                discomfort = false
            )
            dao.put(item)
            old.sets.forEachIndexed { index, set ->
                val load = if (set.completedAt != null) set.load else set.suggestedLoad
                val reps = if (set.completedAt != null) set.reps else set.suggestedReps
                dao.put(
                    SessionSet(
                        itemId = item.id,
                        position = index,
                        suggestedLoad = load,
                        suggestedReps = reps,
                        plannedReps = set.plannedReps,
                        rawLoad =
                            load ?: "",
                        rawReps = reps?.toString() ?: ""
                    )
                )
            }
        }
    }

    suspend fun addExercise(workoutId: String, exerciseId: String): String = db.withTransaction {
        val itemId = addExercise(workoutId, exerciseId, allowArchived = false)
        val item = item(itemId)
        if (item.mode == "SETS") {
            val data = snapshot()
            val date = data.workouts.first { it.id == workoutId }.journalDate
            val previous = previousPerformance(data.history.filter { it.row.journalDate <= date }, item)
            addRecordedSets(itemId, previous?.savedTargets.orEmpty())
        }
        itemId
    }

    private fun previousPerformance(history: List<Workout>, item: SessionItem): WorkoutItem? =
        history.asSequence().flatMap { it.items.asReversed() }.firstOrNull {
            it.row.exerciseId == item.exerciseId && it.row.equipmentId == item.equipmentId &&
                it.row.basis == item.basis && it.row.mode == "SETS" && it.sets.any { set -> set.completedAt != null }
        }

    private val WorkoutItem.savedTargets: List<SetTarget>
        get() = sets.mapNotNull { set ->
            val load = set.load ?: set.suggestedLoad?.takeIf { (!set.loadEntered && set.completedAt == null) || set.rawLoad.isNotBlank() }
            val reps = set.reps ?: set.suggestedReps?.takeIf { (!set.repsEntered && set.completedAt == null) || set.rawReps.isNotBlank() }
            if (load == null && reps == null && set.plannedReps == null) null else SetTarget(load, reps)
        }

    private suspend fun addRecordedSets(itemId: String, sets: List<SetTarget>) {
        sets.forEachIndexed { index, set ->
            dao.put(
                SessionSet(
                    itemId = itemId,
                    position = index,
                    suggestedLoad = set.load,
                    suggestedReps = set.reps,
                    rawLoad = set.load.orEmpty(),
                    rawReps = set.reps?.toString().orEmpty()
                )
            )
        }
    }

    private suspend fun addExercise(workoutId: String, exerciseId: String, allowArchived: Boolean): String {
        val exercise = dao.exercises().first { it.id == exerciseId }
        requireUi(allowArchived || !exercise.archived, R.string.archived_exercise)
        val workout = dao.workouts().first { it.id == workoutId }
        val position = (dao.items().filter { it.workoutId == workoutId }.maxOfOrNull { it.position } ?: -1) + 1
        val item = exercise.sessionItem(workoutId, position)
        dao.put(item)
        dao.put(workout.copy(currentItemId = workout.currentItemId ?: item.id))
        changed(workoutId)
        return item.id
    }
    suspend fun addSet(itemId: String): String = db.withTransaction {
        val sets = dao.sets().filter { it.itemId == itemId }
        val previous = sets.maxByOrNull { it.position }
        val row = SessionSet(
            itemId = itemId,
            position = (previous?.position ?: -1) + 1,
            suggestedLoad =
                previous?.load ?: previous?.suggestedLoad,
            suggestedReps = previous?.reps ?: previous?.suggestedReps,
            rawLoad =
                previous?.rawLoad ?: "",
            rawReps = previous?.rawReps ?: ""
        )
        dao.put(row)
        changed(item(itemId).workoutId)
        row.id
    }
    suspend fun saveSetDraft(setId: String, load: String? = null, reps: String? = null) = db.withTransaction {
        val row = set(setId)
        requireUi(row.completedAt == null, R.string.edit_completed_set)
        dao.put(
            row.copy(
                rawLoad = load ?: row.rawLoad,
                rawReps = reps ?: row.rawReps,
                loadEntered = load != null || row.loadEntered,
                repsEntered = reps != null || row.repsEntered
            )
        )
        changed(item(row.itemId).workoutId)
    }
    suspend fun setSetCompleted(setId: String, completed: Boolean) = db.withTransaction {
        val row = set(setId)
        if (completed && row.completedAt != null) return@withTransaction
        val values = if (completed) validatedSetValues(row.rawLoad, row.rawReps) else null to null
        dao.put(
            row.copy(
                load = values.first,
                reps = values.second,
                completedAt = if (completed) now() else null,
                rir = if (completed) row.rir else null,
                perSide = if (completed) row.perSide ?: row.plannedReps?.perSide?.takeIf { it } else null,
                loadEntered = false,
                repsEntered = false
            )
        )
        val item = item(row.itemId)
        dao.put(
            item.copy(
                disposition = if (item.disposition ==
                    "PLANNED"
                ) {
                    "IN_PROGRESS"
                } else {
                    item.disposition
                }
            )
        )
        changed(item.workoutId)
    }
    suspend fun correctCompletedSet(setId: String, load: String, reps: String, rir: String? = null) = db.withTransaction {
        val row = set(setId)
        requireNotNull(row.completedAt) { "Failed requirement." }
        val values = validatedSetValues(load, reps)
        val effort = if (rir == null) row.rir else parseReportedRir(rir)
        dao.put(
            row.copy(load = values.first, reps = values.second, rawLoad = load, rawReps = reps, rir = effort)
        )
        changed(item(row.itemId).workoutId)
    }
    suspend fun removeSet(id: String) = db.withTransaction {
        val row = set(id)
        dao.deleteSet(id)
        changed(item(row.itemId).workoutId)
    }
    suspend fun useAlternative(
        itemId: String,
        exerciseId: String,
        requireCurrent: Boolean = false,
        inheritSuggestedReps: Boolean = true
    ): String = db.withTransaction {
        val original = item(itemId)
        if (requireCurrent) {
            val workout = snapshot().workout(original.workoutId)!!
            val current = workout.currentItem()
            requireUi(workout.row.activeKey == 1 && current?.row?.id == itemId, R.string.replacement_changed)
        }
        requireUi(original.exerciseId != exerciseId, R.string.choose_different_exercise)
        val next = addExercise(original.workoutId, exerciseId, allowArchived = false)
        dao.put(original.copy(disposition = "SKIPPED"))
        dao.put(
            item(next).copy(
                alternativeOf = itemId,
                plan = original.plan?.copy(catalogExerciseId = null)
            )
        )
        val remaining = dao.sets().filter { it.itemId == itemId && it.completedAt == null }.sortedBy { it.position }
        val workout = dao.workouts().first { it.id == original.workoutId }
        val history = snapshot().history.filter { it.row.journalDate <= workout.journalDate }
        val recorded = previousPerformance(history, item(next))?.savedTargets.orEmpty()
        if (remaining.isEmpty()) addRecordedSets(next, recorded)
        remaining.forEachIndexed { index, target ->
            val last = recorded.getOrNull(index)
            val reps = last?.reps ?: target.suggestedReps.takeIf { inheritSuggestedReps }
            dao.put(
                SessionSet(
                    itemId = next,
                    position = index,
                    suggestedLoad = last?.load,
                    rawLoad = last?.load.orEmpty(),
                    suggestedReps = reps,
                    rawReps = reps?.toString().orEmpty(),
                    plannedReps = target.plannedReps
                )
            )
        }
        val ordered = dao.items().filter {
            it.workoutId == original.workoutId && it.id != next
        }.toMutableList()
        ordered.add(ordered.indexOfFirst { it.id == itemId } + 1, item(next))
        ordered.forEachIndexed { i, row -> dao.put(row.copy(position = i)) }
        dao.put(workout.copy(currentItemId = next))
        changed(original.workoutId)
        next
    }

    internal suspend fun useProgramAlternative(
        itemId: String,
        planned: com.emmah.inshape.feature.program.ProgramSlot,
        selection: com.emmah.inshape.feature.program.ProgramAlternative,
        exerciseId: String?
    ): String = db.withTransaction {
        val original = item(itemId)
        requireUi(
            original.plan?.originalCatalogExerciseId == planned.exerciseId && selection in planned.alternatives,
            R.string.program_exercise_changed
        )
        val chosen = if (exerciseId == null) {
            com.emmah.inshape.feature.program.newAlternativeExercise(selection).also { dao.put(it) }
        } else {
            requireNotNull(dao.exercises().find { it.id == exerciseId && !it.archived })
        }
        val id = useAlternative(itemId, chosen.id, requireCurrent = true, inheritSuggestedReps = selection.target == null)
        dao.put(ProgramExerciseLink(selection.exerciseId, chosen.id))
        dao.put(item(id).copy(plan = original.plan.copy(catalogExerciseId = selection.exerciseId)))
        val copied = dao.sets().filter { it.itemId == id }.sortedBy { it.position }
        val workout = dao.workouts().first { it.id == original.workoutId }
        val override = selection.target
        if (override != null) {
            val prescribed = when (workout.program?.mode) {
                "SHORT" -> copied.size
                "LIGHT" -> ((selection.sets ?: planned.sets) - 1).coerceAtLeast(1)
                else -> selection.sets ?: copied.size
            }
            val remaining = minOf(prescribed, copied.size)
            copied.forEach { dao.deleteSet(it.id) }
            repeat(remaining) { index ->
                dao.put(copied[index].copy(plannedReps = PlannedReps(override.min, override.max, override.perSide)))
            }
        }
        changed(original.workoutId)
        id
    }
    suspend fun markItemDone(itemId: String, durationSeconds: Long?, draftId: String? = null) = db.withTransaction {
        val row = item(itemId)
        if (!row.isPending || dao.workouts().none { it.id == row.workoutId && it.state != "COMPLETED" }) return@withTransaction
        requireUi(durationSeconds == null || durationSeconds > 0, R.string.positive_duration)
        val sets = dao.sets().filter { it.itemId == itemId }.map { confirmEnteredSet(row, it) }
        val hasSets = sets.any { it.completedAt != null }
        dao.put(
            row.copy(
                disposition = "DONE",
                durationSeconds = durationSeconds,
                quickCompletedAt = if (!hasSets) now() else null
            )
        )
        selectNext(row.workoutId)
        changed(row.workoutId)
        draftId?.let { dao.deleteDraft(it) }
    }

    private suspend fun confirmEnteredSet(item: SessionItem, row: SessionSet): SessionSet {
        if (!row.hasEnteredValues) return row
        val load = row.rawLoad.takeIf { row.loadEntered }.orEmpty()
        val reps = row.rawReps.takeIf { row.repsEntered }.orEmpty()
        val (actualLoad, actualReps) = try {
            validatedSetValues(load, reps)
        } catch (error: UiException) {
            throw InvalidWorkoutInput(item.workoutId, item.id, row.id, error.text, cause = error)
        }
        val completed = row.copy(
            load = actualLoad,
            reps = actualReps,
            completedAt = now(),
            perSide = row.perSide ?: row.plannedReps?.perSide?.takeIf { it },
            loadEntered = false,
            repsEntered = false
        )
        dao.put(completed)
        return completed
    }

    suspend fun selectWorkoutItem(workoutId: String, itemId: String) = db.withTransaction {
        val workout = dao.workouts().find { it.id == workoutId }
        val item = dao.items().find { it.id == itemId }
        val editable = workout?.activeKey == 1 || (workout?.state == "DRAFT" && workout.kind == "PAST")
        val pendingItem = item?.workoutId == workoutId && item.isPending
        requireUi(workout != null && editable && pendingItem, R.string.exercise_no_longer_pending)
        if (workout.currentItemId != itemId) {
            dao.put(workout.copy(currentItemId = itemId))
            changed(workoutId)
        }
    }

    suspend fun reopenItem(id: String) = db.withTransaction {
        val row = item(id)
        dao.put(
            row.copy(disposition = "IN_PROGRESS", quickCompletedAt = null, durationSeconds = null)
        )
        val workout = dao.workouts().first { it.id == row.workoutId }
        dao.put(workout.copy(currentItemId = id))
        changed(row.workoutId)
    }
    suspend fun skipItemForNow(id: String) = db.withTransaction {
        val row = item(id)
        val workout = dao.workouts().first { it.id == row.workoutId }
        requireUi(workout.state != "COMPLETED" && row.isPending, R.string.exercise_no_longer_pending)
        val rows = dao.items().filter { it.workoutId == row.workoutId }
        if (rows.any { it.id != id && it.isPending }) {
            (rows.filter { it.id != id } + row.copy(disposition = "INCOMPLETE"))
                .forEachIndexed { index, value -> dao.put(value.copy(position = index)) }
        } else {
            dao.put(row.copy(disposition = "SKIPPED"))
        }
        selectNext(row.workoutId)
        changed(row.workoutId)
    }
    suspend fun moveItem(id: String, offset: Int) = db.withTransaction {
        val row = item(id)
        val rows = dao.items().filter { it.workoutId == row.workoutId }.toMutableList()
        val old = rows.indexOfFirst { it.id == id }
        val target = (old + offset).coerceIn(rows.indices)
        rows.removeAt(old)
        rows.add(target, row)
        rows.forEachIndexed { index, value -> dao.put(value.copy(position = index)) }
        changed(row.workoutId)
    }
    suspend fun removeItem(id: String, confirmPerformed: Boolean = false) = db.withTransaction {
        val row = item(id)
        val performed =
            dao.sets().any { it.itemId == id && it.completedAt != null } ||
                row.hasNonSetResult
        requireUi(!performed || confirmPerformed, R.string.confirm_delete_work)
        deleteSessionItem(id)
        selectNext(row.workoutId)
        changed(row.workoutId)
    }

    private suspend fun deleteSessionItem(id: String) {
        dao.items().filter { it.alternativeOf == id }.forEach { dao.put(it.copy(alternativeOf = null)) }
        dao.deleteItem(id)
    }
    suspend fun saveItemNote(id: String, note: String? = null, discomfort: Boolean? = null) = db.withTransaction {
        val row = item(id)
        dao.put(row.copy(note = note ?: row.note, discomfort = discomfort ?: row.discomfort))
        changed(row.workoutId)
    }
    suspend fun finishWorkout(
        id: String,
        timing: WorkoutTiming,
        note: String? = null,
        expectedNote: String? = null,
        confirmCurrentTiming: Boolean = false
    ) = db.withTransaction {
        val data = snapshot()
        val initial = data.workout(id) ?: throw UiException(R.string.workout_missing)
        if (initial.row.state == "COMPLETED") return@withTransaction
        val savedNote = resolveFinishNote(initial.row.note, note, expectedNote)
        requireUi(!initial.row.timingNeedsReview || timing.acknowledged, R.string.review_resumed_timing)
        val start = if (timing.clearTimes) null else timing.start ?: initial.row.start
        val end = initial.row.endOnFinish(timing)
        validateTiming(start, end, timing.durationSeconds)
        val date = timing.journalDate ?: initial.row.journalDate
        LocalDate.parse(date)
        val duration = completedDuration(timing, start, end, initial.row.timingNeedsReview && !timing.acknowledged)
        val durationDrafts = data.drafts.filter { it.kind == "duration" }.associateBy { it.id }
        val workout = confirmWorkoutEntries(initial, durationDrafts)
        requireUi(workout.hasPerformedWork || savedNote.isNotBlank() || duration != null, R.string.empty_workout_save)
        dao.put(
            workout.row.copy(
                state = "COMPLETED", activeKey = null, start = start, end = end, journalDate = date,
                note = savedNote,
                startOffset = workout.row.offsetAt(start),
                endOffset = workout.row.offsetAt(end),
                durationSeconds = duration,
                durationSource = completedDurationSource(timing.durationSeconds, duration),
                timedVisit = !workout.hasPerformedWork && duration != null,
                timingConfirmed = (timing.acknowledged || confirmCurrentTiming) && start != null && end != null,
                timingNeedsReview = false
            )
        )
        finalizeWorkoutItems(workout, durationDrafts.keys)
        advanceProgram(workout)
        changed(id)
    }

    private suspend fun finalizeWorkoutItems(workout: Workout, durationDraftIds: Set<String>) {
        workout.pendingItems.forEach {
            val disposition = if (it.row.disposition == "INCOMPLETE") "SKIPPED" else "INCOMPLETE"
            dao.put(it.row.copy(disposition = disposition))
        }
        workout.items.forEach {
            val key = "duration:${it.row.id}"
            if (key in durationDraftIds) dao.deleteDraft(key)
        }
    }

    private suspend fun confirmWorkoutEntries(workout: Workout, durationDrafts: Map<String, EditorDraft>): Workout {
        val pending = workout.pendingItems.associate { item ->
            val sets = item.sets.map { confirmEnteredSet(item.row, it) }
            val minutes = durationDrafts["duration:${item.row.id}"]?.payload.orEmpty()
            val row = if (minutes.isBlank()) {
                item.row
            } else {
                val seconds = parseWholeMinutesToSeconds(minutes)
                    ?: throw InvalidWorkoutInput(workout.row.id, item.row.id, null, R.string.positive_whole_minutes)
                item.row.copy(
                    durationSeconds = seconds,
                    quickCompletedAt = if (sets.none { it.completedAt != null }) now() else item.row.quickCompletedAt
                )
            }
            item.row.id to item.copy(row = row, sets = sets)
        }
        return workout.copy(items = workout.items.map { pending[it.row.id] ?: it })
    }

    internal suspend fun finishLiveWorkout(id: String, end: Instant): Boolean = db.withTransaction {
        val data = snapshot()
        val workout = data.workout(id) ?: throw UiException(R.string.workout_missing)
        if (workout.row.state == "COMPLETED") return@withTransaction true
        requireUi(workout.row.activeKey == 1 && workout.row.kind == "LIVE", R.string.workout_missing)
        val start = workout.row.start?.let { runCatching { parseWorkoutInstant(it) }.getOrNull() }
        if (start == null || workout.row.timingNeedsReview || !end.isAfter(start)) return@withTransaction false
        if (data.drafts.any { it.id == "finish:$id" && it.kind == "finish" }) return@withTransaction false
        try {
            finishWorkout(id, WorkoutTiming(end = end.toString()), confirmCurrentTiming = true)
            true
        } catch (error: UiException) {
            if (error.text != R.string.empty_workout_save) throw error
            false
        }
    }

    private suspend fun advanceProgram(workout: Workout) {
        val source = workout.row.program
        val enrollment = dao.programEnrollment()
        if (source == null || enrollment == null) return
        if (enrollment.id == source.enrollmentId && enrollment.nextDayIndex == source.dayIndex && workout.hasPerformedWork) {
            dao.put(enrollment.copy(nextDayIndex = (source.dayIndex + 1) % source.rotationSize))
        }
    }

    private fun WorkoutEntity.endOnFinish(timing: WorkoutTiming): String? = when {
        timing.clearTimes -> null
        timing.end != null -> timing.end
        kind == "LIVE" && !timingNeedsReview -> now()
        else -> null
    }

    private fun WorkoutEntity.offsetAt(time: String?): String? = time?.let {
        Instant.parse(it).atZone(ZoneId.of(zoneId)).offset.id
    }

    private fun resolveFinishNote(current: String, note: String?, expectedNote: String?): String {
        if (note == null) return current
        requireUi(note == current || expectedNote == current, R.string.finish_note_conflict)
        return note
    }

    private fun completedDurationSource(manual: Long?, interval: Long?): String = when {
        manual != null -> "MANUAL"
        interval != null -> "INTERVAL"
        else -> "UNKNOWN"
    }

    private fun completedDuration(timing: WorkoutTiming, start: String?, end: String?, needsReview: Boolean): Long? {
        val canInfer = timing.inferDuration && !needsReview
        return timing.durationSeconds ?: if (canInfer && start != null && end != null) {
            Duration.between(Instant.parse(start), Instant.parse(end)).seconds.takeIf { it > 0 }
        } else {
            null
        }
    }

    suspend fun saveWorkoutNote(id: String, note: String) = db.withTransaction {
        val row = dao.workouts().first {
            it.id ==
                id
        }
        dao.put(row.copy(note = note))
        changed(id)
    }
    suspend fun saveCheckIn(
        checkIn: CheckIn,
        observations: List<BodyObservation>,
        sessionNote: String? = null,
        expectedSessionNote: String? = null
    ) = db.withTransaction {
        require(checkIn.phase in listOf("BEFORE", "AFTER", "NEXT_DAY"))
        require(checkIn.effort == null || checkIn.effort in 0..10)
        requireUi(checkIn.phase == "AFTER" || checkIn.effort == null, R.string.effort_after_workout)
        require(checkIn.energy == null || checkIn.energy in listOf("LOW", "OK", "GOOD"))
        Instant.parse(checkIn.observedAt)
        ZoneId.of(checkIn.zoneId)
        require(observations.map { it.region }.distinct().size == observations.size)
        observations.forEach {
            require(it.pain == null || it.pain in 0..10)
            require(it.stiffness == null || it.stiffness in 0..10)
        }
        val existing = dao.checkIns().find {
            it.workoutId == checkIn.workoutId &&
                it.phase == checkIn.phase
        }
        val saved = checkIn.copy(id = existing?.id ?: checkIn.id)
        dao.put(saved)
        dao.clearObservations(saved.id)
        observations.forEach { dao.put(it.copy(checkInId = saved.id)) }
        if (sessionNote !=
            null
        ) {
            val workout = dao.workouts().first { it.id == saved.workoutId }
            requireUi(workout.note == expectedSessionNote, R.string.edit_note_conflict)
            dao.put(workout.copy(note = sessionNote))
        }
        dao.deleteDraft("checkin:${saved.workoutId}:${saved.phase}")
        changed(saved.workoutId)
    }
    suspend fun saveEditorDraft(draft: EditorDraft) = dao.put(draft)
    suspend fun deleteEditorDraft(id: String) = dao.deleteDraft(id)
    suspend fun updatePreferences(preferences: Preferences) = healthSharingLock.withLock {
        db.withTransaction {
            require(preferences.weeklyGoal == null || preferences.weeklyGoal > 0)
            require(preferences.reminderDays.all { it in 1..7 })
            LocalTime.parse(preferences.reminderTime)
            dao.put(preferences)
            if (!preferences.shareWorkouts) dao.cancelUpserts()
        }
    }
    suspend fun discardActiveWorkout(id: String) = db.withTransaction {
        if (dao.workouts().any { it.id == id && it.activeKey == 1 }) deleteWorkout(id)
    }

    suspend fun deleteWorkout(id: String) = db.withTransaction {
        val state = dao.healthStates().find { it.workoutId == id }
        if (state != null &&
            (state.acknowledgedRevision > 0 || state.status in setOf("PENDING", "SHARE_UNCONFIRMED"))
        ) {
            dao.put(
                HealthOutbox(
                    id,
                    state.clientRecordId,
                    state.clientVersion + 1,
                    "DELETE"
                )
            )
        } else {
            dao.deleteOutbox(id)
        }
        dao.deleteDraft("finish:$id")
        dao.deleteDraft("timing:$id")
        for (phase in listOf("BEFORE", "AFTER", "NEXT_DAY")) {
            dao.deleteDraft("checkin:$id:$phase")
        }
        dao.deleteWorkout(id)
    }
    suspend fun createPastWorkout(date: String, title: String): String = db.withTransaction {
        LocalDate.parse(date)
        require(title.isNotBlank())
        val row =
            WorkoutEntity(
                title = title,
                kind = "PAST",
                state = "DRAFT",
                activeKey = null,
                journalDate = date,
                zoneId = clock.zone.id,
                createdAt = now(),
                modifiedAt = now()
            )
        dao.insertWorkout(row)
        row.id
    }
    internal suspend fun saveRecordedWorkout(id: String, expectedRevision: Long, edit: RecordedWorkoutEdit) = db.withTransaction {
        val data = snapshot()
        val before = data.workout(id) ?: throw UiException(R.string.workout_missing)
        requireUi(before.row.state == "COMPLETED" && before.row.revision == expectedRevision, R.string.timing_changed)
        require(edit.title.isNotBlank())
        val date = LocalDate.parse(edit.date)
        val timing = edit.timing
        val recordedAt = (if (timing == null) before.row.end ?: before.row.start else timing.end ?: timing.start)
            ?: date.atStartOfDay(ZoneId.of(before.row.zoneId)).toInstant().toString()

        val workout = if (edit.added.isEmpty() && edit.removed.isEmpty()) {
            before
        } else {
            updateRecordedExercises(data, before, edit, recordedAt)
            requireNotNull(snapshot().workout(id))
        }
        val items = workout.items.associateBy { it.row.id }
        for ((itemId, changes) in edit.sets.groupBy { it.itemId }) {
            updateRecordedSets(items.getValue(itemId), changes, recordedAt)
        }
        updateRecordedDurations(items, edit.durations, recordedAt)
        if (timing != null) {
            correctWorkout(id, expectedRevision, edit.title, edit.date, edit.note, timing)
        } else {
            dao.put(workout.row.copy(title = edit.title, journalDate = edit.date, note = edit.note))
            changed(id)
        }
    }

    private suspend fun updateRecordedExercises(data: JournalSnapshot, before: Workout, edit: RecordedWorkoutEdit, recordedAt: String) {
        require(edit.removed.all { itemId -> before.items.any { it.row.id == itemId } })
        for (itemId in edit.removed) deleteSessionItem(itemId)
        if (before.row.currentItemId in edit.removed) dao.put(before.row.copy(currentItemId = null))
        val nextPosition = (before.items.maxOfOrNull { it.row.position } ?: -1) + 1
        for ((index, addition) in edit.added.withIndex()) {
            require(data.items.none { it.id == addition.itemId })
            val source = resolveRecordedExercise(addition)
            val item = addition.item(before.row.id, nextPosition + index, source)
            val hasSets = edit.sets.any { it.itemId == item.id && !it.removed && !it.isBlank }
            dao.put(item.copy(quickCompletedAt = recordedAt.takeUnless { hasSets }))
        }
    }

    private suspend fun updateRecordedSets(exercise: WorkoutItem, changes: List<RecordedSetEdit>, recordedAt: String) {
        val itemId = exercise.row.id
        var position = (exercise.sets.maxOfOrNull { it.position } ?: -1) + 1
        for (change in changes) {
            val original = exercise.sets.find { it.id == change.id }
            require(change.added || original != null)
            when {
                change.removed -> original?.let { dao.deleteSet(it.id) }

                change.undone && original != null -> dao.put(
                    original.copy(
                        load = null, reps = null, completedAt = null, rir = null, perSide = null,
                        rawLoad = "", rawReps = "", loadEntered = false, repsEntered = false
                    )
                )

                change.added && change.isBlank -> Unit

                else -> {
                    val values = validatedSetValues(change.load, change.reps)
                    val rir = parseReportedRir(change.rir)
                    val row = original ?: SessionSet(itemId = itemId, position = position++)
                    dao.put(
                        row.copy(
                            rawLoad = change.load, rawReps = change.reps, load = values.first, reps = values.second,
                            completedAt = row.completedAt ?: recordedAt, rir = rir,
                            perSide =
                                row.perSide ?: row.plannedReps?.perSide?.takeIf { it },
                            loadEntered = false, repsEntered = false
                        )
                    )
                }
            }
        }
        updateRecordedDisposition(exercise)
    }

    private fun parseReportedRir(rir: String): Int? = if (rir.isBlank()) {
        null
    } else {
        rir.toIntOrNull()?.takeIf { it in 0..20 } ?: throw UiException(R.string.reported_rir_range)
    }

    private suspend fun updateRecordedDisposition(exercise: WorkoutItem) {
        val loggedSets = dao.sets().any { it.itemId == exercise.row.id && it.completedAt != null }
        val row = exercise.row
        if (loggedSets && row.disposition != "DONE") dao.put(row.copy(disposition = "DONE"))
        if (!loggedSets && exercise.completedSets.isNotEmpty() && !row.hasNonSetResult) {
            dao.put(row.copy(disposition = "INCOMPLETE"))
        }
    }

    private suspend fun updateRecordedDurations(items: Map<String, WorkoutItem>, durations: Map<String, String>, recordedAt: String) {
        for ((itemId, minutes) in durations) {
            val row = item(items.getValue(itemId).row.id)
            val seconds = if (minutes.isBlank()) {
                null
            } else {
                parseWholeMinutesToSeconds(minutes)
                    ?: throw UiException(R.string.positive_whole_minutes)
            }
            dao.put(
                row.copy(
                    durationSeconds = seconds,
                    disposition = if (seconds == null) row.disposition else "DONE",
                    quickCompletedAt = row.quickCompletedAt ?: recordedAt.takeIf { seconds != null }
                )
            )
        }
    }

    private suspend fun resolveRecordedExercise(addition: RecordedExerciseAddition): Exercise {
        val exercises = dao.exercises()
        val catalogId = addition.catalogId
        if (catalogId == null) {
            return exercises.firstOrNull { it.id == addition.exercise.id && !it.archived }
                ?: throw UiException(R.string.choose_exercise_again)
        }
        val linked = dao.programLinks().find { it.catalogExerciseId == catalogId }?.exerciseId
        val source = exercises.firstOrNull { it.id == linked && !it.archived }
            ?: exercises.firstOrNull { it.name.equals(addition.exercise.name, ignoreCase = true) && !it.archived }
            ?: addition.exercise.also { exercise ->
                require(exercises.none { it.id == exercise.id })
                dao.put(exercise)
            }
        dao.put(ProgramExerciseLink(catalogId, source.id))
        return source
    }

    suspend fun correctWorkout(id: String, expectedRevision: Long, title: String, date: String, note: String, timing: WorkoutTiming) =
        db.withTransaction {
            val row = dao.workouts().first { it.id == id }
            requireUi(row.revision == expectedRevision, R.string.timing_changed)
            require(title.isNotBlank())
            LocalDate.parse(date)
            validateTiming(timing.start, timing.end, timing.durationSeconds)
            dao.put(
                row.copy(
                    title = title,
                    journalDate = date,
                    note = note,
                    start = timing.start,
                    end = timing.end,
                    durationSeconds = timing.durationSeconds,
                    startOffset = row.offsetAt(timing.start),
                    endOffset = row.offsetAt(timing.end),
                    durationSource = when {
                        timing.durationSeconds == null -> "UNKNOWN"
                        timing.durationSeconds == row.durationSeconds -> row.durationSource
                        else -> "MANUAL"
                    },
                    timingConfirmed =
                        timing.acknowledged && timing.start != null && timing.end != null
                )
            )
            changed(id)
        }
    suspend fun saveSessionPlanToRoutine(workoutId: String, routineId: String, expectedRevision: Long? = null) = db.withTransaction {
        val snapshot = snapshot()
        val workout =
            snapshot.workout(workoutId) ?: throw UiException(R.string.workout_missing)
        val routine = snapshot.routines.first { it.id == routineId }
        requireUi(expectedRevision == null || routine.revision == expectedRevision, R.string.routine_changed)
        saveRoutine(
            routine,
            workout.routinePlanItems.mapIndexed { index, item ->
                item.routineTarget(routineId, index).copy(id = newId())
            }
        )
    }
    private suspend fun item(id: String) = dao.items().first { it.id == id }
    private suspend fun set(id: String) = dao.sets().first { it.id == id }
    private suspend fun selectNext(id: String) {
        val row = dao.workouts().first { it.id == id }
        dao.put(
            row.copy(
                currentItemId = dao.items().firstOrNull { it.workoutId == id && it.isPending }?.id
            )
        )
    }
    private suspend fun changed(id: String) {
        val row = dao.workouts().first { it.id == id }
        val updated = row.copy(revision = row.revision + 1, modifiedAt = now())
        dao.put(updated)
        val share = dao.healthStates().find { it.workoutId == id }
        val sharingAllowed = dao.preferences()?.shareWorkouts == true && share?.restoredHold != true
        val eligible = updated.state == "COMPLETED" && updated.timingConfirmed &&
            HealthSharing.eligible(snapshot().workout(id))
        if (eligible && sharingAllowed) {
            val version = maxOf(updated.revision, (share?.clientVersion ?: 0) + 1)
            val state = (
                share ?: HealthShareState(
                    id
                )
                ).copy(clientVersion = version, status = "PENDING", error = null)
            dao.put(state)
            dao.put(HealthOutbox(id, state.clientRecordId, version, "UPSERT"))
        } else if (!eligible && updated.state == "COMPLETED") {
            cancelIneligibleShare(id)
        }
    }
    internal suspend fun cancelIneligibleShare(id: String) {
        if (dao.cancelUpsert(id) == 0) return
        val share = dao.healthStates().find { it.workoutId == id }
        if (share?.status == "PENDING") {
            val status = if (share.acknowledgedRevision > 0) "SHARED" else "SHARE_UNCONFIRMED"
            dao.put(share.copy(status = status, error = null))
        }
    }
    private fun validateTiming(start: String?, end: String?, duration: Long?) {
        val begin = start?.let(::parseWorkoutInstant)
        val finish = end?.let(::parseWorkoutInstant)
        requireUi(begin == null || finish == null || finish.isAfter(begin), R.string.finish_after_start)
        requireUi(duration == null || duration > 0, R.string.valid_or_unknown_duration)
    }
}

internal fun validExerciseLink(address: String): Boolean {
    val uri = runCatching { java.net.URI(address) }.getOrNull()
    return uri?.scheme?.lowercase() in listOf("http", "https") && !uri?.host.isNullOrBlank()
}
