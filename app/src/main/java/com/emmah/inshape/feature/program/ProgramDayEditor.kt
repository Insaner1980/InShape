package com.emmah.inshape.feature.program

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.emmah.inshape.JournalViewModel
import com.emmah.inshape.R
import com.emmah.inshape.data.Exercise
import com.emmah.inshape.data.JournalSnapshot
import com.emmah.inshape.data.MeasurementBasis
import com.emmah.inshape.data.ProgramDayOverride
import com.emmah.inshape.data.ProgramExerciseLink
import com.emmah.inshape.data.newId
import com.emmah.inshape.feature.library.exerciseDisplayName
import com.emmah.inshape.ui.components.NumberField
import com.emmah.inshape.ui.components.OutlineButton
import com.emmah.inshape.ui.components.Page
import com.emmah.inshape.ui.components.PrimaryButton
import com.emmah.inshape.ui.components.PushedHeader
import com.emmah.inshape.ui.theme.Dimens
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
private data class RemovedSlot(val dayId: String, val index: Int, val slot: ProgramSlot)

@Serializable
private data class TargetInput(val sets: String, val min: String, val max: String) {
    constructor(slot: ProgramSlot) : this(slot.sets.toString(), slot.target.min.toString(), slot.target.max.toString())

    fun applyTo(slot: ProgramSlot): ProgramSlot? {
        val count = sets.toIntOrNull()?.takeIf { it in 1..MAX_PROGRAM_SETS } ?: return null
        val minimum = min.toIntOrNull()?.takeIf { it > 0 } ?: return null
        val maximum = max.toIntOrNull()?.takeIf { it >= minimum } ?: return null
        return slot.copy(sets = count, target = slot.target.copy(min = minimum, max = maximum))
    }
}

@Serializable
private data class DayEditorDraft(
    val expected: List<ProgramDayOverride>,
    val changed: Map<String, ProgramDay> = emptyMap(),
    val created: List<Exercise> = emptyList(),
    val removed: List<RemovedSlot> = emptyList(),
    val targets: Map<String, Map<String, TargetInput>> = emptyMap()
) {
    fun update(original: ProgramDay, slots: List<ProgramSlot>): DayEditorDraft {
        val next = original.withExercises(slots)
        return copy(changed = if (slots == original.exercises) changed - original.id else changed + (original.id to next))
    }

    fun input(day: ProgramDay, slot: ProgramSlot) = targets[day.id]?.get(slot.exerciseId) ?: TargetInput(slot)

    fun updateTarget(original: ProgramDay, day: ProgramDay, slot: ProgramSlot, input: TargetInput): DayEditorDraft {
        val next = input.applyTo(slot)
        val edited = if (next == null) this else update(original, day.exercises.map { if (it == slot) next else it })
        val inputsForDay = targets[day.id].orEmpty() + (slot.exerciseId to input)
        return edited.copy(targets = targets + (day.id to inputsForDay))
    }
}

private val draftSaver = Saver<DayEditorDraft, String>(
    save = { Json.encodeToString(it) },
    restore = { Json.decodeFromString<DayEditorDraft>(it) }
)

