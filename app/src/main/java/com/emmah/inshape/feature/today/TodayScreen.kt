package com.emmah.inshape.feature.today

import android.text.format.DateFormat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.emmah.inshape.R
import com.emmah.inshape.data.JournalSnapshot
import com.emmah.inshape.data.Routine
import com.emmah.inshape.data.StartSource
import com.emmah.inshape.data.Workout
import com.emmah.inshape.data.parseWorkoutInstant
import com.emmah.inshape.data.weekStart
import com.emmah.inshape.feature.library.routineArtwork
import com.emmah.inshape.feature.library.routineSummary
import com.emmah.inshape.ui.components.ArtworkHeader
import com.emmah.inshape.ui.components.ButtonSize
import com.emmah.inshape.ui.components.ConfirmDialog
import com.emmah.inshape.ui.components.DisplayHeading
import com.emmah.inshape.ui.components.GroupedPanel
import com.emmah.inshape.ui.components.HeaderIconButton
import com.emmah.inshape.ui.components.ListCard
import com.emmah.inshape.ui.components.ListRow
import com.emmah.inshape.ui.components.MainPageHeader
import com.emmah.inshape.ui.components.Page
import com.emmah.inshape.ui.components.PrimaryButton
import com.emmah.inshape.ui.components.ProgressSegments
import com.emmah.inshape.ui.components.ProgressState
import com.emmah.inshape.ui.components.ScreenHeader
import com.emmah.inshape.ui.components.ScrollableEditorSheet
import com.emmah.inshape.ui.components.SectionHeader
import com.emmah.inshape.ui.components.TextAction
import com.emmah.inshape.ui.theme.Dimens
import com.emmah.inshape.ui.theme.InShapeShapes
import com.emmah.inshape.ui.theme.InShapeTheme
import com.emmah.inshape.ui.theme.InShapeType
import com.emmah.inshape.ui.theme.displayedDurationSeconds
import com.emmah.inshape.ui.theme.finnishLocale
import com.emmah.inshape.ui.theme.formatDuration
import com.emmah.inshape.ui.theme.formatElapsed
import com.emmah.inshape.ui.theme.longDate
import com.emmah.inshape.ui.theme.rememberElapsedSeconds
import com.emmah.inshape.ui.theme.shortDate
import com.emmah.inshape.ui.theme.todaySubtitle
import com.emmah.inshape.ui.theme.workoutTime
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle

fun suggestedRoutine(routines: List<Routine>, history: List<Workout>): Routine? = routines.minByOrNull { routine ->
    history.filter {
        it.row.state == "COMPLETED" && it.row.sourceRoutineId == routine.id
    }.maxOfOrNull { LocalDate.parse(it.row.journalDate) }
        ?: LocalDate.MIN
}

internal fun suggestedRoutine(data: JournalSnapshot): Routine? {
    val populatedRoutines = data.routineItems.map { it.routineId }.toSet()
    return suggestedRoutine(data.routines.filter { it.id in populatedRoutines }, data.history)
}

internal class TodayNavigation(
    val onSettings: () -> Unit,
    val onMusic: () -> Unit,
    val onWorkout: (String) -> Unit,
    val onDiscard: (String) -> Unit,
    val onHistoryDay: (LocalDate) -> Unit,
    val onProgram: () -> Unit,
    val onStartProgram: () -> Unit
)

