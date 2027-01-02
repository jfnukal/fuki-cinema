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
         * Lístek Doma uložený verzí do 0.192 obrázek neměl, doplní se tady.
         */
        fun seznam(p: JSONArray): List<Listek> = (0 until p.length()).mapNotNull { i ->
            val o = p.optJSONObject(i) ?: return@mapNotNull null
            val l = Listek(o.optString("druh"), o.optString("cil"), o.optString("jmeno").trim().take(24), o.optString("obrazek").ifEmpty { if (o.optString("druh") == "doma") Doma.LISTEK.obrazek else "" })
            l.takeIf { it.druh in DRUHY && it.jmeno.isNotEmpty() && (it.druh != "hdmi" || it.cil in "1".."4") }
        }.take(NEJVYS)
    }
}

/**
 * Jak vypadají lístky na ploše (Nastavení → Plocha a aplikace → Vzhled plochy). Míry jsou v bodech plátna 1920 × 1080.
 * [vyber]: jak se pozná vybraný lístek, viz [VYBER]. [zare]: síla světla kolem něj v procentech. [tlumit]: ostatní
 * lístky ztmavnou. [pruh]: sklo pod lístky, viz [PRUH]. [velikost]: viz [VELIKOST]. [utrzky]: když se lístky nevejdou
 * vedle sebe, zůstane jich velkých jen pár kolem vybraného a ostatní se zmenší na útržek s ikonou.
 */
data class Podoba(val vyber: Int = NATRZENY_ZARE, val zare: Int = 50, val tlumit: Boolean = true, val pruh: Int = 0, val velikost: Int = 1, val utrzky: Boolean = true) {
    /** Vybraný lístek má utržený a pootočený útržek. Jinak má jantarový rámeček jako dřív. */
    val natrzeny get() = vyber != RAMECEK
    /** Síla záře od 0 do 1. Natržený lístek bez záře ji nemá, ať je nastavená jakkoli. */
    val sila get() = if (vyber == NATRZENY) 0f else zare / 100f
    val sirka get() = VELIKOST[velikost].second
    val vyska get() = sirka * 9 / 16
    /** Mezera mezi lístky roste s nimi. */
    val mezera get() = sirka * 26 / 276
    /** O kolik je pruh vlevo delší: utržený útržek prvního lístku vyčnívá doleva a nesmí se o okraj pruhu uříznout. Lístky se neposouvají. */
    val vlevo get() = if (natrzeny) 16 else 0
    /** Šířka útržku: levá část lístku s ikonou. */
    val utrzek get() = sirka * 30 / 100

    /**
     * Kolik z [pocet] lístků zůstane velkých, aby se všechny vešly vedle sebe do pruhu ([MISTO] bez vnitřních okrajů pruhu).
     * Nejmíň dva, ať je vedle vybraného vidět aspoň jeden celý; pak se pruh zase posouvá. Bez útržků jsou velké všechny.
     */
    fun velkych(pocet: Int): Int {
        if (!utrzky) return pocet
        return (pocet downTo 2).firstOrNull { rada(pocet, it) <= MISTO - 68 } ?: minOf(2, pocet)
    }

    /** Jak široká je řada [pocet] lístků, z nichž je [velkych] celých a ostatní útržky. */
    fun rada(pocet: Int, velkych: Int) = velkych * sirka + (pocet - velkych) * utrzek + (pocet - 1).coerceAtLeast(0) * mezera

    /** Jsou všechny lístky vidět najednou? Hodně velkých lístků se nevejde ani se dvěma celými, pak se řada posouvá. */
    fun vejdouSe(pocet: Int) = rada(pocet, velkych(pocet)) <= MISTO - 68

    /** Kolikrát se vybraný lístek zvětší. Natržený míň, útržek už sám vyčnívá. */
    val zvetseni get() = if (natrzeny) 1.06f else 1.09f

