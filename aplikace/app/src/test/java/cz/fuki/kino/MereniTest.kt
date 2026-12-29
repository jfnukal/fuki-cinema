package cz.fuki.kino

import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** Záznam teplot: co se uloží, kdy začíná nové měření a jaká čísla z toho vyjdou. */
class MereniTest {
    private val s = File.createTempFile("mereni", "").apply { delete() }
    @After fun uklid() { s.deleteRecursively() }

    private val MIN = 60_000L
    /** Hodiny projektoru 29. 12. 2026. */
    private val T0 = 1_798_500_000_000L
    private fun h(laser: Double, dalsi: Double? = null) = listOfNotNull(Mereni.Hodnota("projektor2", "Laser 1", laser), dalsi?.let { Mereni.Hodnota("projektor0", "Uvnitř projektoru", it) })
    private fun zapis(min: Long, laser: Double, beh: String = "beh1", nazev: String = "", kdy: Long = T0 + min * MIN, dalsi: Double? = null) = Mereni.zapis(s, kdy, 5_000 + min * MIN, beh, nazev, h(laser, dalsi))
    private fun beh(n: Int) = Mereni.nacti(s, n)!!

    @Test fun jednoSpusteniJedenSoubor() {
        assertEquals(1, zapis(0, 40.0, nazev = "s destičkou")); assertEquals(1, zapis(1, 50.0, dalsi = 35.0)); assertEquals(1, zapis(2, 60.0))
        val b = beh(1)
        assertEquals("s destičkou", b.nazev); assertEquals(3, b.vzorky.size); assertEquals(2 * MIN, b.provoz); assertEquals(T0, b.zacatek); assertTrue(b.datumZnam)
        b.cisla("projektor2")!!.let { assertEquals(40.0, it.nejmin, 0.0); assertEquals(50.0, it.prumer, 0.0); assertEquals(60.0, it.nejvic, 0.0); assertNull("na zahřátí krátké", it.ustalene) }
        // Čidlo, které se ozvalo jednou, má jen svoje číslo a řadí se až za laser.
        assertEquals(35.0, b.cisla("projektor0")!!.prumer, 0.0); assertEquals(listOf("Laser 1", "Uvnitř projektoru"), b.teploty.map { it.second })
        assertNull(b.cisla("projektor3"))
    }

    @Test fun kdyZacinaNoveMereni() {
        zapis(0, 40.0); zapis(1, 41.0)
        assertEquals("krátká pauza patří k tomu samému", 1, zapis(9, 60.0)); assertEquals("pauza se do provozu nepočítá", MIN, beh(1).provoz)
        assertEquals("po delší pauze vychladl", 2, zapis(20, 40.0))
        assertEquals("restart, i když hned", 3, zapis(21, 41.0, beh = "beh2"))
        assertEquals("restart bez značky běhu: čas od startu se vrátil", 4, zapis(2, 41.0, beh = "beh2"))
        assertEquals(listOf(4, 3, 2, 1), Mereni.seznam(s))
    }

    /** Projektor zná po zapnutí jen čas od startu, hodiny si srovná až z internetu. */
    @Test fun hodinySeSrovnajiAzPozdeji() {
        zapis(0, 40.0, kdy = 1_420_000_000_000); zapis(1, 41.0, kdy = 1_420_000_060_000); zapis(2, 42.0)
        val b = beh(1)
        assertEquals("začátek podle srovnaných hodin", T0, b.zacatek); assertEquals(2 * MIN, b.provoz)
        val radky = Mereni.csv(listOf(b)) { "$it" to "" }.lines()
        assertTrue(radky[1], radky[1].startsWith("1;;$T0;;0;40")); assertTrue(radky[2], radky[2].startsWith("1;;${T0 + MIN};;1;41"))
        // Bez internetu celou dobu: datum se nevymýšlí.
        Mereni.zapis(s, 1_420_000_000_000, 100, "beh9", "", h(40.0)); assertFalse(beh(2).datumZnam)
        assertTrue(Mereni.csv(listOf(beh(2))) { "x" to "y" }.lines()[1].startsWith("2;;;;0;40"))
    }

