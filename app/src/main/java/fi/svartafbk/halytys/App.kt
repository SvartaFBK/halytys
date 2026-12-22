package fi.svartafbk.halytys

import android.app.Application
import fi.svartafbk.halytys.alarm.AlarmService

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        AlarmService.ensureChannel(this)
    }
}
