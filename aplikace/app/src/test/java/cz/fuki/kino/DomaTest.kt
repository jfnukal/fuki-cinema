package cz.fuki.kino

import org.junit.Assert.*
import org.junit.Test
import java.util.GregorianCalendar

class DomaTest {
    @Test fun adresaSeOdvodiZKalendare() {
        assertEquals("https://panel.priklad.test/domaProjektor#KLIC", Doma.adresa("https://panel.priklad.test/kalendarProjektor#KLIC"))
        assertEquals("https://panel.priklad.test/domaProjektor", Doma.adresa("https://panel.priklad.test/kalendarProjektor"))
        assertNull("jiný kalendář není domácí panel", Doma.adresa("https://calendar.priklad.test/ical/abc.ics"))
        assertNull("nezabezpečená adresa klíč nedostane", Doma.adresa("http://panel.priklad.test/kalendarProjektor#KLIC"))
        assertNull(Doma.adresa(""))
    }

    /** Klíč nesmí odejít jinam než na server kalendáře. */
    @Test fun adresaMeniJenPosledniDilCesty() {
        assertNull("bez cesty by se přepsalo jméno serveru", Doma.adresa("https://kalendarProjektor#KLIC"))
        assertNull(Doma.adresa("https://kalendarProjektor"))
        assertNull("přípona za otazníkem není cesta", Doma.adresa("https://panel.priklad.test/x?kam=/kalendarProjektor#KLIC"))
        assertNull("ani dotaz za správnou cestou", Doma.adresa("https://panel.priklad.test/kalendarProjektor?a=1#KLIC"))
        assertNull("jméno a heslo v adrese", Doma.adresa("https://kdo:co@panel.priklad.test/kalendarProjektor#KLIC"))
        assertNull("jen celý poslední díl", Doma.adresa("https://panel.priklad.test/mujkalendarProjektor#KLIC"))
        assertNull(Doma.adresa("https:///kalendarProjektor#KLIC")); assertNull(Doma.adresa("https://panel priklad/kalendarProjektor"))
        assertEquals("port i delší cesta zůstanou", "https://panel.priklad.test:8443/a/b/domaProjektor#KLIC", Doma.adresa("https://panel.priklad.test:8443/a/b/kalendarProjektor#KLIC"))
        for (k in listOf("https://panel.priklad.test/kalendarProjektor#K", "https://panel.priklad.test:8443/a/kalendarProjektor#K")) assertTrue(k, Doma.stejnyServer(k, Doma.adresa(k)!!))
        assertTrue("443 je výchozí port", Doma.stejnyServer("https://panel.priklad.test/a", "https://PANEL.priklad.test:443/b"))
        assertFalse("jiný port", Doma.stejnyServer("https://panel.priklad.test/a", "https://panel.priklad.test:8443/a"))
        assertFalse("jiný server", Doma.stejnyServer("https://panel.priklad.test/a", "https://panel.priklad.test.jinde.test/a"))
        assertFalse(Doma.stejnyServer("https://panel.priklad.test/a", "http://panel.priklad.test/a"))
    }

    @Test fun rozborOdpovediPanelu() {
        val s = Doma.rozbor("""{"vzkazy":[{"kdo":"Máma","text":"Vynést koše","kdy":1000},{"kdo":"Táta","text":"  ","kdy":2},{"text":"bez autora"}],
            "nakup":{"zbyva":14,"polozky":["Chleba","Mléko",""]},"mycka":{"naRade":"Táta","naposledy":"Máma","kdy":5000}}""")
        assertEquals(listOf("Vynést koše" to "Máma", "bez autora" to ""), s.vzkazy.map { it.text to it.kdo })
        assertEquals(14, s.zbyva); assertEquals(listOf("Chleba", "Mléko"), s.nakup)
        assertEquals("Táta", s.naRade); assertEquals("Máma", s.naposledy); assertEquals(5000L, s.mylKdy)
    }

    @Test fun prazdnaNastenkaJeNecoJinehoNezVadnaOdpoved() {
        for (o in listOf("""{"vzkazy":[],"nakup":{"zbyva":0,"polozky":[]},"mycka":null}""", """{"vzkazy":[],"nakup":{"zbyva":0,"polozky":[]}}""")) {
            val s = Doma.rozbor(o)
            assertTrue(s.vzkazy.isEmpty()); assertEquals(0, s.zbyva); assertTrue(s.nakup.isEmpty()); assertEquals("", s.naRade)
        }
        // Tohle všechno je výpadek. Kdyby prošlo, plátno by napsalo „Nic nechybí“.
        for (o in listOf("{}", """{"chyba":"výpadek"}""", """{"chyba":"výpadek","vzkazy":[],"nakup":{"zbyva":0,"polozky":[]}}""", """{"vzkazy":"x","nakup":7}""",
            """{"vzkazy":[],"nakup":{"polozky":[]}}""", """{"vzkazy":[],"nakup":{"zbyva":-1,"polozky":[]}}""", """{"vzkazy":[],"nakup":{"zbyva":0}}""",
            """{"vzkazy":[],"nakup":{"zbyva":0,"polozky":[]},"mycka":"x"}""", "[]"))
            try { Doma.rozbor(o); fail("prošlo: $o") } catch (e: org.json.JSONException) { /* správně */ }
        val dlouhy = Doma.rozbor("""{"vzkazy":[${(1..9).joinToString(",") { """{"text":"${"x".repeat(500)}"}""" }}],"nakup":{"zbyva":0,"polozky":[]}}""")
        assertEquals("i kdyby panel poslal víc, na plátno jde pět vzkazů po 200 znacích", 5 to 200, dlouhy.vzkazy.size to dlouhy.vzkazy[0].text.length)
    }

    @Test fun kdySeToStalo() {
        fun cas(r: Int, m: Int, d: Int, h: Int, min: Int) = GregorianCalendar(r, m - 1, d, h, min).timeInMillis
        val ted = cas(2027, 1, 2, 20, 0)
        assertEquals("právě teď", Doma.kdy(ted - 20_000, ted))
        assertEquals("před 25 min", Doma.kdy(ted - 25 * 60_000, ted))
        assertEquals("dnes v 7:40", Doma.kdy(cas(2027, 1, 2, 7, 40), ted))
        assertEquals("včera", Doma.kdy(cas(2027, 1, 1, 23, 50), ted))
        assertEquals("přes Nový rok: 31. 12. 2026 byl čtvrtek", "ve čtvrtek", Doma.kdy(cas(2026, 12, 31, 9, 0), ted))
        assertEquals("5. 12.", Doma.kdy(cas(2026, 12, 5, 9, 0), ted))
        assertEquals("neznámý čas se nepíše", "", Doma.kdy(0, ted)); assertEquals("ani čas z budoucnosti", "", Doma.kdy(ted + 3_600_000, ted))
    }
}
