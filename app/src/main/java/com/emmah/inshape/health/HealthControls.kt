package com.emmah.inshape.health

import android.content.Intent
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.emmah.inshape.AppContainer
import com.emmah.inshape.JournalViewModel
import com.emmah.inshape.R
import com.emmah.inshape.data.JournalSnapshot
import com.emmah.inshape.data.Preferences
import com.emmah.inshape.data.Workout
import com.emmah.inshape.ui.components.ConfirmDialog
import com.emmah.inshape.ui.components.InShapeCard
import com.emmah.inshape.ui.components.InShapeSwitch
import com.emmah.inshape.ui.components.KeyValueRow
import com.emmah.inshape.ui.components.ListCard
import com.emmah.inshape.ui.components.ListRow
import com.emmah.inshape.ui.components.OutlineButton
import com.emmah.inshape.ui.components.ResponsiveRow
import com.emmah.inshape.ui.components.SectionHeader
import com.emmah.inshape.ui.components.SelectField
import com.emmah.inshape.ui.components.TextAction
import com.emmah.inshape.ui.theme.Dimens
import com.emmah.inshape.ui.theme.InShapeTheme
import com.emmah.inshape.ui.theme.formatDuration
import com.emmah.inshape.ui.theme.workoutTime
import java.time.ZonedDateTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive

// Slot content: siblings use the caller's layout and spacing, so there is no single modifier root.
@Suppress("ModifierMissing", "ktlint:compose:modifier-missing-check")
@Composable
internal fun ColumnScope.HealthSettings(
    data: JournalSnapshot,
    vm: JournalViewModel,
    isAvailable: () -> Boolean = {
        vm.container.integrationsEnabled && vm.container.healthGateway.availability() == HealthConnectClient.SDK_AVAILABLE
    },
    readGrants: suspend () -> Set<String> = vm.container.healthGateway::grants
) {
    val context = LocalContext.current
    var refreshGeneration by remember { mutableIntStateOf(0) }
    var settingsOpenFailed by remember { mutableStateOf(false) }
    var heldRemoval by remember { mutableStateOf<String?>(null) }
    val available = isAvailable()
    var grants by remember(available, refreshGeneration) { mutableStateOf<Set<String>?>(null) }
    var refreshFailed by remember(available, refreshGeneration) { mutableStateOf(false) }
    val latestReadGrants by rememberUpdatedState(readGrants)
    LaunchedEffect(available, refreshGeneration) {
        if (!available) return@LaunchedEffect
        try {
            val currentGrants = latestReadGrants()
            coroutineContext.ensureActive()
            grants = currentGrants
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            coroutineContext.ensureActive()
            refreshFailed = true
        }
    }
    val hasHeartRateAccess = data.preferences.readHeartRate && grants?.contains(HealthCapability.HEART.permission) == true
    var sources by remember(hasHeartRateAccess, refreshGeneration) { mutableStateOf(emptyList<String>()) }
    var sourcesFailed by remember(hasHeartRateAccess, refreshGeneration) { mutableStateOf(false) }
    LaunchedEffect(hasHeartRateAccess, refreshGeneration) {
        if (!hasHeartRateAccess) return@LaunchedEffect
        try {
            val health = vm.container.healthGateway.readContext(Preferences(readHeartRate = true), ZonedDateTime.now(vm.container.clock))
            coroutineContext.ensureActive()
            sources = health.heartSources
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            coroutineContext.ensureActive()
            sourcesFailed = true
        }
    }
    val request =
        rememberLauncherForActivityResult(
            PermissionController.createRequestPermissionResultContract()
        ) {
            refreshGeneration++
            vm.container.onForeground()
        }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refreshGeneration++ }
    SectionHeader(stringResource(R.string.health_connect))
    if (!available) {
        Text(
            stringResource(R.string.not_available_on_phone),
            style = MaterialTheme.typography.bodyMedium,
            color = InShapeTheme.colors.textSecondary
        )
    }
    HealthCapabilitiesCard(data.preferences, vm, available, grants, refreshFailed, { request.launch(it) }) {
        try {
            context.startActivity(Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS))
            settingsOpenFailed = false
        } catch (_: android.content.ActivityNotFoundException) {
            settingsOpenFailed = true
        }
    }
    if (available && hasHeartRateAccess && sources.isNotEmpty()) {
        SelectField(
            stringResource(R.string.heart_rate_source),
            data.preferences.heartRateSource
                ?: if (sources.size ==
                    1
                ) {
                    sources.single()
                } else {
                    stringResource(R.string.choose_source)
                },
            sources,
            { source ->
                vm.write {
                    updatePreferences(snapshot().preferences.copy(heartRateSource = source))
                }
            }
        )
    }
    if (data.outbox.isNotEmpty()) {
        Text(
            stringResource(R.string.pending_health_operations, data.outbox.size),
            style = MaterialTheme.typography.bodySmall
        )
        data.outbox.mapNotNull {
            it.error
        }.distinct().forEach {
            Text(it, style = MaterialTheme.typography.bodySmall, color = InShapeTheme.colors.error)
        }
        OutlineButton(stringResource(R.string.retry_operations), {
            HealthSyncWorker.enqueue(context, retryNow = true)
        }, enabled = available)
        if (available && data.outbox.any { it.operation == "DELETE" } &&
            grants?.contains(HealthCapability.SHARE.permission) == false
        ) {
            OutlineButton(stringResource(R.string.allow_removals), {
                request.launch(setOf(HealthCapability.SHARE.permission))
            })
        }
    }
    if (data.healthStates.any {
            it.restoredHold
        }
    ) {
        Text(
            stringResource(R.string.health_hold_message),
            style = MaterialTheme.typography.bodySmall
        )
    }
    data.healthStates.filter { it.status == "REMOVAL_HELD" }.forEach { state ->
        Text(
            stringResource(R.string.health_removal_confirmation_needed, state.workoutId),
            style = MaterialTheme.typography.bodySmall
        )
        TextAction(stringResource(R.string.remove_previous_shared), {
            heldRemoval = state.workoutId
        }, enabled = available, color = InShapeTheme.colors.error, icon = Icons.Outlined.Delete)
    }
    if (available && (refreshFailed || sourcesFailed)) {
        Text(
            stringResource(R.string.health_unreachable),
            style = MaterialTheme.typography.bodySmall,
            color = InShapeTheme.colors.error
        )
    }
    if (settingsOpenFailed) {
        Text(
            stringResource(R.string.open_android_health_settings),
            style = MaterialTheme.typography.bodySmall,
            color = InShapeTheme.colors.error
        )
    }
    heldRemoval?.let { id ->
        ConfirmDialog(
            stringResource(R.string.remove_old_shared_question),
            stringResource(R.string.remove_health_old_message),
            stringResource(R.string.confirm_removal),
            destructive = true,
            {
                heldRemoval =
                    null
                vm.write { vm.container.healthSharing.removeShared(id) }
            },
            { heldRemoval = null }
        )
    }
}