    /** Vypnutí uprostřed zápisu pokazí nejvýš jeden řádek. */
    @Test fun utrzenyRadek() {
        zapis(0, 40.0); zapis(1, 71.0)
        val f = File(s, "00001.txt"); val cely = f.readText()
        for (kolik in 1..cely.substringAfterLast("v|").length) {
            f.writeText(cely.dropLast(kolik)); val b = beh(1)
            // Bez konce řádku je řádek ještě celý.
            assertEquals("chybí $kolik znaků", if (kolik == 1) listOf(40.0, 71.0) else listOf(40.0), b.vzorky.map { it.hodnoty["projektor2"] })
        }
        f.writeText(cely.dropLast(4)); assertEquals(1, zapis(2, 72.0)); assertEquals("další měření je v pořádku", listOf(40.0, 72.0), beh(1).vzorky.map { it.hodnoty["projektor2"] })
        f.writeText("nesmysl\nv|x|y|.\nv||\n"); assertNull(Mereni.nacti(s, 1)); assertEquals("poškozený soubor nezastaví měření", 2, zapis(3, 50.0))
        assertNull(Mereni.nacti(s, 77))
    }

    @Test fun nazvy() {
        zapis(0, 40.0, nazev = "bez destičky"); zapis(1, 41.0, nazev = "s ventilátorem"); assertEquals("název se bere na začátku", "bez destičky", beh(1).nazev)
        assertTrue(Mereni.pojmenuj(s, 1, "  s   destičkou | 1;\"mm\"\nx ")); assertEquals("s destičkou 1 mm x", beh(1).nazev)
        zapis(2, 42.0); assertEquals("měření pokračuje a název drží", "s destičkou 1 mm x" to 3, beh(1).let { it.nazev to it.vzorky.size })
        assertTrue(Mereni.pojmenuj(s, 1, "")); assertEquals("", beh(1).nazev); assertFalse("smazané měření", Mereni.pojmenuj(s, 9, "x")); assertFalse(File(s, "00009.txt").exists())
        assertEquals("vzorec pro Excel to nebude", "1+1", Mereni.nazev("=+1+1")); assertEquals(40, Mereni.nazev("a".repeat(90)).length)
        for (n in Mereni.NAZVY) assertEquals(n, Mereni.nazev(n))
    }

    /** Podle průměru po zahřátí se porovnává: krátké a dlouhé měření mají jinak náběh jinak velký. */
    @Test fun zahratyPrumer() {
        for (m in 0L..60) zapis(m, if (m < 30) 40.0 + m else 77.0)
        val x = beh(1).cisla("projektor2")!!
        assertEquals(77.0, x.ustalene!!, 0.0001); assertTrue("${x.prumer}", x.prumer < 70); assertEquals("laser", beh(1).hlavni()!!.first)
    }

    /** Kontrola Codexu k #68: 25 minut svícení s pauzou nejsou zahřátý projektor, i když od zapnutí uteklo 34 minut. */
    @Test fun pauzaNeniZahrivani() {
        for (m in (0L..20) + (29L..34)) zapis(m, 60.0)
        assertEquals(25 * MIN, beh(1).provoz); assertNull(beh(1).cisla("projektor2")!!.ustalene)
        // Po pauze se zahřívá znovu: chladnější minuty těsně po ní průměr nezkazí.
        for (m in 0L..95) if (m !in 41L..48) zapis(m, if (m <= 40) 77.0 else if (m < 60) 65.0 else if (m < 79) 70.0 else 78.0, beh = "b")
        val x = beh(2).cisla("projektor2")!!; assertEquals((11 * 77.0 + 17 * 78.0) / 28, x.ustalene!!, 0.0001)
    }

    /** Kontrola Codexu k #68: jedna špička nesmí do přehledu dostat průměr chladnějšího laseru. */
    @Test fun prehledBereTeplejsiLaserVKazdemVzorku() {
        for (m in 0L..26) Mereni.zapis(s, T0 + m * MIN, m * MIN, "a", "", listOf(Mereni.Hodnota("projektor2", "Laser 1", if (m == 0L) 81.0 else 60.0), Mereni.Hodnota("projektor3", "Laser 2", 79.0)))
        val (jmeno, x) = beh(1).hlavni()!!
        assertEquals("laser", jmeno); assertEquals((81 + 26 * 79.0) / 27, x.prumer, 0.0001); assertEquals(81.0, x.nejvic, 0.0); assertEquals(79.0, x.nejmin, 0.0)
        Mereni.zapis(s, T0, 1, "b", "", listOf(Mereni.Hodnota("thermal_zone0", "Procesor", 61.0))); assertEquals("nejteplejší čidlo", beh(2).hlavni()!!.first)
    }

