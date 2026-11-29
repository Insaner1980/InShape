package com.emmah.inshape.feature.progress

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import com.emmah.inshape.R
import com.emmah.inshape.data.MeasurementBasis
import com.emmah.inshape.ui.components.DisclosureRow
import com.emmah.inshape.ui.components.KeyValueRow
import com.emmah.inshape.ui.components.ResponsiveRow
import com.emmah.inshape.ui.theme.Dimens
import com.emmah.inshape.ui.theme.InShapeTheme
import com.emmah.inshape.ui.theme.InShapeType
import com.emmah.inshape.ui.theme.axisDate
import com.emmah.inshape.ui.theme.decimalDisplay
import com.emmah.inshape.ui.theme.finnishLocale
import com.emmah.inshape.ui.theme.formatDuration
import com.emmah.inshape.ui.theme.shortDate
import java.time.LocalDate
import java.time.format.TextStyle
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// Slot content: siblings use the caller's layout and spacing, so there is no single modifier root.
@Suppress("ModifierMissing", "ktlint:compose:modifier-missing-check")
@Composable
fun ColumnScope.ExerciseChart(points: List<MetricPoint>, basis: MeasurementBasis) {
    val colors = InShapeTheme.colors
    var showData by remember { mutableStateOf(false) }
    val values = points.mapNotNull { it.value?.toFloat() }
    if (values.isEmpty()) {
        Text(stringResource(R.string.no_comparison_data), style = MaterialTheme.typography.bodySmall)
    } else {
        // Duration points are stored in seconds. The midpoint is at least one minute from the endpoints.
        val timed = basis == MeasurementBasis.Time
        val step = if (timed) 120f else 5f
        val low = max(0f, floor(values.min() / step) * step - step)
        val high = max(low + step, ceil(values.max() / step) * step)
        val lastRecorded = points.indexOfLast { it.value != null }
        Row {
            Column(Modifier.height(Dimens.chartExercise), verticalArrangement = Arrangement.SpaceBetween) {
                listOf(high, (high + low) / 2, low).forEach { tick ->
                    Text(
                        if (timed) formatDuration(tick.toLong()) else tick.toString().removeSuffix(".0").decimalDisplay(),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary
                    )
                }
            }
            Column(Modifier.weight(1f)) {
                val chartDescription = stringResource(R.string.exercise_chart_description, stringResource(basis.unitLabel))
                Canvas(
                    Modifier.fillMaxWidth().height(Dimens.chartExercise).padding(Dimens.innerSmall).semantics {
                        contentDescription = chartDescription
                    }
                ) {
                    fun x(index: Int) = pointFraction(index, points.lastIndex) * size.width
                    fun y(value: Float) = size.height - (value - low) / (high - low) * size.height
                    drawChartGrid(colors.divider)
                    points.forEachIndexed { index, point ->
                        val value = point.value?.toFloat() ?: return@forEachIndexed
                        val previous = points.getOrNull(index - 1)?.value?.toFloat()
                        if (previous != null) {
                            drawLine(
                                colors.ink,
                                Offset(x(index - 1), y(previous)),
                                Offset(x(index), y(value)),
                                Dimens.chartLine.toPx(),
                                cap = StrokeCap.Round
                            )
                        }
                        val isolated = previous == null && points.getOrNull(index + 1)?.value == null
                        if (index != lastRecorded && (points.size <= 5 || isolated)) {
                            drawCircle(colors.ink, Dimens.ring.toPx(), Offset(x(index), y(value)))
                        }
                    }
                    val latest = Offset(x(lastRecorded), y(checkNotNull(points[lastRecorded].value).toFloat()))
                    val radius = Dimens.chartDot.toPx()
                    drawCircle(colors.ink, radius, latest)
                    drawCircle(colors.surface, radius - Dimens.chartOutline.toPx(), latest)
                }
                ExerciseChartDates(points)
            }
        }
    }
    if (points.isNotEmpty()) {
        DisclosureRow(stringResource(R.string.values), showData, { showData = !showData })
        if (showData) {
            points.forEach { point ->
                KeyValueRow(
                    point.date.axisDate(),
                    point.value?.let { basis.progressValue(LocalContext.current, it) } ?: stringResource(R.string.not_recorded),
                    numeric = true,
                    modifier = Modifier.semantics(mergeDescendants = true) {}
                )
            }
        }
    }
}

