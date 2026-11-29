package com.emmah.inshape.feature.library

import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.ShowChart
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.net.toUri
import com.emmah.inshape.JournalViewModel
import com.emmah.inshape.R
import com.emmah.inshape.data.Exercise
import com.emmah.inshape.data.JournalSnapshot
import com.emmah.inshape.data.PhotoAsset
import com.emmah.inshape.data.Workout
import com.emmah.inshape.data.WorkoutItem
import com.emmah.inshape.feature.workout.itemSummary
import com.emmah.inshape.feature.workout.machineSettingsSummary
import com.emmah.inshape.media.PhotoStore
import com.emmah.inshape.ui.components.ActionRow
import com.emmah.inshape.ui.components.AppMenu
import com.emmah.inshape.ui.components.ConfirmDialog
import com.emmah.inshape.ui.components.DisplayHeading
import com.emmah.inshape.ui.components.EmptyState
import com.emmah.inshape.ui.components.KeyValueRow
import com.emmah.inshape.ui.components.ListCard
import com.emmah.inshape.ui.components.ListRow
import com.emmah.inshape.ui.components.MenuAction
import com.emmah.inshape.ui.components.OutlineButton
import com.emmah.inshape.ui.components.Page
import com.emmah.inshape.ui.components.Pill
import com.emmah.inshape.ui.components.PushedHeader
import com.emmah.inshape.ui.components.SectionHeader
import com.emmah.inshape.ui.components.TextAction
import com.emmah.inshape.ui.theme.ArtworkWash
import com.emmah.inshape.ui.theme.Dimens
import com.emmah.inshape.ui.theme.InShapeShapes
import com.emmah.inshape.ui.theme.InShapeTheme
import com.emmah.inshape.ui.theme.LightColors
import com.emmah.inshape.ui.theme.shortDate
import java.time.LocalDate

// This screen exposes distinct navigation actions plus the standard layout modifier.
@Suppress("LongParameterList")
@Composable
fun ExerciseScreen(
    id: String,
    sessionItemId: String?,
    data: JournalSnapshot,
    vm: JournalViewModel,
    onEdit: () -> Unit,
    onExercise: (String) -> Unit,
    onWorkout: (String) -> Unit,
    onChart: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onGuide: (String) -> Unit = {}
) {
    val exercise = data.exercises.find { it.id == id }
    val historical = data.items.find { it.id == sessionItemId }
    if (exercise == null &&
        historical == null
    ) {
        Page(modifier, topBar = { PushedHeader(onBack) }) { EmptyState(stringResource(R.string.exercise_missing)) }
        return
    }
    val guide = (historical?.plan?.catalogExerciseId ?: data.programLinks.firstOrNull { it.exerciseId == id }?.catalogExerciseId)
        ?.takeIf { com.emmah.inshape.feature.program.programArtwork(it) != null }
    val photos = data.photos.filter { it.exerciseId == id }
    var removal by remember { mutableStateOf<PhotoAsset?>(null) }
    var linkError by remember { mutableStateOf<String?>(null) }
    Page(modifier, topBar = {
        PushedHeader(onBack, trailingText = true) {
            if (exercise !=
                null
            ) {
                IconToggleButton(exercise.favorite, {
                    vm.write { setExerciseFavorite(exercise.id, it) }
                }) {
                    Icon(
                        if (exercise.favorite) Icons.Outlined.Star else Icons.Outlined.StarBorder,
                        stringResource(R.string.favorite)
                    )
                }
            }
            TextAction(stringResource(R.string.edit), onEdit, icon = Icons.Outlined.Edit, enabled = exercise != null)
        }
    }) {
        DisplayHeading((historical?.name ?: exercise!!.name).exerciseDisplayName(LocalContext.current))
        if (guide != null) {
            OutlineButton(stringResource(R.string.movement_guide), { onGuide(guide) })
        }
        ActionRow {
            listOfNotNull(
                exercise?.muscles?.takeIf { it.isNotBlank() },
                (historical?.category ?: exercise?.category)?.categoryLabel(LocalContext.current)
            ).forEach { Pill(it) }
        }
        ExercisePhotos(
            historical?.equipmentName ?: exercise?.equipmentName.orEmpty(),
            historical?.name ?: exercise!!.name,
            photos,
            vm.container.photos,
            onRemove = { removal = it }
        )
        val none = stringResource(R.string.none)
        SectionHeader(stringResource(R.string.machine_settings))
        Column(verticalArrangement = Arrangement.spacedBy(Dimens.itemGap)) {
            if (historical !=
                null
            ) {
                Text(stringResource(R.string.setup_saved))
                Text(machineSettingsSummary(historical.setup).ifBlank { stringResource(R.string.no_settings_recorded) })
            } else if (exercise!!.settings.none {
                    it.value.isNotBlank() && !it.value.equals(none, ignoreCase = true) &&
                        !it.value.equals("None", ignoreCase = true)
                }
            ) {
                Text(stringResource(R.string.no_settings_recorded), color = InShapeTheme.colors.textSecondary)
            } else {
                ListCard {
                    exercise.settings.filter {
                        it.value.isNotBlank() && !it.value.equals(none, ignoreCase = true) &&
                            !it.value.equals("None", ignoreCase = true)
                    }.forEach { setting ->
                        item {
                            KeyValueRow(setting.label.settingLabel(LocalContext.current), setting.value.settingValue(LocalContext.current))
                        }
                    }
                }
            }
        }
        SectionHeader(stringResource(R.string.notes))
        Column(verticalArrangement = Arrangement.spacedBy(Dimens.itemGap)) {
            val notes = listOfNotNull(exercise?.instructions, exercise?.notes).filter(String::isNotBlank)
            if (notes.isEmpty()) Text(stringResource(R.string.no_notes)) else notes.forEach { Text(it) }
        }
        ExerciseLinks(exercise, linkError, onError = { linkError = it })
        val alternatives = data.exercises.filter { it.id in exercise?.alternatives.orEmpty() }
        if (alternatives.isNotEmpty()) {
            SectionHeader(stringResource(R.string.alternatives))
            ListCard {
                alternatives.forEach { alternative ->
                    item { ListRow(alternative.name, onClick = { onExercise(alternative.id) }) }
                }
            }
        }
        ExerciseHistory(id, data, onChart, onWorkout)
    }
    removal?.let { photo ->
        ConfirmDialog(stringResource(R.string.remove_photo_question), null, stringResource(R.string.remove), destructive = true, {
            vm.write { vm.container.photos.removePhoto(photo.id) }
            removal =
                null
        }, { removal = null })
    }
}