@Composable
private fun HealthCapabilitiesCard(
    preferences: Preferences,
    vm: JournalViewModel,
    available: Boolean,
    grants: Set<String>?,
    refreshFailed: Boolean,
    requestPermission: (Set<String>) -> Unit,
    openSettings: () -> Unit
) {
    val capabilities = HealthCapability.entries.filter { available || it.enabled(preferences) }
    if (capabilities.isEmpty()) return
    ListCard {
        capabilities.forEach { capability ->
            item {
                val requested = capability.enabled(preferences)
                val grant = grants?.contains(capability.permission)
                val effective = requested && grant == true
                val needsGrant = requested && grant == false
                val statusText = stringResource(
                    when {
                        !available || refreshFailed -> R.string.health_capability_unavailable
                        grant == null -> R.string.health_permission_checking
                        needsGrant -> R.string.permission_needed
                        effective -> R.string.health_capability_enabled
                        else -> R.string.health_capability_disabled
                    }
                )
                val label = stringResource(capability.label)
                val setPreference: (Boolean) -> Unit = { checked ->
                    vm.write { updatePreferences(capability.change(snapshot().preferences, checked)) }
                }
                ListRow(
                    if (capability == HealthCapability.HEART) stringResource(R.string.latest_heart_rate) else label,
                    titleStyle = MaterialTheme.typography.bodyLarge,
                    subtitle = statusText,
                    trailing = {
                        InShapeSwitch(
                            effective,
                            { checked ->
                                setPreference(checked)
                                if (checked && grant == false) {
                                    requestPermission(setOf(capability.permission))
                                }
                            },
                            label,
                            Modifier.semantics { stateDescription = statusText },
                            enabled = grant != null && !needsGrant
                        )
                    }
                )
                if (requested && !effective) {
                    ResponsiveRow {
                        if (needsGrant) {
                            val requestLabel = stringResource(R.string.health_allow_named_access, label)
                            TextAction(
                                stringResource(R.string.allow_access),
                                { requestPermission(setOf(capability.permission)) },
                                Modifier.semantics { contentDescription = requestLabel },
                                icon = Icons.Outlined.LockOpen
                            )
                        }
                        val disableLabel = stringResource(R.string.health_disable_named_access, label)
                        TextAction(
                            stringResource(R.string.health_disable_access),
                            { setPreference(false) },
                            Modifier.semantics { contentDescription = disableLabel }
                        )
                    }
                }
            }
        }
        if (available) {
            item {
                ListRow(stringResource(R.string.manage_health), titleStyle = MaterialTheme.typography.bodyLarge, onClick = openSettings)
            }
        }
    }
}

