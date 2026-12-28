package cz.fuki.kino

import android.content.Context
import java.io.File
import java.io.InputStream
import java.util.zip.ZipFile

/**
 * Odkud servisní menu bere teploty laseru a barevného kola (fotky z projektoru 28. 12.: ovladač
 * /sys/class/projector/laser-projector, program com.fengmi.testsuite, obrazovka TemperatureMonitorActivity).
 * Tu obrazovku smí otevřít jen výrobce, a který soubor čte, popsané není. Průzkum proto najde v programu cesty a jména.
 *
 * Jen čte: seznam souborů ovladače, texty v programech systému a hodnoty souborů, jejichž jméno mluví o měření.
 * Nic nezapisuje, nespouští ani sám neodesílá. Výsledek si Fuki zkopíruje v telefonu, viz [PresTelefon].
 */
internal object Pruzkum {
    /** Zkoušky dosazují vlastní složku. */
    @Volatile internal var system = File("/system")
    @Volatile var text = ""; private set
    @Volatile var bezi = false; private set

    private const val PROGRAM = "com.fengmi.testsuite"
    private const val OVLADAC = "/sys/class/projector"
    /** Systém má přes gigabajt. Co se nestihne, to výsledek přizná. */
    private const val NEJDELE_MS = 60_000L

