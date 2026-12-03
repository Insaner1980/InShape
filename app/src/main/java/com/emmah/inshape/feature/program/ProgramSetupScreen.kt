package com.emmah.inshape.feature.program

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.emmah.inshape.JournalViewModel
import com.emmah.inshape.R
import com.emmah.inshape.data.Exercise
import com.emmah.inshape.data.JournalSnapshot
import com.emmah.inshape.data.MeasurementBasis
import com.emmah.inshape.data.ProgramEnrollment
import com.emmah.inshape.data.ProgramExerciseLink
import com.emmah.inshape.data.validatedSetValues
import com.emmah.inshape.feature.library.exerciseDisplayName
import com.emmah.inshape.feature.library.locationLabel
import com.emmah.inshape.ui.UiException
import com.emmah.inshape.ui.components.DisclosureRow
import com.emmah.inshape.ui.components.ListCard
import com.emmah.inshape.ui.components.ListRow
import com.emmah.inshape.ui.components.NumberField
import com.emmah.inshape.ui.components.OutlineButton
import com.emmah.inshape.ui.components.Page
import com.emmah.inshape.ui.components.PrimaryButton
import com.emmah.inshape.ui.components.PushedHeader
import com.emmah.inshape.ui.components.ResponsiveRow
import com.emmah.inshape.ui.components.ScrollableEditorSheet
import com.emmah.inshape.ui.components.SelectField
import com.emmah.inshape.ui.components.TextAction
import com.emmah.inshape.ui.theme.Dimens
import com.emmah.inshape.ui.theme.InShapeTheme
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

private const val CREATE_EXERCISE = "create"

