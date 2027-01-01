package org.fossify.messages.helpers

import android.app.Activity
import android.os.Bundle
import android.os.Looper
import org.fossify.commons.extensions.appLaunched
import org.fossify.messages.BuildConfig
import org.fossify.messages.R
import org.fossify.messages.extensions.config
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowDialog
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
class SupportPromptTest {
    @Test
    fun noDonationPromptAfterWeeksOfUse() {
        val activity = Robolectric.buildActivity(PromptActivity::class.java).setup().get()
        activity.config.supportPromptFirstLaunchTimestamp = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(60)

        activity.appLaunched(BuildConfig.APPLICATION_ID)
        shadowOf(Looper.getMainLooper()).idle()

        assertNull(ShadowDialog.getLatestDialog())
    }

    class PromptActivity : Activity() {
        override fun onCreate(savedInstanceState: Bundle?) {
            setTheme(R.style.AppTheme)
            super.onCreate(savedInstanceState)
        }
    }
}
