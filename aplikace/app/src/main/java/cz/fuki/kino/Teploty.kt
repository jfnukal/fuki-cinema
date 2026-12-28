package cz.fuki.kino

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import java.io.File

/**
 * Teploty z projektoru (Fuki 28. 12.: „zda bychom ty teploty mohli vypisovat jinak, třeba v nastavení našeho launcheru“).
 *
 * Teplotu procesoru dává Android na známém místě. Teploty laseru a barevného kola ukazuje jen servisní menu výrobce
 * a kudy je čte, nikde popsané není. [pruzkum] proto vypíše, co z toho projektor obyčejné aplikaci ukáže.
 * Jen se čte, nic se nikam nezapisuje, nespouští ani neodesílá. Číst jen na vlákně mimo obrazovku.
 */
internal object Teploty {
    /** [klic] = odkud to je. */
    class Udaj(val klic: String, val jmeno: String, val stupne: Double) { val hodnota get() = "${Math.round(stupne)} °C" }
    class Cast(val nadpis: String, val radky: List<String>)

    /** Zkoušky dosazují vlastní složku. */
    @Volatile internal var sys = File("/sys")

    /** Jedny ovladače píšou tisíciny stupně, druhé celé stupně. Nula a nesmysl znamenají čidlo, které neměří. */
    fun stupne(text: String): Double? = text.trim().toDoubleOrNull()?.let { if (Math.abs(it) >= 1_000) it / 1_000 else it }?.takeIf { it >= 1 && it <= 150 }

    private fun cti(f: File): String? = try {
        f.inputStream().use { s -> ByteArray(160).let { b -> s.read(b).let { n -> if (n <= 0) "" else String(b, 0, n, Charsets.UTF_8) } } }.replace(Regex("[\\s\\u0000]+"), " ").trim()
    } catch (e: Exception) { null }

    private fun slozky(f: File): List<File> = try { f.listFiles()?.sortedBy { it.name }.orEmpty() } catch (e: SecurityException) { emptyList() }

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

    // ---- průzkum: co by se ještě číst dalo ----

    private val OVLADACE = Regex("projector|projection|laser|dlp|dmd|ntc|fan|lamp|wheel|optic|fengmi|mitv|saradc|thermal|hwmon", RegexOption.IGNORE_CASE)
    /** Otevírá se jen soubor, jehož jméno mluví o měření. Ostatní se jen vyjmenují: čtení některých ovladačů něco dělá. */
    private val MERENI = Regex("temp|therm|ntc|fan|^ch\\d|_ch\\d|^type$|^name$", RegexOption.IGNORE_CASE)
    private val KLICE = Regex("temperature|temp[._-]|[._-]temp$|therm|overheat|laser|(^|[._-])(ntc|fan|dmd|dlp)([._-]|$)|wheel", RegexOption.IGNORE_CASE)
    private val PROGRAMY = Regex("fengmi|formovie|projector|projection|mitv|factory|engineer", RegexOption.IGNORE_CASE)
    private val SOUCASTI = Regex("temp|therm|projector|projection|factory|engineer|laser|monitor", RegexOption.IGNORE_CASE)

    fun ovladace(): List<String> {
        val ven = ArrayList<String>()
        for (d in slozky(File(sys, "class")).filter { OVLADACE.containsMatchIn(it.name) }) {
            val (pod, primo) = slozky(d).partition { it.isDirectory }
            for (z in (if (primo.isEmpty()) emptyList() else listOf(d)) + pod) {
                val s = slozky(z).filter { it.isFile }
                val (mer, jine) = s.partition { MERENI.containsMatchIn(it.name) }
                ven += (if (z == d) d.name else "${d.name}/${z.name}") + ": " + (mer.map { f -> "${f.name}=${cti(f)?.take(40) ?: "nejde číst"}" } + jine.filter { it.name != "uevent" }.map { it.name }).take(24).joinToString(", ").ifEmpty { "prázdné" }
            }
        }
        val i2c = slozky(File(sys, "bus/i2c/devices")).mapNotNull { z -> cti(File(z, "name"))?.takeIf { it.isNotEmpty() }?.let { "${z.name} $it" } }
        if (i2c.isNotEmpty()) ven += "i2c: " + i2c.take(24).joinToString(", ")
        return ven
    }

