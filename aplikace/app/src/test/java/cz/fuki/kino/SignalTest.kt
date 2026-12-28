package cz.fuki.kino

import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Tvar textů je z veřejného jádra Amlogic (hdmi_rx_wrapper.c, video.c), ne z Fukiho projektoru. */
class SignalTest {
    @get:Rule val slozka = TemporaryFolder()
    private fun soubor(cesta: String, co: String) = File(slozka.root, cesta).apply { parentFile!!.mkdirs(); writeText(co) }
    @After fun zpatky() { Teploty.sys = File("/sys") }
    private fun hdmi(sirka: Int, vyska: Int, snimky: Int, barvy: String = "0-RGB", hdr: String = "SDR", dolby: String = "off") =
        "HDMI info\n\nColor Space: $barvy\nDvi: 0\nInterlace: 0\nHtotal: 4400\nHactive: $sirka\nVtotal: 2250\nVactive: $vyska\nRepetition: 0\nColor Depth: 10\nFrame Rate: $snimky\nHDR EOTF: $hdr\nDolby Vision: $dolby\n\n\nAudio info\n\nCTS: 1\n"

    @Test fun vypisPrijimaceHdmi() {
        assertEquals("3840 × 2160  60 Hz  HDR", Signal.rozbor(hdmi(3840, 2160, 5994, hdr = "SMPTE_ST_2048"))!!.slovy)
        assertEquals("1920 × 1080  120 Hz", Signal.rozbor(hdmi(1920, 1080, 12000))!!.slovy)
        assertEquals("3840 × 2160  24 Hz  HLG", Signal.rozbor(hdmi(3840, 2160, 2398, hdr = "HLG"))!!.slovy)
        assertEquals("3840 × 2160  60 Hz  Dolby Vision", Signal.rozbor(hdmi(3840, 2160, 6000, dolby = "on"))!!.slovy)
        assertEquals("úsporné barvy posílají půl řádku", "3840 × 2160  60 Hz", Signal.rozbor(hdmi(1920, 2160, 6000, barvy = "3-YUV420"))!!.slovy)
        assertEquals("starší výpis bez snímků a HDR", "1280 × 720", Signal.rozbor("HActive: 1280\nVActive: 720\n")!!.slovy)
        for (t in listOf("", "nic", hdmi(0, 0, 0), "Hactive: 3840\n", "Hactive: 99999\nVactive: 2160\n")) assertNull(t, Signal.rozbor(t))
    }

    /** Přijímač si poslední signál může pamatovat. Kontrola GPT 28. 12.: starý signál Xboxu nesmí svítit nad filmem. */
    @Test fun odkudObrazJde() {
        Teploty.sys = slozka.root
        fun snimek(s: String, v: String) { soubor("class/video/frame_width", "$s\n"); soubor("class/video/frame_height", "$v\n") }
        for (z in listOf(true, false, null)) assertNull("nic se nedá přečíst: $z", Signal.nacti(z))
        soubor("class/hdmirx/hdmirx0/info", hdmi(3840, 2160, 6000)); snimek("NA", "NA")
        assertEquals("3840 × 2160  60 Hz", Signal.nacti(true)!!.slovy); assertNull(Signal.nacti(false)); assertNull("neověřené se neukáže", Signal.nacti(null))
        snimek("1920", "800")
        for (z in listOf(true, false, null)) assertEquals("film je film, i když se naposledy pustil Xbox: $z", "video 1920 × 800", Signal.nacti(z)!!.slovy)
        snimek("1920", "1080")
        assertEquals("obraz ze vstupu zmenšený na polovinu", "3840 × 2160  60 Hz", Signal.nacti(true)!!.slovy)
        assertEquals("nevíme odkud, tak jen velikost videa", "video 1920 × 1080", Signal.nacti(null)!!.slovy)
        File(slozka.root, "class/hdmirx").deleteRecursively()
        assertEquals("bez přijímače aspoň velikost videa", "video 1920 × 1080", Signal.nacti(true)!!.slovy)
    }

    @Test fun jasLaseru() {
        Teploty.sys = slozka.root
        val o = "class/projector/laser-projector/projector-bl"
        assertNull(Signal.jas())
        soubor("$o/brightness", "180\n"); soubor("$o/brightness_max", "240\n"); assertEquals("75 %", Signal.jas()!!.slovy)
        soubor("$o/brightness_max", "0\n"); assertEquals("bez rozumného maxima holé číslo", "180", Signal.jas()!!.slovy); assertNull(Signal.jas()!!.podil)
        soubor("$o/brightness_max", "100\n"); assertEquals("180", Signal.jas()!!.slovy)
        soubor("$o/brightness", "nic"); assertNull(Signal.jas())
    }

    @Test fun syroveHodnoty() {
        Teploty.sys = slozka.root
        soubor("class/projector/laser-projector/projector-bl/brightness", "180\n"); soubor("class/hdmirx/hdmirx0/info", hdmi(3840, 2160, 6000))
        val s = Signal.syrove()
        assertTrue("$s", "projector-bl/brightness = 180" in s && "projector-bl/brightness_max = nejde číst" in s && "Hactive: 3840" in s && "Frame Rate: 6000" in s)
        assertFalse("jen to, co se týká obrazu: $s", s.any { "CTS" in it })
    }
}
