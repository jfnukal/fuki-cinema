package cz.fuki.kino

import android.content.Context
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.util.UUID

/** Jeden lístek na ploše. [druh]: app, hdmi, vse (všechny aplikace), nastaveni. */
data class Listek(val druh: String, val cil: String, val jmeno: String, val obrazek: String = "") {
    fun json(): JSONObject = JSONObject().put("druh", druh).put("cil", cil).put("jmeno", jmeno).put("obrazek", obrazek)

    companion object {
        private val DRUHY = setOf("app", "hdmi", "vse", "nastaveni")

        /** Nesmyslný lístek se přeskočí, ostatní zůstanou. */
        fun seznam(p: JSONArray): List<Listek> = (0 until p.length()).mapNotNull { i ->
            val o = p.optJSONObject(i) ?: return@mapNotNull null
            val l = Listek(o.optString("druh"), o.optString("cil"), o.optString("jmeno").trim().take(24), o.optString("obrazek"))
            l.takeIf { it.druh in DRUHY && it.jmeno.isNotEmpty() && (it.druh != "hdmi" || it.cil in "1".."4") }
        }.take(12)
    }
}

/** Co si Fuki nastavil. Zůstává jen v projektoru, nikam se neposílá. */
class Volby(c: Context) {
    private val p = c.getSharedPreferences("volby", Context.MODE_PRIVATE)

    /** Prázdné = ještě si nevybral, platí výchozí lístky. */
    var listky: List<Listek>
        get() = try { Listek.seznam(JSONArray(p.getString("listky", "[]"))) } catch (e: JSONException) { emptyList() }
        set(v) = p.edit().putString("listky", JSONArray(v.map { it.json() }).toString()).apply()

    var kalendar: String by Text("kalendar")
    var mesto: String by Text("mesto")
    /** „49.19,16.61“ */
    var poloha: String by Text("poloha")
    var plexKlic: String by Text("plexKlic")
    /** Poslední server, na který se povedlo připojit. */
    var plexServer: String by Text("plexServer")

    /** Po kolika minutách se na ploše střídají videa. 0 = až dohraje. */
    var stridani: Int
        get() = p.getInt("stridani", 5)
        set(v) = p.edit().putInt("stridani", v.coerceIn(0, 60)).apply()

    /** Po kolika minutách bez ovladače zůstane jen video a hodiny. 0 = nikdy. */
    var klid: Int
        get() = p.getInt("klid", 3)
        set(v) = p.edit().putInt("klid", v.coerceIn(0, 60)).apply()

    var podleKarty: Boolean
        get() = p.getBoolean("podleKarty", true)
        set(v) = p.edit().putBoolean("podleKarty", v).apply()

    /** Plex podle něj pozná tenhle projektor. Náhodné, o zařízení nic neříká. */
    val zarizeni: String
        get() = p.getString("zarizeni", null) ?: UUID.randomUUID().toString().also { p.edit().putString("zarizeni", it).apply() }

    private inner class Text(private val klic: String) {
        operator fun getValue(a: Any?, b: kotlin.reflect.KProperty<*>): String = p.getString(klic, "") ?: ""
        operator fun setValue(a: Any?, b: kotlin.reflect.KProperty<*>, v: String) = p.edit().putString(klic, v).apply()
    }
}