private fun pointFraction(index: Int, lastIndex: Int): Float = if (lastIndex == 0) .5f else index.toFloat() / lastIndex

@Composable
private fun ExerciseChartDates(points: List<MetricPoint>) {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.bodySmall
    val color = InShapeTheme.colors.textSecondary
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = constraints.maxWidth
        val inset = with(density) { Dimens.innerSmall.roundToPx() }
        val count = minOf(points.size, if (density.fontScale < 1.3f) 5 else 2)
        val labels = List(count) { label -> label * points.lastIndex / (count - 1).coerceAtLeast(1) }
            .distinctBy { points[it].date }
            .map { index ->
                val date = points[index].date.axisDate()
                val labelWidth = measurer.measure(date, style, softWrap = false).size.width
                val center = inset + pointFraction(index, points.lastIndex) * (width - 2 * inset)
                val left = (center - labelWidth / 2f).roundToInt().coerceIn(0, (width - labelWidth).coerceAtLeast(0))
                Triple(date, left, labelWidth)
            }
        if (labels.zipWithNext().all { (left, right) -> left.second + left.third + inset <= right.second }) {
            labels.forEach { (date, left, _) ->
                Text(date, Modifier.offset { IntOffset(left, 0) }, style = style, color = color)
            }
        } else {
            ResponsiveRow {
                Text(labels.first().first, Modifier.weight(1f), style = style, color = color)
                Text(labels.last().first, style = style, color = color)
            }
        }
    }
}

@Composable
internal fun AttendanceChart(weeks: List<WeekCount>, dates: List<LocalDate>, goal: Int?, modifier: Modifier = Modifier) {
    val colors = InShapeTheme.colors
    val singleWeek = weeks.singleOrNull { it.count == dates.size }?.week
    val days = remember(singleWeek) { singleWeek?.let { monday -> List(7) { monday.plusDays(it.toLong()) } } }
    val counts = remember(days, dates, weeks) {
        if (days == null) {
            weeks.map { it.count }
        } else {
            val byDate = dates.groupingBy { it }.eachCount()
            days.map { byDate[it] ?: 0 }
        }
    }
    val resources = LocalResources.current
    val description = if (days == null) {
        stringResource(R.string.weekly_counts_description)
    } else {
        days.mapIndexedNotNull { index, date ->
            val count = counts[index]
            if (count == 0) null else date.shortDate() + ", " + resources.getQuantityString(R.plurals.workout_count, count, count)
        }.joinToString(". ")
    }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Dimens.innerTiny)) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                if (days == null) {
                    stringResource(R.string.by_week)
                } else {
                    stringResource(R.string.chart_date_range, days.first().axisDate(), days.last().axisDate())
                },
                style = MaterialTheme.typography.labelLarge
            )
            if (goal != null) {
                Text(
                    if (days == null) {
                        stringResource(R.string.chart_goal, goal)
                    } else {
                        stringResource(R.string.week_goal_progress, dates.size, goal)
                    },
                    style = InShapeType.navSelected,
                    color = colors.textSecondary
                )
            }
        }
        AttendanceBars(counts, goal.takeIf { days == null }, description)
        if (days != null) {
            Row(Modifier.fillMaxWidth()) {
                days.forEachIndexed { index, date ->
                    Text(
                        date.dayOfWeek.getDisplayName(TextStyle.SHORT, finnishLocale),
                        Modifier.weight(1f),
                        textAlign = TextAlign.Center,
                        style = InShapeType.navSelected,
                        color = if (counts[index] > 0) colors.text else colors.textSecondary
                    )
                }
            }
        } else {
            ResponsiveRow {
                Text(weeks.first().week.axisDate(), Modifier.weight(1f), style = InShapeType.nav, color = colors.textSecondary)
                Text(stringResource(R.string.this_week), style = InShapeType.nav, color = colors.textSecondary)
            }
        }
    }
}

