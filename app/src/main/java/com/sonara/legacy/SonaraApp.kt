package com.sonara.legacy

import android.app.Application
import com.sonara.legacy.logic.RuleCache
import com.sonara.legacy.service.Sounder

class SonaraApp : Application() {
    override fun onCreate() {
        super.onCreate()
        com.sonara.legacy.service.Diagnostics.init(this)
        Sounder.refreshChannels(this)
        RuleCache.start(this)
    }
}