    fun jenTeplotni(vse: List<Pair<String, String>>): List<String> = vse.filter { KLICE.containsMatchIn(it.first) }.map { "${it.first} = ${it.second.take(40)}" }.distinct().take(30)

    private fun vlastnosti(): List<Pair<String, String>> = try {
        val p = Runtime.getRuntime().exec("getprop")
        p.inputStream.bufferedReader().use { r -> r.readLines() }.mapNotNull { Regex("""\[(.+?)]: \[(.*)]""").matchEntire(it.trim())?.destructured?.let { (k, h) -> k to h } }
    } catch (e: Exception) { emptyList() }

    private fun nastaveni(c: Context): List<Pair<String, String>> = listOf("global", "system", "secure").flatMap { kde ->
        try {
            c.contentResolver.query(Uri.parse("content://settings/$kde"), arrayOf("name", "value"), null, null, null)?.use { k -> ArrayList<Pair<String, String>>().apply { while (k.moveToNext()) add("$kde/${k.getString(0)}" to k.getString(1).orEmpty()) } }.orEmpty()
        } catch (e: Exception) { emptyList<Pair<String, String>>() }
    }

    /** Služby, které v systému běží. Seznam je v Androidu 6 jen přes neveřejnou třídu. */
    private fun sluzby(): List<String> = try {
        @Suppress("UNCHECKED_CAST")
        (Class.forName("android.os.ServiceManager").getMethod("listServices").invoke(null) as? Array<String>).orEmpty().filter { SOUCASTI.containsMatchIn(it) || PROGRAMY.containsMatchIn(it) }
    } catch (e: Exception) { emptyList() }

    /** Programy výrobce a jejich části, které by o teplotě mohly vědět. „✓“ = obyčejná aplikace se na ni smí obrátit. */
    @Suppress("DEPRECATION")
    private fun programy(c: Context): List<String> {
        val pm = c.packageManager
        val vse = try { pm.getInstalledPackages(0) } catch (e: Exception) { return emptyList() }
        return vse.map { it.packageName }.filter { it != c.packageName && PROGRAMY.containsMatchIn(it) }.sorted().take(30).map { b ->
            val i = try { pm.getPackageInfo(b, PackageManager.GET_SERVICES or PackageManager.GET_PROVIDERS or PackageManager.GET_RECEIVERS or PackageManager.GET_ACTIVITIES) } catch (e: Exception) { null }
            fun smi(venku: Boolean, pravo: String?) = if (venku && (pravo == null || c.checkCallingOrSelfPermission(pravo) == PackageManager.PERMISSION_GRANTED)) " ✓" else ""
            val casti = i?.services.orEmpty().map { it.name to smi(it.exported, it.permission) } + i?.providers.orEmpty().map { it.name to smi(it.exported, it.readPermission) } +
                i?.receivers.orEmpty().map { it.name to smi(it.exported, it.permission) } + i?.activities.orEmpty().map { it.name to smi(it.exported, it.permission) }
            val nase = casti.filter { SOUCASTI.containsMatchIn(it.first.substringAfterLast('.')) }.map { it.first.substringAfterLast('.') + it.second }.distinct().take(8)
            b + if (nase.isEmpty()) "" else ": " + nase.joinToString(", ")
        }
    }

    /** Po částech, ať je něco vidět, i když se některý ovladač zasekne. */
    fun pruzkum(c: Context, prijmi: (Cast) -> Unit) {
        prijmi(Cast("Ovladače", ovladace()))
        prijmi(Cast("Hodnoty systému", jenTeplotni(vlastnosti() + nastaveni(c))))
        prijmi(Cast("Služby", sluzby()))
        prijmi(Cast("Programy výrobce", programy(c)))
    }
}
