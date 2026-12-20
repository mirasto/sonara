package com.sonara.legacy

import android.os.Debug
import android.os.SystemClock
import android.view.MotionEvent
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.view.FrameMetrics
import android.view.Window
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.sonara.legacy.service.Sounder
import com.sonara.legacy.ui.MainActivity
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import kotlin.system.measureNanoTime

/** Run explicitly with -e perf true on an unlocked phone. Times are diagnostic, not pass/fail thresholds. */
class PerformanceProbe {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private fun report(message: String) {
        InstrumentationRegistry.getInstrumentation().sendStatus(2, android.os.Bundle().apply {
            putString("perf", message)
        })
    }

    // Dispatch in wall time to the QA activity only. Compose test gestures batch
    // input events, which distorts window frame timings during fast scrolls.
    private fun swipe(up: Boolean) {
        val activity = compose.activity
        val view = activity.window.decorView
        val down = SystemClock.uptimeMillis()
        for (i in 0..24) {
            val action = when (i) {
                0 -> MotionEvent.ACTION_DOWN
                24 -> MotionEvent.ACTION_UP
                else -> MotionEvent.ACTION_MOVE
            }
            val pos = if (up) 24 - i else i
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action,
                    view.width * .5f, view.height * (.28f + .5f * pos / 24f), 0)
                try { activity.dispatchTouchEvent(event) } finally { event.recycle() }
            }
            Thread.sleep(10)
        }
        Thread.sleep(500)
    }

    @Test fun measure() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("perf") == "true")
        val context = compose.activity.applicationContext
        compose.waitForIdle()
        val times = List(13) {
            val elapsed = measureNanoTime {
                check(Sounder.testNotif(context, volume = 0f))
            }
            Sounder.stopPreview()
            elapsed / 1000
        }.drop(2).sorted()
        report("preview_us median=${times[5]} max=${times.last()}")
        val load = measureNanoTime {
            compose.onNodeWithText("Застосунки").performClick()
            compose.waitUntil(30000) { compose.onAllNodesWithTag("editTone").fetchSemanticsNodes().isNotEmpty() }
        }
        report("apps_ms=${load / 1000000}")
        val list = compose.onNode(hasScrollToIndexAction())
        repeat(3) { pass ->
            val frames = mutableListOf<Long>()
            val observer = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
                frames.add(metrics.getMetric(FrameMetrics.TOTAL_DURATION) / 1000)
            }
            compose.runOnIdle {
                compose.activity.window.addOnFrameMetricsAvailableListener(observer, Handler(Looper.getMainLooper()))
            }
            val cpu = Process.getElapsedCpuTime()
            if (pass < 2) {
                repeat(24) { list.performScrollToIndex(it + 1); Thread.sleep(35) }
            } else {
                repeat(3) {
                    swipe(true)
                    swipe(false)
                }
            }
            list.performScrollToIndex(0)
            compose.waitForIdle()
            val elapsed = Process.getElapsedCpuTime() - cpu
            val sorted = compose.runOnIdle {
                compose.activity.window.removeOnFrameMetricsAvailableListener(observer)
                frames.sorted()
            }
            report("pass=$pass cpu_ms=$elapsed frames=${sorted.size} p95_us=${sorted.getOrNull(sorted.size*95/100)} over16=${sorted.count { it > 16667 }} pss_kb=${Debug.getPss()}")
        }
        compose.onNodeWithTag("nav-3").performClick()
        compose.waitForIdle()
        val cpu = Process.getElapsedCpuTime()
        Thread.sleep(10000)
        report("idle_cpu_ms=${Process.getElapsedCpuTime() - cpu} idle_pss_kb=${Debug.getPss()}")
        // Diagnostic only: distinguish reclaimable allocations from retained memory.
        Runtime.getRuntime().gc()
        Thread.sleep(1000)
        report("after_gc_pss_kb=${Debug.getPss()}")
    }
}
