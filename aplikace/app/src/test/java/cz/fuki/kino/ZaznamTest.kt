package cz.fuki.kino

import org.junit.Assert.*
import org.junit.Test

class ZaznamTest {
    @Test fun radekRikaKolikPoStartu() {
        assertTrue(Zaznam.radek(0, 18_400, "plocha").endsWith("(18 s po startu)  plocha"))
        assertTrue(Zaznam.radek(0, 3_600_000, "plocha").endsWith("(běží 60 min)  plocha"))
    }

    /** V textech chyb bývají adresy s klíči. Do deníku jde jen druh a místo. */
    @Test fun popisChybyBezTextu() {
        val e = RuntimeException("obal", java.io.IOException("https://server/?klic=tajny"))
        val p = Zaznam.popis(e)
        assertTrue(p, p.startsWith("IOException v ZaznamTest.kt:")); assertFalse("tajny" in p)
    }
}
