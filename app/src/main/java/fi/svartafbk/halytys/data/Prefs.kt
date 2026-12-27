package fi.svartafbk.halytys.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

enum class SoundMode(val title: String, val min: Int, val max: Int, val default: Int) {
    NORMAL("Normaali", 50, 100, 100),
    NIGHT("Yö", 10, 50, 30),
    SILENT("Äänetön", 0, 0, 0);
}

/** Paikallinen tallennus. Hälytyksen tiedot ja historia pysyvät vain tässä puhelimessa. */
class Prefs(context: Context) {
    private val app = context.applicationContext
    private val p = app.getSharedPreferences("halytys", Context.MODE_PRIVATE)

    companion object {
        private val listeners = mutableListOf<(SoundMode) -> Unit>()
        fun onModeChange(l: (SoundMode) -> Unit): (SoundMode) -> Unit { listeners.add(l); return l }
        fun removeModeListener(l: (SoundMode) -> Unit) { listeners.remove(l) }
    }

    /** Äänitila vaihdetaan aina käsin: sovelluksesta, yläpalkista tai widgetistä. */
    var mode: SoundMode
        get() = SoundMode.entries.firstOrNull { it.name == p.getString("mode", null) } ?: SoundMode.NORMAL
        set(v) {
            p.edit().putString("mode", v.name).apply()
            listeners.toList().forEach { it(v) }
            fi.svartafbk.halytys.widget.ModeWidget.updateAll(app)
            fi.svartafbk.halytys.widget.ModeWidgetSmall.updateAll(app)
        }

    fun volume(m: SoundMode): Int = p.getInt("vol_${m.name}", m.default).coerceIn(m.min, m.max)
    fun setVolume(m: SoundMode, v: Int) = p.edit().putInt("vol_${m.name}", v.coerceIn(m.min, m.max)).apply()

    var memberId: String
        get() = p.getString("memberId", "") ?: ""
        set(v) = p.edit().putString("memberId", v).apply()

    var isAdmin: Boolean
        get() = p.getBoolean("admin", false)
        set(v) = p.edit().putBoolean("admin", v).apply()

    var approved: Boolean
        get() = p.getBoolean("approved", false)
        set(v) = p.edit().putBoolean("approved", v).apply()

    // --- Asetukset palvelimelta, välimuistissa jotta tekstiviestin suodatus toimii ilman verkkoa ---
    var settings: Settings
        get() = p.getString("settings", null)?.let { settingsFromJson(JSONObject(it)) } ?: Settings()
        set(v) = p.edit().putString("settings", settingsToJson(v).toString()).apply()

    // --- Nykyinen hälytys (vain paikallisesti) ---
    /** Oma hälytys, jonka vieraan palokunnan hälytys korvasi; palautetaan, kun vieras poistuu. */
    var previousOwnAlarm: Alarm?
        get() = p.getString("prevAlarm", null)?.let { alarmFromJson(JSONObject(it)) }
        set(v) {
            if (v == null) p.edit().remove("prevAlarm").apply()
            else p.edit().putString("prevAlarm", alarmToJson(v).toString()).apply()
        }

    var currentAlarm: Alarm?
        get() = p.getString("alarm", null)?.let { alarmFromJson(JSONObject(it)) }
        set(v) {
            if (v == null) p.edit().remove("alarm").apply()
            else p.edit().putString("alarm", alarmToJson(v).toString()).apply()
        }

    /** Oma vastaus nykyiseen hälytykseen (näytetään heti, vaikka verkko puuttuisi). */
    fun myResponse(alarmId: String): Resp? =
        if (p.getString("myRespAlarm", "") == alarmId) Resp.from(p.getString("myResp", null)) else null

    fun setMyResponse(alarmId: String, r: Resp) =
        p.edit().putString("myRespAlarm", alarmId).putString("myResp", r.key).apply()

    fun dismissedAlarm(alarmId: String): Boolean = p.getString("dismissed", "") == alarmId
    fun markDismissed(alarmId: String) = p.edit().putString("dismissed", alarmId).apply()

    // --- Päällikön historia (vain päällikön puhelimessa) ---
    fun history(): List<Alarm> {
        val arr = JSONArray(p.getString("history", "[]"))
        return (0 until arr.length()).map { alarmFromJson(arr.getJSONObject(it)) }
    }

