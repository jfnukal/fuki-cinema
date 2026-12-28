package cz.fuki.kino

import java.io.File

/**
 * Co projektor zrovna promítá (rozlišení, snímky, HDR) a jak silně svítí laser. Fuki 28. 12.: „Pokud bys uměl i
 * rozlišení. Ten jas by mohl být zajímavý.“
 *
 * Cesty a tvar textu jsou z veřejného jádra Amlogic: přijímač HDMI hlásí signál v `hdmirx0/info`, ovladač obrazu
 * velikost právě kresleného snímku v `class/video`. Na Fukiho projektoru zatím ověřené nejsou, proto se nic nepředpokládá:
 * co nejde přečíst nebo nedává smysl, se neukáže. Jen se čte, a jen na vlákně mimo obrazovku.
 */
internal object Signal {
    /** [video] = jen velikost právě kresleného snímku, ne signál ze vstupu. Napsané to musí být, jsou to dvě různé věci. */
    class Udaj(val sirka: Int, val vyska: Int, val hz: Int? = null, val hdr: String = "", val video: Boolean = false) {
        val slovy get() = listOfNotNull(if (video) "video $sirka × $vyska" else "$sirka × $vyska", hz?.let { "$it Hz" }, hdr.ifEmpty { null }).joinToString("  ")
    }

    class Jas(val ted: Int, val nejvic: Int?) {
        /** Null = nevíme, kolik je nejvíc. */
        val podil: Float? get() = nejvic?.let { ted.toFloat() / it }
        val slovy get() = podil?.let { "${Math.round(it * 100)} %" } ?: "$ted"
    }

    private val SMYSL = 160..8192
    private fun cti(cesta: String, kolik: Int = 160) = Teploty.cti(File(Teploty.sys, cesta), kolik)

    /** Výpis přijímače HDMI: řádky „Hactive: 3840“, „Vactive: 2160“, „Frame Rate: 5994“ (setiny), „HDR EOTF: HDR“. */
    fun rozbor(info: String): Udaj? {
        fun hodnota(jmeno: String) = Regex("(?im)^\\s*$jmeno\\s*[:=]\\s*(\\S.*?)\\s*$").find(info)?.groupValues?.get(1)
        fun cislo(jmeno: String) = hodnota(jmeno)?.let { Regex("^\\d+").find(it)?.value?.toIntOrNull() }
        val vyska = cislo("V_?active")?.takeIf { it in SMYSL } ?: return null
        val sirka = cislo("H_?active")?.takeIf { it in SMYSL } ?: return null
        val hz = cislo("Frame[ _]?Rate")?.let { if (it > 1_000) Math.round(it / 100f) else it }?.takeIf { it in 10..250 }
        val druh = hodnota("HDR EOTF").orEmpty().uppercase()
        val hdr = when {
            hodnota("Dolby Vision").equals("on", true) -> "Dolby Vision"
            "HLG" in druh -> "HLG"
            "2048" in druh || "2084" in druh || druh == "HDR" -> "HDR"
            else -> ""
        }
        // Úsporné barvy 4:2:0 posílají na řádek polovinu bodů, 4K se pak hlásí jako 1920 × 2160.
        return Udaj(if ("420" in hodnota("Color Space").orEmpty() && sirka < vyska) sirka * 2 else sirka, vyska, hz, hdr)
    }

    fun hdmi(): Udaj? = listOf("class/hdmirx/hdmirx0/info", "class/hdmirx/info").firstNotNullOfOrNull { c -> cti(c, 4_096)?.let(::rozbor) }

    /** Snímek, který teď kreslí ovladač obrazu, ať je odkudkoli. Bez videa hlásí „NA“. */
    fun video(): Udaj? {
        val s = cti("class/video/frame_width")?.toIntOrNull()?.takeIf { it in SMYSL } ?: return null
        val v = cti("class/video/frame_height")?.toIntOrNull()?.takeIf { it in 100..8192 } ?: return null
        return Udaj(s, v, video = true)
    }

    /**
     * [zHdmi]: true = z Kina se pustil vstup HDMI, false = aplikace nebo Kino, null = nevíme.
     *
     * Přijímač HDMI si poslední signál může pamatovat i po odchodu ze vstupu. Ukáže se proto jen u vstupu puštěného
     * z Kina, a jen když mu neodporuje snímek, který se zrovna kreslí: kdo ze vstupu odešel jinudy než přes Kino,
     * tomu by nad filmem 1920 × 800 svítilo „3840 × 2160  60 Hz“ z Xboxu. V ostatních případech je to velikost videa.
     */
    fun nacti(zHdmi: Boolean?): Udaj? {
        val snimek = video()
        val signal = if (zHdmi == true) hdmi() else null
        return if (signal != null && (snimek == null || stejnyTvar(signal, snimek))) signal else snimek
    }

    /** Obraz ze vstupu projektor někdy kreslí zmenšený, poměr stran ale drží. */
    private fun stejnyTvar(a: Udaj, b: Udaj) = Math.abs(a.sirka.toFloat() / a.vyska - b.sirka.toFloat() / b.vyska) < 0.03f

    private const val LASER = "class/projector/laser-projector"
    fun jas(): Jas? {
        val ted = cti("$LASER/projector-bl/brightness")?.toIntOrNull()?.takeIf { it >= 0 } ?: return null
        return Jas(ted, cti("$LASER/projector-bl/brightness_max")?.toIntOrNull()?.takeIf { it > 0 && it >= ted })
    }

    /** Hodnoty tak, jak je projektor dává. Podle nich se pozná, proč něco nesedí. */
    fun syrove(): List<String> =
        listOf("$LASER/projector-bl/brightness", "$LASER/projector-bl/brightness_max", "$LASER/dlp_brightness", "class/video/frame_width", "class/video/frame_height",
            "class/video/frame_format", "class/video/device_resolution", "class/display/mode").map { "${it.removePrefix("class/").removePrefix("projector/laser-projector/")} = ${cti(it) ?: "nejde číst"}" } +
            (cti("class/hdmirx/hdmirx0/info", 4_096) ?: cti("class/hdmirx/info", 4_096)).let { t ->
                if (t == null) listOf("hdmirx info = nejde číst") else t.lines().map { it.trim() }.filter { ZAJIMAVE.containsMatchIn(it) }.take(14).ifEmpty { listOf("hdmirx info = " + t.take(120)) }
            }
    private val ZAJIMAVE = Regex("^(h_?active|v_?active|h_?total|v_?total|frame|color|interlace|hdr|dolby|dvi)", RegexOption.IGNORE_CASE)

    /** Poslední hodnoty z doby, kdy na plátně nebylo Kino, a kdy to bylo. Ukládá je [Stitek], v nastavení by jinak vidět nebyly. */
    @Volatile var mimoKino: Pair<Long, List<String>>? = null
}
