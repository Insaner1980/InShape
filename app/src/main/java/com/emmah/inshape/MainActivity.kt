package com.emmah.inshape

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.lifecycle.lifecycleScope
import com.emmah.inshape.navigation.AppNavigation
import com.emmah.inshape.ui.theme.ActivityTheme
import com.emmah.inshape.ui.theme.withFinnishLocale
import com.emmah.inshape.widget.InShapeWidgetReceiver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

open class MainActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase.withFinnishLocale())
    }

    protected open val allowWorkoutStart = false
    private var entryAction by mutableStateOf<Pair<String, Long>?>(null)
    private var entryWorkoutId by mutableStateOf<String?>(null)
    private var entrySequence = 0L

    // Optional preview publication can fail inside Glance or the launcher without blocking the app.
    @Suppress("TooGenericExceptionCaught")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 35 && savedInstanceState == null) {
            lifecycleScope.launch {
                try {
                    GlanceAppWidgetManager(this@MainActivity).setWidgetPreviews(InShapeWidgetReceiver::class)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    android.util.Log.w("InShape", "Widget preview could not be published", failure)
                }
            }
        }
        if (savedInstanceState == null) {
            acceptIntent(intent)
        } else {
            entrySequence = savedInstanceState.getLong(ENTRY_SEQUENCE)
            entryAction = savedInstanceState.getString(ENTRY_ACTION)?.let { it to entrySequence }
            entryWorkoutId = savedInstanceState.getString(ENTRY_WORKOUT_ID)
        }
        enableEdgeToEdge()
        val container = (application as InShapeApplication).container
        setContent {
            ActivityTheme(container.themeSettings) {
                AppNavigation(
                    container,
                    entryAction = entryAction,
                    entryWorkoutId = entryWorkoutId,
                    consumeEntry = {
                        entryAction = null
                        entryWorkoutId = null
                    }
                )
            }
        }
    }
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putLong(ENTRY_SEQUENCE, entrySequence)
        outState.putString(ENTRY_ACTION, entryAction?.first)
        outState.putString(ENTRY_WORKOUT_ID, entryWorkoutId)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        acceptIntent(intent)
    }
    private fun acceptIntent(intent: Intent) {
        if (intent.action in listOf(OPEN_TODAY, OPEN_WORKOUT, OPEN_FINISH, OPEN_MUSIC) ||
            (allowWorkoutStart && intent.action == START_OR_RESUME)
        ) {
            entryWorkoutId = intent.data?.takeIf { it.scheme == "inshape" && it.authority == "active-workout" }?.lastPathSegment
            entryAction = intent.action!! to ++entrySequence
        }
    }
    companion object {
        private const val ENTRY_ACTION = "entry_action"
        private const val ENTRY_SEQUENCE = "entry_sequence"
        private const val ENTRY_WORKOUT_ID = "entry_workout_id"
        const val START_OR_RESUME = "com.emmah.inshape.START_OR_RESUME"
        const val OPEN_WORKOUT = "com.emmah.inshape.OPEN_WORKOUT"
        const val OPEN_FINISH = "com.emmah.inshape.OPEN_FINISH"
        const val OPEN_TODAY = "com.emmah.inshape.OPEN_TODAY"
        const val OPEN_MUSIC = "com.emmah.inshape.OPEN_MUSIC"
    }
}
