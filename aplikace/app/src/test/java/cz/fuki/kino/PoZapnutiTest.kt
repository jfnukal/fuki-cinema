package cz.fuki.kino

import org.junit.Assert.*
import org.junit.Test

class PoZapnutiTest {
    private val hodina = 3_600_000L

    @Test fun novyStartJenKratcePoZapnutiAJenJednou() {
        val start = 1_800_000_000_000L
        assertTrue("první start", PoZapnuti.novyStart(start, 0, 40_000))
        assertFalse("tentýž start podruhé", PoZapnuti.novyStart(start, start, 60_000))
        assertFalse("hodiny se po zapnutí o pár minut srovnaly, start je pořád tentýž", PoZapnuti.novyStart(start + 4 * 60_000, start, 90_000))
        assertTrue("další zapnutí", PoZapnuti.novyStart(start + 5 * hodina, start, 30_000))
        assertFalse("šest minut po startu už si člověk pustil něco sám", PoZapnuti.novyStart(start + 5 * hodina, start, 6 * 60_000))
    }

    @Test fun poDvouNepotvrzenychOtevrenichDost() {
        assertEquals("minule se plocha rozběhla", 0, PoZapnuti.pokus(cekaNaPotvrzeni = false, nezdaru = 0))
        assertEquals("úspěch maže staré nezdary", 0, PoZapnuti.pokus(cekaNaPotvrzeni = false, nezdaru = 1))
        assertEquals("jednou se nerozběhla, zkusí se to ještě", 1, PoZapnuti.pokus(cekaNaPotvrzeni = true, nezdaru = 0))
        assertNull("podruhé za sebou už ne", PoZapnuti.pokus(cekaNaPotvrzeni = true, nezdaru = 1))
    }
}
