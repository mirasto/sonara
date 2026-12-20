package com.sonara.legacy

import android.app.Application
import com.sonara.legacy.logic.RuleCache
import com.sonara.legacy.service.Sounder

class SonaraApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Sounder.ensureChannel(this)
        RuleCache.start(this)
    }
}
