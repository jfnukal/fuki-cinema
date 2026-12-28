package cz.fuki.kino

import java.io.File

/**
 * Teploty z projektoru (Fuki 28. 12.: „zda bychom ty teploty mohli vypisovat jinak, třeba v nastavení našeho launcheru“).
 *
 * Laser, barevné kolo a okolí se čtou ze stejných souborů jako v servisním menu výrobce (LaserProjEngMenu.apk, obrazovka
 * TemperatureMonitorActivity). Projektor je dá přečíst i obyčejné aplikaci, ověřeno 28. 12. průzkumem přímo na něm.
 * Teplotu obrazového čipu (dmd_temp) neměří, je v ní pořád nula. Jen se čte, a jen na vlákně mimo obrazovku.
 */
internal object Teploty {
    /** [klic] = odkud to je. [stupne] null = čidlo v projektoru je, ale teď neřeklo nic rozumného. */
    class Udaj(val klic: String, val jmeno: String, val stupne: Double?) { val hodnota get() = stupne?.let { "${Math.round(it)} °C" } ?: "neměří" }

    /** Pořadí čidel ovladače podle servisního menu: 0 okolí, 1 barevné kolo, 2 a 3 laser. Tady jde nejteplejší první. */
    private val PROJEKTOR = listOf(2 to "Laser 1", 3 to "Laser 2", 1 to "Barevné kolo", 0 to "Uvnitř projektoru")
    private val ovladac get() = File(sys, "class/projector/laser-projector")

    /** Zkoušky dosazují vlastní složku. */
    @Volatile internal var sys = File("/sys")

    /** Jedny ovladače píšou tisíciny stupně, druhé celé stupně. Nula a nesmysl znamenají čidlo, které neměří. */
    fun stupne(text: String): Double? = text.trim().toDoubleOrNull()?.let { if (Math.abs(it) >= 1_000) it / 1_000 else it }?.takeIf { it >= 1 && it <= 150 }

    /** Víc než jeden řádek ([kolik] bajtů) se vrací i s konci řádků. */
    internal fun cti(f: File, kolik: Int = 160): String? = try {
        f.inputStream().use { s -> ByteArray(kolik).let { b -> s.read(b).let { n -> if (n <= 0) "" else String(b, 0, n, Charsets.UTF_8) } } }.replace(if (kolik > 160) Regex("\\u0000+") else Regex("[\\s\\u0000]+"), " ").trim()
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
        // Čidlo ovladače, které jednou neodpoví (ovladač bývá chvilku zaneprázdněný), o řádek nepřijde: stránka by poskakovala.
        val projektor = PROJEKTOR.mapNotNull { (n, jmeno) -> File(ovladac, "projector-$n-temp").takeIf { it.isDirectory }?.let { d -> Udaj("projektor$n", jmeno, cti(File(d, "temp"))?.let(::stupne)) } }
        val zony = slozky(File(sys, "class/thermal")).filter { it.name.startsWith("thermal_zone") }.mapNotNull { z ->
            val druh = cti(File(z, "type")).orEmpty()
            // „projector_thermal“ vrací na projektoru nesmysly (-274859379500) a jeho čidla se čtou přímo z ovladače.
            if ("projector" in druh) return@mapNotNull null
            val t = cti(File(z, "temp"))?.let(::stupne) ?: return@mapNotNull null
            Udaj(z.name, jmeno(druh), t)
        }
        val cidla = slozky(File(sys, "class/hwmon")).flatMap { h ->
            slozky(h).filter { Regex("temp\\d+_input").matches(it.name) }.mapNotNull { f ->
                val t = cti(f)?.let(::stupne) ?: return@mapNotNull null
                val popis = cti(File(h, f.name.replace("_input", "_label"))).orEmpty().ifEmpty { cti(File(h, "name")).orEmpty() }
                Udaj("${h.name}/${f.name}", jmeno(popis), t)
            }
        }
        // Dvě čidla stejného jména by nešlo rozeznat.
        val vse = projektor + zony + cidla
        return vse.map { u -> vse.filter { it.jmeno == u.jmeno }.let { s -> if (s.size == 1) u else Udaj(u.klic, "${u.jmeno} ${s.indexOf(u) + 1}", u.stupne) } }
    }

