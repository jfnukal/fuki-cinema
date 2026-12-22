package cz.fuki.kino

import android.content.Context
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Co na stanicích ČT už běželo a jde pustit z archivu iVysílání (Fuki 22. 12.: „jak mít ČT ze záznamu“).
 *
 * Bere se to ze stejné služby jako živé vysílání, viz [Tv]. Že jde program zpětně a archiv takhle zjistit, je vidět
 * v doplňku iVysílání pro Kodi. ČT k tomu veřejný návod nevydala, takže to může kdykoli přestat platit. Nic se
 * neobchází: co ČT v archivu nemá nebo na tomhle připojení nepouští, to Kino nepustí taky.
 */
internal object Zaznamy {
    /** Kolik dní zpátky se nabízí. */
    const val DNI = 14

    /** [idec] = označení pořadu v archivu, prázdné = ČT ho v archivu nemá. */
    class Porad(val idec: String, val nazev: String, val od: Long, val konec: Long)

    enum class Stav { ARCHIV, BEZI, BUDE, NENI }

    /** Právě běžící pořad se pouští živě: archiv ho celý ještě nemá. */
    fun stav(p: Porad, ted: Long) = when {
        ted < p.od -> Stav.BUDE
        ted < p.konec -> Stav.BEZI
        p.idec.isNotEmpty() -> Stav.ARCHIV
        else -> Stav.NENI
    }
    fun jdePustit(p: Porad, ted: Long) = stav(p, ted).let { it == Stav.ARCHIV || it == Stav.BEZI }

    /** Pořad ještě běží, ČT místo archivu odkazuje na živé vysílání. */
    class JesteBeziException : IOException("Pořad ještě běží")

    private const val GRAPHQL = "https://api.ceskatelevize.cz/graphql/?client=iVysilaniWeb&version=1.131.1&query="
    private const val ARCHIV = "https://api.ceskatelevize.cz/video/v1/playlist-vod/v1/stream-data/media/external/"

    /** Zkoušky dosazují vlastní program a záznamy, na internet nesahají. */
    @Volatile internal var zdrojDne: ((Tv.Stanice, Int) -> List<Porad>)? = null
    @Volatile internal var zdroj: ((String, Boolean) -> Tv.Vysilani)? = null

    /** Hodiny programu zpětně a záznamů. Zkoušky si je posouvají, třeba přes konec pořadu nebo přes půlnoc. */
    @Volatile internal var nyni: (() -> Long)? = null
    fun ted(): Long = nyni?.invoke() ?: System.currentTimeMillis()

    /** Jak ČT stanicím říká v programu. Je to jiné označení než u vysílání, proto se na něj jednou zeptá. */
    @Volatile private var kanaly: Map<String, String> = emptyMap()

    private fun dotaz(c: Context, q: String, d: Tv.Dotaz?, nejvys: Int): String =
        String(Kino.sit(c).data(GRAPHQL + java.net.URLEncoder.encode(q, "UTF-8"), cekej = 15_000, nejvys = nejvys, drz = { d?.drz(it) }), Charsets.UTF_8)

    /** Program stanice v den, do kterého patří [poledne]. Ptá se po síti, nevolat z hlavního vlákna. */
    fun den(c: Context, s: Tv.Stanice, poledne: Long, d: Tv.Dotaz? = null): List<Porad> = zdrojDne?.let { it(s, zpet(poledne, ted())) } ?: try {
        if (kanaly.isEmpty()) kanaly = rozborKanalu(dotaz(c, "{ TVProgramChannelsList { channelAsString encoder channelSettings { channelName } } }", d, 200_000))
        val kanal = kanaly[s.id] ?: throw Tv.NejdeException("ČT program stanice ${s.jmeno} zpětně nenabízí")
        rozborDne(dotaz(c, "{ TVProgramDailyChannelsPlanV2(channels: [${JSONObject.quote(kanal)}], date: \"${datum(poledne)}\") { program { idec title episodeTitle isPlayableNow liveOnly start end } } }", d, 2_000_000))
    } catch (e: JSONException) { throw Tv.NejdeException("ČT poslala program jinak, než aplikace čeká") }

    private fun dne(zpet: Int, ted: Long) = Calendar.getInstance().apply { timeInMillis = ted; add(Calendar.DATE, -zpet) }

