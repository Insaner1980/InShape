package com.emmah.inshape.feature.workout

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import com.emmah.inshape.JournalViewModel
import com.emmah.inshape.R
import com.emmah.inshape.data.MeasurementBasis
import com.emmah.inshape.data.SessionSet
import com.emmah.inshape.ui.components.ActionRow
import com.emmah.inshape.ui.components.AppMenu
import com.emmah.inshape.ui.components.DialogAction
import com.emmah.inshape.ui.components.EditorSheet
import com.emmah.inshape.ui.components.MenuAction
import com.emmah.inshape.ui.components.NumberField
import com.emmah.inshape.ui.theme.Dimens
import com.emmah.inshape.ui.theme.InShapeShapes
import com.emmah.inshape.ui.theme.InShapeTheme
import com.emmah.inshape.ui.theme.InShapeType
import com.emmah.inshape.ui.theme.decimalDisplay

@Composable
fun SetTableHeader(basis: String, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier) {
        if (maxWidth >= Dimens.setFallback &&
            LocalDensity.current.fontScale < 1.3f
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(Dimens.innerSmall)) {
                Text(
                    stringResource(R.string.set_number_column),
                    Modifier.width(Dimens.touch),
                    style = MaterialTheme.typography.labelSmall,
                    color = InShapeTheme.colors.textSecondary,
                    textAlign = TextAlign.Center
                )
                Text(
                    stringResource(MeasurementBasis.fromKey(basis).columnLabel),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.labelSmall,
                    color = InShapeTheme.colors.textSecondary,
                    textAlign = TextAlign.Center
                )
                Text(
                    stringResource(R.string.reps),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.labelSmall,
                    color = InShapeTheme.colors.textSecondary,
                    textAlign = TextAlign.Center
                )
                val setDone = stringResource(R.string.set_done)
                Text(
                    "",
                    Modifier.width(Dimens.setField).semantics { contentDescription = setDone }
                )
            }
        }
    }
}

