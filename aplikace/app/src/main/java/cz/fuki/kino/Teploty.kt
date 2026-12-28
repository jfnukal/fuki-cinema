package cz.fuki.kino

import java.io.File

/**
 * Teploty z projektoru (Fuki 28. 12.: „zda bychom ty teploty mohli vypisovat jinak, třeba v nastavení našeho launcheru“).
 *
 * Teplotu procesoru dává Android na známém místě. Teploty laseru a barevného kola ukazuje jen servisní menu výrobce
 * a kudy je čte, nikde popsané není. Hledá to [Pruzkum].
 * Jen se čte. Číst jen na vlákně mimo obrazovku.
 */
internal object Teploty {
    /** [klic] = odkud to je. */
    class Udaj(val klic: String, val jmeno: String, val stupne: Double) { val hodnota get() = "${Math.round(stupne)} °C" }

    /** Zkoušky dosazují vlastní složku. */
    @Volatile internal var sys = File("/sys")

    /** Jedny ovladače píšou tisíciny stupně, druhé celé stupně. Nula a nesmysl znamenají čidlo, které neměří. */
    fun stupne(text: String): Double? = text.trim().toDoubleOrNull()?.let { if (Math.abs(it) >= 1_000) it / 1_000 else it }?.takeIf { it >= 1 && it <= 150 }

    internal fun cti(f: File): String? = try {
        f.inputStream().use { s -> ByteArray(160).let { b -> s.read(b).let { n -> if (n <= 0) "" else String(b, 0, n, Charsets.UTF_8) } } }.replace(Regex("[\\s\\u0000]+"), " ").trim()
    } catch (e: Exception) { null }

    internal fun slozky(f: File): List<File> = try { f.listFiles()?.sortedBy { it.name }.orEmpty() } catch (e: SecurityException) { emptyList() }

    private fun jmeno(druh: String): String = when {
        druh.isEmpty() -> "Čidlo"
        Regex("cpu|soc|ap[-_]|core", RegexOption.IGNORE_CASE).containsMatchIn(druh) -> "Procesor"
        Regex("gpu|mali", RegexOption.IGNORE_CASE).containsMatchIn(druh) -> "Grafika"
        Regex("ddr|mem", RegexOption.IGNORE_CASE).containsMatchIn(druh) -> "Paměť"
        else -> druh
    }

    /** Teploty, které jdou číst teď. Prázdné = projektor aplikaci žádnou neukáže. */
    fun nacti(): List<Udaj> {
        val zony = slozky(File(sys, "class/thermal")).filter { it.name.startsWith("thermal_zone") }.mapNotNull { z ->
            val t = cti(File(z, "temp"))?.let(::stupne) ?: return@mapNotNull null
            Udaj(z.name, jmeno(cti(File(z, "type")).orEmpty()), t)
        }
        val cidla = slozky(File(sys, "class/hwmon")).flatMap { h ->
            slozky(h).filter { Regex("temp\\d+_input").matches(it.name) }.mapNotNull { f ->
                val t = cti(f)?.let(::stupne) ?: return@mapNotNull null
                val popis = cti(File(h, f.name.replace("_input", "_label"))).orEmpty().ifEmpty { cti(File(h, "name")).orEmpty() }
                Udaj("${h.name}/${f.name}", jmeno(popis), t)
            }
        }
        // Dvě čidla stejného jména by nešlo rozeznat.
        val vse = zony + cidla
        return vse.map { u -> vse.filter { it.jmeno == u.jmeno }.let { s -> if (s.size == 1) u else Udaj(u.klic, "${u.jmeno} ${s.indexOf(u) + 1}", u.stupne) } }
    }
}