    fun spust(c: Context) {
        synchronized(this) { if (bezi) return; bezi = true; text = "" }
        val app = c.applicationContext
        Thread({ try { hledej(app) } catch (e: Throwable) { pis("Chyba", listOf(e.toString())) } finally { bezi = false } }, "pruzkum").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }.start()
    }

    private fun pis(nadpis: String, radky: Collection<String>) { text += "== $nadpis\n" + radky.joinToString("\n").ifEmpty { "nic" } + "\n\n" }

    private fun hledej(c: Context) {
        pis("Kino", listOf(BuildConfig.VERSION_NAME))
        pis("Ovladač projektoru", ovladac())
        pis("Čidla", cidla())
        val i = try { c.packageManager.getApplicationInfo(PROGRAM, 0) } catch (e: Exception) { null }
        val slozka = i?.let { File(it.sourceDir).parentFile }
        val soubory = slozka?.walkTopDown()?.filter { it.isFile }?.toList().orEmpty()
        pis("Program", listOf(i?.sourceDir ?: "$PROGRAM tu není") + soubory.map { "${it.path} ${it.length()}${if (it.canRead()) "" else " nejde číst"}" })
        val v = vProgramu(soubory)
        pis("Cesty v programu", v.cesty); pis("Třídy v programu", v.tridy); pis("Slova v programu", v.slova)
        val konec = System.nanoTime() + NEJDELE_MS * 1_000_000
        val jinde = vSystemu(konec)
        pis("Kdo další ovladač používá", jinde)
        pis("Hodnoty", hodnoty(v.cesty + jinde.map { it.substringBefore(' ') }))
        pis("Služby", listOf(sluzby().joinToString(", ")))
    }

    /** Jen jména a práva, i o patro níž. Otevřít se smí jen soubor o měření: čtení některých ovladačů něco dělá. */
    fun ovladac(): List<String> {
        val ven = ArrayList<String>()
        fun projdi(d: File, jmeno: String, hloubka: Int) {
            for (f in Teploty.slozky(d)) {
                val j = "$jmeno/${f.name}"
                // Odkazy „subsystem“ a „device“ vedou zpátky nahoru.
                if (f.isDirectory) { if (f.name in setOf("subsystem", "driver", "power")) continue; ven += "$j/"; if (hloubka > 0) projdi(f, j, hloubka - 1) }
                else ven += "$j ${if (f.canRead()) "r" else "-"}${if (f.canWrite()) "w" else "-"}" + if (MERENI.containsMatchIn(f.name)) " = ${Teploty.cti(f)}" else ""
            }
        }
        projdi(File(Teploty.sys, "class/projector"), "projector", 2)
        return ven.take(250)
    }

    /** Starší jádra nemají hodnoty převodníku přímo v hwmon, ale až v jeho „device“. */
    fun cidla(): List<String> = Teploty.slozky(File(Teploty.sys, "class/hwmon")).flatMap { h -> listOf(h, File(h, "device")) }.map { d ->
        "${d.path}: " + Teploty.slozky(d).filter { it.isFile }.joinToString(", ") { f -> f.name + if (VSTUP.containsMatchIn(f.name)) "=${Teploty.cti(f)}" else "" }
    }

    class Nalezy(val cesty: List<String>, val tridy: List<String>, val slova: List<String>)

    fun vProgramu(soubory: List<File>): Nalezy {
        val cesty = sortedSetOf<String>(); val tridy = sortedSetOf<String>(); val slova = sortedSetOf<String>()
        for (f in soubory) texty(f, Long.MAX_VALUE) { b, n ->
            val t = String(b, 0, n, Charsets.US_ASCII)
            CESTA.findAll(t).forEach { cesty += it.value }
            TRIDA.findAll(t).filter { VYROBCE.containsMatchIn(it.value) && "/R$" !in it.value }.forEach { tridy += it.value }
            if (n <= 90 && SLOVO.containsMatchIn(t) && !TRIDA.containsMatchIn(t)) slova += t
        }
        return Nalezy(cesty.take(200), tridy.take(200), slova.take(300))
    }

    /** Ostatní programy a knihovny, které na ovladač projektoru sahají: „cesta kdo, kdo“. */
    fun vSystemu(konec: Long): List<String> {
        val kdo = java.util.TreeMap<String, MutableSet<String>>()
        var preskoceno = 0
        // Napřed knihovny a programy výrobce, ty by to měly vědět spíš.
        val vse = listOf("lib", "bin", "vendor", "framework", "priv-app", "app").flatMap { s -> File(system, s).walkTopDown().filter { it.isFile && PROGRAMU.containsMatchIn(it.name) && "/arm64/" !in it.path }.toList() }
        for (f in vse.sortedBy { if (VYROBCE.containsMatchIn(it.path)) 0 else 1 }) {
            if (System.nanoTime() > konec) { preskoceno++; continue }
            texty(f, konec) { b, n -> if (jeOvladac(b, n)) CESTA.findAll(String(b, 0, n, Charsets.US_ASCII)).filter { it.value.startsWith(OVLADAC) }.forEach { kdo.getOrPut(it.value) { sortedSetOf() } += f.name } }
        }
        return kdo.map { (cesta, k) -> "$cesta ${k.take(6).joinToString(", ")}" }.take(200) + if (preskoceno > 0) listOf("(nestihlo se $preskoceno z ${vse.size} souborů)") else emptyList()
    }

    /** Hodnoty nalezených souborů, a zase jen těch o měření. */
    fun hodnoty(cesty: List<String>): List<String> = cesty.distinct().filter { it.startsWith("/sys/") }.mapNotNull { p ->
        val f = File(Teploty.sys, p.removePrefix("/sys/"))
        if (!f.isFile) null else "$p = " + if (MERENI.containsMatchIn(f.name)) Teploty.cti(f) ?: "nejde číst" else "je tam"
    }

    private fun sluzby(): List<String> = try {
        @Suppress("UNCHECKED_CAST")
        (Class.forName("android.os.ServiceManager").getMethod("listServices").invoke(null) as? Array<String>).orEmpty().toList()
    } catch (e: Exception) { emptyList() }

    /** Čitelné texty v souboru. Program systému je buď zabalený (apk, jar), nebo leží vedle už přeložený (odex). */
    fun texty(f: File, konec: Long, kam: (ByteArray, Int) -> Unit) {
        try {
            if (Regex("\\.(apk|jar)$").containsMatchIn(f.name)) ZipFile(f).use { z -> for (e in z.entries()) if (Regex("\\.(dex|so)$").containsMatchIn(e.name)) z.getInputStream(e).use { texty(it, konec, kam) } }
            else f.inputStream().use { texty(it, konec, kam) }
        } catch (e: java.io.IOException) { /* nejde číst nebo není zip */ } catch (e: SecurityException) { /* nesmí se */ }
    }

    private fun texty(s: InputStream, konec: Long, kam: (ByteArray, Int) -> Unit) {
        val blok = ByteArray(64 * 1024); val beh = ByteArray(240); var n = 0
        while (true) {
            val k = s.read(blok)
            if (k < 0) break
            if (System.nanoTime() > konec) return
            for (i in 0 until k) {
                val z = blok[i]
                if (z in 32..126) { if (n < beh.size) beh[n++] = z } else { if (n >= 5) kam(beh, n); n = 0 }
            }
        }
        if (n >= 5) kam(beh, n)
    }

    private val hledane = OVLADAC.toByteArray()
    private fun jeOvladac(b: ByteArray, n: Int): Boolean {
        for (i in 0..n - hledane.size) if (b[i] == hledane[0]) { var j = 1; while (j < hledane.size && b[i + j] == hledane[j]) j++; if (j == hledane.size) return true }
        return false
    }

    private val MERENI = Regex("temp|therm|ntc|^fan", RegexOption.IGNORE_CASE)
    private val VSTUP = Regex("^(in|temp)\\d+_input$|^name$")
    /** Před textem v dex bývá jeho délka, a ta umí vypadat jako písmeno. Cesta se proto hledá i uprostřed. */
    private val CESTA = Regex("/(?:sys|proc|dev|persist|param|data|mnt)/[\\w./%+-]+")
    private val TRIDA = Regex("L(?:[\\w$]+/)+[\\w$]+;")
    private val VYROBCE = Regex("fengmi|formovie|mitv|xiaomi|projector|droidlogic|amlogic|ServiceManager|SystemProperties", RegexOption.IGNORE_CASE)
    private val SLOVO = Regex("temper|temp(?![lto])|therm|ntc|wheel|laser|ambient|dmd|projector", RegexOption.IGNORE_CASE)
    private val PROGRAMU = Regex("\\.(so|apk|jar|odex|oat)$|^[^.]+$")
}