@Composable
fun SetRow(
    set: SessionSet,
    number: Int,
    basis: String,
    vm: JournalViewModel,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    inputError: Int? = null
) {
    val complete = set.completedAt != null
    // Reopening a completed set starts from the saved values.
    var load by rememberSaveable(set.id, set.suggestedLoad, complete) { mutableStateOf(set.rawLoad) }
    var reps by rememberSaveable(set.id, complete) { mutableStateOf(set.rawReps) }
    var editing by remember { mutableStateOf(false) }
    var correctionSession by remember { mutableIntStateOf(0) }
    var menu by remember { mutableStateOf(false) }
    val unit = stringResource(MeasurementBasis.fromKey(basis).columnLabel)
    val colors = InShapeTheme.colors

    @Composable fun Options() {
        val optionsDescription = stringResource(R.string.set_options, number)
        Box {
            TextButton(
                { menu = true },
                Modifier.size(Dimens.touch).semantics {
                    contentDescription =
                        optionsDescription
                },
                contentPadding = PaddingValues(vertical = Dimens.innerTiny)
            ) {
                Text(
                    number.toString(),
                    style = InShapeType.numeric,
                    color = when {
                        complete -> colors.textSecondary
                        highlighted -> colors.currentSetText
                        else -> colors.text
                    }
                )
            }
            AppMenu(menu, { menu = false }) {
                MenuAction(stringResource(R.string.remove_set_number, number), Icons.Outlined.Delete, {
                    menu = false
                    vm.clearWorkoutInputError(set.itemId, set.id)
                    vm.write { removeSet(set.id) }
                }, destructive = true)
            }
        }
    }

    @Composable fun SetValue(
        label: String,
        completedValue: String,
        draftValue: String,
        onChange: (String) -> Unit,
        modifier: Modifier = Modifier,
        decimal: Boolean = false,
        compact: Boolean = false
    ) {
        if (complete) {
            val correctDescription = stringResource(R.string.correct_set_value, label, number)
            Surface(
                onClick = {
                    correctionSession++
                    editing = true
                },
                modifier = modifier.heightIn(min = Dimens.setField).semantics {
                    contentDescription = correctDescription
                },
                color = Color.Transparent,
                shape = InShapeShapes.field
            ) {
                Column(
                    Modifier.padding(Dimens.innerSmall),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (!compact) Text(label, style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
                    Text(completedValue, style = InShapeType.recordedValue)
                }
            }
        } else {
            val errorSource = if (decimal) R.string.invalid_load else R.string.invalid_reps
            val fieldError = inputError?.takeIf { it == errorSource }?.let { stringResource(it) }
            val focus = remember { FocusRequester() }
            LaunchedEffect(fieldError) {
                if (fieldError != null) focus.requestFocus()
            }
            NumberField(
                draftValue,
                onChange,
                label,
                modifier.focusRequester(focus).then(
                    if (fieldError == null) Modifier else Modifier.semantics { error(fieldError) }
                ),
                decimal = decimal,
                compact = compact,
                highlighted = highlighted,
                setTable = true
            )
        }
    }

    val changeLoad: (String) -> Unit = {
        load = it
        vm.clearWorkoutInputError(set.itemId, set.id)
        vm.write { saveSetDraft(set.id, load = it) }
    }
    val changeReps: (String) -> Unit = {
        reps = it
        vm.clearWorkoutInputError(set.itemId, set.id)
        vm.write { saveSetDraft(set.id, reps = it) }
    }

    val changeCompletion: (Boolean) -> Unit = {
        vm.clearWorkoutInputError(set.itemId, set.id)
        vm.write { setSetCompleted(set.id, it) }
    }
    BoxWithConstraints(modifier) {
        if (maxWidth < Dimens.setFallback ||
            LocalDensity.current.fontScale >= 1.3f
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(Dimens.innerSmall)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Options()
                    Text(
                        stringResource(
                            R.string.set_number_status,
                            number,
                            stringResource(if (complete) R.string.done else R.string.not_completed).lowercase()
                        ),
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall
                    )
                    SetCompletionControl(complete, highlighted, number, changeCompletion)
                }
                SetValue(unit, set.load.orEmpty().decimalDisplay(), load, changeLoad, Modifier.fillMaxWidth(), decimal = true)
                SetValue(stringResource(R.string.reps), set.reps?.toString().orEmpty(), reps, changeReps, Modifier.fillMaxWidth())
            }
        } else {
            Row(
                horizontalArrangement = Arrangement.spacedBy(Dimens.innerSmall),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Options()
                SetValue(unit, set.load.orEmpty().decimalDisplay(), load, changeLoad, Modifier.weight(1f), decimal = true, compact = true)
                SetValue(
                    stringResource(R.string.reps),
                    set.reps?.toString().orEmpty(),
                    reps,
                    changeReps,
                    Modifier.weight(1f),
                    compact = true
                )
                SetCompletionControl(complete, highlighted, number, changeCompletion)
            }
        }
    }
    if (!complete && inputError != null) {
        Text(stringResource(inputError), style = MaterialTheme.typography.labelSmall, color = colors.error)
    }
    if (editing) {
        var correctionLoad by remember { mutableStateOf(set.load ?: "") }
        var correctionReps by remember { mutableStateOf(set.reps?.toString() ?: "") }
        var correctionRir by remember { mutableStateOf(set.rir?.toString() ?: "") }
        EditorSheet(stringResource(R.string.correct_set_number, number), { editing = false }) {
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Dimens.itemGap)
            ) {
                NumberField(correctionLoad, { correctionLoad = it }, unit, decimal = true)
                NumberField(
                    correctionReps,
                    { correctionReps = it },
                    if (set.perSide ==
                        true
                    ) {
                        stringResource(R.string.reps_per_side)
                    } else {
                        stringResource(R.string.reps)
                    }
                )
                NumberField(correctionRir, { correctionRir = it }, stringResource(R.string.rir_optional))
            }
            ActionRow(Modifier.align(Alignment.End)) {
                DialogAction(stringResource(R.string.cancel), { editing = false })
                DialogAction(stringResource(R.string.update), {
                    val submittedLoad = correctionLoad
                    val submittedReps = correctionReps
                    val submittedRir = correctionRir
                    val submittedSession = correctionSession
                    vm.write {
                        correctCompletedSet(set.id, submittedLoad, submittedReps, submittedRir)
                        val sameDialog = editing && correctionSession == submittedSession
                        val unchanged = correctionLoad == submittedLoad && correctionReps == submittedReps &&
                            correctionRir == submittedRir
                        if (sameDialog && unchanged) {
                            editing = false
                        }
                    }
                })
            }
        }
    }
}

@Composable
private fun SetCompletionControl(complete: Boolean, current: Boolean, number: Int, onChange: (Boolean) -> Unit) {
    val colors = InShapeTheme.colors
    val shape = InShapeShapes.field
    val mark = when {
        complete -> Modifier.background(colors.ink, shape)
        current -> Modifier.background(colors.currentSet, shape)
        else -> Modifier.border(Dimens.line, colors.fieldBorder, shape)
    }
    Box(Modifier.size(Dimens.setField), contentAlignment = Alignment.Center) {
        IconToggleButton(complete, onChange, Modifier.size(Dimens.touch)) {
            Box(Modifier.size(Dimens.weekDay).then(mark), contentAlignment = Alignment.Center) {
                Icon(
                    Icons.Outlined.Check,
                    stringResource(if (complete) R.string.undo_set_number else R.string.complete_set_number, number),
                    tint = when {
                        complete -> colors.onInk
                        current -> colors.onCurrentSet
                        else -> colors.textSecondary
                    }
                )
            }
        }
    }
}
