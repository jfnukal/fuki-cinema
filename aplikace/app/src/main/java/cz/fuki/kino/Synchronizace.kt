package cz.fuki.kino

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * Co má hrát a co už dostala Projectivy. Drží se v projektoru, takže funguje i bez internetu.
 *
 * Projectivy si předaný seznam pamatuje a přehrává z něj, i když už platí novější. Soubor se proto smaže,
 * až když si převezme jiný seznam. Na hodiny se nespoléhá: projektor je po zapnutí může mít špatně.
 */
class Seznam(private val slozka: File) {
    /** Jen soubory, které v projektoru opravdu jsou. Nečitelný seznam je chyba, ne prázdný seznam. */
    fun hraje(): List<File> = soubory(nactiStav())

    /**
     * Seznam pro Projectivy. Zapíše si, co předal, dřív než to předá.
     * [karta] je naposledy předané video ke kartě. Použije se, jen když evidence nejde přečíst.
     */
    fun predej(karta: String? = null): List<File> = synchronized(ZAMEK) {
        val v = try { nactiVydano() } catch (e: IOException) { null }
        try {
            val nove = hraje()
            val jmena = nove.map { it.name }
            when {
                // Nevíme, co Projectivy má. Chránit všechno, co v projektoru je, dokud si nový seznam nepřevezme.
                v == null -> zapis(Vydano(jmena, videa(), false, listOfNotNull(karta)))
                // I prázdný seznam se zapíše: znamená, že si Projectivy doplněk vybrala.
                !File(slozka, VYDANO).exists() -> zapis(Vydano(jmena, emptyList(), false, emptyList()))
                // Předchozí video může na plátně ještě dohrávat. Uvolní se až při dalším dotazu.
                jmena != v.ted -> zapis(Vydano(jmena, (v.ted + v.chranene).distinct(), false, v.karty))
                !v.prevzato -> zapis(v.copy(prevzato = true))
            }
            nove
        } catch (e: IOException) {
            // Co nejde přečíst nebo zapsat, to se nepředá: úklid by o tom nevěděl.
            soubory(v?.ted ?: emptyList())
        }
    }

    /**
     * Jedno video navíc mimo seznam, když Projectivy ohlásí vybranou kartu. I to se nejdřív zapíše a teprve pak předá.
     * Chrání se poslední dvě: to na plátně a předchozí, které může ještě dohrávat. Null = nepředávat, neví se jistě.
     */
    fun predejKarte(jmeno: String): File? = synchronized(ZAMEK) {
        try {
            val v = nactiVydano()
            val f = hraje().firstOrNull { it.name == jmeno } ?: return@synchronized null
            if (v.karty.firstOrNull() != jmeno) zapis(v.copy(karty = (listOf(jmeno) + v.karty).distinct().take(2)))
            f
        } catch (e: IOException) { null }
    }

    /** Je připravený jiný seznam, než jaký Projectivy naposledy dostala? */
    fun cekaNaPrevzeti(): Boolean = synchronized(ZAMEK) {
        try { File(slozka, VYDANO).exists() && nactiVydano().ted != hraje().map { it.name } } catch (e: IOException) { false }
    }

    fun uloz(hraje: List<String>) = synchronized(ZAMEK) { zapis(STAV, JSONObject().put("hraje", JSONArray(hraje))) }

    /** Smaže vše, co nehraje, co nemůže přehrávat Projectivy a co není v [nechat]. Když si není jistý, nemaže nic. */
    fun uklid(nechat: List<String> = emptyList()) = synchronized(ZAMEK) {
        val drzet = try {
            nactiVydano().let { nechat + nactiStav() + it.ted + it.chranene + it.karty } + STAV + VYDANO
        } catch (e: IOException) { return@synchronized }
        slozka.listFiles()?.filter { it.name !in drzet }?.forEach { it.delete() }
    }

    /** Všechna celá videa ve složce, i ta, která už nehrají. */
    fun videa(): List<String> = slozka.list()?.filter { it.endsWith(".mp4") } ?: emptyList()

    /** [karty]: naposledy předaná videa ke kartám, nejnovější první. Seznam je neuvolní, to umí jen další karta. */
    private data class Vydano(val ted: List<String>, val drive: List<String>, val prevzato: Boolean, val karty: List<String>) {
        val chranene get() = if (prevzato) emptyList() else drive
    }

    private fun soubory(jmena: List<String>) = jmena.map { File(slozka, it) }.filter { it.isFile }

    private fun nactiStav(): List<String> = nacti(STAV, emptyList()) { seznam("hraje") }

    private fun nactiVydano() = nacti(VYDANO, Vydano(emptyList(), emptyList(), true, emptyList())) {
        // Verze do 0.18 karty nezapisovaly.
        Vydano(seznam("ted"), seznam("drive"), getBoolean("prevzato"), if (has("karty")) seznam("karty") else emptyList())
    }

    /** Chybějící soubor = první spuštění. Nečitelný nebo neúplný = chyba. */
    private fun <T> nacti(soubor: String, poprve: T, precti: JSONObject.() -> T): T {
        val f = File(slozka, soubor)
        if (!f.exists()) return poprve
        return try { JSONObject(f.readText()).precti() } catch (e: JSONException) { throw IOException("Poškozený soubor $soubor", e) }
    }

    private fun JSONObject.seznam(klic: String): List<String> = getJSONArray(klic).let { p ->
        (0 until p.length()).map { p.get(it) as? String ?: throw JSONException("$klic: čeká se text") }
    }

    private fun zapis(v: Vydano) =
        zapis(VYDANO, JSONObject().put("ted", JSONArray(v.ted)).put("drive", JSONArray(v.drive)).put("prevzato", v.prevzato).put("karty", JSONArray(v.karty)))

