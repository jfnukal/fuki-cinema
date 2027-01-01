package cz.fuki.kino

import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** Vzhled plochy „Promítání“: co se napíše pod velké jméno lístku a do karty Dnes. */
class PromitaniTest {
    private val TED = 1_800_000_000_000L
    private val plex = Listek("app", "com.plexapp.android", "Plex", "plex")
    private fun film(nazev: String, doKonce: Long = 0) = Titul("1", nazev, "", "", "", "", 0f, doKonce = doKonce)
    private fun veta(l: Listek, d: Promitani.Data = Promitani.Data()) = Promitani.veta(l, d, TED).let { it.hlavni to it.vedle }

    @Test fun vetaPodJmenem() {
        assertEquals("Rozkoukané: Maják" to "zbývá 48 min", veta(plex, Promitani.Data(rozkoukane = film("Maják", 47 * 60_000L + 1), nove = film("Jiný"))))
        assertEquals("když Plex konec nezná, nevymýšlí se", "Rozkoukané: Maják" to "", veta(plex, Promitani.Data(rozkoukane = film("Maják"))))
        assertEquals("Nově přidané: Jiný" to "", veta(plex, Promitani.Data(nove = film("Jiný"))))
        assertEquals("Vstup HDMI 1" to "Podržené OK mění vstup", veta(Listek("hdmi", "1", "Xbox")))
        assertEquals("jméno a vstup se neopakují", "", veta(Listek("hdmi", "1", "HDMI 1")).first)
        assertEquals("ČT1: Události" to "Pak 19:45  Branky", veta(Tv.LISTEK, Promitani.Data(stanice = "ČT1", porad = "Události" to "Pak 19:45  Branky")))
        assertEquals("bez programu aspoň stanice, která se naladí", "ČT1" to "", veta(Tv.LISTEK, Promitani.Data(stanice = "ČT1")))
        assertEquals("Kodi, Filmy" to "", veta(Listek("vse", "", "Aplikace"), Promitani.Data(aplikace = listOf("Kodi", "Filmy"))))
    }

    @Test fun coNevimeToNerikame() {
        for (l in listOf(plex, Listek("app", "cz.priklad.hudba", "Hudba"), Listek("doma", "", "Doma"), Listek("vse", "", "Aplikace"), Listek("nastaveni", "", "Nastavení"), Tv.LISTEK)) assertEquals(l.jmeno, "" to "", veta(l))
    }

    @Test fun domaATeploty() {
        fun doma(zbyva: Int, naRade: String, vararg v: Doma.Vzkaz) = veta(Listek("doma", "", "Doma"), Promitani.Data(doma = Doma.Stav(v.toList(), zbyva, emptyList(), naRade, "", 0)))
        assertEquals("V nákupu: 5 věcí  •  Poslední vzkaz: Táta, před 20 min" to "Myčka: Ema", doma(5, "Ema", Doma.Vzkaz("Máma", "x", TED - 9 * 3_600_000), Doma.Vzkaz("Táta", "y", TED - 20 * 60_000)))
        assertEquals("V nákupu: 1 věc" to "", doma(1, "")); assertEquals("V nákupu: 2 věci" to "", doma(2, " ")); assertEquals("" to "", doma(0, ""))
        fun lasery(vararg u: Teploty.Udaj) = veta(Listek("nastaveni", "", "Nastavení"), Promitani.Data(teploty = u.toList())).first
        val l1 = Teploty.Udaj("a", "Laser 1", 76.4); val l2 = Teploty.Udaj("b", "Laser 2", 77.0); val nic = Teploty.Udaj("b", "Laser 2", null)
        assertEquals("Lasery 76 a 77 °C", lasery(l1, l2)); assertEquals("Laser 1: 76 °C", lasery(l1, nic))
        assertEquals("procesor laser nezastoupí", "", lasery(nic, Teploty.Udaj("c", "Procesor", 60.0)))
    }

    private fun u(nazev: String, minuta: Int? = null) = Udalost(nazev, minuta)
    private fun dnes(dnes: List<Udalost>, zitra: List<Udalost> = emptyList()) = Promitani.dnes(Dnes.Den("Dnes", dnes, "Nic v plánu", zitra))

    @Test fun kartaDnesSeVejdeNadJmeno() {
        assertEquals(listOf("celý den" to "Nový rok", "15:00" to "Bruslení"), dnes(listOf(u("Nový rok"), u("Bruslení", 900))))
        assertEquals(listOf("" to "Nic v plánu", "zítra" to "17:00  Besídka a ještě 2"), dnes(emptyList(), listOf(u("Besídka", 1020), u("B"), u("C"))))
        assertEquals(listOf("" to "Nic v plánu", "zítra" to "Vynést popelnici"), dnes(emptyList(), listOf(u("Vynést popelnici"))))
        val pet = (1..5).map { u("Akce $it", 600 + it) }
        assertEquals("poslední řádek řekne, kolik jich chybí", listOf("10:01", "10:02", "10:03", ""), dnes(pet).map { it.first }); assertEquals("a ještě 2", dnes(pet).last().second)
        for (n in 0..9) for (z in 0..3) assertTrue("$n a $z", dnes((1..n).map { u("$it") }, (1..z).map { u("$it") }).size <= Promitani.RADKU)
    }

    @Test fun kazdeVideoMaObrazekPodSklo() {
        val obrazky = File("src/main/assets/sceny").listFiles()!!.map { it.nameWithoutExtension }
        for (o in obrazky) assertTrue("$o nemá vlastní barvu", Promitani.barva(o) != Vzhled.JANTAR)
        assertEquals("neznámé video má barvu lístků", Vzhled.JANTAR, Promitani.barva("Vesmir")); assertEquals(Vzhled.JANTAR, Promitani.barva(null))
        // Jen malé rozmazané obrázky: skutečné snímky ani videa do gitu nepatří.
        assertTrue(File("src/main/assets/sceny").listFiles()!!.all { it.length() < 4_000 })
    }
}
