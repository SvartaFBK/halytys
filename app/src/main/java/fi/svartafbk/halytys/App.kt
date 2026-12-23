package fi.svartafbk.halytys

import android.app.Application
import fi.svartafbk.halytys.alarm.AlarmService

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        AlarmService.ensureChannel(this)
        // Hyväksytty puhelin liittyy testihälytyksiin aina kun sovellus käynnistyy, myös taustalla.
        if (fi.svartafbk.halytys.data.Prefs(this).approved) {
            try { fi.svartafbk.halytys.data.Repo.subscribeTestAlarms() } catch (_: Exception) {}
        }
    }
}