@Composable
internal fun ProgramSetupScreen(
    program: TrainingProgram,
    state: JournalSnapshot,
    vm: JournalViewModel,
    enrolling: Boolean,
    onBack: () -> Unit,
    onDone: () -> Unit,
    onEdit: (String) -> Unit,
    onGuide: (String, String) -> Unit = { _, _ -> }
) {
    val catalog = vm.container.programs
    val enrollment = state.programEnrollment?.takeIf { it.programId == program.id && it.catalogVersion == catalog.schemaVersion }
    val dayKey = program.sequence.getOrNull(if (enrolling) 0 else enrollment?.nextDayIndex ?: 0)
    val day = program.sessions.find { it.id == dayKey }
    val header: @Composable () -> Unit = {
        PushedHeader(onBack, title = stringResource(if (enrolling) R.string.choose_equipment else R.string.program_workout))
    }
    if (day == null || (!enrolling && enrollment == null)) {
        Page(topBar = header) { Text(stringResource(R.string.program_day_unavailable)) }
        return
    }
    var mode by rememberSaveable(program.id, day.id) { mutableStateOf(day.mode) }
    var shortSets by rememberSaveable(program.id, day.id) { mutableIntStateOf(day.shortSets) }
    val slots = if (enrolling) day.exercises else day.slotsFor(mode)
    val savedDay = state.programDayOverrides.find {
        it.catalogVersion == catalog.schemaVersion && it.programId == program.id && it.dayId == day.id
    }
    val eligible = state.exercises.filterNot(Exercise::archived)
    val defaults = day.exercises.associate { slot ->
        val existing = slot.defaultExerciseId(eligible, state.programLinks, vm.container.context)
        val choice = existing ?: CREATE_EXERCISE.takeIf { slot.localExerciseId == null }
        slot.exerciseId to choice
    }
    var encoded by rememberSaveable(program.id, day.id, enrolling) { mutableStateOf("{}") }
    val chosenChanges = remember(encoded) { Json.decodeFromString<Map<String, String>>(encoded) }
    val choices = defaults + chosenChanges
    val chosen = day.exercises.filter { it in slots || it.exerciseId in chosenChanges }
        .associate { it.exerciseId to choices[it.exerciseId]?.takeUnless { id -> id == CREATE_EXERCISE } }
    var loads by rememberSaveable(program.id, day.id) { mutableStateOf(mapOf<String, String>()) }
    var reps by rememberSaveable(program.id, day.id) { mutableStateOf(mapOf<String, String>()) }
    val firstMissing = slots.firstOrNull { slot ->
        val id = choices[slot.exerciseId]
        id != CREATE_EXERCISE && eligible.none { it.id == id }
    }
    val rows = remember(day) { day.exercises.associate { it.exerciseId to BringIntoViewRequester() } }
    var expandedSlot by rememberSaveable(program.id, day.id) { mutableStateOf<String?>(null) }
    var equipmentSlot by rememberSaveable(program.id, day.id, enrolling) { mutableStateOf<String?>(null) }
    var invalidSlot by rememberSaveable(program.id, day.id) { mutableStateOf<String?>(null) }
    var errorMessage by rememberSaveable(program.id, day.id) { mutableStateOf<Int?>(null) }
    val scope = rememberCoroutineScope()
    val errorField = remember { BringIntoViewRequester() }
    LaunchedEffect(invalidSlot, errorMessage, expandedSlot) {
        if (errorMessage != null && expandedSlot == invalidSlot) errorField.bringIntoView()
    }
    fun clearError(slotId: String) {
        if (invalidSlot == slotId) {
            errorMessage = null
        }
    }
    fun savePreparation() {
        val selected = checkNotNull(enrollment)
        val preparedSlots = day.exercises.map { slot ->
            if (slot.exerciseId !in loads && slot.exerciseId !in reps) return@map slot
            val equipment = eligible.find { it.id == choices[slot.exerciseId] }
            if (equipment?.basis == MeasurementBasis.Time.key) {
                val minutes = loads[slot.exerciseId].orEmpty()
                val duration = minutes.toIntOrNull()?.takeIf { it > 0 }
                if (minutes.isNotBlank() && duration == null) {
                    expandedSlot = slot.exerciseId
                    invalidSlot = slot.exerciseId
                    errorMessage = R.string.positive_whole_minutes
                    return
                }
                return@map slot.copy(preparedDurationMinutes = duration, preparedLoad = null, preparedReps = null)
            }
            val load = loads[slot.exerciseId] ?: slot.preparedLoad.orEmpty()
            val count = reps[slot.exerciseId] ?: slot.preparedReps?.toString().orEmpty()
            val values = try {
                if (load.isBlank() && count.isBlank()) null to null else validatedSetValues(load, count)
            } catch (error: UiException) {
                expandedSlot = slot.exerciseId
                invalidSlot = slot.exerciseId
                errorMessage = error.text
                return
            }
            slot.copy(preparedLoad = values.first, preparedReps = values.second, preparedDurationMinutes = null)
        }
        val prepared = day.copy(exercises = preparedSlots)
        val visit = ProgramVisit(selected, prepared, mode, shortSets, chosen, program.sequence, savedDay)
        vm.submit("prepare:${selected.id}:${day.id}") {
            saveProgramPreparation(catalog, visit)
            onDone()
            null
        }
    }
    Page(Modifier.imePadding(), topBar = header, bottomBar = {
        if (enrolling) {
            PrimaryButton(stringResource(R.string.use_program), modifier = Modifier.fillMaxWidth(), onClick = {
                if (firstMissing != null) {
                    scope.launch {
                        rows.getValue(firstMissing.exerciseId).bringIntoView()
                        if (firstMissing.localExerciseId == null) equipmentSlot = firstMissing.exerciseId else onEdit(day.id)
                    }
                } else {
                    vm.write {
                        enrollProgram(
                            catalog.schemaVersion,
                            program,
                            chosen,
                            expectedEnrollment = state.programEnrollment,
                            expectedOverride = savedDay
                        )
                        onDone()
                    }
                }
            })
        } else {
            PrimaryButton(
                stringResource(R.string.save_preparation),
                ::savePreparation,
                Modifier.fillMaxWidth(),
                enabled = firstMissing == null
            )
        }
    }) {
        Text(stringResource(R.string.program_day_title, day.id, day.name), style = MaterialTheme.typography.titleMedium)
        OutlineButton(stringResource(R.string.edit_program_days), { onEdit(day.id) }, Modifier.fillMaxWidth())
        if (!enrolling && enrollment != null) {
            Text(stringResource(R.string.prepare_optional))
            ProgramWeek(enrollment, program) { week ->
                vm.write { setProgramWeek(enrollment.id, week, program.durationWeeks) }
            }
            ProgramMode(mode, shortSets) { newMode, newShortSets ->
                mode = newMode
                shortSets = newShortSets
            }
        }
        ListCard {
            day.exercises.filter { it in slots || it.exerciseId == invalidSlot }.forEach { slot ->
                item {
                    val id = slot.exerciseId
                    val context = LocalContext.current
                    val name = slot.name.exerciseDisplayName(context)
                    val equipment = eligible.find { it.id == choices[id] }
                    val default = remember(slot, eligible) { slot.defaultTemplate(eligible) }
                    val choice = when {
                        choices[id] == CREATE_EXERCISE || (default != null && equipment?.id == default.id) ->
                            stringResource(R.string.program_default_equipment)

                        equipment != null -> equipment.nickname.ifBlank {
                            equipment.equipmentName.exerciseDisplayName(context).ifBlank { equipment.name.exerciseDisplayName(context) }
                        }

                        else -> stringResource(R.string.program_archived_movement)
                    }
                    if (enrolling) {
                        ListRow(
                            name,
                            Modifier.bringIntoViewRequester(rows.getValue(id)),
                            subtitle = choice,
                            onClick = if (slot.localExerciseId == null) ({ equipmentSlot = id }) else null
                        )
                    } else {
                        val basis = MeasurementBasis.fromKey(equipment?.basis ?: slot.defaultBasis)
                        val load = loads[id] ?: if (basis == MeasurementBasis.Time) {
                            slot.preparedDurationMinutes?.toString().orEmpty()
                        } else {
                            slot.preparedLoad.orEmpty()
                        }
                        val count = reps[id] ?: slot.preparedReps?.toString().orEmpty()
                        val shownSets = when (mode) {
                            ProgramVisitMode.SHORT -> shortSets
                            ProgramVisitMode.LIGHT -> (slot.sets - 1).coerceAtLeast(1)
                            ProgramVisitMode.STANDARD -> slot.sets
                        }
                        PreparationMovement(
                            name, slot.copy(sets = shownSets), choice, basis, load, count, expandedSlot == id,
                            if (invalidSlot == id) errorMessage else null, errorField,
                            onExpand = { expandedSlot = id.takeUnless { expandedSlot == id } },
                            onLoad = {
                                clearError(id)
                                loads = loads + (id to it)
                            },
                            onReps = {
                                clearError(id)
                                reps = reps + (id to it)
                            },
                            onGuide = { onGuide(day.id, id) },
                            onEquipment = if (slot.localExerciseId == null) ({ equipmentSlot = id }) else null
                        )
                    }
                }
            }
        }
    }
    day.exercises.find { it.exerciseId == equipmentSlot }?.let { slot ->
        val key = slot.exerciseId
        ProgramEquipmentPicker(slot, eligible, { equipmentSlot = null }) { selected ->
            if (selected != choices[key]) {
                clearError(key)
                loads = loads + (key to "")
                encoded = Json.encodeToString(chosenChanges + (key to selected))
            }
        }
    }
}

