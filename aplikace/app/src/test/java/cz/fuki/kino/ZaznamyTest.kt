package cz.fuki.kino

import org.json.JSONException
import org.junit.Assert.*
import org.junit.Test
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/** Program ČT zpětně a pořady z archivu. Odpovědi jsou vymyšlené podle toho, jak je čte doplněk pro Kodi. */
class ZaznamyTest {
    private fun vPraze(co: () -> Unit) { val puvodni = TimeZone.getDefault(); TimeZone.setDefault(TimeZone.getTimeZone("Europe/Prague")); try { co() } finally { TimeZone.setDefault(puvodni) } }
    private fun praha(den: Int, h: Int, m: Int = 0, mesic: Int = 12) = Calendar.getInstance(TimeZone.getTimeZone("Europe/Prague")).apply { clear(); set(2026, mesic - 1, den, h, m, 0) }.timeInMillis
    private fun iso(h: Int, m: Int = 0) = String.format(Locale.ROOT, "2026-12-21T%02d:%02d:00.000Z", h, m)
    private fun polozka(nazev: String, od: String, konec: String, idec: String = "\"226542153030001\"", hratelny: String = "true", jenZive: String = "false", dil: String = "null") =
        """{"idec":$idec,"title":"$nazev","episodeTitle":$dil,"isPlayableNow":$hratelny,"liveOnly":$jenZive,"start":"$od","end":"$konec"}"""
    private fun den(vararg p: String) = """{"data":{"TVProgramDailyChannelsPlanV2":[{"program":[${p.joinToString(",")}]}]}}"""
    private fun nejde(odpoved: String): String = try { Zaznamy.rozborZaznamu(odpoved); fail("mělo to odmítnout: ${odpoved.take(40)}"); "" } catch (e: Tv.NejdeException) { e.message!! }

    @Test fun jakSeStanicimRikaVProgramu() {
        val k = Zaznamy.rozborKanalu("""{"data":{"TVProgramChannelsList":[
            {"channelAsString":"ct1","encoder":"CH_1","channelSettings":{"channelName":"ČT1"}},
            {"channelAsString":"ct1jm","encoder":"CH_1","channelSettings":{"channelName":"ČT1 JM"}},
            {"channelAsString":"ct2","encoder":null,"channelSettings":{"channelName":"čt2"}},
            {"channelAsString":null,"encoder":"CH_5"}, {"channelAsString":"jina","encoder":"CH_99","channelSettings":null}, 7]}}""")
        assertEquals("první platí, stanice bez označení se pozná podle jména", mapOf("CH_1" to "ct1", "CH_2" to "ct2"), k)
        for (o in listOf("", "{}", """{"data":null}""", """{"errors":[{"message":"x"}]}""")) try { Zaznamy.rozborKanalu(o); fail(o) } catch (e: JSONException) { }
    }

    @Test fun programDne() {
        val p = Zaznamy.rozborDne(den(
            polozka("Události", iso(18), iso(18, 55)),
            polozka("  AZ-kvíz ", iso(17), iso(17, 25), dil = "\"Finále\""),
            polozka("Film", iso(19), iso(21), idec = "null"),
            polozka("Hokej", iso(21), iso(22), jenZive = "true"),
            polozka("Zpožděný", iso(22), iso(23), hratelny = "false"),
            polozka("Podvrh", iso(23), iso(23, 30), idec = "\"../../jinam?x=1\""),
            // Bez jména, bez času, s koncem před začátkem a podruhé totéž.
            polozka("", iso(10), iso(11)), polozka("Bez času", "", iso(11)), polozka("Naopak", iso(12), iso(11)), polozka("Dvojník", iso(18), iso(19)), "7", "null"))
        assertEquals(listOf("AZ-kvíz: Finále", "Události", "Film", "Hokej", "Zpožděný", "Podvrh"), p.map { it.nazev })
        assertEquals("do adresy archivu se dostane jen číslo pořadu, který ČT pouští", listOf("226542153030001", "226542153030001", "", "", "", ""), p.map { it.idec })
        assertEquals(praha(21, 19), p[1].od)
        assertEquals("prázdný den není chyba", 0, Zaznamy.rozborDne(den()).size)
        for (o in listOf("", "[]", "{}", "<html>", """{"data":null}""")) try { Zaznamy.rozborDne(o); fail(o) } catch (e: JSONException) { }
    }

