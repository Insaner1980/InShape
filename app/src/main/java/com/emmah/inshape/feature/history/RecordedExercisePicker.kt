package com.emmah.inshape.feature.history

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.emmah.inshape.JournalViewModel
import com.emmah.inshape.R
import com.emmah.inshape.data.Exercise
import com.emmah.inshape.data.JournalSnapshot
import com.emmah.inshape.feature.library.ExercisePickerList
import com.emmah.inshape.feature.program.defaultExerciseId
import com.emmah.inshape.feature.program.newAlternativeExercise
import com.emmah.inshape.feature.program.newProgramExercise
import com.emmah.inshape.ui.components.ScrollableEditorSheet

@Composable
internal fun RecordedExercisePicker(
    data: JournalSnapshot,
    vm: JournalViewModel,
    excluded: Set<String>,
    onDismiss: () -> Unit,
    onChoose: (Exercise, String?) -> Unit
) {
    val context = LocalContext.current
    val catalog = vm.container.programs
    val templates = remember(catalog, data.exercises, data.programLinks, context) {
        val library = data.exercises.filterNot { it.archived }
        val slots = catalog.programs.flatMap { it.sessions }.flatMap { it.exercises }
        val names = library.mapTo(mutableSetOf()) { it.name.lowercase() }
        val linked = data.programLinks.filter { link ->
            library.any { it.id == link.exerciseId }
        }.mapTo(mutableSetOf()) { it.catalogExerciseId }
        buildMap<String, Exercise> {
            for (slot in slots.distinctBy { it.exerciseId }) {
                if (slot.defaultExerciseId(library, data.programLinks, context) == null && names.add(slot.name.lowercase())) {
                    put(slot.exerciseId, newProgramExercise(slot).copy(id = slot.exerciseId))
                }
            }
            for (alternative in slots.flatMap { it.alternatives }) {
                if (alternative.exerciseId !in this && alternative.exerciseId !in linked && names.add(alternative.name.lowercase())) {
                    put(alternative.exerciseId, newAlternativeExercise(alternative).copy(id = alternative.exerciseId))
                }
            }
        }
    }
    ScrollableEditorSheet(stringResource(R.string.add_exercise), onDismiss) {
        ExercisePickerList(data.copy(exercises = data.exercises + templates.values), vm.container.photos, { key ->
            val template = templates[key]
            if (template != null) onChoose(template, key) else onChoose(data.exercises.first { it.id == key }, null)
        }, excluded = excluded)
    }
}
