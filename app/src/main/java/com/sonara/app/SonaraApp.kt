package com.sonara.app

import android.app.Application
import com.sonara.app.logic.RuleCache
import com.sonara.app.service.Sounder

class SonaraApp : Application() {
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        if (AppLanguage.systemChanged(this)) {
            Sounder.refreshChannels(this)
            com.sonara.app.service.NotifierListener.instance?.updateStatusNote()
        }
    }

    override fun onCreate() {
        super.onCreate()
        AppLanguage.initialize(this)
        com.sonara.app.data.Prefs.get(this).migrateCallRingtone()
        com.sonara.app.service.Diagnostics.init(this)
        Sounder.refreshChannels(this)
        RuleCache.start(this)
        com.sonara.app.service.SoundLevel.refresh(this)
    }
}
