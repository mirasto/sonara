package com.sonara.app

import android.os.Bundle
import androidx.test.platform.app.InstrumentationRegistry
import com.sonara.app.data.*
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Helper for live checks with notifications posted from adb (com.android.shell, titles start with "QA ").
 * Opt in with -e live count|block|unblock. Reports numbers only, never the content of other notifications.
 */
class LiveProbe {
    @Test fun run() = runBlocking {
        val inst = InstrumentationRegistry.getInstrumentation()
        val step = InstrumentationRegistry.getArguments().getString("live")
        assumeTrue(step != null && inst.targetContext.packageName == "com.sonara.app.qa110")
        val db = Db.get(inst.targetContext)
        val report = when (step) {
            "block" -> {
                db.ruleDao().insertSenderRule(SenderRule(pkg = "com.android.shell", pattern = "QA ", inText = false, action = Action.BLOCK))
                "rule added"
            }
            "unblock" -> {
                db.ruleDao().clearSenders()
                "rules removed"
            }
            else -> {
                val rows = db.notifDao().allRecords().filter { it.pkg == "com.android.shell" && it.title.startsWith("QA ") }
                val kinds = rows.groupingBy { it.title.split(' ')[1] + "/" + it.verdict + "/" + it.outcome }.eachCount()
                "rows=$kinds distinctFlood=${rows.filter { it.title.startsWith("QA flood") }.distinctBy { it.title }.size} " +
                    "longest=${rows.maxOfOrNull { it.text.length }}"
            }
        }
        inst.sendStatus(2, Bundle().apply { putString("audit", report) })
    }
}