    companion object {
        const val RAMECEK = 0
        const val NATRZENY = 1
        const val NATRZENY_ZARE = 2
        val VYBER = listOf(NATRZENY_ZARE to "natržený a záře", NATRZENY to "natržený", RAMECEK to "rámeček a záře")
        val ZARE = listOf(0, 25, 50, 75, 100)
        val PRUH = listOf("tmavý", "střední", "světlý", "žádný")
        val VELIKOST = listOf("malé" to 236, "střední" to 276, "velké" to 316)
        /** Šířka plátna bez okrajů, které pruh s lístky drží od kraje (96 z každé strany). */
        const val MISTO = 1920 - 2 * 96

        /**
         * Od kterého lístku začíná řada velkých, když je [vybrany] ten a ten. Řada se posune, jen když vybraný vyjede
         * z ní: dojedeš na útržek, ten se zvětší a velký na opačném konci se zmenší.
         */
        fun okno(od: Int, vybrany: Int, velkych: Int, pocet: Int) = when {
            vybrany < od -> vybrany
            vybrany >= od + velkych -> vybrany - velkych + 1
            else -> od
        }.coerceIn(0, maxOf(0, pocet - velkych))

        /** Co v paměti projektoru nedává smysl, nahradí výchozí hodnota. */
        fun platna(vyber: Int, zare: Int, tlumit: Boolean, pruh: Int, velikost: Int, utrzky: Boolean = true) = Podoba().let { v ->
            Podoba(if (VYBER.any { it.first == vyber }) vyber else v.vyber, zare.coerceIn(0, 100), tlumit, if (pruh in PRUH.indices) pruh else v.pruh, if (velikost in VELIKOST.indices) velikost else v.velikost, utrzky)
        }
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
        /** Kde tlačítko ☰ vysune boční menu, viz [Volby.menu]. */
        const val MENU_NIKDE = 0
        const val MENU_TV = 1
        const val MENU_VSUDE = 2
    }
    private val p = c.getSharedPreferences("volby", Context.MODE_PRIVATE)

    /** Prázdné = ještě si nevybral, platí výchozí lístky. */
    var listky: List<Listek>
        get() = try { Listek.seznam(JSONArray(p.getString("listky", "[]"))) } catch (e: JSONException) { emptyList() }
        set(v) = p.edit().putString("listky", JSONArray(v.map { it.json() }).toString()).apply()

    /** Plocha s velkým jménem lístku a barvou podle videa ([Promitani]) a stejně i ostatní obrazovky ([Styl]). Ne = jak Kino vypadalo do konce roku 2026. */
    var promitani: Boolean
        get() = p.getBoolean("promitani", true)
        set(v) = p.edit().putBoolean("promitani", v).apply()

    /** Vzhled lístků na ploše. */
    var podoba: Podoba
        get() = Podoba().let { v -> Podoba.platna(p.getInt("vzhledVyber", v.vyber), p.getInt("vzhledZare", v.zare), p.getBoolean("vzhledTlumit", v.tlumit), p.getInt("vzhledPruh", v.pruh), p.getInt("vzhledVelikost", v.velikost), p.getBoolean("vzhledUtrzky", v.utrzky)) }
        set(v) = p.edit().putInt("vzhledVyber", v.vyber).putInt("vzhledZare", v.zare).putBoolean("vzhledTlumit", v.tlumit).putInt("vzhledPruh", v.pruh).putInt("vzhledVelikost", v.velikost).putBoolean("vzhledUtrzky", v.utrzky).apply()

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

    /** Domů na otevřené ploše Kino vrátí tam, odkud se přišlo (hra na HDMI, televize, aplikace). */
    var domuZpet: Boolean
        get() = p.getBoolean("domuZpet", true)
        set(v) = p.edit().putBoolean("domuZpet", v).apply()

    /** Podržené Domů ukáže malý panel přes to, co zrovna běží, viz [Panel]. */
    var panel: Boolean
        get() = p.getBoolean("panel", true)
        set(v) = p.edit().putBoolean("panel", v).apply()

    /** Kde si Kino bere tlačítko ☰ a vysune jím nastavení přes obraz ([BocniMenu]). [menuKod] = které tlačítko to je. */
    var menu: Int
        get() = p.getInt("menu", MENU_VSUDE)
        set(v) = p.edit().putInt("menu", v.coerceIn(MENU_NIKDE, MENU_VSUDE)).apply()
    var menuKod: Int
        get() = p.getInt("menuKod", android.view.KeyEvent.KEYCODE_MENU)
        set(v) = p.edit().putInt("menuKod", v).apply()

    /** Kde svítí štítek s teplotou, viz [Stitek.ROHY]. Nula = nikde. [rohRozliseni] a [rohJas] = co je v něm navíc. */
    var roh: Int
        get() = p.getInt("roh", 0)
        set(v) = p.edit().putInt("roh", v.coerceIn(0, 4)).apply()
    var rohRozliseni: Boolean
        get() = p.getBoolean("rohRozliseni", false)
        set(v) = p.edit().putBoolean("rohRozliseni", v).apply()
    var rohJas: Boolean
        get() = p.getBoolean("rohJas", false)
        set(v) = p.edit().putBoolean("rohJas", v).apply()