    fun addHistory(a: Alarm) {
        val list = history().filter { it.raw != a.raw }.toMutableList()
        list.add(0, a)
        val arr = JSONArray()
        list.take(500).forEach { arr.put(alarmToJson(it)) }
        p.edit().putString("history", arr.toString()).apply()
    }

    fun clearHistory() = p.edit().remove("history").apply()

    /** Viimeisin tiedossa oleva julkaisu (koodi|nimi|osoite), jotta päivitysbanneri pysyy näkyvissä. */
    var knownRelease: String
        get() = p.getString("knownRelease", "") ?: ""
        set(v) = p.edit().putString("knownRelease", v).apply()

    /** Hälytysäänen kesto minuutteina (1–10), puhelinkohtainen. */
    var soundMinutes: Int
        get() = p.getInt("soundMinutes", 1).coerceIn(1, 10)
        set(v) = p.edit().putInt("soundMinutes", v.coerceIn(1, 10)).apply()

    /** Näytetäänkö vieraiden palokuntien hälytykset tässä puhelimessa. */
    var showGuest: Boolean
        get() = p.getBoolean("showGuest", true)
        set(v) = p.edit().putBoolean("showGuest", v).apply()

    var lastUpdateCheck: Long
        get() = p.getLong("lastUpdateCheck", 0)
        set(v) = p.edit().putLong("lastUpdateCheck", v).apply()
}

private fun JSONArray.strings(): List<String> = (0 until length()).map { getString(it) }
private fun List<String>.json(): JSONArray = JSONArray().also { a -> forEach { a.put(it) } }

fun settingsToJson(s: Settings) = JSONObject().apply {
    put("alarmNumbers", s.alarmNumbers.json())
    put("testNumbers", s.testNumbers.json())
    put("ownUnits", s.ownUnits.json())
    put("importantUnits", s.importantUnits.json())
    put("thrStrength", s.thrStrength); put("thrRy", s.thrRy); put("thrSa", s.thrSa); put("thrPi", s.thrPi)
    put("pintaCodes", s.pintaCodes.json())
    put("holdSeconds", s.holdSeconds)
    put("defaultMunicipality", s.defaultMunicipality)
    put("testMessage", s.testMessage)
    put("guestBrigades", s.guestBrigades.json())
}

fun settingsFromJson(o: JSONObject): Settings {
    val d = Settings()
    return Settings(
        alarmNumbers = o.optJSONArray("alarmNumbers")?.strings() ?: d.alarmNumbers,
        testNumbers = o.optJSONArray("testNumbers")?.strings() ?: d.testNumbers,
        ownUnits = o.optJSONArray("ownUnits")?.strings() ?: d.ownUnits,
        importantUnits = o.optJSONArray("importantUnits")?.strings() ?: d.importantUnits,
        thrStrength = o.optInt("thrStrength", d.thrStrength),
        thrRy = o.optInt("thrRy", d.thrRy),
        thrSa = o.optInt("thrSa", d.thrSa),
        thrPi = o.optInt("thrPi", d.thrPi),
        pintaCodes = o.optJSONArray("pintaCodes")?.strings() ?: d.pintaCodes,
        holdSeconds = o.optInt("holdSeconds", d.holdSeconds),
        defaultMunicipality = o.optString("defaultMunicipality", d.defaultMunicipality),
        testMessage = o.optString("testMessage", d.testMessage),
        guestBrigades = o.optJSONArray("guestBrigades")?.strings() ?: d.guestBrigades,
    )
}

fun alarmToJson(a: Alarm) = JSONObject().apply {
    put("raw", a.raw); put("receivedAt", a.receivedAt); put("fromTest", a.fromTest); put("guest", a.guest)
}

fun alarmFromJson(o: JSONObject): Alarm {
    val raw = o.getString("raw")
    val rec = o.getLong("receivedAt")
    val test = o.optBoolean("fromTest", false)
    val guest = o.optString("guest", "")
    return (parseAlarm(raw, rec, test) ?: Alarm(raw, "", "", "", "", null, "", "", raw, emptyList(), rec, test)).copy(guest = guest)
}
