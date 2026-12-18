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
        private val DRUHY = setOf("app", "hdmi", "vse", "nastaveni", "doma", "tv")
        const val NEJVYS = 12
        /** Projektor má HDMI 1, 2 a 3 (Fuki 18. 12.). Čtvrtý vstup se dřív nabízel pro jistotu, ale není. */
        const val VSTUPU = 3

        /**
         * Vstup HDMI, na který by po uložení mířilo víc lístků než dosud, nebo null. Dva lístky na jednom vstupu,
         * které už na ploše jsou, zůstat smějí: odmítá se jen nová dvojice, ne starý stav.
         */
        fun novaDvojice(stare: List<Listek>, nove: List<Listek>): String? {
            fun pocty(l: List<Listek>) = l.filter { it.druh == "hdmi" }.groupingBy { it.cil }.eachCount()
            val bylo = pocty(stare)
            return pocty(nove).entries.firstOrNull { it.value > maxOf(1, bylo[it.key] ?: 0) }?.key
        }

        /**
         * Vstup HDMI mimo 1 až [VSTUPU], který by uložením přibyl, nebo null. Starý lístek s takovým vstupem (dřív šla
         * přidat čtyřka) zůstat smí, ať jde opravit a nezmizí potichu. Nový takový vzniknout nesmí.
         */
        fun novyNeznamyVstup(stare: List<Listek>, nove: List<Listek>): String? {
            fun pocty(l: List<Listek>) = l.filter { it.druh == "hdmi" && it.cil.toIntOrNull() !in 1..VSTUPU }.groupingBy { it.cil }.eachCount()
            val bylo = pocty(stare)
            return pocty(nove).entries.firstOrNull { it.value > (bylo[it.key] ?: 0) }?.key
        }

        /**
         * Na který vstup přepne lístek [k] šipkou vlevo ([o] = −1) nebo vpravo (+1): nejbližší z 1 až [VSTUPU], který
         * nemá jiný lístek. Jde se dokola. Starý lístek s neexistujícím vstupem (čtyřka) jde vpravo od jedničky a vlevo
         * od trojky, ať se dá opravit. Null = volný vstup není, lístek zůstává, kde je.
         */
        fun dalsiVstup(ted: List<Listek>, k: Int, o: Int): String? {
            val obsazene = ted.filterIndexed { n, x -> n != k && x.druh == "hdmi" }.map { it.cil }.toSet()
            val od = ted[k].cil.toIntOrNull()?.takeIf { it in 1..VSTUPU } ?: if (o > 0) 0 else VSTUPU + 1
            return (1..VSTUPU).map { "${((od - 1 + o * it) % VSTUPU + VSTUPU) % VSTUPU + 1}" }.firstOrNull { it != ted[k].cil && it !in obsazene }
        }

        /**
         * Nesmyslný lístek se přeskočí, ostatní zůstanou. Čtyřka se čte dál, i když ji projektor nemá: starý lístek
         * s ní nesmí potichu zmizet. Nový s ní uložit nejde, viz [novyNeznamyVstup].
         */
        fun seznam(p: JSONArray): List<Listek> = (0 until p.length()).mapNotNull { i ->
            val o = p.optJSONObject(i) ?: return@mapNotNull null
            val l = Listek(o.optString("druh"), o.optString("cil"), o.optString("jmeno").trim().take(24), o.optString("obrazek"))
            l.takeIf { it.druh in DRUHY && it.jmeno.isNotEmpty() && (it.druh != "hdmi" || it.cil in "1".."4") }
        }.take(NEJVYS)
    }
}

/** Jedna řada filmů na ploše. [druh]: rozkoukane, nove, stihnu (viz [Stihnu]), knihovna ([klic] = číslo knihovny v Plexu). */
data class Rada(val druh: String, val klic: String, val jmeno: String) {
    fun json(): JSONObject = JSONObject().put("druh", druh).put("klic", klic).put("jmeno", jmeno)

    companion object {
        val VYCHOZI = listOf(Rada("rozkoukane", "", "Rozkoukané"), Rada("nove", "", "Nově přidané"))
        val STIHNU = Rada("stihnu", "", "Stihnu do…")
        const val NEJVYS = 9

        fun seznam(p: JSONArray): List<Rada> = (0 until p.length()).mapNotNull { i ->
            val o = p.optJSONObject(i) ?: return@mapNotNull null
            val r = Rada(o.optString("druh"), o.optString("klic"), o.optString("jmeno").trim().take(40))
            r.takeIf { it.jmeno.isNotEmpty() && if (it.druh == "knihovna") Regex("\\d{1,9}").matches(it.klic) else it.druh in setOf("rozkoukane", "nove", "stihnu") }
        }.distinctBy { it.druh to it.klic }.take(NEJVYS)
    }
}

/** Co si Fuki nastavil. Zůstává jen v projektoru, nikam se neposílá. */
class Volby(c: Context) {
    companion object {
        /** Kdo lístky čte a hned zase ukládá, drží tenhle zámek. Jinak by si ovladač, telefon a lístek Doma přepisovali změny. */
        val LISTKY = Any()
    }
    private val p = c.getSharedPreferences("volby", Context.MODE_PRIVATE)

