package com.emmah.inshape.reminders

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.Data
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import com.google.common.util.concurrent.Futures
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], manifest = Config.NONE)
class ScheduleChangeReceiverTest {
    @Test fun receiversHandReminderDeliveryAndReschedulingToWorkers() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val requests = mutableListOf<Data>()
        val factory = object : WorkerFactory() {
            override fun createWorker(appContext: Context, workerClassName: String, workerParameters: WorkerParameters): ListenableWorker {
                assertEquals(ReminderRetryWorker::class.java.name, workerClassName)
                return object : ListenableWorker(appContext, workerParameters) {
                    override fun startWork() = Futures.immediateFuture(Result.success()).also { requests.add(inputData) }
                }
            }
        }
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder().setExecutor(SynchronousExecutor()).setWorkerFactory(factory).build()
        )
        try {
            ReminderReceiver().onReceive(context, Intent().setData(Uri.parse("inshape-reminder:one")))
            ScheduleChangeReceiver().onReceive(context, Intent(Intent.ACTION_MY_PACKAGE_REPLACED))
            assertEquals(listOf("one", null), requests.map { it.getString("occurrence") })
            assertEquals(listOf(false, true), requests.map { it.getBoolean("reschedule", false) })
        } finally {
            WorkManagerTestInitHelper.closeWorkDatabase()
        }
    }

    @Test fun unrelatedAndMissingActionsDoNotScheduleWork() {
        val context = object : ContextWrapper(null) {
            override fun getApplicationContext(): Context = error("Unexpected scheduling")
        }
        val receiver = ScheduleChangeReceiver()
        receiver.onReceive(context, Intent("com.emmah.inshape.UNRELATED"))
        receiver.onReceive(context, Intent())
    }
}