    private fun porad(od: Long, minut: Int, idec: String = "123456789") = Zaznamy.Porad(idec, "P", od, od + minut * 60_000L)

    @Test fun coJdePustit() {
        val p = porad(praha(21, 20), 60)
        assertEquals(Zaznamy.Stav.BUDE, Zaznamy.stav(p, praha(21, 19, 59))); assertEquals(Zaznamy.Stav.BEZI, Zaznamy.stav(p, praha(21, 20)))
        assertEquals(Zaznamy.Stav.ARCHIV, Zaznamy.stav(p, praha(21, 21)))
        assertEquals("ČT ho v archivu nemá", Zaznamy.Stav.NENI, Zaznamy.stav(porad(praha(21, 20), 60, ""), praha(21, 21)))
        assertEquals(listOf(false, true, true), listOf(praha(21, 19), praha(21, 20), praha(21, 22)).map { Zaznamy.jdePustit(p, it) })
    }

    @Test fun kdeStojiVyber() = vPraze {
        val p = listOf(porad(praha(21, 6), 60), porad(praha(21, 18), 60), porad(praha(21, 19), 60, ""), porad(praha(21, 20), 60), porad(praha(21, 21), 60))
        assertEquals("dnes poslední, který doběhl, ne ten bez záznamu", 1, Zaznamy.prvniVyber(p, 0, praha(21, 20, 30)))
        assertEquals("ráno běží první a nic nedoběhlo", 0, Zaznamy.prvniVyber(p, 0, praha(21, 6, 30)))
        assertEquals("ještě nic nezačalo", -1, Zaznamy.prvniVyber(p, 0, praha(21, 5)))
        assertEquals("včera první večerní, který jde pustit", 3, Zaznamy.prvniVyber(p, 1, praha(22, 9)))
        assertEquals("večer nic, vezme se poslední", 1, Zaznamy.prvniVyber(p.take(3), 1, praha(22, 9)))
        assertEquals(-1, Zaznamy.prvniVyber(emptyList(), 1, praha(22, 9)))
        assertEquals("přes pořad bez záznamu se skočí", 3, Zaznamy.dalsi(p, 1, 1, praha(22, 9))); assertEquals(1, Zaznamy.dalsi(p, 3, -1, praha(22, 9)))
        assertEquals("za posledním se zůstane", 4, Zaznamy.dalsi(p, 4, 1, praha(22, 9)))
        assertEquals("na pořad, který teprve bude, se nejde", 3, Zaznamy.dalsi(p, 3, 1, praha(21, 20, 30)))
    }

    @Test fun oknoDrziVyberUprostred() {
        assertEquals(0..10, Zaznamy.okno(40, 2, 11)); assertEquals(15..25, Zaznamy.okno(40, 20, 11)); assertEquals(29..39, Zaznamy.okno(40, 39, 11)); assertEquals(0..3, Zaznamy.okno(4, 3, 11))
    }

    @Test fun dnyAJejichJmena() = vPraze {
        val ted = praha(2, 20, 0, 1)
        assertEquals("01.02.2026", Zaznamy.datum(ted)); assertEquals("přes konec roku", "12.31.2025", Zaznamy.datum(Zaznamy.poledne(2, ted)))
        assertEquals(listOf("dnes", "včera", "středa 31. 12."), (0..2).map { Zaznamy.jmenoDne(it, ted) })
        // Večerní film skončil po půlnoci: pořád patří ke dni, ze kterého se pustil.
        val poledne = Zaznamy.poledne(0, praha(21, 22))
        assertEquals(0, Zaznamy.zpet(poledne, praha(21, 23, 59))); assertEquals(1, Zaznamy.zpet(poledne, praha(22, 0, 10)))
        assertEquals("a ptá se ČT na den, ze kterého se pustil", "12.21.2026", Zaznamy.datum(poledne))
        assertEquals("přes změnu času", 3, Zaznamy.zpet(Zaznamy.poledne(0, praha(24, 12, 0, 10)), praha(27, 12, 0, 10)))
    }