    /**
     * Na jaký stupeň jede ventilátor. Null = projektor to neřekl. Soubor dává dvě čísla („5 0“), první sedí s fan1_control.
     * Co znamená druhé a jaký stupeň je nejvyšší, nevíme.
     */
    fun ventilator(): Int? = cti(File(ovladac, "fan_level"))?.substringBefore(' ')?.toIntOrNull()

    /** [stupne] = z čeho je barva, null = nic se neměří. */
    class Shrnuti(val slovy: String, val stupne: Double?)

    /**
     * Jedno číslo do štítku a na řádek v nastavení: teplejší laser. Vždycky je napsané, čí to číslo je. Když měří jen
     * jeden laser, řekne se který, a když ani jeden, je to „laser —“. Barevné kolo ani nic jiného ho nezastoupí:
     * o deset stupňů chladnější číslo na místě laseru by vypadalo, že projektor vychladl.
     */
    fun shrnuti(t: List<Udaj>): Shrnuti {
        val lasery = t.filter { it.jmeno.startsWith("Laser") }
        val meri = lasery.filter { it.stupne != null }
        val nej = meri.maxByOrNull { it.stupne ?: 0.0 }
        return when {
            // Zařízení, které čidla laseru nemá vůbec, třeba emulátor.
            lasery.isEmpty() -> t.firstOrNull { it.stupne != null }.let { u -> Shrnuti(u?.let { "${it.jmeno.lowercase()} ${it.hodnota}" }.orEmpty(), u?.stupne) }
            nej == null -> Shrnuti("laser —", null)
            meri.size < 2 -> Shrnuti("${nej.jmeno.lowercase()}: ${nej.hodnota}", nej.stupne)
            else -> Shrnuti("laser ${nej.hodnota}", nej.stupne)
        }
    }

    /** Šedá pro „neví se“: čidlo neměří, nebo je číslo staré. */
    const val NEVIM = 0xFF8792A2.toInt()
    private val STUPNICE = listOf(30.0 to 0x7FB4E6, 50.0 to 0xFFE2B8, 68.0 to 0xFFB057, 84.0 to 0xFF7A3D, 100.0 to 0xFF4D3A)

    /**
     * Barva podle tepla: studená do modra, teplá jantarová, horká do červena. Je to jen měřítko pro oko. Kde je hranice
     * toho, co projektoru ještě nevadí, nevíme, a barva to neříká. Null = [NEVIM].
     */
    fun barva(stupne: Double?): Int {
        if (stupne == null || stupne.isNaN()) return NEVIM
        val i = STUPNICE.indexOfLast { it.first <= stupne }
        if (i < 0) return STUPNICE.first().second or (0xFF shl 24)
        if (i == STUPNICE.lastIndex) return STUPNICE.last().second or (0xFF shl 24)
        val (a, od) = STUPNICE[i]; val (b, po) = STUPNICE[i + 1]
        val k = (stupne - a) / (b - a)
        fun slozka(posun: Int) = Math.round(((od shr posun) and 0xFF) + (((po shr posun) and 0xFF) - ((od shr posun) and 0xFF)) * k).toInt()
        return (0xFF shl 24) or (slozka(16) shl 16) or (slozka(8) shl 8) or slozka(0)
    }

    /** Kam na proužku od 20 do 100 °C teplota patří. */
    fun podil(stupne: Double): Float = ((stupne - 20) / 80).coerceIn(0.0, 1.0).toFloat()

    /** Zkoušky posouvají čas. */
    @Volatile internal var hodiny: () -> Long = { android.os.SystemClock.elapsedRealtime() }
    private const val STARE_MS = 10_000L

    /**
     * Je měření z času [kdy] ještě k ukázání? Měří se, jen dokud je stránka vidět. Číslo z doby před odchodem jinam
     * by po návratu vypadalo jako dnešní teplota, a stejně tak číslo, po kterém ovladač přestal odpovídat.
     */
    fun cerstve(ted: Long, kdy: Long): Boolean = kdy != 0L && ted - kdy in 0 until STARE_MS
}
