package com.sonara.legacy

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import android.os.Build
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherIconTest {
    @Test fun adaptiveBellHasFiveWaveformCutouts() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val icon = context.packageManager.getApplicationIcon(context.packageName) as AdaptiveIconDrawable
        if (Build.VERSION.SDK_INT >= 33) assertNotNull(icon.monochrome)
        val bitmap = Bitmap.createBitmap(640, 640, Bitmap.Config.ARGB_8888)
        icon.foreground.setBounds(0, 0, 640, 640)
        icon.foreground.draw(Canvas(bitmap))
        val row = (0 until bitmap.width).map { Color.alpha(bitmap.getPixel(it, 322)) > 128 }
        val edges = row.zipWithNext().count { (a, b) -> !a && b }
        assertEquals(6, edges)
        assertTrue(row.indexOfFirst { it } in 200..220)
        assertTrue(row.indexOfLast { it } in 420..440)
    }
}
