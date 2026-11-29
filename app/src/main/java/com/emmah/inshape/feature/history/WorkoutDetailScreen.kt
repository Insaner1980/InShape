package com.emmah.inshape.feature.history

import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.room.withTransaction
import com.emmah.inshape.JournalViewModel
import com.emmah.inshape.R
import com.emmah.inshape.data.JournalSnapshot
import com.emmah.inshape.data.MeasurementBasis
import com.emmah.inshape.data.RecordedExerciseAddition
import com.emmah.inshape.data.RecordedSetEdit
import com.emmah.inshape.data.RecordedWorkoutEdit
import com.emmah.inshape.data.WorkoutItem
import com.emmah.inshape.data.hasEnteredValues
import com.emmah.inshape.data.newId
import com.emmah.inshape.data.recordedInput
import com.emmah.inshape.feature.library.ExercisePhotos
import com.emmah.inshape.feature.library.exerciseDisplayName
import com.emmah.inshape.feature.workout.TimingDraft
import com.emmah.inshape.feature.workout.WorkoutMetadataFields
import com.emmah.inshape.feature.workout.WorkoutMetrics
import com.emmah.inshape.feature.workout.initialTimingDraft
import com.emmah.inshape.feature.workout.itemSummary
import com.emmah.inshape.feature.workout.timingDraft
import com.emmah.inshape.feature.workout.toTiming
import com.emmah.inshape.health.WorkoutHealthControls
import com.emmah.inshape.ui.components.ActionRow
import com.emmah.inshape.ui.components.AppMenu
import com.emmah.inshape.ui.components.ConfirmDialog
import com.emmah.inshape.ui.components.DialogAction
import com.emmah.inshape.ui.components.EditorSheet
import com.emmah.inshape.ui.components.HeaderIconButton
import com.emmah.inshape.ui.components.ListCard
import com.emmah.inshape.ui.components.ListRow
import com.emmah.inshape.ui.components.MenuAction
import com.emmah.inshape.ui.components.NumberField
import com.emmah.inshape.ui.components.Page
import com.emmah.inshape.ui.components.PrimaryButton
import com.emmah.inshape.ui.components.PushedHeader
import com.emmah.inshape.ui.components.SectionHeader
import com.emmah.inshape.ui.components.TextAction
import com.emmah.inshape.ui.theme.Dimens
import com.emmah.inshape.ui.theme.InShapeTheme
import java.time.ZoneId
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
private data class WorkoutEdits(
    val form: TimingDraft? = null,
    val sets: Map<String, RecordedSetEdit> = emptyMap(),
    val durations: Map<String, String> = emptyMap(),
    val added: List<RecordedExerciseAddition> = emptyList(),
    val removed: Set<String> = emptySet(),
    val revision: Long? = null
) {
    val dirty: Boolean get() = form != null || sets.isNotEmpty() || durations.isNotEmpty() || added.isNotEmpty() || removed.isNotEmpty()
}

private val editsSaver = Saver<WorkoutEdits, String>(save = { Json.encodeToString(it) }, restore = { Json.decodeFromString(it) })
private const val REPEAT_AFTER_SAVE = "repeat"