@Composable
internal fun TodayScreen(
    data: JournalSnapshot,
    today: LocalDate,
    navigation: TodayNavigation,
    onStart: (StartSource) -> Unit,
    clock: Clock,
    modifier: Modifier = Modifier,
    nextWorkoutTitle: String? = null,
    healthContext: @Composable () -> Unit = {}
) {
    val uses24Hours = DateFormat.is24HourFormat(LocalContext.current)
    val history = data.history.sortedWith(
        compareByDescending<Workout> {
            it.row.journalDate
        }.thenByDescending { it.row.createdAt }
    )
    val week = weekStart(today)
    val thisWeek = history.filter {
        it.qualifiesForAttendance &&
            LocalDate.parse(it.row.journalDate) in week..today
    }
    val active = data.active
    var startSheet by rememberSaveable { mutableStateOf(false) }
    val routine = suggestedRoutine(data)
    val routineIds = remember(data.routineItems) { data.routineItems.map { it.routineId }.toSet() }
    val availableRoutines = data.routines.filter { it.id in routineIds }
    Page(modifier, topBar = {
        MainPageHeader {
            ScreenHeader(
                stringResource(R.string.today),
                warm = true,
                subtitle = today.todaySubtitle(),
                trailing = {
                    Row {
                        HeaderIconButton(Icons.Outlined.MusicNote, stringResource(R.string.music), navigation.onMusic)
                        HeaderIconButton(Icons.Outlined.Settings, stringResource(R.string.settings), navigation.onSettings)
                    }
                }
            )
        }
    }) {
        if (active == null && nextWorkoutTitle != null) {
            GroupedPanel(Modifier.padding(top = Dimens.itemGap)) {
                DisplayHeading(nextWorkoutTitle, style = InShapeType.warmHeading, mixedCase = true)
                PrimaryButton(
                    stringResource(R.string.start_workout),
                    navigation.onStartProgram,
                    Modifier.fillMaxWidth(),
                    icon = Icons.Outlined.PlayArrow,
                    size = ButtonSize.Large
                )
                TextAction(stringResource(R.string.review_program_workout), navigation.onProgram)
            }
        } else {
            var confirm by rememberSaveable(active?.row?.id) { mutableStateOf(false) }
            val cardActions = if (active == null) {
                Modifier
            } else {
                val resume = stringResource(R.string.resume_workout)
                Modifier.testTag("active-workout-card").combinedClickable(
                    role = Role.Button,
                    onClickLabel = resume,
                    onLongClickLabel = stringResource(R.string.cancel_active_workout),
                    onLongClick = { confirm = true },
                    onClick = { navigation.onWorkout(active.row.id) }
                )
            }
            TodayWorkoutCard(
                data,
                routine,
                active,
                uses24Hours,
                clock,
                onStart,
                modifier = Modifier.padding(top = Dimens.itemGap).then(cardActions)
            )
            if (active != null && confirm) {
                ConfirmDialog(
                    stringResource(R.string.cancel_active_question),
                    stringResource(R.string.cancel_active_message),
                    stringResource(R.string.cancel_active_workout),
                    true,
                    {
                        confirm = false
                        navigation.onDiscard(active.row.id)
                    },
                    { confirm = false },
                    dismissLabel = stringResource(R.string.continue_action)
                )
            }
        }
        if (active == null && (nextWorkoutTitle != null || availableRoutines.isNotEmpty())) {
            TextAction(
                stringResource(R.string.other_routine),
                { startSheet = true },
                Modifier.fillMaxWidth(),
                icon = Icons.Outlined.SwapHoriz
            )
        }
        TodayWeek(week, today, thisWeek, data.preferences.weeklyGoal, navigation.onHistoryDay)
        history.firstOrNull()?.let { last ->
            SectionHeader(stringResource(R.string.last_workout), warm = true)
            ListCard(grouped = true) {
                item {
                    val date = LocalDate.parse(last.row.journalDate)
                    ListRow(
                        last.row.title,
                        subtitle = listOfNotNull(date.shortDate(), last.row.displayedDurationSeconds()?.let(::formatDuration))
                            .joinToString(", "),
                        onClick = { navigation.onWorkout(last.row.id) },
                        titleStyle = MaterialTheme.typography.titleMedium,
                        grouped = true
                    )
                }
            }
        }
        healthContext()
    }
    if (startSheet && active == null) {
        ScrollableEditorSheet(stringResource(R.string.other_routine), { startSheet = false }) {
            ListCard {
                availableRoutines.forEach { saved ->
                    item {
                        val count = data.routineItems.count { it.routineId == saved.id }
                        ListRow(saved.title, subtitle = routineSummary(count, saved.durationMinutes), onClick = {
                            startSheet = false
                            onStart(StartSource.Routine(saved.id))
                        })
                    }
                }
                item {
                    ListRow(stringResource(R.string.empty_workout), onClick = {
                        startSheet = false
                        onStart(StartSource.Empty)
                    })
                }
            }
        }
    }
}