@Composable
private fun AttendanceBars(counts: List<Int>, goal: Int?, description: String) {
    val colors = InShapeTheme.colors
    val maximum = maxOf(counts.max(), goal ?: 0, 1)
    val textMeasurer = rememberTextMeasurer()
    val labelStyle = InShapeType.navSelected.copy(color = colors.text)
    val labels = remember(counts, textMeasurer, labelStyle) {
        if (counts.size > 12) {
            emptyMap()
        } else {
            counts.filter { it > 0 }.distinct().associateWith {
                textMeasurer.measure(it.toString(), labelStyle)
            }
        }
    }
    val reveal = remember(counts, goal) { Animatable(0f) }
    LaunchedEffect(reveal) { reveal.animateTo(1f, tween(durationMillis = 650, easing = FastOutSlowInEasing)) }
    Canvas(Modifier.fillMaxWidth().height(Dimens.chartAttendance).semantics { contentDescription = description }) {
        val slot = size.width / counts.size
        val barWidth = min(Dimens.weekCircle.toPx(), slot * .60f)
        val bottom = size.height - Dimens.ring.toPx()
        val labelGap = Dimens.innerTiny.toPx()
        val topMargin = (labels.values.maxOfOrNull { it.size.height } ?: 0) + labelGap
        val plotHeight = (bottom - topMargin).coerceAtLeast(1f)
        val fill = Brush.verticalGradient(listOf(colors.currentSet, lerp(colors.currentSet, colors.surface, .38f)))
        val grid = colors.markRing.copy(alpha = .45f)
        drawLine(grid, Offset(0f, bottom), Offset(size.width, bottom), Dimens.line.toPx())
        val guideY = bottom - plotHeight * (goal?.toFloat()?.div(maximum) ?: .5f)
        drawLine(
            grid,
            Offset(0f, guideY),
            Offset(size.width, guideY),
            Dimens.line.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(Dimens.innerTiny.toPx(), Dimens.innerTiny.toPx()))
        )
        counts.forEachIndexed { index, count ->
            val x = (index + .5f) * slot
            if (count == 0) {
                drawLine(
                    colors.markRing,
                    Offset(x - barWidth / 4, bottom),
                    Offset(x + barWidth / 4, bottom),
                    Dimens.ring.toPx(),
                    cap = StrokeCap.Round
                )
            } else {
                val delay = .16f * index / counts.lastIndex.coerceAtLeast(1)
                val progress = ((reveal.value - delay) / (1f - delay)).coerceIn(0f, 1f)
                val height = plotHeight * count / maximum * progress
                val top = bottom - height
                drawRoundRect(
                    fill,
                    Offset(x - barWidth / 2, top),
                    Size(barWidth, height),
                    CornerRadius(min(barWidth / 2, Dimens.chartGap.toPx()))
                )
                labels[count]?.takeIf { it.size.width + labelGap < slot }?.let { label ->
                    drawText(label, topLeft = Offset(x - label.size.width / 2f, top - label.size.height - labelGap), alpha = progress)
                }
            }
        }
    }
}

private fun DrawScope.drawChartGrid(color: Color) {
    listOf(0f, size.height / 2, size.height).forEach { y ->
        drawLine(color, Offset(0f, y), Offset(size.width, y), Dimens.line.toPx())
    }
}

@Composable
fun ExerciseSparkline(points: List<MetricPoint>, modifier: Modifier = Modifier, latestCenter: Color? = null) {
    if (points.size < 2) return
    val values = points.mapNotNull { it.value?.toFloat() }
    val low = values.minOrNull() ?: return
    val span = values.max() - low
    val latest = if (latestCenter != null) points.indexOfLast { it.value != null } else -1
    val colors = InShapeTheme.colors
    Canvas(modifier.size(Dimens.sparklineWidth, Dimens.sparklineHeight)) {
        val radius = Dimens.ring.toPx()
        val dot = if (latestCenter != null) Dimens.innerTiny.toPx() else radius
        fun point(index: Int, value: Float) = Offset(
            dot + index * (size.width - 2 * dot) / points.lastIndex,
            if (span == 0f) size.height / 2 else size.height - dot - (value - low) / span * (size.height - 2 * dot)
        )
        points.forEachIndexed { index, metricPoint ->
            val value = metricPoint.value?.toFloat() ?: return@forEachIndexed
            val previous = points.getOrNull(index - 1)?.value?.toFloat()
            if (previous != null) {
                drawLine(
                    colors.ink,
                    point(index - 1, previous),
                    point(index, value),
                    radius,
                    StrokeCap.Round
                )
            } else if (index != latest && (latestCenter != null || points.getOrNull(index + 1)?.value == null)) {
                drawCircle(colors.ink, radius, point(index, value))
            }
            if (index == latest && latestCenter != null) {
                val center = point(index, value)
                drawCircle(colors.ink, dot, center)
                drawCircle(latestCenter, dot - Dimens.chartOutline.toPx(), center)
            }
        }
    }
}