@Composable
internal fun WorkoutDetailScreen(
    id: String,
    data: JournalSnapshot,
    vm: JournalViewModel,
    onRepeat: () -> Unit,
    onCheckIn: (String) -> Unit,
    onBack: () -> Unit
) {
    val workout = data.workout(id) ?: return
    val original = remember(workout.row) { workout.row.timingDraft() }
    val legacyKey = "timing:$id"
    var edits by rememberSaveable(id, stateSaver = editsSaver) {
        val previous = initialTimingDraft(workout.row, data, legacyKey).takeUnless { it == original }
        mutableStateOf(WorkoutEdits(form = previous, revision = previous?.revision))
    }
    val form = edits.form ?: original
    val stale = edits.dirty && edits.revision != workout.row.revision
    val zone = ZoneId.of(workout.row.zoneId)
    val submissionKey = rememberSaveable(id) { newId() }
    val submissions by vm.submissions.collectAsStateWithLifecycle()
    val submission = submissions[submissionKey]
    val saving = submission != null
    val canSave = edits.dirty && !stale && !saving && form.title.isNotBlank()
    fun continueWith(action: String) {
        when (action) {
            "" -> onBack()
            REPEAT_AFTER_SAVE -> onRepeat()
            else -> onCheckIn(action)
        }
    }
    val finishSaving by rememberUpdatedState<(String) -> Unit> { action ->
        if (action.isNotEmpty()) edits = WorkoutEdits()
        continueWith(action)
    }
    LaunchedEffect(submission) {
        if (submission != null && vm.consumeSubmission(submissionKey, submission)) finishSaving(submission.result.orEmpty())
    }
    fun save(action: String = "") {
        if (!canSave || vm.submissions.value[submissionKey] != null) return
        val pending = edits
        // Keep untouched timing exactly as recorded, including partially known older entries.
        val timingChanged = form.copy(title = original.title, note = original.note, date = original.date) != original
        vm.submit(submissionKey) {
            db.withTransaction {
                saveRecordedWorkout(
                    id,
                    pending.revision ?: original.revision,
                    RecordedWorkoutEdit(
                        title = form.title,
                        date = form.date,
                        note = form.note,
                        timing = if (timingChanged) form.toTiming(zone) else null,
                        sets = pending.sets.values.toList(),
                        durations = pending.durations,
                        added = pending.added,
                        removed = pending.removed
                    )
                )
                deleteEditorDraft(legacyKey)
            }
            action
        }
    }
    fun change(next: WorkoutEdits) {
        if (!saving) edits = next.copy(revision = if (next.dirty) edits.revision ?: workout.row.revision else null)
    }
    fun updateSet(input: RecordedSetEdit, item: WorkoutItem) {
        val initial = item.sets.find { it.id == input.id }?.recordedInput()
        val sets = if (input == initial || (input.added && input.removed)) edits.sets - input.id else edits.sets + (input.id to input)
        change(edits.copy(sets = sets))
    }

    var discard by rememberSaveable { mutableStateOf(false) }
    val leave = {
        if (!saving) {
            if (edits.dirty) discard = true else onBack()
        }
    }
    BackHandler(enabled = edits.dirty || saving, onBack = leave)
    var deleting by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    var pendingSaveAction by rememberSaveable(id) { mutableStateOf<String?>(null) }
    fun requestAction(action: String) {
        if (vm.submissions.value[submissionKey] != null) return
        if (edits.dirty) {
            focus.clearFocus()
            pendingSaveAction = action
        } else {
            continueWith(action)
        }
    }
    var expanded by rememberSaveable(id) { mutableStateOf<String?>(null) }
    var picking by rememberSaveable(id) { mutableStateOf(false) }
    var confirmingRemoval by rememberSaveable(id) { mutableStateOf<String?>(null) }
    val items = workout.items.filterNot { it.row.id in edits.removed } +
        edits.added.mapIndexed { index, added -> WorkoutItem(added.item(id, workout.items.size + index), emptyList()) }
    fun originalMinutes(item: WorkoutItem) = item.row.durationSeconds?.div(60)?.toString().orEmpty()
    fun effectiveMinutes(item: WorkoutItem) = edits.durations[item.row.id] ?: originalMinutes(item)
    fun updateDuration(item: WorkoutItem, minutes: String) {
        val itemId = item.row.id
        val values = if (minutes == originalMinutes(item)) edits.durations - itemId else edits.durations + (itemId to minutes)
        change(edits.copy(durations = values))
    }
    fun discardEdits() {
        if (data.drafts.any { it.id == legacyKey }) vm.write { deleteEditorDraft(legacyKey) }
        edits = WorkoutEdits()
    }
    fun remove(itemId: String) {
        val wasSaved = workout.items.any { it.row.id == itemId }
        change(
            edits.copy(
                added = edits.added.filterNot { it.itemId == itemId },
                removed = if (wasSaved) edits.removed + itemId else edits.removed,
                sets = edits.sets.filterValues { it.itemId != itemId },
                durations = edits.durations - itemId
            )
        )
        if (expanded == itemId) expanded = null
        confirmingRemoval = null
    }

    Page(topBar = {
        PushedHeader(leave, title = stringResource(R.string.edit_workout)) {
            Box {
                HeaderIconButton(Icons.Outlined.MoreVert, stringResource(R.string.workout_options), { menu = true })
                AppMenu(menu, { menu = false }, inHeader = true) {
                    MenuAction(stringResource(R.string.repeat_workout), Icons.Outlined.Replay, {
                        menu = false
                        requestAction(REPEAT_AFTER_SAVE)
                    }, enabled = !saving)
                }
            }
        }
    }, bottomBar = {
        PrimaryButton(stringResource(R.string.save), { save() }, Modifier.fillMaxWidth(), enabled = canSave)
    }) {
        if (stale && !saving) {
            Text(stringResource(R.string.saved_values_changed))
            TextAction(stringResource(R.string.reload_workout), { edits = WorkoutEdits() })
        }
        WorkoutMetadataFields(form, workout.row, zone, vm.container.clock.zone, saving, {
            change(edits.copy(form = it.takeUnless { value -> value == original }))
        }, compactTiming = true)
        SectionHeader(stringResource(R.string.exercises)) {
            TextAction(stringResource(R.string.add_exercise), {
                focus.clearFocus()
                picking = true
            }, enabled = !saving, icon = Icons.Outlined.Add)
        }
        ListCard {
            items.forEach { exercise ->
                val itemId = exercise.row.id
                val open = expanded == itemId
                item {
                    val name = exercise.row.name.exerciseDisplayName(LocalContext.current)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val added = edits.added.any { it.itemId == itemId }
                        ListRow(
                            name,
                            Modifier.weight(1f),
                            subtitle = if (added) stringResource(R.string.done) else itemSummary(LocalContext.current, exercise),
                            trailing = { Icon(if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null) },
                            onClick = {
                                focus.clearFocus()
                                expanded = if (open) null else itemId
                            }
                        )
                        HeaderIconButton(Icons.Outlined.Delete, stringResource(R.string.remove_named, name), {
                            if (added) remove(itemId) else confirmingRemoval = itemId
                        }, enabled = !saving)
                    }
                    if (open) {
                        val photoRequester = remember { BringIntoViewRequester() }
                        var photoPlaced by remember { mutableStateOf(false) }
                        Column(verticalArrangement = Arrangement.spacedBy(Dimens.innerSmall)) {
                            ExercisePhotos(
                                exercise.row.equipmentName,
                                exercise.row.name,
                                data.photos.filter { it.exerciseId == exercise.row.exerciseId },
                                vm.container.photos,
                                Modifier.bringIntoViewRequester(photoRequester).onGloballyPositioned { photoPlaced = true }
                            )
                            RecordedExerciseFields(
                                exercise,
                                edits.sets,
                                effectiveMinutes(exercise),
                                saving,
                                onSet = { updateSet(it, exercise) },
                                onDuration = { updateDuration(exercise, it) }
                            )
                        }
                        LaunchedEffect(photoPlaced) {
                            if (photoPlaced) photoRequester.bringIntoView()
                        }
                    }
                }
            }
        }
        WorkoutDetailCheckIns(workout, DateFormat.is24HourFormat(LocalContext.current), ::requestAction)
        WorkoutMetrics(workout.copy(items = items))
        if (!workout.hasPerformedWork && !workout.qualifiesForAttendance) Text(stringResource(R.string.note_only_workout))
        WorkoutHealthControls(workout, data, vm)
        TextAction(
            stringResource(R.string.delete_workout),
            { deleting = true },
            Modifier.align(Alignment.CenterHorizontally),
            color = InShapeTheme.colors.error,
            icon = Icons.Outlined.Delete
        )
    }
    if (picking) {
        val excluded = items.mapTo(mutableSetOf()) { it.row.exerciseId }
        excluded.addAll(edits.added.mapNotNull { it.catalogId })
        RecordedExercisePicker(data, vm, excluded, { picking = false }) { exercise, catalogId ->
            val restored = workout.items.firstOrNull { it.row.id in edits.removed && it.row.exerciseId == exercise.id }
            if (restored != null) {
                change(edits.copy(removed = edits.removed - restored.row.id))
                expanded = restored.row.id
            } else {
                val addition = RecordedExerciseAddition(
                    newId(),
                    if (catalogId ==
                        null
                    ) {
                        exercise
                    } else {
                        exercise.copy(id = newId())
                    },
                    catalogId
                )
                change(edits.copy(added = edits.added + addition))
                expanded = addition.itemId
            }
            picking = false
        }
    }
    val removing = items.find { it.row.id == confirmingRemoval }
    if (removing != null) {
        ConfirmDialog(
            stringResource(R.string.remove_from_recorded_workout, removing.row.name.exerciseDisplayName(LocalContext.current)),
            null,
            stringResource(R.string.remove),
            true,
            { remove(removing.row.id) },
            { confirmingRemoval = null }
        )
    }
    if (discard) {
        ConfirmDialog(stringResource(R.string.discard_workout_edits), null, stringResource(R.string.discard), true, {
            discardEdits()
            onBack()
        }, { discard = false })
    }
    pendingSaveAction?.let { action ->
        val repeat = action == REPEAT_AFTER_SAVE
        val title = if (repeat) R.string.save_workout_before_repeat else R.string.save_workout_before_check_in
        EditorSheet(stringResource(title), { pendingSaveAction = null }) {
            ActionRow(Modifier.align(Alignment.End)) {
                DialogAction(stringResource(R.string.cancel), { pendingSaveAction = null })
                if (repeat) {
                    DialogAction(stringResource(R.string.discard_and_repeat), {
                        pendingSaveAction = null
                        discardEdits()
                        onRepeat()
                    }, destructive = true)
                }
                DialogAction(stringResource(R.string.save_and_continue), {
                    pendingSaveAction = null
                    save(action)
                }, enabled = canSave)
            }
        }
    }
    if (deleting) {
        ConfirmDialog(
            stringResource(R.string.delete_workout_question),
            stringResource(R.string.delete_workout_message),
            stringResource(R.string.delete),
            true,
            {
                deleting = false
                vm.write {
                    deleteWorkout(id)
                    onBack()
                }
            },
            { deleting = false }
        )
    }
}