@Composable
internal fun ExercisePhotos(
    equipmentName: String,
    exerciseName: String,
    photos: List<PhotoAsset>,
    store: PhotoStore,
    modifier: Modifier = Modifier,
    onRemove: ((PhotoAsset) -> Unit)? = null
) {
    var selectedId by remember(photos.firstOrNull()?.exerciseId) { mutableStateOf<String?>(null) }
    val selected = photos.find { it.id == selectedId } ?: photos.firstOrNull()
    var fullPhoto by remember { mutableStateOf<PhotoAsset?>(null) }
    var photoMenu by remember { mutableStateOf(false) }
    if (selected != null) {
        Box(modifier.fillMaxWidth()) {
            PhotoImage(
                selected,
                store,
                Modifier.fillMaxWidth().clip(InShapeShapes.card)
                    .clickable(onClickLabel = stringResource(R.string.view_full_photo)) { fullPhoto = selected }
            )
            if (onRemove != null) {
                Box(Modifier.align(Alignment.TopEnd).padding(Dimens.innerSmall)) {
                    Surface(shape = InShapeShapes.pill, color = InShapeTheme.colors.background) {
                        IconButton({ photoMenu = true }, Modifier.size(Dimens.touch)) {
                            Icon(Icons.Outlined.MoreVert, stringResource(R.string.photo_options))
                        }
                    }
                    AppMenu(photoMenu, { photoMenu = false }) {
                        MenuAction(stringResource(R.string.remove_photo), Icons.Outlined.Delete, {
                            photoMenu = false
                            onRemove(selected)
                        }, destructive = true)
                    }
                }
            }
        }
    } else {
        val artwork = equipmentArtwork(equipmentName, exerciseName)?.drawable ?: R.drawable.art_exercises_exercise_equipment
        val painter = painterResource(artwork)
        Image(
            painter,
            stringResource(R.string.exercise_photo),
            modifier.fillMaxWidth().aspectRatio(painter.intrinsicSize.width / painter.intrinsicSize.height)
                .clip(InShapeShapes.card).background(ArtworkWash.Equipment.brush())
        )
    }
    if (photos.size > 1 || (onRemove != null && photos.isNotEmpty())) {
        ActionRow {
            photos.forEach { photo ->
                PhotoImage(
                    photo,
                    store,
                    Modifier.size(Dimens.photoThumbnail).clip(InShapeShapes.field).clickable {
                        selectedId = photo.id
                    }
                )
            }
        }
    }
    fullPhoto?.let { photo ->
        Dialog(
            onDismissRequest = { fullPhoto = null },
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
        ) {
            Column(
                Modifier.fillMaxSize().background(LightColors.ink).safeDrawingPadding(),
                verticalArrangement = Arrangement.spacedBy(Dimens.innerSmall)
            ) {
                IconButton({ fullPhoto = null }, Modifier.size(Dimens.touch)) {
                    Icon(Icons.Outlined.Close, stringResource(R.string.close_photo), tint = LightColors.onInk)
                }
                PhotoImage(photo, store, Modifier.fillMaxWidth().weight(1f), maxSize = 2048)
            }
        }
    }
}

