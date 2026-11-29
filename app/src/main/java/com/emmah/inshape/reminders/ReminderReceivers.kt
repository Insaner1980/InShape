package com.emmah.inshape.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteException
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.emmah.inshape.InShapeApplication
import com.emmah.inshape.feature.workout.ActiveWorkoutNotifier
import com.emmah.inshape.feature.workout.activeNotice
import com.emmah.inshape.widget.WidgetUpdater

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        enqueueReminder(context, occurrence = intent.data?.schemeSpecificPart)
    }
}

class ScheduleChangeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_MY_PACKAGE_REPLACED -> Unit

            else -> return
        }
        WidgetUpdater.enqueue(context)
        enqueueReminder(context, reschedule = true)
    }
}

private fun enqueueReminder(context: Context, occurrence: String? = null, reschedule: Boolean = false) {
    WorkManager.getInstance(context).enqueueUniqueWork(
        "reminder-retry-${occurrence ?: reschedule}",
        if (reschedule) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.KEEP,
        OneTimeWorkRequestBuilder<ReminderRetryWorker>()
            .setInputData(workDataOf(OCCURRENCE to occurrence, RESCHEDULE to reschedule))
            .build()
    )
}

private suspend fun reconcileReminder(context: Context, occurrence: String?, reschedule: Boolean) {
    val container = (context as InShapeApplication).container
    ReminderScheduler(context).reconcile(occurrence = occurrence, reschedule = reschedule) {
        val snapshot = container.repository.snapshot()
        if (reschedule && container.integrationsEnabled) {
            ActiveWorkoutNotifier(context).reconcile(snapshot.activeNotice())
        }
        snapshot.preferences
    }
}

class ReminderRetryWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = try {
        reconcileReminder(applicationContext, inputData.getString(OCCURRENCE), inputData.getBoolean(RESCHEDULE, false))
        Result.success()
    } catch (_: SQLiteException) {
        Result.retry()
    }
}

private const val OCCURRENCE = "occurrence"
private const val RESCHEDULE = "reschedule"
