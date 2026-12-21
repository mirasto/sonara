package com.sonara.app

import android.app.Application
import com.sonara.app.logic.RuleCache
import com.sonara.app.service.Sounder

class SonaraApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppLanguage.initialize(this)
        com.sonara.app.service.Diagnostics.init(this)
        Sounder.refreshChannels(this)
        RuleCache.start(this)
    }
}
