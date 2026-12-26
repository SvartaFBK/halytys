package fi.svartafbk.johtaja

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Viesti sellaisenaan. Tallennetaan vain tähän puhelimeen; historia tyhjennetään käsin. */
data class Msg(val raw: String, val receivedAt: Long, val fromTest: Boolean)

/** Näyttö tyhjenee 24 tunnin kuluttua; viesti jää historiaan. */
const val SHOW_MS = 24L * 60 * 60 * 1000
private const val MAX_KEEP = 300

class Store(ctx: Context) {
    private val p = ctx.applicationContext.getSharedPreferences("johtaja", Context.MODE_PRIVATE)

    var alarmNumbers: List<String>
        get() = lines("alarmNumbers")
        set(v) = p.edit().putString("alarmNumbers", v.joinToString("\n")).apply()
    var testNumbers: List<String>
        get() = lines("testNumbers")
        set(v) = p.edit().putString("testNumbers", v.joinToString("\n")).apply()
    var ownUnits: List<String>
        get() = lines("ownUnits", "RLU771\nRLU777\nRLU7793")
        set(v) = p.edit().putString("ownUnits", v.joinToString("\n")).apply()
    /** Palaa näyttöön automaattisesti, jos jokin muu jää auki (minuutteina, 0 = pois). */
    var autoReturnMin: Int
        get() = p.getInt("autoReturnMin", 10)
        set(v) = p.edit().putInt("autoReturnMin", v).apply()
    var fontScale: Float
        get() = p.getFloat("fontScale", 1.2f)
        set(v) = p.edit().putFloat("fontScale", v.coerceIn(0.8f, 2.4f)).apply()

    private fun lines(key: String, def: String = "") =
        (p.getString(key, def) ?: def).lines().map { it.trim() }.filter { it.isNotEmpty() }

    /** Viestit uusin ensin. */
    fun messages(): List<Msg> {
        val arr = try { JSONArray(p.getString("msgs", "[]")) } catch (_: Exception) { JSONArray() }
        return (0 until arr.length()).map { arr.getJSONObject(it) }
            .map { Msg(it.optString("raw"), it.optLong("at"), it.optBoolean("test")) }
            .sortedByDescending { it.receivedAt }
    }

    /** Lisää viestin. Palauttaa false, jos sama viesti on jo tallessa. */
    fun add(m: Msg): Boolean {
        val cur = messages()
        if (cur.any { it.raw.trim() == m.raw.trim() }) return false
        save((listOf(m) + cur).take(MAX_KEEP))
        return true
    }

    fun clear() = save(emptyList())

    fun remove(m: Msg) = save(messages().filter { it.receivedAt != m.receivedAt || it.raw != m.raw })

    private fun save(list: List<Msg>) {
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("raw", it.raw).put("at", it.receivedAt).put("test", it.fromTest)) }
        p.edit().putString("msgs", arr.toString()).apply()
    }

    fun listen(cb: () -> Unit): () -> Unit {
        val l = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, k -> if (k == "msgs") cb() }
        p.registerOnSharedPreferenceChangeListener(l)
        return { p.unregisterOnSharedPreferenceChangeListener(l) }
    }
}