@Composable
private fun ExerciseLinks(exercise: Exercise?, linkError: String?, onError: (String) -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    exercise?.links?.takeIf { it.isNotEmpty() }?.let { links ->
        SectionHeader(stringResource(R.string.links))
        ListCard {
            links.forEach { link ->
                item {
                    val uri = link.url.toUri()
                    val host = uri.host.orEmpty().ifBlank { link.url }
                    ListRow(
                        link.label.ifBlank { host },
                        subtitle = host,
                        trailing = {
                            Icon(
                                Icons.AutoMirrored.Outlined.OpenInNew,
                                null,
                                Modifier.size(Dimens.iconSmall),
                                tint = InShapeTheme.colors.textSecondary
                            )
                        },
                        onClick = {
                            try {
                                context.startActivity(Intent(Intent.ACTION_VIEW, uri))
                            } catch (_: android.content.ActivityNotFoundException) {
                                onError(resources.getString(R.string.link_no_app))
                            } catch (_: SecurityException) {
                                onError(resources.getString(R.string.link_open_failed))
                            }
                        }
                    )
                }
            }
        }
        linkError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
}

@Composable
private fun ExerciseHistory(id: String, data: JournalSnapshot, onChart: () -> Unit, onWorkout: (String) -> Unit) {
    SectionHeader(stringResource(R.string.history), trailing = {
        TextAction(stringResource(R.string.see_chart), onChart, icon = Icons.AutoMirrored.Outlined.ShowChart)
    })
    Column(verticalArrangement = Arrangement.spacedBy(Dimens.itemGap)) {
        val history = data.history.mapNotNull { workout ->
            val items = workout.items.filter { it.row.exerciseId == id && it.hasPerformedWork }
            if (items.isEmpty()) null else workout to items
        }
        if (history.isEmpty()) Text(stringResource(R.string.no_performed_exercise))
        Column {
            history.sortedWith(
                compareByDescending<Pair<Workout, List<WorkoutItem>>> { it.first.row.journalDate }
                    .thenByDescending { it.first.row.createdAt }
            ).take(5).forEach { (workout, items) ->
                Column(
                    Modifier.fillMaxWidth().clickable(onClickLabel = stringResource(R.string.view_workout)) {
                        onWorkout(workout.row.id)
                    }.padding(vertical = Dimens.itemGap)
                ) {
                    Text(
                        LocalDate.parse(workout.row.journalDate).shortDate(),
                        color = InShapeTheme.colors.textSecondary,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    items.forEach { item ->
                        Text(itemSummary(LocalContext.current, item), style = MaterialTheme.typography.titleMedium)
                    }
                }
                HorizontalDivider()
            }
        }
    }
}

@Composable
fun PhotoImage(asset: PhotoAsset, store: PhotoStore, modifier: Modifier = Modifier, maxSize: Int = 1024) {
    val result by key(asset, maxSize, store) {
        produceState<Pair<android.graphics.Bitmap?, Boolean>>(null to false) {
            val thumbnail = try {
                store.thumbnail(asset, maxSize)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            value = thumbnail to (thumbnail == null)
        }
    }
    val (bitmap, failed) = result
    if (bitmap != null) {
        Image(
            bitmap.asImageBitmap(),
            stringResource(R.string.exercise_photo),
            modifier.aspectRatio(bitmap.width.toFloat() / bitmap.height),
            contentScale = ContentScale.Fit
        )
    } else {
        Surface(modifier.aspectRatio(Dimens.PHOTO_ASPECT), color = InShapeTheme.colors.surface) {
            Box(contentAlignment = androidx.compose.ui.Alignment.Center) {
                Text(
                    if (failed) stringResource(R.string.photo_load_failed) else stringResource(R.string.loading_photo)
                )
            }
        }
    }
}
