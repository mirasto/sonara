package com.sonara.legacy

import android.os.Bundle
import androidx.test.platform.app.InstrumentationRegistry
import com.sonara.legacy.data.Action
import com.sonara.legacy.data.NotifRecord
import com.sonara.legacy.ml.MlPolicy
import com.sonara.legacy.ml.PersonalModel
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.system.measureNanoTime

class MlPerformanceTest {
    @Test fun syntheticTrainingAndPrediction() {
        val cases = listOf("Знижка на покупки" to Action.BLOCK,
            "Чек надіслано" to Action.SILENCE, "Ваш код входу" to Action.ALLOW)
        val rows = List(3000) { i ->
            val (body, action) = cases[i % cases.size]
            NotifRecord(pkg = "qa.${i % 10}", appLabel = "QA", title = "Банк",
                text = "$body ${100000 + i}", postedAt = i.toLong(), verdict = action,
                verdictSource = "QA", userLabel = action)
        }
        val runtime = Runtime.getRuntime()
        fun used() = runtime.totalMemory() - runtime.freeMemory()
        val policy = MlPolicy()
        PersonalModel.train(rows.take(60))
        runtime.gc()
        val before = used()
        val model: PersonalModel
        val train = measureNanoTime { model = PersonalModel.train(rows) }
        runtime.gc()
        val heap = (used() - before) / 1024
        val times = LongArray(1000) { i ->
            val (body, action) = cases[i % cases.size]
            val text = "$body ${200000 + i}"
            val start = System.nanoTime()
            val prediction = model.predict("qa.${i % 10}", "Банк", text, policy)
            val elapsed = System.nanoTime() - start
            assertEquals(action, prediction.action)
            elapsed / 1000
        }.sorted()
        InstrumentationRegistry.getInstrumentation().sendStatus(2, Bundle().apply {
            putString("stream", "\nperf=trainMs=${train / 1000000} heapDeltaKiB=$heap medianUs=${times[499]} p95Us=${times[949]}\n")
        })
    }
}