    /** Prázdné = ještě si nevybral, platí výchozí lístky. */
    var listky: List<Listek>
        get() = try { Listek.seznam(JSONArray(p.getString("listky", "[]"))) } catch (e: JSONException) { emptyList() }
        set(v) = p.edit().putString("listky", JSONArray(v.map { it.json() }).toString()).apply()

    /** Které řady z Plexu se ukazují a v jakém pořadí. */
    var rady: List<Rada>
        get() {
            val r = try { Rada.seznam(JSONArray(p.getString("rady", "[]"))) } catch (e: JSONException) { emptyList() }.ifEmpty { Rada.VYCHOZI }
            // Řada přibyla ve verzi po 0.42. Ukáže se sama, dokud si Fuki řady sám neuloží, pak platí jeho výběr.
            return if (p.getBoolean("stihnuZna", false) || Rada.STIHNU.druh in r.map { it.druh } || r.size >= Rada.NEJVYS) r else r.take(1) + Rada.STIHNU + r.drop(1)
        }
        set(v) = p.edit().putString("rady", JSONArray(v.map { it.json() }).toString()).putBoolean("stihnuZna", true).apply()

    /** Kdy chce Fuki skončit s filmem, v milisekundách. Uplynulý čas neplatí, viz [Stihnu.cas]. */
    var stihnuDo: Long
        get() = p.getLong("stihnuDo", 0)
        set(v) = p.edit().putLong("stihnuDo", v).apply()

    /** Tlačítko Domů otevře plochu Kino. Platí, jen když je zapnutá služba [Domu]. */
    var domu: Boolean
        get() = p.getBoolean("domu", true)
        set(v) = p.edit().putBoolean("domu", v).apply()

    /** Plocha Kino se sama otevře po zapnutí projektoru, viz [PoZapnuti]. Zapíná se přes [PoZapnuti.nastav]. */
    var poZapnuti: Boolean
        get() = p.getBoolean("poZapnuti", false)
        set(v) = p.edit().putBoolean("poZapnuti", v).apply()

    /** Odkaz na vlastní teploměr. Za # může být klíč, viz [Cidlo]. */
    var cidlo: String by Text("cidlo")
    /** Složka v projektoru s vlastními videi na pozadí, viz [Vlastni]. */
    var vlastni: String by Text("vlastni")
    var kalendar: String by Text("kalendar")
    /** Lístek Doma už se jednou nabídl, viz [Doma.nabidni]. */
    var domaZna: Boolean
        get() = p.getBoolean("domaZna", false)
        set(v) = p.edit().putBoolean("domaZna", v).apply()

    /** Lístek TV už se jednou nabídl, viz [Tv.nabidni]. */
    var tvZna: Boolean
        get() = p.getBoolean("tvZna", false)
        set(v) = p.edit().putBoolean("tvZna", v).apply()

    /** Označení stanice, která v TV hrála naposledy. Prázdné = ještě žádná. */
    var tvStanice: String
        get() = p.getString("tvStanice", "").orEmpty()
        set(v) = p.edit().putString("tvStanice", v).apply()
    var mesto: String by Text("mesto")
    /** „49.19,16.61“ */
    var poloha: String by Text("poloha")
    var plexKlic: String by Text("plexKlic")
    /** Poslední server, na který se povedlo připojit. */
    var plexServer: String by Text("plexServer")

    /** Po kolika vteřinách se na ploše střídají videa. 0 = až dohraje. Verze do 0.32 ukládaly minuty. */
    var stridani: Int
        get() = p.getInt("stridaniS", p.getInt("stridani", 5) * 60)
        set(v) = p.edit().putInt("stridaniS", if (v <= 0) 0 else v.coerceIn(5, 3_600)).apply()

    /** Hlasitost videí na pozadí v procentech, 0 = vypnuto. Týká se jen videí, která zvuk mají. */
    var zvuk: Int
        get() = p.getInt("zvuk", 100)
        set(v) = p.edit().putInt("zvuk", v.coerceIn(0, 100)).apply()

    /** Opakování videa bez zaseknutí. Vypnuto = přehrávač, který je v Androidu. */
    var plynule: Boolean
        get() = p.getBoolean("plynule", true)
        set(v) = p.edit().putBoolean("plynule", v).apply()

    /** Po kolika minutách bez ovladače zůstane jen video a hodiny. 0 = nikdy. */
    var klid: Int
        get() = p.getInt("klid", 3)
        set(v) = p.edit().putInt("klid", v.coerceIn(0, 60)).apply()

    /** Po kolika minutách bez ovladače obraz zčerná a zůstanou jen tlumené hodiny. 0 = nikdy. */
    var zhasnout: Int
        get() = p.getInt("zhasnout", 30)
        set(v) = p.edit().putInt("zhasnout", v.coerceIn(0, 240)).apply()

    /** Vánoční videa, filmy a odpočet, viz [Vanoce]. */
    var vanoce: Boolean
        get() = p.getBoolean("vanoce", true)
        set(v) = p.edit().putBoolean("vanoce", v).apply()

    /** Co našel [Plex.obnovVanocni]. */
    var vanocniFilmy: String
        get() = p.getString("vanocniFilmy", "")!!
        set(v) = p.edit().putString("vanocniFilmy", v).apply()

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