    /** Každou minutu se zapisují teploty, viz [Merak]. [mereniNazev] dostane každé nové spuštění, třeba „s destičkou“. */
    var mereni: Boolean
        get() = p.getBoolean("mereni", true)
        set(v) = p.edit().putBoolean("mereni", v).apply()
    var mereniNazev: String by Text("mereniNazev")

    /** Kterou cestou se přepíná na HDMI, viz [Spousteni.cestyHdmi]. Prázdné = zkouší se popořadě. */
    var hdmiCesta: String
        get() = p.getString("hdmiCesta", "").orEmpty()
        set(v) = p.edit().putString("hdmiCesta", v).apply()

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

    /**
     * V seznamu stanic je i Prima sport na porovnání: vlastní přehrávání a oficiální aplikace prima+ ([Tv.NA_POROVNANI]).
     * Zapnuté, dokud si Fuki nevybere.
     */
    var tvPrima: Boolean
        get() = p.getBoolean("tvPrima", true)
        set(v) = p.edit().putBoolean("tvPrima", v).apply()

    /** Televize hraje ČT chráněnou cestou (Widevine), aby byly vidět i pořady, kde je jinak cedule o ochraně. */
    var tvChranene: Boolean
        get() = p.getBoolean("tvChranene", true)
        set(v) = p.edit().putBoolean("tvChranene", v).apply()

    /** Český překlad her z telefonu (aplikace PlayCaption) přes obraz z HDMI. Zapíná si ho Fuki. */
    var titulky: Boolean
        get() = p.getBoolean("titulky", false)
        set(v) = p.edit().putBoolean("titulky", v).apply()

    /** Kde Fuki skončil u pořadů ČT ze záznamu, nejnovější první. Viz [Zaznamy.zapamatuj]. */
    var tvRozkoukane: String
        get() = p.getString("tvRozkoukane", "[]").orEmpty()
        set(v) = p.edit().putString("tvRozkoukane", v).apply()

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

    /** Aplikace, které jsou v seznamu Aplikace první, v tomhle pořadí. Označení balíčků, viz [SeznamAplikaci]. */
    var aplikaceHlavni: List<String>
        get() = try { org.json.JSONArray(p.getString("aplikaceHlavni", "[]")).let { a -> (0 until a.length()).map(a::getString) } } catch (e: org.json.JSONException) { emptyList() }
        set(v) = p.edit().putString("aplikaceHlavni", org.json.JSONArray(v).toString()).apply()

    /** Aplikace, které v seznamu Aplikace být nemají. V projektoru zůstávají a lístek na ploše mít můžou. */
    var aplikaceSkryte: Set<String>
        get() = p.getStringSet("aplikaceSkryte", emptySet())!!.toSet()
        set(v) = p.edit().putStringSet("aplikaceSkryte", v.toSet()).apply()

    /** Vánoční videa, filmy a odpočet, viz [Vanoce]. */
    /**
     * Videa, která Fuki na ploše nechce (Nastavení → Pozadí a videa → Videa). V projektoru zůstávají. U videí z GitHubu je to
     * název bez přípony ([Video.popis]), u vlastních celé jméno souboru: tečka v něm je od sebe odliší.
     */
    var videaVypnuta: Set<String>
        get() = p.getStringSet("videaVypnuta", emptySet())!!.toSet()
        set(v) = p.edit().putStringSet("videaVypnuta", v.toSet()).apply()

    /** Videa z GitHubu, která Fuki z projektoru smazal. Kontrola je znovu nestáhne, dokud je nevrátí. */
    var videaSmazana: Set<String>
        get() = p.getStringSet("videaSmazana", emptySet())!!.toSet()
        set(v) = p.edit().putStringSet("videaSmazana", v.toSet()).apply()

    /**
     * Pořadí, ve kterém se videa na ploše střídají, když si je Fuki přerovnal. Klíče jako u [videaVypnuta].
     * Prázdné = jak přišla. Video, které tu není (nové), jde na konec.
     */
    var videaPoradi: List<String>
        get() = try { org.json.JSONArray(p.getString("videaPoradi", "[]")).let { a -> (0 until a.length()).map(a::getString) } } catch (e: org.json.JSONException) { emptyList() }
        set(v) = p.edit().putString("videaPoradi", org.json.JSONArray(v).toString()).apply()

    /** Videa na ploše se střídají náhodně místo popořadě. */
    var videaNahodne: Boolean
        get() = p.getBoolean("videaNahodne", false)
        set(v) = p.edit().putBoolean("videaNahodne", v).apply()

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