internal fun ProgramSlot.defaultExerciseId(eligible: List<Exercise>, links: List<ProgramExerciseLink>, context: Context): String? {
    val localId = localExerciseId
    if (localId != null) return eligible.find { it.id == localId }?.id
    val preferred = preferredExerciseId?.let { id -> eligible.find { it.id == id }?.id }
    val linkedIds = links.filter { it.catalogExerciseId == exerciseId }.map { it.exerciseId }
    return preferred ?: eligible.filter { it.id in linkedIds }.minByOrNull { it.id }?.id
        ?: eligible.filter {
            val candidate = it.name.exerciseDisplayName(context)
            matchesExerciseName(candidate) || name.exerciseDisplayName(context).equals(candidate, ignoreCase = true)
        }.minByOrNull { it.id }?.id
}

@Composable
private fun ProgramWeek(enrollment: ProgramEnrollment, program: TrainingProgram, onSelect: (Int) -> Unit) {
    val weeks = (1..program.durationWeeks).map { stringResource(R.string.program_week, it, program.durationWeeks) }
    SelectField(
        stringResource(R.string.change_program_week),
        stringResource(R.string.program_week, enrollment.phaseWeek, program.durationWeeks),
        weeks,
        { onSelect(weeks.indexOf(it) + 1) },
        inline = true
    )
    program.phases.firstOrNull { enrollment.phaseWeek in it.weeks.first()..it.weeks.last() }?.let {
        Text(stringResource(R.string.program_phase_sets_and_effort, it.sets, it.effort))
    }
}

@Composable
private fun ProgramMode(mode: ProgramVisitMode, shortSets: Int, onSelect: (ProgramVisitMode, Int) -> Unit) {
    val modes = listOf(
        ProgramVisitMode.STANDARD to shortSets,
        ProgramVisitMode.SHORT to 1,
        ProgramVisitMode.SHORT to 2,
        ProgramVisitMode.LIGHT to shortSets
    )
    val labels = modes.map { (value, count) ->
        val label = stringResource(value.label())
        if (value == ProgramVisitMode.SHORT) {
            stringResource(
                R.string.short_workout_mode_with_sets,
                label,
                pluralStringResource(R.plurals.short_sets_per_exercise, count, count)
            )
        } else {
            label
        }
    }
    SelectField(stringResource(R.string.program_workout_mode), labels[modes.indexOf(mode to shortSets)], labels, { selected ->
        val (newMode, count) = modes[labels.indexOf(selected)]
        onSelect(newMode, count)
    })
}