    @Test fun beztTeplotySeNezapisuje() {
        assertNull(Mereni.zapis(s, T0, 1, "b", "", listOf(Mereni.Hodnota(Mereni.VENTILATOR, "Ventilátor", 5.0)))); assertEquals(emptyList<Int>(), Mereni.seznam(s))
        zapis(5, 40.0); assertEquals("dvakrát ve stejnou chvíli", 1, zapis(5, 41.0)); assertEquals(1, beh(1).vzorky.size)
    }

    @Test fun tabulka() {
        Mereni.zapis(s, T0, 0, "a", "bez destičky", h(76.5) + Mereni.Hodnota(Mereni.JAS, "Jas laseru", 80.0))
        Mereni.zapis(s, T0 + MIN, MIN, "a", "", h(77.0, 48.0) + Mereni.Hodnota(Mereni.VENTILATOR, "Ventilátor", 5.0))
        Mereni.zapis(s, T0, 0, "b", "s destičkou", listOf(Mereni.Hodnota("thermal_zone0", "Procesor", 61.0)))
        val r = Mereni.csv(listOf(beh(1), beh(2))) { "29.12.2026" to "0:40" }.removePrefix("\uFEFF").trim().split("\r\n")
        assertEquals("Měření;Název;Datum;Čas;Minuta od zapnutí;Laser 1 (°C);Uvnitř projektoru (°C);Procesor (°C);Jas laseru (%);Ventilátor (stupeň)", r[0])
        assertEquals("1;bez destičky;29.12.2026;0:40;0;76,5;;;80;", r[1]); assertEquals("1;bez destičky;29.12.2026;0:40;1;77;48;;;5", r[2]); assertEquals("2;s destičkou;29.12.2026;0:40;0;;;61;;", r[3]); assertEquals(4, r.size)
    }

    /** Stará měření ustupují novým, pojmenovaná až jako poslední. */
    @Test fun uklidStarych() {
        s.mkdirs()
        for (n in 1..Mereni.NEJVYS) File(s, "%05d.txt".format(n)).writeText("b|x$n\nn|${if (n <= 2) "s destičkou" else ""}\nc|projektor2|Laser 1\nv|$T0|100|projektor2=70|.\n")
        assertEquals(Mereni.NEJVYS + 1, zapis(0, 40.0)); val v = Mereni.seznam(s)
        assertEquals(Mereni.NEJVYS, v.size); assertTrue("pojmenovaná zůstala", 1 in v && 2 in v); assertFalse(3 in v); assertTrue(4 in v)
    }

    /** Popisky „1 h 15 min“ a „1 h 30 min“ se na první verzi grafu psaly přes sebe. */
    @Test fun popiskyOsySeNeprekryvaji() {
        for (minut in 10L..1_500L) for (delka in listOf(500f, 860f)) {
            val o = Mereni.osa(minut * MIN, delka, 20f) { it.length * 11f }
            val videt = o.filter { it.text != null }
            assertTrue("$minut min: ${videt.size}", videt.size >= 2 && o.size <= 8)
            for ((a, b) in videt.zipWithNext()) assertTrue("$minut min: ${a.text} a ${b.text}", a.vlevo + a.text!!.length * 11 + 20 <= b.vlevo)
            assertTrue("$minut min přečnívá", videt.last().let { it.vlevo + it.text!!.length * 11 <= delka + 0.01f })
        }
        assertEquals(listOf("zapnutí", "30 min", "1 h", "1 h 30 min", "2 h"), Mereni.osa(134 * MIN, 860f, 20f) { it.length * 11f }.map { it.text })
    }

    @Test fun dobaAOsy() {
        assertEquals("necelá minuta", Mereni.doba(0)); assertEquals("48 min", Mereni.doba(48 * MIN)); assertEquals("2 h", Mereni.doba(120 * MIN)); assertEquals("2 h 14 min", Mereni.doba(134 * MIN))
        assertEquals("59 a tři čtvrtě minuty je hodina", "1 h", Mereni.doba(60 * MIN - 15_000))
        assertEquals(5L, Mereni.krokCasu(10 * MIN)); assertEquals(60L, Mereni.krokCasu(4 * 60 * MIN)); assertEquals(120L, Mereni.krokCasu(9 * 60 * MIN)); assertEquals(1_440L, Mereni.krokCasu(200 * 60 * MIN))
        assertEquals(30..80, Mereni.rozsah(listOf(38.0, 77.0))); assertEquals("chvění o stupeň nemá vyplnit graf", 70..90, Mereni.rozsah(listOf(71.0, 72.0))); assertEquals("okraj na desítce", 30..90, Mereni.rozsah(listOf(40.0, 80.0)))
    }
}