    private val adresa = "https://archiv.priklad.test/x/manifest.mpd?token=tajne&drmOnly=false"

    @Test fun adresaZaznamu() {
        val v = Zaznamy.rozborZaznamu("""{"streams":[{"url":"$adresa","subtitles":[]}]}""")
        assertEquals(adresa, v.adresa); assertTrue(v.dash); assertFalse(v.hls); assertFalse(v.chranene)
        assertTrue(Zaznamy.rozborZaznamu("""{"platformChannel":null,"streams":[{"url":"${adresa.replace("=false", "=true")}"}]}""").chranene)
        try { Zaznamy.rozborZaznamu("""{"platformChannel":"CH_1","streams":[{"url":"$adresa"}]}"""); fail() } catch (e: Zaznamy.JesteBeziException) { }
    }

    @Test fun kdyzZaznamNejdeRekneSeProcABezAdresy() {
        assertEquals("ČT píše: Pořad už není k dispozici", nejde("""{"streams":null,"message":{"labels":{"textShort":"Pořad už není k dispozici"}}}"""))
        for (o in listOf("", "{}", "<html>", """{"streams":[]}""", """{"streams":[{"url":null}]}""", """{"streams":[{"url":"${adresa.replace("https", "http")}"}]}""", """{"message":{"labels":{"textShort":"viz $adresa"}}}"""))
            nejde(o).let { assertFalse("hláška bez adresy: $it", it.contains("priklad") || it.contains("tajne")); assertTrue(it.startsWith("ČT")) }
    }

    @Test fun rozkoukaneSiPamatuje() {
        val hodina = 3_600_000L
        var m = Zaznamy.zapamatuj(emptyList(), "1", 30_000, hodina)
        assertEquals("kdo jen nakoukl, začne příště od začátku", 0, m.size)
        m = Zaznamy.zapamatuj(m, "1", 720_000, hodina); m = Zaznamy.zapamatuj(m, "2", 720_000, 0); m = Zaznamy.zapamatuj(m, "1", 1_500_000, hodina)
        assertEquals("každý pořad jednou, poslední první", listOf("1" to 1_500_000L, "2" to 720_000L), m.map { it.idec to it.misto })
        assertEquals(listOf("rozkoukané, 25 z 60 min", "rozkoukané, 12. minuta"), m.map(Zaznamy::popisMista))
        assertEquals("uloží se a zase přečte", m.map { Triple(it.idec, it.misto, it.delka) }, Zaznamy.mista(Zaznamy.text(m)).map { Triple(it.idec, it.misto, it.delka) })
        assertEquals("dokoukaný se zapomene", listOf("2"), Zaznamy.zapamatuj(m, "1", hodina - 60_000, hodina).map { it.idec })
        for (n in 10..60) m = Zaznamy.zapamatuj(m, "$n", 720_000, hodina)
        assertEquals(30, m.size)
        for (t in listOf("", "{}", "nesmysl", "[1,[2]]")) assertEquals(0, Zaznamy.mista(t).size)
    }

    @Test fun casASkok() {
        assertEquals(listOf("0:00", "2:03", "1:02:03"), listOf(-5L, 123_000L, 3_723_000L).map(Zaznamy::cas))
        assertEquals(listOf(30_000L, 60_000L, 180_000L), listOf(0, 6, 20).map { Zaznamy.skok(true, it) }); assertEquals(-10_000L, Zaznamy.skok(false, 0))
    }
}