@Composable
private fun TodayWorkoutCard(
    data: JournalSnapshot,
    routine: Routine?,
    active: Workout?,
    uses24Hours: Boolean,
    clock: Clock,
    onStart: (StartSource) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = InShapeTheme.colors
    val recordedStart = active?.row?.start?.takeUnless { active.row.timingNeedsReview }
        ?.let { runCatching { parseWorkoutInstant(it) }.getOrNull() }
    val elapsed by rememberElapsedSeconds(recordedStart, clock)
    GroupedPanel(modifier) {
        val text = colors.text
        val secondary = colors.textSecondary
        if (active != null) {
            ActiveWorkoutContent(active, recordedStart, uses24Hours, elapsed, text, secondary)
            Text(stringResource(R.string.resume_workout), color = text, style = MaterialTheme.typography.labelLarge)
        } else {
            val items = remember(routine, data.routineItems) { data.routineItems.filter { it.routineId == routine?.id } }
            val artwork = remember(items, routine, data.exercises) {
                val exercises = data.exercises.associateBy { it.id }
                if (routine == null) {
                    R.drawable.art_training_strength_barbell
                } else {
                    routineArtwork(items.map { exercises[it.exerciseId] }, routine.durationMinutes)
                }
            }
            ArtworkHeader(
                artwork,
                Dimens.routineArtworkWidth,
                if (artwork ==
                    R.drawable.art_training_strength_barbell
                ) {
                    Dimens.todayStrengthArtworkHeight
                } else {
                    Dimens.todayRoutineArtworkHeight
                },
                cropEnd = artwork != R.drawable.art_training_mobility_mat
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(Dimens.innerSmall)) {
                    if (routine == null) {
                        DisplayHeading(stringResource(R.string.empty_workout), style = InShapeType.warmHeading, mixedCase = true)
                    } else {
                        Text(stringResource(R.string.next_up), color = secondary, style = MaterialTheme.typography.labelSmall)
                        DisplayHeading(routine.title, style = InShapeType.warmHeading, mixedCase = true)
                        Text(
                            routineSummary(items.size, routine.durationMinutes),
                            color = secondary,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }
            PrimaryButton(
                stringResource(R.string.start_workout),
                { onStart(routine?.let { StartSource.Routine(it.id) } ?: StartSource.Empty) },
                Modifier.fillMaxWidth(),
                icon = Icons.Outlined.PlayArrow,
                size = ButtonSize.Large
            )
        }
    }
}

@Composable
private fun ActiveWorkoutContent(
    active: Workout,
    recordedStart: Instant?,
    uses24Hours: Boolean,
    elapsed: Long?,
    text: Color,
    secondary: Color
) {
    ArtworkHeader(
        R.drawable.art_training_motion_dark.takeIf { recordedStart != null },
        Dimens.todayMotionWidth,
        Dimens.rowMinTwoLine,
        mirror = true
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(Dimens.innerSmall)) {
            DisplayHeading(active.row.title, style = InShapeType.warmHeading, color = text, mixedCase = true)
            if (elapsed != null) {
                Text(formatElapsed(elapsed), color = InShapeTheme.colors.currentSetText, style = InShapeType.summaryValue)
            } else {
                Text(
                    stringResource(R.string.started_at, LocalDate.parse(active.row.journalDate).shortDate()),
                    color = secondary,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
    }
    ProgressSegments(
        active.items.map {
            when {
                it.row.disposition == "DONE" -> ProgressState.Done
                it.row.id == active.row.currentItemId -> ProgressState.Current
                else -> ProgressState.Pending
            }
        },
        stringResource(R.string.exercise_completion, active.doneCount, active.items.size)
    )
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Dimens.inner),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            stringResource(R.string.exercise_completion, active.doneCount, active.items.size),
            Modifier.weight(1f),
            color = secondary,
            style = MaterialTheme.typography.bodyMedium
        )
        if (recordedStart != null) {
            Text(
                stringResource(R.string.started_at, recordedStart.workoutTime(ZoneId.of(active.row.zoneId), uses24Hours)),
                color = secondary,
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}

@Composable
private fun TodayWeek(week: LocalDate, today: LocalDate, thisWeek: List<Workout>, weeklyGoal: Int?, onDay: (LocalDate) -> Unit) {
    val colors = InShapeTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(Dimens.itemGap)) {
        Row(
            Modifier.fillMaxWidth().padding(top = Dimens.sectionGap - Dimens.itemGap),
            horizontalArrangement = Arrangement.spacedBy(Dimens.itemGap)
        ) {
            Text(
                stringResource(R.string.this_week),
                Modifier.weight(1f).alignByBaseline().semantics { heading() },
                style = InShapeType.warmSection
            )
            if (weeklyGoal != null) {
                Text(
                    stringResource(R.string.count_of_total, thisWeek.size, weeklyGoal),
                    Modifier.alignByBaseline(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary
                )
            }
        }
        GroupedPanel(contentPadding = PaddingValues(Dimens.innerSmall)) {
            Row(Modifier.fillMaxWidth()) {
                for (day in 0..6) {
                    val date = week.plusDays(day.toLong())
                    val done = thisWeek.any { it.row.journalDate == date.toString() }
                    TodayWeekDay(date, done, date == today) { onDay(date) }
                }
            }
        }
    }
}

@Composable
private fun RowScope.TodayWeekDay(date: LocalDate, done: Boolean, isToday: Boolean, onClick: () -> Unit) {
    val colors = InShapeTheme.colors
    val status = stringResource(if (done) R.string.workout_recorded else R.string.no_workout)
    val today = if (isToday) ", " + stringResource(R.string.today_lowercase) else ""
    val description = stringResource(R.string.day_workout_status, date.longDate(), status, today)
    Column(
        Modifier.weight(1f).heightIn(min = Dimens.touch).clickable(
            role = Role.Button,
            onClickLabel = stringResource(R.string.open_history_day),
            onClick = onClick
        ).semantics { contentDescription = description },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Dimens.innerTiny)
    ) {
        Surface(
            Modifier.size(Dimens.weekCircle),
            InShapeShapes.pill,
            color = if (done) colors.ink else Color.Transparent,
            border = when {
                done -> null
                isToday -> BorderStroke(Dimens.ring, colors.currentSet)
                else -> BorderStroke(Dimens.line, colors.markRing)
            }
        ) {
            Box(contentAlignment = Alignment.Center) {
                if (done) {
                    Icon(
                        Icons.Outlined.Check,
                        null,
                        Modifier.size(Dimens.iconSmall),
                        tint = colors.onInk
                    )
                }
            }
        }
        Text(
            date.dayOfWeek.getDisplayName(
                TextStyle.SHORT,
                finnishLocale
            ),
            style = if (isToday) InShapeType.navSelected else InShapeType.nav,
            color = if (isToday) colors.text else colors.textSecondary
        )
    }
}