@Composable
private fun RecordedExerciseFields(
    exercise: WorkoutItem,
    edits: Map<String, RecordedSetEdit>,
    duration: String,
    saving: Boolean,
    onSet: (RecordedSetEdit) -> Unit,
    onDuration: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val basis = MeasurementBasis.fromKey(exercise.row.basis)
    val rows = recordedRows(exercise, edits)
    Column(modifier.fillMaxWidth().padding(bottom = Dimens.inner), verticalArrangement = Arrangement.spacedBy(Dimens.itemGap)) {
        if (exercise.row.mode == "DURATION" || exercise.row.durationSeconds != null) {
            NumberField(duration, onDuration, stringResource(R.string.performed_minutes_optional), readOnly = saving)
        }
        rows.forEachIndexed { index, input ->
            val original = exercise.sets.find { it.id == input.id }
            key(input.id) {
                RecordedSetFields(
                    input,
                    index + 1,
                    basis,
                    original?.perSide ?: original?.plannedReps?.perSide ?: false,
                    original?.completedAt != null,
                    saving,
                    onSet
                )
            }
        }
        if (exercise.row.mode != "DURATION" || rows.isNotEmpty()) {
            TextAction(
                stringResource(R.string.add_set),
                {
                    val unused = exercise.sets.firstOrNull { it.completedAt == null && !it.hasEnteredValues && it.id !in edits }
                    onSet(RecordedSetEdit(unused?.id ?: newId(), exercise.row.id, added = true))
                },
                enabled = !saving,
                icon = Icons.Outlined.Add
            )
        }
        if (exercise.row.note.isNotBlank()) Text(exercise.row.note, style = MaterialTheme.typography.bodySmall)
        if (exercise.row.discomfort) Text(stringResource(R.string.discomfort_noted), style = MaterialTheme.typography.bodySmall)
        when (exercise.row.disposition) {
            "SKIPPED" -> Text(stringResource(R.string.skipped))
            "INCOMPLETE", "IN_PROGRESS", "PLANNED" -> Text(stringResource(R.string.incomplete))
        }
    }
}

