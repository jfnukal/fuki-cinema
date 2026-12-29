package cz.fuki.kino

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.Locale

/**
 * Záznam teplot (nápad Codexu, Fuki 29. 12.): každou minutu jeden řádek, jedno spuštění projektoru je jeden soubor.
 * Fuki podle toho porovnává chlazení s destičkou a bez ní.
 *
 * Tady je jen to, co jde vyzkoušet bez Androidu: tvar souboru, čísla a výpis pro tabulkový program. Kdo a kdy měří,
 * je v [Merak].
 *
 * Do souboru se jen připisuje. Vypnutí projektoru uprostřed zápisu tak pokazí nejvýš poslední řádek a ten se přeskočí.
 * `b|značka běhu Androidu`, `n|název` (platí poslední), `c|čidlo|jméno`, `v|čas|ms od startu Androidu|čidlo=hodnota|…`
 */
internal object Mereni {
    /** Jak často se měří. */
    const val PO_MS = 60_000L
    /** Delší pauza v grafu přeruší čáru a do provozu se nepočítá: projektor spal, nebo Kino neběželo. */
    const val MEZERA_MS = 150_000L
    /** Po takhle dlouhé pauze začíná nové měření. Projektor mezitím vychladl. */
    const val NOVE_MS = 10 * 60_000L
    /** Po téhle době svícení bez pauzy bývá projektor zahřátý. Průměr z celého měření sráží náběh, proto je k němu i tenhle. */
    const val ZAHRATI_MS = 30 * 60_000L
    /** Kolik spuštění se drží. Víc už jen zabírá místo, první se mažou ta bez názvu. */
    const val NEJVYS = 200

    /** Co se zapisuje kromě teplot. V grafu teplot není, má jiné jednotky. */
    const val VENTILATOR = "ventilator"
    const val JAS = "jas"
    /** Čidla, jak jdou v přehledu za sebou. Ostatní za nimi v pořadí, v jakém se ozvala. */
    private val PORADI = listOf("projektor2", "projektor3", "projektor1", "projektor0")

    /** Nabídka na ovladači. Vlastní název jde napsat z telefonu. */
    val NAZVY = arrayOf("", "bez destičky", "s destičkou", "s ventilátorem", "s destičkou a ventilátorem")
    fun popis(nazev: String) = nazev.ifEmpty { "bez názvu" }
    /** Středník a uvozovky patří tabulce, svislá čára souboru. Rovnítko na začátku by tabulkový program bral jako vzorec. */
    fun nazev(t: String) = t.replace(Regex("[|;\"\\p{Cntrl}]+"), " ").replace(Regex("\\s+"), " ").trim().trimStart('=', '+', '-', '@', ' ').take(40).trim()

    class Hodnota(val klic: String, val jmeno: String, val kolik: Double)
    /** [od] = kolik ms od prvního měření. Počítá se z doby běhu Androidu: hodiny projektor po zapnutí teprve srovnává. */
    class Vzorek(val kdy: Long, val od: Long, val hodnoty: Map<String, Double>)
    /** [ustalene] = průměr ze zahřátého projektoru, viz [ZAHRATI_MS]. Null = tak dlouho v kuse nesvítil. */
    class Cisla(val nejmin: Double, val prumer: Double, val nejvic: Double, val ustalene: Double?)

    class Beh(val cislo: Int, val nazev: String, val znacka: String, private val jmena: Map<String, String>, val vzorky: List<Vzorek>, internal val posledniOdStartu: Long) {
        /** První vzorky mívají špatné hodiny, poslední je má srovnané. Začátek se proto počítá od konce. */
        val konec get() = vzorky.last().kdy
        val zacatek get() = konec - vzorky.last().od
        /** Hodiny projektoru se nesrovnaly ani jednou (bez internetu). Datum by si vymýšlelo. */
        val datumZnam get() = zacatek > 1_750_000_000_000L
        /** Jak dlouho projektor při tomhle spuštění svítil, bez pauz. */
        val provoz: Long get() = vzorky.zipWithNext { a, b -> b.od - a.od }.filter { it <= MEZERA_MS }.sum()
        val cidla: List<Pair<String, String>> get() = jmena.toList().sortedBy { (k, _) -> PORADI.indexOf(k).let { if (k == VENTILATOR || k == JAS) 1_000 else if (it < 0) 100 else it } }
        val teploty get() = cidla.filter { it.first != VENTILATOR && it.first != JAS }
        /** Jak dlouho projektor před každým vzorkem svítil v kuse. Po pauze se počítá znovu od nuly, protože mezitím chladl. */
        private val vKuse: List<Long> by lazy {
            var od = 0L
            vzorky.mapIndexed { i, s -> if (i > 0 && s.od - vzorky[i - 1].od > MEZERA_MS) od = s.od; s.od - od }
        }
        private fun spocti(hodnota: (Vzorek) -> Double?): Cisla? {
            val v = vzorky.mapIndexedNotNull { i, s -> hodnota(s)?.let { vKuse[i] to it } }
            if (v.isEmpty()) return null
            val teple = v.filter { it.first >= ZAHRATI_MS }.map { it.second }
            return Cisla(v.minOf { it.second }, v.map { it.second }.average(), v.maxOf { it.second }, teple.takeIf { it.size >= 5 }?.average())
        }
        fun cisla(klic: String): Cisla? = spocti { it.hodnoty[klic] }
        /**
         * Na jeden řádek do seznamu: teplejší z laserů, u jiného zařízení nejteplejší čidlo. Vybírá se v každém vzorku
         * zvlášť, stejně jako na štítku v rohu. Podle jediné špičky by se ukázal průměr toho chladnějšího.
         */
        fun hlavni(): Pair<String, Cisla>? {
            val lasery = teploty.filter { it.second.startsWith("Laser") }
            val klice = lasery.ifEmpty { teploty }.map { it.first }
            return spocti { s -> klice.mapNotNull { s.hodnoty[it] }.maxOrNull() }?.let { (if (lasery.isEmpty()) "nejteplejší čidlo" else "laser") to it }
        }
    }