    private fun zapis(soubor: String, obsah: JSONObject) {
        val novy = File(slozka, "$soubor.novy")
        FileOutputStream(novy).use {
            it.write(obsah.toString().toByteArray())
            it.fd.sync() // Projektor se vypíná i ze zásuvky. Bez tohohle by mohl zůstat prázdný soubor.
        }
        if (!novy.renameTo(File(slozka, soubor))) throw IOException("Seznam videí nejde uložit")
    }

    companion object {
        private const val STAV = "stav.json"
        private const val VYDANO = "vydano.json"
        // Krátký zámek jen na soubory, služba pro Projectivy pod ním nikdy nečeká na internet.
        private val ZAMEK = Any()
    }
}

/**
 * Srovná složku v projektoru s GitHubem. Nový seznam platí, až když jsou všechna videa celá stažená.
 * Při jakékoli chybě hraje dál to, co hrálo.
 */
class Synchronizace(
    private val slozka: File,
    private val sit: Sit,
    private val zdroj: Zdroj = Zdroj(),
    private val volno: () -> Long = { slozka.usableSpace },
    /**
     * Názvy videí ([Video.popis]), která Fuki z projektoru smazal. Nestahují se a nehrají, i když na GitHubu jsou.
     * Čte se až pod zámkem kontroly: kontrola, která na zámek čekala, zatímco Fuki mazal, musí vidět už nový seznam.
     */
    private val vynechat: () -> Set<String> = { emptySet() },
) {
    data class Vysledek(val zmena: Boolean, val zprava: String, val karty: Map<String, String>? = null, val obdobi: Map<String, String>? = null)

    private val seznam = Seznam(slozka)

    fun spust(stop: () -> Boolean = { false }): Vysledek { synchronized(ZAMEK) { return srovnej(stop) } }

    private fun srovnej(stop: () -> Boolean): Vysledek {
        if (!slozka.isDirectory && !slozka.mkdirs()) throw IOException("Složka pro videa nejde vytvořit")
        val soubory = sit.vydani(zdroj, Zdroj.VIDEA)
            ?: return Vysledek(false, "Na GitHubu zatím není vydání s videi")
        // Chybějící nastavení je chyba. Prázdné by potichu zapnulo vypnutá videa.
        val nastaveni = try {
            JSONObject(sit.text(zdroj.nastaveni, "*/*"))
        } catch (e: NenalezenoException) { throw IOException("Na GitHubu chybí nastaveni.json") }

        // null = seznam je poškozený. Pak se za hrající bere každé video v projektoru a seznam se zapíše znovu.
        val ted = try { seznam.hraje().map { it.name } } catch (e: IOException) { null }
        val naGitHubu = Vyber.vyber(soubory, nastaveni, (ted ?: seznam.videa()).map(Video::nazev).toSet())
        val smazana = vynechat()
        val chci = naGitHubu.filter { Video.popis(it.soubor) !in smazana }
        val karty = Vyber.karty(nastaveni)
        val obdobi = Vyber.obdobi(nastaveni)
        if (naGitHubu.isEmpty()) return Vysledek(false, "Na GitHubu není žádné video, hraje dál to poslední")
        // Fuki si smazal všechno, co na GitHubu je. Není co stahovat a prázdný seznam je v pořádku.
        if (chci.isEmpty()) {
            val zmena = ted != emptyList<String>()
            if (zmena) seznam.uloz(emptyList())
            seznam.uklid()
            return Vysledek(zmena, "Všechna videa z GitHubu jsou v projektoru smazaná", karty, obdobi)
        }

        val chybi = chci.filter { !File(slozka, it.soubor).isFile }
        // Uklidit dřív, než se měří místo. Opuštěné stahování by jinak blokovalo každý další pokus.
        seznam.uklid(chci.map { it.soubor } + chybi.map { it.soubor + ".part" })
        val potreba = chybi.sumOf { it.velikost - File(slozka, it.soubor + ".part").length() }
        if (chybi.isNotEmpty() && volno() < potreba + REZERVA) {
            throw IOException("Málo místa: chybí ${(potreba + REZERVA - volno()) / 1_000_000 + 1} MB")
        }
        chybi.forEach { sit.stahni(it.url, File(slozka, it.soubor), it.velikost, it.sha256, stop) }

        val nove = chci.map { it.soubor }
        val zmena = nove != ted
        if (zmena) seznam.uloz(nove)
        seznam.uklid()
        return Vysledek(zmena, if (zmena) "Nová videa: ${chci.joinToString { Video.popis(it.soubor) }}" else "Vše aktuální", karty, obdobi)
    }

    companion object {
        private val ZAMEK = Any()
        private const val REZERVA = 300_000_000L

        /**
         * Vyřadí video [nazev] ([Video.popis]) ze seznamu a uklidí jeho soubor. Počká, až doběhne rozdělaná kontrola:
         * ta by ho jinak do seznamu vrátila. Soubor, který zrovna drží Projectivy, zmizí až při dalším úklidu.
         * [zapis] si pod stejným zámkem poznamená, že je video smazané: dvě mazání se tak nepřepíšou a další kontrola
         * už zápis uvidí. Vrací true, když v seznamu bylo.
         */
        fun smaz(slozka: File, nazev: String, zapis: () -> Unit = {}): Boolean = synchronized(ZAMEK) {
            zapis()
            val s = Seznam(slozka)
            val ted = s.hraje().map { it.name }
            val nove = ted.filter { Video.popis(it) != nazev }
            if (nove != ted) s.uloz(nove)
            s.uklid()
            nove != ted
        }

        /** Změna toho, co je smazané (třeba vrácení všech), pod zámkem kontroly. */
        fun <T> podZamkem(co: () -> T): T = synchronized(ZAMEK) { co() }
    }
}
