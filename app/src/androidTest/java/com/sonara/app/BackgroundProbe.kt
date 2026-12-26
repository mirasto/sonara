package com.sonara.app

import android.os.Bundle
import android.os.Debug
import android.os.Process
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import androidx.test.platform.app.InstrumentationRegistry
import com.sonara.app.data.*
import com.sonara.app.ui.MainActivity
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

/** CPU spent on new notifications while Sonara is not on screen. Run with -e audit true. */
class BackgroundProbe {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val inst = InstrumentationRegistry.getInstrumentation()

    private fun row(n: Int) = NotifRecord(pkg = "example.audit.${n % 20}", appLabel = "QA", title = "QA ${n % 50}",
        text = "Synthetic message number $n", postedAt = System.currentTimeMillis() - n, verdict = Action.ALLOW,
        verdictSource = "ML? · QA")

    @Test fun insertsWhileHidden() {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(inst.targetContext.packageName == "com.sonara.app.qa110" && args.getString("audit") == "true")
        val dao = Db.get(inst.targetContext).notifDao()
        try {
            runBlocking { dao.clearAll(); dao.insertAll(List(3000) { row(it) }) }
            for (tab in listOf("home", "notifications")) {
                compose.openTab(tab)
                compose.waitForIdle()
                Thread.sleep(2000)
                val visible = Process.getElapsedCpuTime()
                repeat(5) {
                    runBlocking { dao.insert(row(it)) }
                    Thread.sleep(500)
                }
                inst.sendStatus(2, Bundle().apply {
                    putString("audit", "visible tab=$tab insertCpuMs=${Process.getElapsedCpuTime() - visible} per 5")
                })
                compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
                Thread.sleep(3000)
                val idleStart = Process.getElapsedCpuTime()
                Thread.sleep(4000)
                val idle = Process.getElapsedCpuTime() - idleStart
                val start = Process.getElapsedCpuTime()
                repeat(10) {
                    runBlocking { dao.insert(row(it)) }
                    Thread.sleep(500)
                }
                val busy = Process.getElapsedCpuTime() - start
                inst.sendStatus(2, Bundle().apply {
                    putString("audit", "hidden tab=$tab idleCpuMs=$idle insertCpuMs=$busy pssKb=${Debug.getPss()}")
                })
                compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
            }
        } finally { runBlocking { dao.clearAll() } }
    }
}