@Suppress("LongParameterList")
@Composable
private fun PreparationMovement(
    name: String,
    slot: ProgramSlot,
    equipment: String,
    basis: MeasurementBasis,
    load: String,
    reps: String,
    expanded: Boolean,
    error: Int?,
    errorField: BringIntoViewRequester,
    onExpand: () -> Unit,
    onLoad: (String) -> Unit,
    onReps: (String) -> Unit,
    onGuide: () -> Unit,
    onEquipment: (() -> Unit)?
) {
    Column {
        DisclosureRow(name, expanded, onExpand)
        val target = if (basis == MeasurementBasis.Time) {
            if (load.isBlank()) stringResource(R.string.duration) else basis.formatValue(LocalContext.current, load)
        } else {
            slotPrescription(slot, basis, load, reps.ifBlank { slot.target.range })
        }
        Text(target, color = InShapeTheme.colors.textSecondary, style = MaterialTheme.typography.bodyMedium)
        Text(equipment, Modifier.padding(bottom = Dimens.innerSmall), style = MaterialTheme.typography.bodyMedium)
        if (expanded) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Dimens.innerSmall)) {
                if (basis != MeasurementBasis.Bodyweight) {
                    NumberField(
                        load,
                        onLoad,
                        if (basis == MeasurementBasis.Time) {
                            stringResource(R.string.planned_minutes)
                        } else {
                            stringResource(R.string.prepared_load, stringResource(basis.columnLabel))
                        },
                        Modifier.fillMaxWidth().then(
                            if (error == R.string.invalid_load || error == R.string.positive_whole_minutes) {
                                Modifier.bringIntoViewRequester(errorField)
                            } else {
                                Modifier
                            }
                        ),
                        decimal = basis != MeasurementBasis.Time
                    )
                }
                if (basis != MeasurementBasis.Time) {
                    NumberField(
                        reps,
                        onReps,
                        stringResource(R.string.prepared_reps, slot.target.range),
                        Modifier.fillMaxWidth().then(
                            if (error == R.string.invalid_reps) Modifier.bringIntoViewRequester(errorField) else Modifier
                        )
                    )
                }
                if (error != null) Text(stringResource(error), color = MaterialTheme.colorScheme.error)
                ResponsiveRow {
                    val guideLabel = stringResource(R.string.view_named_movement_guide, name)
                    TextAction(
                        stringResource(R.string.view_movement_guide),
                        onGuide,
                        Modifier.semantics { contentDescription = guideLabel }
                    )
                    if (onEquipment != null) {
                        val equipmentLabel = stringResource(R.string.change_named_program_equipment, name)
                        TextAction(
                            stringResource(R.string.change_program_equipment),
                            onEquipment,
                            Modifier.semantics { contentDescription = equipmentLabel }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ProgramEquipmentPicker(slot: ProgramSlot, eligible: List<Exercise>, onClose: () -> Unit, onChoose: (String) -> Unit) {
    val context = LocalContext.current
    val default = remember(slot, eligible) { slot.defaultTemplate(eligible) }
    ScrollableEditorSheet(stringResource(R.string.change_named_program_equipment, slot.name.exerciseDisplayName(context)), onClose) {
        ListCard {
            item {
                ListRow(stringResource(R.string.use_program_default_equipment), onClick = {
                    onChoose(default?.id ?: CREATE_EXERCISE)
                    onClose()
                })
            }
            eligible.filterNot { it.id == default?.id }.sortedBy { it.name.lowercase() }.forEach { existing ->
                item {
                    ListRow(existing.name.exerciseDisplayName(context), subtitle = existing.identity(context), onClick = {
                        onChoose(existing.id)
                        onClose()
                    })
                }
            }
        }
    }
}

private fun ProgramSlot.defaultTemplate(eligible: List<Exercise>): Exercise? {
    if (localExerciseId != null) return null
    val template = newProgramExercise(this)
    return eligible.find { it == template.copy(id = it.id, equipmentId = it.equipmentId, favorite = it.favorite) }
}

private fun Exercise.identity(context: Context): String = listOf(
    nickname,
    equipmentName.exerciseDisplayName(context),
    location.locationLabel(context),
    settings.firstOrNull { it.value.isNotBlank() }?.let { "${it.label} ${it.value}" }.orEmpty()
).filter { it.isNotBlank() && it != name.exerciseDisplayName(context) }.distinct().joinToString(", ")

private fun ProgramVisitMode.label() = when (this) {
    ProgramVisitMode.STANDARD -> R.string.standard_workout
    ProgramVisitMode.SHORT -> R.string.program_mode_short
    ProgramVisitMode.LIGHT -> R.string.program_mode_light
}