    fun rozbor(cislo: Int, text: String): Beh? {
        var nazev = ""; var znacka = ""
        val jmena = LinkedHashMap<String, String>(); val vzorky = ArrayList<Vzorek>()
        var prvni: Long? = null; var posledni = Long.MIN_VALUE
        for (r in text.lineSequence()) {
            val p = r.split('|')
            when (p[0]) {
                "b" -> znacka = p.getOrElse(1) { "" }
                "n" -> nazev = nazev(p.getOrElse(1) { "" })
                "c" -> if (p.size == 3 && p[1].isNotEmpty() && p[2].isNotEmpty()) jmena[p[1]] = p[2]
                "v" -> {
                    val kdy = p.getOrNull(1)?.toLongOrNull() ?: continue
                    val odStartu = p.getOrNull(2)?.toLongOrNull() ?: continue
                    // Useknutý řádek končí uprostřed čísla. Celý má na konci tečku.
                    if (p.last() != ".") continue
                    val h = LinkedHashMap<String, Double>()
                    for (x in p.subList(3, p.size - 1)) { val k = x.substringBefore('='); x.substringAfter('=', "").toDoubleOrNull()?.takeIf { !it.isNaN() && !it.isInfinite() && k in jmena }?.let { h[k] = it } }
                    if (h.isEmpty() || odStartu <= posledni) continue
                    val od = prvni ?: odStartu.also { prvni = it }
                    posledni = odStartu
                    vzorky += Vzorek(kdy, odStartu - od, h)
                }
            }
        }
        return if (vzorky.isEmpty()) null else Beh(cislo, nazev, znacka, jmena, vzorky, posledni)
    }

    private val SOUBOR = Regex("(\\d{5})\\.txt")
    /** Jeden zámek pro měření, přejmenování i mazání. */
    private val zamek = Any()

    /** Čísla uložených měření, nejnovější první. */
    fun seznam(slozka: File): List<Int> = slozka.list().orEmpty().mapNotNull { SOUBOR.matchEntire(it)?.groupValues?.get(1)?.toInt() }.sortedDescending()
    private fun soubor(slozka: File, cislo: Int) = File(slozka, "%05d.txt".format(Locale.ROOT, cislo))
    fun nacti(slozka: File, cislo: Int): Beh? = try { rozbor(cislo, synchronized(zamek) { soubor(slozka, cislo).readText() }) } catch (e: IOException) { null }

    private fun pripis(f: File, text: String) {
        // Po výpadku proudu uprostřed řádku: nový začne na svém.
        val utrzeny = f.length() > 0 && java.io.RandomAccessFile(f, "r").use { it.seek(it.length() - 1); it.read() != '\n'.code }
        FileOutputStream(f, true).use { it.write(((if (utrzeny) "\n" else "") + text).toByteArray()) }
    }

    fun pojmenuj(slozka: File, cislo: Int, nazev: String): Boolean = synchronized(zamek) {
        val f = soubor(slozka, cislo)
        if (!f.isFile) return false
        try { pripis(f, "n|${nazev(nazev)}\n"); true } catch (e: IOException) { false }
    }

    /** Patří měření z času [odStartu] ještě k [b]? Stejný běh Androidu a jen krátká pauza. */
    fun pokracuje(b: Beh, znacka: String, odStartu: Long) = b.znacka == znacka && odStartu - b.posledniOdStartu in 0..NOVE_MS