// Slot content: siblings use the caller's layout and spacing, so there is no single modifier root.
@Suppress("ModifierMissing", "ktlint:compose:modifier-missing-check")
@Composable
fun HealthToday(preferences: Preferences, container: AppContainer) {
    val readsEnabled = preferences.readSteps || preferences.readSleep || preferences.readHeartRate
    if (!container.integrationsEnabled || !readsEnabled) {
        return
    }
    var context by remember(preferences.readSteps, preferences.readSleep, preferences.readHeartRate, preferences.heartRateSource) {
        mutableStateOf<HealthContext?>(null)
    }
    var generation by remember { mutableIntStateOf(0) }
    val uses24Hours = DateFormat.is24HourFormat(LocalContext.current)
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { generation++ }
    LaunchedEffect(
        preferences.readSteps,
        preferences.readSleep,
        preferences.readHeartRate,
        preferences.heartRateSource,
        generation
    ) {
        try {
            context = container.healthGateway.readContext(preferences, ZonedDateTime.now(container.clock))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            context = null
        }
    }
    val values = listOfNotNull(
        context?.steps?.let { stringResource(R.string.steps_today) to it.toString() },
        context?.sleepSeconds?.let { stringResource(R.string.sleep_last_night) to formatDuration(it) },
        context?.heart?.let { sample ->
            stringResource(R.string.heart_rate) to
                pluralStringResource(
                    R.plurals.heart_rate_at_time,
                    sample.beats.toInt(),
                    sample.beats,
                    sample.time.workoutTime(container.clock.zone, uses24Hours)
                )
        }
    ).take(2)
    if (values.isNotEmpty()) {
        InShapeCard(color = InShapeTheme.colors.surface, inset = true, gap = Dimens.zero) {
            values.forEach { (label, value) -> KeyValueRow(label, value, numeric = true) }
        }
    }
}

@Composable
fun WorkoutHealthControls(workout: Workout, data: JournalSnapshot, vm: JournalViewModel, modifier: Modifier = Modifier) {
    val id = workout.row.id
    val state = data.healthStates.find { it.workoutId == id }
    if (state == null && !data.preferences.shareWorkouts) return
    var remove by remember { mutableStateOf(false) }
    var reconcile by remember { mutableStateOf(false) }
    val readPermission = HealthPermission.getReadPermission(ExerciseSessionRecord::class)
    val request =
        rememberLauncherForActivityResult(
            PermissionController.createRequestPermissionResultContract()
        ) { result ->
            if (readPermission in result) vm.write { vm.container.healthSharing.reconcile(id) }
        }
    InShapeCard(modifier) {
        SectionHeader(stringResource(R.string.health_connect))
        Text(
            state?.error
                ?: if (state?.restoredHold ==
                    true
                ) {
                    stringResource(R.string.sharing_on_hold)
                } else {
                    state?.status?.lowercase()?.replace('_', ' ')
                        ?: stringResource(R.string.not_shared)
                }
        )
        if (!HealthSharing.eligible(
                workout
            )
        ) {
            Text(
                stringResource(R.string.sharing_needs_timing)
            )
        }
        if (state?.status == "SHARE_UNCONFIRMED" || state?.platformId != null ||
            (state?.acknowledgedRevision ?: 0) > 0
        ) {
            TextAction(stringResource(R.string.remove_shared_copy), {
                remove = true
            }, color = InShapeTheme.colors.error, icon = Icons.Outlined.Delete)
        }
        if (state?.restoredHold == true && data.preferences.shareWorkouts &&
            HealthSharing.eligible(workout)
        ) {
            OutlineButton(stringResource(R.string.reconcile_workout), {
                reconcile =
                    true
            })
        }
    }
    if (remove) {
        ConfirmDialog(
            stringResource(R.string.remove_shared_question),
            stringResource(R.string.remove_health_message),
            stringResource(R.string.remove_shared_copy),
            destructive = true,
            {
                remove =
                    false
                vm.write { vm.container.healthSharing.removeShared(id) }
            },
            { remove = false }
        )
    }
    if (reconcile) {
        ConfirmDialog(
            stringResource(R.string.reconcile_question),
            stringResource(R.string.reconcile_health_message),
            stringResource(R.string.continue_action),
            destructive = false,
            {
                reconcile =
                    false
                request.launch(setOf(readPermission))
            },
            { reconcile = false }
        )
    }
}
