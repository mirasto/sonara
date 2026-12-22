package com.sonara.app

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.runner.Description
import org.junit.runner.Result
import org.junit.runner.notification.RunListener

/** Opt in with -e listener com.sonara.app.UkrainianSuite for the Ukrainian UI fixtures. */
class UkrainianSuite : RunListener() {
    private var previous: String? = null

    override fun testRunStarted(description: Description) {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        check(app.packageName == "com.sonara.app.qa110")
        previous = AppLanguage.preference
        AppLanguage.select(app, "uk")
    }

    override fun testRunFinished(result: Result) {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        previous?.let { AppLanguage.select(app, it) }
    }
}