    /** Poledne toho dne. Drží den i přes půlnoc: „dnes“ se během večerního filmu změní na „včera“. */
    fun poledne(zpet: Int, ted: Long): Long = dne(zpet, ted).apply { set(Calendar.HOUR_OF_DAY, 12); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
    /** Kolik dní zpátky [poledne] je teď. Zaokrouhluje se, protože den se změnou času nemá 24 hodin. */
    fun zpet(poledne: Long, ted: Long): Int = Math.round((poledne(0, ted) - poledne) / 86_400_000.0).toInt().coerceAtLeast(0)

    /** Den tak, jak ho chce ČT: měsíc, den, rok. */
    fun datum(kdy: Long): String = dne(0, kdy).let { String.format(Locale.ROOT, "%02d.%02d.%04d", it.get(Calendar.MONTH) + 1, it.get(Calendar.DAY_OF_MONTH), it.get(Calendar.YEAR)) }

    fun jmenoDne(zpet: Int, ted: Long): String = when (zpet) {
        0 -> "dnes"
        1 -> "včera"
        else -> dne(zpet, ted).let { "${listOf("neděle", "pondělí", "úterý", "středa", "čtvrtek", "pátek", "sobota")[it.get(Calendar.DAY_OF_WEEK) - 1]} ${it.get(Calendar.DAY_OF_MONTH)}. ${it.get(Calendar.MONTH) + 1}." }
    }

    /** Prázdný text, i když je hodnota null: samotné optString z ní na Androidu udělá slovo „null“. */
    private fun JSONObject.text(k: String) = if (isNull(k)) "" else optString(k).replace(Regex("\\s+"), " ").trim()

    /** Označení vysílání (CH_2) na označení v programu. Když ho ČT nepošle, pozná se stanice podle jména. */
    fun rozborKanalu(odpoved: String): Map<String, String> {
        val a = JSONObject(odpoved).getJSONObject("data").getJSONArray("TVProgramChannelsList")
        val v = HashMap<String, String>()
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            val kanal = o.text("channelAsString").ifEmpty { null } ?: continue
            val s = Tv.VSECHNY.firstOrNull { it.id == o.text("encoder") } ?: Tv.VSECHNY.firstOrNull { it.jmeno.equals(o.optJSONObject("channelSettings")?.text("channelName"), ignoreCase = true) } ?: continue
            if (s.id !in v) v[s.id] = kanal
        }
        return v
    }

    private val IDEC = Regex("\\d{6,20}")

    /** Pořad bez jména nebo bez času se přeskočí. Vadná odpověď jako celek vyhodí JSONException. */
    fun rozborDne(odpoved: String): List<Porad> {
        val stanice = JSONObject(odpoved).getJSONObject("data").getJSONArray("TVProgramDailyChannelsPlanV2")
        return (0 until stanice.length()).mapNotNull { stanice.optJSONObject(it)?.optJSONArray("program") }.flatMap { p -> (0 until p.length()).mapNotNull { p.optJSONObject(it) } }.mapNotNull { o ->
            val nazev = o.text("title"); val dil = o.text("episodeTitle")
            val od = Tv.cas(o.text("start")); val konec = Tv.cas(o.text("end"))
            if (nazev.isEmpty() || od <= 0 || konec <= od) null
            else Porad(o.text("idec").takeIf { IDEC.matches(it) && o.optBoolean("isPlayableNow") && !o.optBoolean("liveOnly") }.orEmpty(),
                (if (dil.isEmpty() || nazev.contains(dil, ignoreCase = true)) nazev else "$nazev: $dil").take(120), od, konec)
        }.distinctBy { it.od }.sortedBy { it.od }
    }

    /** Adresa záznamu. [chranene] = přehrávač si umí říct o licenci (Widevine). Ptá se po síti, nevolat z hlavního vlákna. */
    fun vysilani(c: Context, idec: String, chranene: Boolean, d: Tv.Dotaz? = null): Tv.Vysilani = zdroj?.let { it(idec, chranene) } ?: try {
        rozborZaznamu(Kino.sit(c).data("$ARCHIV$idec?canPlayDrm=$chranene&quality=web&streamType=dash&origin=ivysilani&usePlayability=true", cekej = 15_000, nejvys = 500_000, drz = { d?.drz(it) }).toString(Charsets.UTF_8))
    } catch (e: NenalezenoException) { throw Tv.NejdeException("ČT tenhle pořad v archivu nemá") }