@Composable
internal fun ProgramDayEditor(
    catalog: ProgramCatalog,
    programId: String,
    initialDayId: String,
    state: JournalSnapshot,
    vm: JournalViewModel,
    onBack: () -> Unit
) {
    var draft by rememberSaveable(programId, stateSaver = draftSaver) {
        val expected = state.programDayOverrides.filter { it.programId == programId && it.catalogVersion == catalog.schemaVersion }
        mutableStateOf(DayEditorDraft(expected))
    }
    val program = remember(catalog, programId, draft.expected) { catalog.personalProgram(programId, draft.expected) }
    var dayId by rememberSaveable(programId) { mutableStateOf(initialDayId) }
    val original = program?.sessions?.find { it.id == dayId }
    if (program == null || original == null) {
        Page(topBar = { PushedHeader(onBack, title = stringResource(R.string.edit_program_days)) }) {
            Text(stringResource(R.string.program_day_unavailable))
        }
        return
    }
    val day = draft.changed[dayId] ?: original
    val invalidDay = program.sessions.map { draft.changed[it.id] ?: it }.firstOrNull { edited ->
        edited.exercises.any { draft.input(edited, it).applyTo(it) == null }
    }
    var picker by rememberSaveable { mutableStateOf(false) }
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }
    val submissionKey = rememberSaveable { newId() }
    val submissions by vm.submissions.collectAsState()
    val submission = submissions[submissionKey]
    var leaving by remember { mutableStateOf(false) }
    val exitOnce = {
        if (!leaving) {
            leaving = true
            onBack()
        }
    }
    LaunchedEffect(submission) {
        if (submission != null && vm.consumeSubmission(submissionKey, submission)) exitOnce()
    }
    val leave = {
        if (!leaving && vm.submissions.value[submissionKey] == null) {
            if (draft.changed.isEmpty() && invalidDay == null) exitOnce() else confirmDiscard = true
        }
    }
    val discard = { if (vm.submissions.value[submissionKey] == null) exitOnce() }
    BackHandler(onBack = leave)
    val library = remember(state.exercises, draft.created) { (state.exercises + draft.created).filterNot(Exercise::archived) }
    if (picker) {
        ProgramMovementPicker(catalog, state.programLinks, library, day, { picker = false }) { slot, exercise ->
            val addedIds = occupiedMovementIds(setOf(slot.exerciseId), state.programLinks)
            val removed = draft.removed.filterNot { it.dayId == dayId && it.slot.exerciseId in addedIds }
            val inputsForDay = draft.targets[dayId].orEmpty() - addedIds
            draft = draft.update(original, day.exercises + slot).copy(
                created = if (exercise == null) draft.created else draft.created + exercise,
                removed = removed,
                targets = if (inputsForDay.isEmpty()) draft.targets - dayId else draft.targets + (dayId to inputsForDay)
            )
            picker = false
        }
        return
    }
    key(dayId) {
        Page(Modifier.imePadding(), topBar = { PushedHeader(leave, title = stringResource(R.string.edit_program_days)) }) {
            Text(program.name, style = MaterialTheme.typography.titleLarge)
            EditorChoice(stringResource(R.string.editor_day), day.name, program.sessions.map { it.id to it.name }) {
                dayId = it
                editingId = null
            }
            ProgramDayMovements(
                day,
                library,
                state.programLinks,
                draft,
                editingId,
                enabled = submission == null,
                onEdit = { editingId = it.exerciseId.takeUnless { id -> id == editingId } },
                onTarget = { slot, input -> draft = draft.updateTarget(original, day, slot, input) },
                onRemove = { index, slot ->
                    draft = draft.update(original, day.exercises - slot).copy(
                        removed = draft.removed + RemovedSlot(dayId, index, slot)
                    )
                }
            )
            val occupied = occupiedMovementIds(day.exercises.map { it.exerciseId }.toSet(), state.programLinks)
            val lastRemoved = draft.removed.lastOrNull { it.dayId == dayId && it.slot.exerciseId !in occupied }
            if (lastRemoved != null) {
                Text(stringResource(R.string.editor_removed, lastRemoved.slot.name.exerciseDisplayName(vm.container.context)))
                OutlineButton(stringResource(R.string.editor_undo), {
                    val slots = day.exercises.toMutableList()
                    slots.add(lastRemoved.index.coerceAtMost(slots.size), lastRemoved.slot)
                    draft = draft.update(original, slots).copy(removed = draft.removed - lastRemoved)
                }, enabled = submission == null)
            }
            OutlineButton(
                stringResource(R.string.add_exercise),
                { picker = true },
                Modifier.fillMaxWidth(),
                enabled = submission == null
            )
            val emptyDay = draft.changed.values.firstOrNull { it.exercises.isEmpty() }
            if (emptyDay != null) {
                Text(emptyDay.name + ": " + stringResource(R.string.editor_day_required), color = MaterialTheme.colorScheme.error)
            }
            if (invalidDay != null && invalidDay.id != day.id) {
                Text(
                    invalidDay.name + "\n" + stringResource(R.string.editor_bad_targets),
                    color = MaterialTheme.colorScheme.error
                )
            }
            Text(stringResource(R.string.edited_days_future))
            PrimaryButton(
                stringResource(R.string.save_program),
                save@{
                    if (leaving || vm.submissions.value[submissionKey] != null) return@save
                    val changed = draft.changed.values.toList()
                    val ids = changed.flatMap { it.exercises }.mapNotNull { it.localExerciseId }.toSet()
                    val created = draft.created.filter { it.id in ids }
                    val expected = draft.expected
                    vm.submit(submissionKey) {
                        saveProgramDays(catalog, programId, changed, expected, created)
                        programId
                    }
                },
                Modifier.fillMaxWidth(),
                enabled = draft.changed.isNotEmpty() && emptyDay == null && invalidDay == null && submission == null
            )
            TextButton(onClick = leave, enabled = submission == null) { Text(stringResource(R.string.cancel)) }
        }
    }
    if (confirmDiscard) {
        DiscardProgramChanges(
            onDiscard = discard,
            onContinue = { confirmDiscard = false }
        )
    }
}