    /** Zapíše jedno měření a vrátí číslo spuštění, ke kterému patří. Null = není co zapsat (projektor žádnou teplotu neřekl). */
    fun zapis(slozka: File, kdy: Long, odStartu: Long, znacka: String, nazev: String, hodnoty: List<Hodnota>): Int? = synchronized(zamek) {
        if (hodnoty.none { it.klic != VENTILATOR && it.klic != JAS }) return null
        slozka.mkdirs()
        val cista = znacka.replace(Regex("[|\\s]"), "")
        val cisla = seznam(slozka)
        val minule = cisla.firstOrNull()?.let { nacti(slozka, it) }?.takeIf { pokracuje(it, cista, odStartu) }
        if (minule != null && odStartu <= minule.posledniOdStartu) return minule.cislo
        val cislo = minule?.cislo ?: ((cisla.firstOrNull() ?: 0) + 1)
        val f = soubor(slozka, cislo)
        val t = StringBuilder()
        if (minule == null) { uklid(slozka, cisla); t.append("b|$cista\nn|${nazev(nazev)}\n") }
        val zname = minule?.cidla?.toMap().orEmpty()
        for (h in hodnoty) if (zname[h.klic] != h.jmeno) t.append("c|${h.klic}|${nazev(h.jmeno)}\n")
        t.append("v|$kdy|$odStartu|").append(hodnoty.joinToString("") { "${it.klic}=${cislo(it.kolik, '.')}|" }).append(".\n")
        pripis(f, t.toString())
        cislo
    }

    private fun uklid(slozka: File, cisla: List<Int>) {
        val navic = cisla.size - (NEJVYS - 1)
        if (navic <= 0) return
        val stare = cisla.sorted()
        for (n in (stare.filter { nacti(slozka, it)?.nazev.isNullOrEmpty() } + stare).distinct().take(navic)) soubor(slozka, n).delete()
    }

    private fun cislo(d: Double, carka: Char) = "%.1f".format(Locale.ROOT, d).removeSuffix(".0").replace('.', carka)

    /**
     * Tabulka pro Excel a pro nás: jeden řádek na minutu, čidla ve sloupcích. Středníky, desetinná čárka a značka na
     * začátku souboru, podle které český Excel pozná háčky. [cas] dělá z času datum a hodinu.
     */
    fun csv(behy: List<Beh>, cas: (Long) -> Pair<String, String>): String {
        val sloupce = behy.flatMap { it.cidla }.distinctBy { it.first }.let { s -> Beh(0, "", "", s.toMap(), emptyList(), 0).cidla }
        val t = StringBuilder("\uFEFFMěření;Název;Datum;Čas;Minuta od zapnutí")
        for ((k, j) in sloupce) t.append(";").append(j).append(when (k) { VENTILATOR -> " (stupeň)"; JAS -> " (%)"; else -> " (°C)" })
        t.append("\r\n")
        for (b in behy) for (v in b.vzorky) {
            val (datum, hodina) = if (b.datumZnam) cas(b.zacatek + v.od) else "" to ""
            t.append("${b.cislo};${b.nazev};$datum;$hodina;${cislo(v.od / 60_000.0, ',')}")
            for ((k, _) in sloupce) t.append(";").append(v.hodnoty[k]?.let { cislo(it, ',') }.orEmpty())
            t.append("\r\n")
        }
        return t.toString()
    }

    /** „2 h 14 min“. */
    fun doba(ms: Long): String = Math.round(ms / 60_000.0).let { m -> if (m < 1) "necelá minuta" else if (m < 60) "$m min" else if (m % 60 == 0L) "${m / 60} h" else "${m / 60} h ${m % 60} min" }

    // ---- osy grafu ----

    /** Po kolika minutách jsou značky na časové ose, ať jich je nejvýš šest. */
    fun krokCasu(ms: Long): Long = longArrayOf(5, 10, 15, 30, 60, 120, 180, 240, 360, 720).firstOrNull { ms <= it * 6 * 60_000 } ?: 1_440
    /** Popisek časové osy: ke které značce patří a kde začíná. Text null = na tenhle už není místo, zbude jen čárka. */
    class Znacka(val ms: Long, val text: String?, val vlevo: Float)
    /** Časová osa od zapnutí do [ms], dlouhá [delka]. Popisky nepřečnívají přes kraje a nepřekrývají se, [sirka] je měří. */
    fun osa(ms: Long, delka: Float, mezera: Float, sirka: (String) -> Float): List<Znacka> {
        val v = ArrayList<Znacka>(); var volno = 0f
        for (t in 0..ms step krokCasu(ms) * 60_000) {
            val text = if (t == 0L) "zapnutí" else doba(t); val w = sirka(text)
            val vlevo = if (t == 0L) 0f else (delka * t / ms - w / 2).coerceIn(0f, maxOf(0f, delka - w))
            if (vlevo < volno) v += Znacka(t, null, vlevo) else { v += Znacka(t, text, vlevo); volno = vlevo + w + mezera }
        }
        return v
    }
    /** Od kolika do kolika stupňů je graf. Celé desítky, nejmíň dvacet stupňů, ať drobné chvění nevypadá jako výkyv. */
    fun rozsah(hodnoty: List<Double>): IntRange {
        if (hodnoty.isEmpty()) return 20..80
        val od = Math.floor((hodnoty.min() - 1) / 10).toInt() * 10
        val po = Math.ceil((hodnoty.max() + 1) / 10).toInt() * 10
        return od..maxOf(po, od + 20)
    }
}
