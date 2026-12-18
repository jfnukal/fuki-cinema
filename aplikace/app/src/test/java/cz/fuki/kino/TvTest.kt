package cz.fuki.kino

import org.junit.Assert.*
import org.junit.Test

/** Odpověď ČT na dotaz po živém vysílání. Adresy jsou vymyšlené, skutečná do zkoušek nepatří. */
class TvTest {
    private val adresa = "https://vysilani.priklad.test/get/?token=tajne&streamType=hls&quality=1080p&drmOnly=false&qualityCount=5"
    private fun odpoved(main: String, blok: Boolean = false) = """{"id":402,"streamUrls":{"main":"$main","timeshift":"$main","isBlocked":$blok,"audioTracks":[]},"title":"ČT sport"}"""
    private fun nejde(odpoved: String): String = try { Tv.rozbor(odpoved); fail("mělo to odmítnout: ${odpoved.take(40)}"); "" } catch (e: Tv.NejdeException) { e.message!! }

    @Test fun posledniStanicePodleOznaceni() {
        assertEquals(0, Tv.kolikata("CH_4")); assertEquals(1, Tv.kolikata("CH_2"))
        assertEquals("poprvé a po zmizení stanice se začíná první", 0, Tv.kolikata("")); assertEquals(0, Tv.kolikata("CH_99"))
        assertEquals("jméno, ke kterému je hotový obrázek lístku", Listek("tv", "", "Televize", "televize"), Tv.LISTEK)
    }

    @Test fun nechranenyPrenos() {
        val v = Tv.rozbor(odpoved(adresa))
        assertEquals(adresa, v.adresa); assertFalse(v.chranene); assertTrue(v.hls)
    }

    @Test fun chranenyPrenosPoznaPodleZnackyCt() {
        assertTrue(Tv.rozbor(odpoved(adresa.replace("drmOnly=false", "drmOnly=true"))).chranene)
        assertTrue(Tv.rozbor(odpoved(adresa.replace("drmOnly=false", "drmOnly=TRUE"))).chranene)
        assertFalse("jiný údaj se stejným koncem se neplete", Tv.rozbor(odpoved("https://vysilani.priklad.test/get/?nedrmOnly=true")).chranene)
        assertFalse("bez značky je nechráněný", Tv.rozbor(odpoved("https://vysilani.priklad.test/get/")).chranene)
    }

    @Test fun zablokovanyPrenos() = assertTrue(nejde(odpoved(adresa, blok = true)).contains("nepouští"))

    @Test fun nesmyslnaOdpovedNespadneAAdresuNeprozradi() {
        for (o in listOf("", "[]", "{}", "<html>503</html>", """{"streamUrls":{}}""", """{"streamUrls":{"main":""}}""", odpoved("http://vysilani.priklad.test/tajne"), odpoved("rtmp://vysilani.priklad.test/tajne"))) {
            val proc = nejde(o)
            assertFalse("hláška neobsahuje adresu: $proc", proc.contains("priklad") || proc.contains("tajne"))
        }
    }

    @Test fun zkouskaZnaObeStanice() = assertEquals(listOf("CH_4" to "ČT sport", "CH_2" to "ČT2"), Tv.STANICE.map { it.id to it.jmeno })
}
