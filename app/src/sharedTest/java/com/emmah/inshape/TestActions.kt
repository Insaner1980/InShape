package com.emmah.inshape

import android.Manifest
import android.os.Build
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry

fun grantNotificationPermission() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.uiAutomation.grantRuntimePermission(
            instrumentation.targetContext.packageName,
            Manifest.permission.POST_NOTIFICATIONS
        )
    }
}

fun ComposeContentTestRule.clickText(text: String) {
    val node = onAllNodesWithText(text).onFirst()
    if (onAllNodes(hasText(text) and hasAnyAncestor(hasScrollAction())).fetchSemanticsNodes().isNotEmpty()) {
        node.performScrollTo()
    }
    // IME transitions can move the node between scrolling and a coordinate-based tap.
    node.performSemanticsAction(SemanticsActions.OnClick) { action ->
        check(action()) { "The click action was not handled: $text" }
    }
    waitForIdle()
}

internal fun testContext(): android.content.Context = androidx.test.core.app.ApplicationProvider.getApplicationContext()

internal fun ui(id: Int, vararg args: Any): String = testContext().getString(id, *args)

internal fun quantity(id: Int, count: Int): String = testContext().resources.getQuantityString(id, count, count)

@Composable
internal fun TestViewport(widthDp: Int, fontScale: Float, content: @Composable () -> Unit) {
    val density = LocalDensity.current.density
    val window = LocalWindowInfo.current
    val sizedWindow = object : WindowInfo by window {
        override val containerDpSize = DpSize(widthDp.dp, window.containerDpSize.height)
    }
    CompositionLocalProvider(LocalWindowInfo provides sizedWindow, LocalDensity provides Density(density, fontScale)) {
        Box(Modifier.width(widthDp.dp)) { content() }
    }
}
