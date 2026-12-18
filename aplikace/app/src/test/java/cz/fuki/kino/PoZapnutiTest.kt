package cz.fuki.kino

import org.junit.Assert.*
import org.junit.Test

class PoZapnutiTest {
    private val hodina = 3_600_000L
    private val minuta = 60_000L
    private val start = 1_800_000_000_000L

    @Test fun startSePoznaPodleZnackyBehu() {
        assertTrue("první start vůbec", PoZapnuti.novyStart("a", null, start, 0, 40_000, 0))
        assertFalse("tentýž běh podruhé", PoZapnuti.novyStart("a", "a", start, start, 60_000, 40_000))
        assertTrue("restart po třech minutách je nový start", PoZapnuti.novyStart("b", "a", start + 3 * minuta, start, 20_000, 40_000))
        assertFalse("hodiny se během téhož běhu posunuly o čtvrt hodiny, start je pořád tentýž", PoZapnuti.novyStart("a", "a", start + 15 * minuta, start, 90_000, 40_000))
        assertFalse("i dozadu", PoZapnuti.novyStart("a", "a", start - 15 * minuta, start, 90_000, 40_000))
        assertFalse("šest minut po startu už si člověk pustil něco sám", PoZapnuti.novyStart("b", "a", start + 5 * hodina, start, 6 * minuta, 40_000))
    }

    /** Projektor, který značku běhu nevydá: zbývá odhad z hodin. */
    @Test fun bezZnackyZbyvaOdhad() {
        assertTrue("první start", PoZapnuti.novyStart(null, null, start, 0, 40_000, 0))
        assertFalse("tentýž start podruhé", PoZapnuti.novyStart(null, null, start, start, 60_000, 40_000))
        assertFalse("hodiny se po zapnutí o pár minut srovnaly", PoZapnuti.novyStart(null, null, start + 4 * minuta, start, 90_000, 40_000))
        assertTrue("další zapnutí", PoZapnuti.novyStart(null, null, start + 5 * hodina, start, 30_000, 40_000))
        assertTrue("restart po třech minutách: čas od startu se vrátil zpátky", PoZapnuti.novyStart(null, null, start + 3 * minuta, start, 20_000, 40_000))
        assertTrue("značka přibyla až s novou verzí aplikace, rozhodne ještě odhad", PoZapnuti.novyStart("a", null, start + 5 * hodina, start, 30_000, 40_000))
        assertFalse(PoZapnuti.novyStart("a", null, start, start, 60_000, 40_000))
    }

    /** Tímhle se pozná, jestli pokus z minula patří k tomuhle běhu Androidu. Na pěti minutách po startu nezáleží. */
    @Test fun jinyBehIDlouhoPoStartu() {
        assertFalse(PoZapnuti.jinyBeh("a", "a", start + hodina, start, 3 * hodina, 2 * hodina))
        assertTrue(PoZapnuti.jinyBeh("b", "a", start, start, 3 * hodina, 2 * hodina))
        assertFalse("bez značky, tentýž běh o pět vteřin později", PoZapnuti.jinyBeh(null, null, start, start, 65_000, 60_000))
        assertTrue("bez značky, druhý den ve stejné vteřině po startu", PoZapnuti.jinyBeh(null, null, start + 24 * hodina, start, 65_000, 60_000))
        assertTrue("bez značky, čas od startu se vrátil", PoZapnuti.jinyBeh(null, null, start + minuta, start, 30_000, 60_000))
    }

    @Test fun poDvouNepotvrzenychOtevrenichDost() {
        assertEquals("minule se plocha rozběhla", 0, PoZapnuti.pokus(cekaNaPotvrzeni = false, nezdaru = 0))
        assertEquals("úspěch maže staré nezdary", 0, PoZapnuti.pokus(cekaNaPotvrzeni = false, nezdaru = 1))
        assertEquals("jednou se nerozběhla, zkusí se to ještě", 1, PoZapnuti.pokus(cekaNaPotvrzeni = true, nezdaru = 0))
        assertNull("podruhé za sebou už ne", PoZapnuti.pokus(cekaNaPotvrzeni = true, nezdaru = 1))
    }
}