private fun recordedRows(exercise: WorkoutItem, edits: Map<String, RecordedSetEdit>): List<RecordedSetEdit> = (
    exercise.sets.filter { it.completedAt != null || it.hasEnteredValues }.map { edits[it.id] ?: it.recordedInput() } +
        edits.values.filter { it.added && it.itemId == exercise.row.id }
    ).filterNot { it.removed }

@Composable
private fun RecordedSetFields(
    input: RecordedSetEdit,
    number: Int,
    basis: MeasurementBasis,
    perSide: Boolean,
    completed: Boolean,
    saving: Boolean,
    onSet: (RecordedSetEdit) -> Unit
) {
    var menu by remember { mutableStateOf(false) }
    var showRir by rememberSaveable { mutableStateOf(input.rir.isNotBlank()) }
    val label = stringResource(if (perSide) R.string.reps_per_side else R.string.reps)
    val unit = stringResource(basis.columnLabel)
    val showLoad = basis != MeasurementBasis.Bodyweight || input.load.isNotBlank()

    @Composable fun Fields(modifier: Modifier = Modifier) {
        if (showLoad) {
            NumberField(input.load, {
                onSet(input.copy(load = it, undone = false))
            }, unit, modifier, decimal = true, readOnly = saving)
        }
        NumberField(input.reps, { onSet(input.copy(reps = it, undone = false)) }, label, modifier, readOnly = saving)
    }
    val stacked = LocalDensity.current.fontScale >= 1.3f || perSide
    val options = stringResource(R.string.set_options, number)

    @Composable fun SetMenu() {
        Box {
            TextAction(
                if (stacked) stringResource(R.string.set_number, number) else number.toString(),
                { menu = true },
                Modifier.semantics { contentDescription = options },
                enabled = !saving
            )
            AppMenu(menu, { menu = false }) {
                MenuAction(stringResource(R.string.rir_optional), Icons.Outlined.Add, {
                    menu = false
                    showRir = true
                })
                if (completed && !input.undone) {
                    MenuAction(stringResource(R.string.undo_set_number, number), Icons.Outlined.Replay, {
                        menu = false
                        onSet(input.copy(load = "", reps = "", rir = "", undone = true))
                    })
                }
                MenuAction(stringResource(R.string.remove_set_number, number), Icons.Outlined.Delete, {
                    menu = false
                    onSet(input.copy(removed = true))
                }, destructive = true)
            }
        }
    }
    if (stacked) {
        SetMenu()
        Fields(Modifier.fillMaxWidth())
    } else {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Dimens.innerSmall)) {
            SetMenu()
            Fields(Modifier.weight(1f))
        }
    }
    if (showRir) {
        NumberField(input.rir, {
            onSet(input.copy(rir = it, undone = false))
        }, stringResource(R.string.rir_optional), readOnly = saving)
    }
}
