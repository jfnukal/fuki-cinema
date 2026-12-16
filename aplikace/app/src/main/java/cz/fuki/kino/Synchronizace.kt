package cz.fuki.kino

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

/** Co má hrát. Drží se v projektoru, takže funguje i bez internetu. */
class Seznam(private val slozka: File) {
    /** Jen soubory, které v projektoru opravdu jsou. */
    fun hraje(): List<File> = nacti("hraje").map { File(slozka, it) }.filter { it.isFile }

    fun predchozi(): List<String> = nacti("predchozi")

    fun uloz(hraje: List<String>, predchozi: List<String>) {
        val novy = File(slozka, "$SOUBOR.novy")
        novy.writeText(JSONObject().put("hraje", JSONArray(hraje)).put("predchozi", JSONArray(predchozi)).toString())
        if (!novy.renameTo(File(slozka, SOUBOR))) throw IOException("Seznam videí nejde uložit")
    }

    private fun nacti(klic: String): List<String> = try {
        val p = JSONObject(File(slozka, SOUBOR).readText()).getJSONArray(klic)
        (0 until p.length()).map { p.getString(it) }
    } catch (e: Exception) { emptyList() }

    companion object { const val SOUBOR = "stav.json" }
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
        val nastaveni = try {
            JSONObject(sit.text(zdroj.nastaveni, "application/vnd.github.raw+json"))
        } catch (e: NenalezenoException) { JSONObject() }

        val ted = seznam.hraje().map { it.name }
        val chci = Vyber.vyber(soubory, nastaveni, ted.map { it.substringBefore('.') }.toSet())
        if (chci.isEmpty()) return Vysledek(false, "Na GitHubu není žádné video, hraje dál to poslední")

        val chybi = chci.filter { !File(slozka, it.soubor).isFile }
        val potreba = chybi.sumOf { it.velikost - File(slozka, it.soubor + ".part").length() }
        if (chybi.isNotEmpty() && volno() < potreba + REZERVA) {
            throw IOException("Málo místa: chybí ${(potreba + REZERVA - volno()) / 1_000_000 + 1} MB")
        }
        chybi.forEach { sit.stahni(it.url, File(slozka, it.soubor), it.velikost, it.sha256, stop) }

        val nove = chci.map { it.soubor }
        val zmena = nove != ted
        if (zmena) seznam.uloz(nove, ted)
        uklid(nove + seznam.predchozi())
        return Vysledek(zmena, if (zmena) "Nová videa: ${chci.joinToString { it.jmeno }}" else "Vše aktuální")
    }

    /** Předchozí sada zůstává: Projectivy si starý seznam ještě chvíli pamatuje. */
    private fun uklid(nechat: List<String>) {
        slozka.listFiles()?.filter { it.name != Seznam.SOUBOR && it.name !in nechat }?.forEach { it.delete() }
    }

    companion object {
        private val ZAMEK = Any()
        private const val REZERVA = 300_000_000L
    }
}
