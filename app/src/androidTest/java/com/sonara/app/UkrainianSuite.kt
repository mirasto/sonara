package com.sonara.app

import android.app.Activity
import android.app.Application
import android.content.pm.ActivityInfo
import android.os.Bundle
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.runner.Description
import org.junit.runner.Result
import org.junit.runner.notification.RunListener

/** Opt in with -e listener com.sonara.app.UkrainianSuite for the Ukrainian UI fixtures. */
class UkrainianSuite : RunListener() {
    private var previous: String? = null

    /** Tests expect a portrait window, however the phone is held, and a screen that stays on. */
    private val portrait = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityCreated(activity: Activity, state: Bundle?) {
            // A locked phone makes every UI test fail.
            activity.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if (activity is com.sonara.app.ui.MainActivity)
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        override fun onActivityStarted(activity: Activity) = Unit
        override fun onActivityResumed(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivityStopped(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
    }

    override fun testRunStarted(description: Description) {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        check(app.packageName == "com.sonara.app.qa110")
        previous = AppLanguage.preference
        AppLanguage.select(app, "uk")
        (app.applicationContext as Application).registerActivityLifecycleCallbacks(portrait)
    }

    override fun testRunFinished(result: Result) {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        (app.applicationContext as Application).unregisterActivityLifecycleCallbacks(portrait)
        previous?.let { AppLanguage.select(app, it) }
    }
}
