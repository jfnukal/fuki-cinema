package cz.fuki.kino

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * Co má hrát a co už dostala Projectivy. Drží se v projektoru, takže funguje i bez internetu.
 *
 * Projectivy si předaný seznam pamatuje a přehrává z něj, i když už platí novější. Soubor se proto smaže,
 * až když si převezme jiný seznam. Na hodiny se nespoléhá: projektor je po zapnutí může mít špatně.
 */
class Seznam(private val slozka: File) {
    /** Jen soubory, které v projektoru opravdu jsou. */
    fun hraje(): List<File> = soubory(nacti(STAV).seznam("hraje"))

    /** Seznam pro Projectivy. Zapíše si, co předal, dřív než to předá. */
    fun predej(): List<File> = synchronized(ZAMEK) {
        val nove = hraje()
        val jmena = nove.map { it.name }
        val v = nacti(VYDANO)
        val ted = v.seznam("ted")
        val prevzato = v.optBoolean("prevzato")
        try {
            if (jmena != ted) {
                // Předchozí video může na plátně ještě dohrávat. Uvolní se až při dalším dotazu.
                val drive = (if (prevzato) emptyList() else v.seznam("drive")) + ted
                zapis(VYDANO, JSONObject().put("ted", JSONArray(jmena)).put("drive", JSONArray(drive.distinct())).put("prevzato", false))
            } else if (!prevzato) {
                zapis(VYDANO, v.put("prevzato", true))
            }
            nove
        } catch (e: IOException) {
            soubory(ted) // Co nejde zapsat, to se nepředá: úklid by o tom nevěděl.
        }
    }

    fun uloz(hraje: List<String>) = synchronized(ZAMEK) { zapis(STAV, JSONObject().put("hraje", JSONArray(hraje))) }

    /** Smaže vše, co nehraje, co nemůže přehrávat Projectivy a co není v [nechat]. */
    fun uklid(nechat: List<String> = emptyList()) = synchronized(ZAMEK) {
        val v = nacti(VYDANO)
        val drzet = nechat + nacti(STAV).seznam("hraje") + v.seznam("ted") +
            (if (v.optBoolean("prevzato")) emptyList() else v.seznam("drive")) + STAV + VYDANO
        slozka.listFiles()?.filter { it.name !in drzet }?.forEach { it.delete() }
    }

    private fun soubory(jmena: List<String>) = jmena.map { File(slozka, it) }.filter { it.isFile }

    private fun zapis(soubor: String, obsah: JSONObject) {
        val novy = File(slozka, "$soubor.novy")
        novy.writeText(obsah.toString())
        if (!novy.renameTo(File(slozka, soubor))) throw IOException("Seznam videí nejde uložit")
    }

    private fun nacti(soubor: String): JSONObject =
        try { JSONObject(File(slozka, soubor).readText()) } catch (e: Exception) { JSONObject() }

    private fun JSONObject.seznam(klic: String): List<String> =
        optJSONArray(klic)?.let { p -> (0 until p.length()).map { p.getString(it) } } ?: emptyList()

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
) {
    data class Vysledek(val zmena: Boolean, val zprava: String)

    private val seznam = Seznam(slozka)

    fun spust(stop: () -> Boolean = { false }): Vysledek { synchronized(ZAMEK) { return srovnej(stop) } }

    private fun srovnej(stop: () -> Boolean): Vysledek {
        if (!slozka.isDirectory && !slozka.mkdirs()) throw IOException("Složka pro videa nejde vytvořit")
        val soubory = sit.vydani(zdroj, Zdroj.VIDEA)
            ?: return Vysledek(false, "Na GitHubu zatím není vydání s videi")
        // Chybějící nastavení je chyba. Prázdné by potichu zapnulo vypnutá videa.
        val nastaveni = try {
            JSONObject(sit.text(zdroj.nastaveni, "application/vnd.github.raw+json"))
        } catch (e: NenalezenoException) { throw IOException("Na GitHubu chybí nastaveni.json") }

        val ted = seznam.hraje().map { it.name }
        val chci = Vyber.vyber(soubory, nastaveni, ted.map(Video::nazev).toSet())
        if (chci.isEmpty()) return Vysledek(false, "Na GitHubu není žádné video, hraje dál to poslední")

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
        return Vysledek(zmena, if (zmena) "Nová videa: ${chci.joinToString { Video.popis(it.soubor) }}" else "Vše aktuální")
    }

    companion object {
        private val ZAMEK = Any()
        private const val REZERVA = 300_000_000L
    }
}