    fun rozborZaznamu(odpoved: String): Tv.Vysilani {
        val o = try { JSONObject(odpoved) } catch (e: JSONException) { throw Tv.NejdeException("ČT odpověděla jinak, než aplikace čeká") }
        if (o.text("platformChannel").isNotEmpty()) throw JesteBeziException()
        val a = o.optJSONArray("streams")?.optJSONObject(0)?.text("url")?.takeIf { it.startsWith("https://") }
        if (a == null) {
            // Proč to nejde, píše ČT sama („Pořad už není k dispozici“). Adresa se na obrazovku dostat nesmí.
            val proc = o.optJSONObject("message")?.optJSONObject("labels")?.text("textShort").orEmpty().take(140)
            throw Tv.NejdeException(if (proc.isEmpty() || "://" in proc) "ČT tenhle pořad z archivu nepustila" else "ČT píše: $proc")
        }
        return Tv.Vysilani(a, a.substringAfter('?', "").split('&').any { it.equals("drmOnly=true", ignoreCase = true) }, hls = false, dash = true)
    }

    /**
     * Na kterém pořadu má po otevření dne stát výběr. Dnes poslední, který doběhl. U staršího dne první večerní:
     * kvůli němu se člověk vrací nejčastěji a ráno je od něj dvacet řádků. −1 = nic pustit nejde.
     */
    fun prvniVyber(p: List<Porad>, zpet: Int, ted: Long): Int {
        if (zpet == 0) p.indexOfLast { stav(it, ted) == Stav.ARCHIV }.let { if (it >= 0) return it }
        else {
            val vecer = dne(zpet, ted).apply { set(Calendar.HOUR_OF_DAY, 19); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0) }.timeInMillis
            p.indexOfFirst { it.od >= vecer && jdePustit(it, ted) }.let { if (it >= 0) return it }
        }
        return p.indexOfLast { jdePustit(it, ted) }
    }

    /** Další pořad ve směru [krok], který jde pustit. Když tam žádný není, zůstane se na místě. */
    fun dalsi(p: List<Porad>, odkud: Int, krok: Int, ted: Long): Int {
        var i = odkud + krok
        while (i in p.indices) { if (jdePustit(p[i], ted)) return i; i += krok }
        return odkud
    }

    /** Kousek dne, který se kreslí. Celý den je i přes čtyřicet řádků a projektor by je při každém stisku skládal znovu. */
    fun okno(pocet: Int, vybrany: Int, radku: Int): IntRange {
        val od = (vybrany - radku / 2).coerceIn(0, maxOf(0, pocet - radku))
        return od until minOf(pocet, od + radku)
    }

    // ---- rozkoukané ----

    /** Kde se u pořadu skončilo. [delka] 0 = neví se. */
    class Misto(val idec: String, val misto: Long, val delka: Long)
    private const val PAMATUJ = 30

    /** Začátek ani konec se nepamatuje: kdo pořad jen zkusil nebo dokoukal, pustí si ho příště od začátku. */
    fun zapamatuj(m: List<Misto>, idec: String, misto: Long, delka: Long): List<Misto> {
        val bez = m.filter { it.idec != idec }
        return if (misto < 60_000 || delka > 0 && misto > delka * 95 / 100) bez else (listOf(Misto(idec, misto, delka)) + bez).take(PAMATUJ)
    }

    fun mista(text: String): List<Misto> = try {
        JSONArray(text).let { a -> (0 until a.length()).mapNotNull { a.optJSONArray(it) }.filter { it.length() == 3 }.map { Misto(it.getString(0), it.getLong(1), it.getLong(2)) } }
    } catch (e: JSONException) { emptyList() }
    fun text(m: List<Misto>): String = JSONArray(m.map { JSONArray(listOf(it.idec, it.misto, it.delka)) }).toString()

    fun popisMista(m: Misto) = "rozkoukané, ${m.misto / 60_000}${if (m.delka > 0) " z ${m.delka / 60_000}" else "."} ${if (m.delka > 0) "min" else "minuta"}"

    /** „1:02:03“, pod hodinu „2:03“. */
    fun cas(ms: Long): String = (ms.coerceAtLeast(0) / 1000).let { s -> if (s >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) else String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60) }
    fun hodina(t: Long): String = java.text.SimpleDateFormat("H:mm", Locale.ROOT).format(Date(t))

    /** O kolik skočí šipka. Přidržená zrychluje, ať jde projet celý film. */
    fun skok(vpred: Boolean, opakovani: Int): Long = (if (vpred) 1 else -1) * when { opakovani < 6 -> if (vpred) 30_000L else 10_000L; opakovani < 20 -> 60_000L; else -> 180_000L }
}