@Composable
private fun ProgramDayMovements(
    day: ProgramDay,
    library: List<Exercise>,
    links: List<ProgramExerciseLink>,
    draft: DayEditorDraft,
    editingId: String?,
    enabled: Boolean,
    onEdit: (ProgramSlot) -> Unit,
    onTarget: (ProgramSlot, TargetInput) -> Unit,
    onRemove: (Int, ProgramSlot) -> Unit
) {
    val context = LocalContext.current
    day.exercises.forEachIndexed { index, slot ->
        key(slot.exerciseId) {
            Column(verticalArrangement = Arrangement.spacedBy(Dimens.innerSmall)) {
                val name = slot.name.exerciseDisplayName(context)
                Text(name, style = MaterialTheme.typography.titleMedium)
                val basis = slot.measurementBasis(library, links, context)
                Text(slotPrescription(slot, basis))
                if (basis != MeasurementBasis.Time) {
                    TextButton(onClick = { onEdit(slot) }, enabled = enabled) {
                        Text(stringResource(R.string.edit_sets))
                    }
                }
                val input = draft.input(day, slot)
                if (slot.exerciseId == editingId) {
                    NumberField(input.sets, { onTarget(slot, input.copy(sets = it)) }, stringResource(R.string.sets), readOnly = !enabled)
                    NumberField(input.min, {
                        onTarget(slot, input.copy(min = it))
                    }, stringResource(R.string.minimum_reps), readOnly = !enabled)
                    NumberField(input.max, {
                        onTarget(slot, input.copy(max = it))
                    }, stringResource(R.string.maximum_reps), readOnly = !enabled)
                }
                if (input.applyTo(slot) == null) Text(stringResource(R.string.editor_bad_targets), color = MaterialTheme.colorScheme.error)
                TextButton(onClick = { onRemove(index, slot) }, enabled = enabled) {
                    Text(stringResource(R.string.remove_named, name))
                }
            }
        }
    }
}

@Composable
private fun DiscardProgramChanges(onDiscard: () -> Unit, onContinue: () -> Unit) {
    AlertDialog(
        onDismissRequest = onContinue,
        title = { Text(stringResource(R.string.editor_discard_question)) },
        confirmButton = { TextButton(onClick = onDiscard) { Text(stringResource(R.string.discard)) } },
        dismissButton = { TextButton(onClick = onContinue) { Text(stringResource(R.string.editor_continue)) } }
    )
}

@Composable
internal fun slotPrescription(
    slot: ProgramSlot,
    basis: MeasurementBasis? = null,
    load: String? = slot.preparedLoad,
    reps: String = slot.preparedReps?.toString() ?: slot.target.range
): String {
    if (basis == MeasurementBasis.Time) {
        return slot.preparedDurationMinutes?.let { stringResource(R.string.minute_value, it.toString()) }
            ?: stringResource(R.string.duration)
    }
    val sets = stringResource(
        if (slot.target.perSide) R.string.program_slot_per_side else R.string.program_slot,
        slot.sets,
        reps
    )
    if (load.isNullOrBlank() || basis == null || basis == MeasurementBasis.Bodyweight) return sets
    return stringResource(R.string.set_summary_with_load, sets, basis.formatValue(LocalContext.current, load))
}
