package com.emmah.inshape

import android.app.Application
import android.content.ComponentName
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.AnimatedVectorDrawable
import android.view.ContextThemeWrapper
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LaunchSplashTest {
    @Test fun launcherResolvesAnAnimatedBarbellWithAReadableRestingFrameInBothThemes() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val activity = app.packageManager.getActivityInfo(ComponentName(app, MainActivity::class.java), 0)
        for (night in listOf(Configuration.UI_MODE_NIGHT_NO, Configuration.UI_MODE_NIGHT_YES)) {
            val config = Configuration(app.resources.configuration)
            config.uiMode = (config.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or night
            val context = ContextThemeWrapper(app.createConfigurationContext(config), activity.theme)
            val attrs = context.obtainStyledAttributes(intArrayOf(android.R.attr.windowSplashScreenAnimatedIcon))
            val icon = try {
                attrs.getDrawable(0) as AnimatedVectorDrawable
            } finally {
                attrs.recycle()
            }
            val bitmap = Bitmap.createBitmap(144, 144, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            icon.setBounds(0, 0, bitmap.width, bitmap.height)
            icon.draw(canvas)
            assertEquals(context.getColor(R.color.splash_steel), bitmap.getPixel(49, 72))
            assertEquals(context.getColor(R.color.splash_pulse), bitmap.getPixel(72, 72))
            icon.start()
            icon.draw(canvas)
            icon.stop()
        }
    }
}
