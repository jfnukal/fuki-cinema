package cz.fuki.kino

import android.content.Context
import org.json.JSONException
import org.json.JSONObject
import androidx.annotation.OptIn
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.Log
import androidx.media3.common.util.UnstableApi
import java.io.IOException
import androidx.media3.datasource.HttpDataSource
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import java.util.concurrent.atomic.AtomicInteger

/**
 * Živé vysílání ČT. Aplikace zná jen označení stanice. Adresu vysílání si vyžádá, až když ji chce pustit:
 * platí jen chvíli, nikam se neukládá a nesmí se objevit na obrazovce ani v záznamech.
 *
 * Postup je převzatý z doplňku iVysílání pro Kodi (waladir/plugin.video.ivysilani.cz) a ze Streamlinku.
 * ČT k němu žádný veřejný návod nevydala, takže může kdykoli přestat platit.
 */
internal object Tv {
    /**
     * [plus] = souběžný přenos ČT sport Plus. Ten existuje, jen dokud běží, a pozná se podle pořadu, ne podle jména stanice.
     * [prestavky] = stanice nevysílá celý den a v programu ČT pak chybí.
     * [aplikace] = není to vysílání, které Kino samo hraje, ale řádek v seznamu, který otevře jinou aplikaci.
     */
    class Stanice(val id: String, val jmeno: String, val plus: Boolean = false, val prestavky: Boolean = false, val aplikace: Boolean = false)

    /** Dvě stanice, kvůli kterým Televize vznikla. Jsou v seznamu první a měří je Zkouška TV. */
    val STANICE = listOf(Stanice("CH_4", "ČT sport"), Stanice("CH_2", "ČT2"))

    /** Všechno, co Televize nabízí. Označení jsou stejná jako v doplňku iVysílání pro Kodi. ČT :D a ČT art nevysílají celý den. */
    val VSECHNY = STANICE + listOf(Stanice("CH_1", "ČT1"), Stanice("CH_24", "ČT24"), Stanice("CH_5", "ČT :D", prestavky = true), Stanice("CH_6", "ČT art", prestavky = true))
    /**
     * Prima sport. Ve Zkoušce TV a na porovnání v seznamu stanic ([NA_POROVNANI]). Stanice se vysílá volně (pozemní vysílání, od srpna 2026). Tohle je její
     * vysílání pro chytré televize („červené tlačítko“, HbbTV) ze sítě Českých Radiokomunikací: bez přihlášení, bez
     * ochrany, jeden nepřetržitý proud ve střední kvalitě. Adresu našel veřejný seznam iptv-org. Nikdo ji pro jiné
     * přehrávače neslíbil, může kdykoli přestat platit. Účet prima+ se k tomu nepoužívá.
     */
    val PRIMA_SPORT = Stanice("PRIMA_SPORT", "Prima sport")
    /** Řádek v seznamu, který otevře oficiální aplikaci prima+, když v projektoru je. Viz [primaAplikace]. */
    val PRIMA_APLIKACE = Stanice("PRIMA_APLIKACE", "Prima sport v aplikaci prima+", aplikace = true)
    /**
     * Fuki 19. 12.: „Připrav i aplikaci Prima i vlastní a porovnáme.“ Obě cesty k Prima sport vedle sebe na konci seznamu
     * stanic, dokud je zapnuté [Volby.tvPrima]. Vlastní přehrávání je bez účtu a jen ve střední kvalitě (768 × 432).
     * Přihlášení účtem prima+ z Kina se nestaví: podmínky Primy vlastní software zakazují (issue #33).
     */
    val NA_POROVNANI = listOf(PRIMA_SPORT, PRIMA_APLIKACE)
    const val ODDIL_PRIMA = "Prima sport, na porovnání"
    /**
     * Oficiální aplikace prima+ podle označení v Obchodě Play: verze pro televize a verze pro telefony. Televizní má
     * přednost, na plátně se ovládá ovladačem. Podle jména se nehledá: na „prima“ může začínat cokoli cizího.
     */
    internal val PRIMA_PLUS = listOf("cz.prima.tvapp", "cz.iprima.app")

    /** Zkoušky si dosadí, jestli v projektoru aplikace prima+ je. */
    internal var hledacPrimy: ((Context) -> String?)? = null

    /** Balíček oficiální aplikace prima+ v projektoru, nebo null. */
    fun primaAplikace(c: Context): String? {
        hledacPrimy?.let { return it(c) }
        return vyberPrimu(Spousteni.aplikace(c).map { it.balicek })
    }

    /** Která z nainstalovaných aplikací je prima+. Jen přesné označení, jinak nic. */
    internal fun vyberPrimu(balicky: List<String>): String? = PRIMA_PLUS.firstOrNull { it in balicky }

    /** Stanice podle označení uloženého z minula. Neznámé nebo žádné = první stanice. [navic] viz [nabidka]. */
    fun podleOznaceni(id: String, navic: List<Stanice> = emptyList()): Stanice = (VSECHNY + navic.filter { !it.aplikace }).firstOrNull { it.id == id } ?: VSECHNY[0]

    private const val PRIMA_SPORT_HBBTV = "http://rpprod.hbbtv.cdn.cra.cz:8080/hbbTV/prima_sport/live_mq?offsetSeconds=0"

    /** Lístek na plochu. Otevírá [TvObrazovka]. Jméno Televize má svůj hotový obrázek, jiné jméno by dostalo lístek bez něj. */
    val LISTEK = Listek("tv", "", "Televize", "televize")

    /** Pořadí stanice podle označení. Neznámé nebo žádné = první stanice. */
    fun kolikata(id: String) = VSECHNY.indexOfFirst { it.id == id }.coerceAtLeast(0)

    /**
     * Lístek TV se na plochu přidá sám, jednou, a pořadí ani jména ostatních lístků nezmění. Kdo ho pak odebere, tomu se
     * nevrátí. Na plnou plochu se zkusí přidat příště.
     */
    fun nabidni(c: Context) {
        val volby = Volby(c)
        if (volby.tvZna) return
        synchronized(Volby.LISTKY) {
            if (volby.tvZna) return
            val ted = Spousteni.listky(c)
            if (ted.none { it.druh == "tv" }) {
                if (ted.size >= Listek.NEJVYS) return
                // Před Doma, Aplikace a Nastavení, ty bývají na konci.
                val kam = ted.indexOfFirst { it.druh == "doma" || it.druh == "vse" || it.druh == "nastaveni" }.let { if (it < 0) ted.size else it }
                volby.listky = ted.take(kam) + LISTEK + ted.drop(kam)
            }
            volby.tvZna = true
        }
    }

    /**
     * [chranene] = ČT přenos označila jako chráněný (DRM). [hls] false = obyčejný soubor, jen ve zkouškách.
     * [dash] = chráněné vysílání ve tvaru DASH. [zalozni] = druhá adresa téhož vysílání, když první nejde načíst.
     */
    class Vysilani(val adresa: String, val chranene: Boolean, val hls: Boolean = true, val dash: Boolean = false, val zalozni: String? = null)

    /** Vysílání teď pustit nejde a ví se proč. */
    class NejdeException(proc: String) : IOException(proc)

    private const val KDE = "https://api.ceskatelevize.cz/video/v1/playlist-live/v1/stream-data/channel/"
    private const val JAK = "?canPlayDrm=false&quality=web&maxQualityCount=5&streamType=hls"

    /** Zkoušky dosazují vlastní zdroj, na internet nesahají. */
    @Volatile internal var zdroj: ((Stanice) -> Vysilani)? = null

    /** Kolik dotazů na ČT právě běží. */
    val aktivnich = AtomicInteger()

    /** Jeden dotaz na ČT ve vlastním vlákně. Jde zrušit, aby po přepnutí nebo odchodu nezůstalo viset spojení. */
    class Dotaz {
        @Volatile private var spojeni: HttpURLConnection? = null
        @Volatile private var vlakno: Thread? = null
        @Volatile var zruseny = false
            private set

        fun spust(co: () -> Unit) { vlakno = Thread { aktivnich.incrementAndGet(); try { co() } finally { aktivnich.decrementAndGet() } }.also { it.start() } }
        internal fun drz(s: HttpURLConnection) { spojeni = s; if (zruseny) s.disconnect() }
        /** Zavření spojení je práce se sítí, na hlavní vlákno nepatří. */
        fun zrus() { zruseny = true; vlakno?.interrupt(); spojeni?.let { s -> Thread { s.disconnect() }.start() } }
    }

    /** Ptá se po síti, nevolat z hlavního vlákna. */
    fun vysilani(c: Context, s: Stanice, d: Dotaz? = null): Vysilani = zdroj?.let { it(s) } ?: if (s.id == PRIMA_SPORT.id) Vysilani(PRIMA_SPORT_HBBTV, chranene = false, hls = false) else try {
        rozbor(Kino.sit(c).data(KDE + s.id + JAK, cekej = 10_000, nejvys = 200_000, drz = { d?.drz(it) }).toString(Charsets.UTF_8))
    } catch (e: NenalezenoException) { throw NejdeException("ČT stanici ${s.jmeno} pod tímhle označením nezná") }

    // ---- chráněné vysílání (Widevine). Zkouška TV a od 20. 12. i lístek Televize (Fuki viděl ČT2 v plné kvalitě). ----
    //
    // Nic se tu neobchází: obraz dešifruje Widevine v projektoru, stejně jako v prohlížeči. Postup je z doplňku
    // iVysílání pro Kodi, ČT k němu návod nevydala.

    private const val JAK_CHRANENE = "?canPlayDrm=true&quality=web&maxQualityCount=5&streamType=dash&encryption=wv"

    /** Server, který vydává licence k vysílání ČT. Přístupový údaj je veřejný, stejný pro všechny. */
    const val LICENCE = "https://ivys-wvproxy.o2tv.cz/license?access_token=public"

    /** S těmihle hlavičkami si o licenci říká web ČT. Zkouška to nejdřív zkusí bez nich. */
    val JAKO_WEB = mapOf("Origin" to "https://www.ceskatelevize.cz", "Referer" to "https://www.ceskatelevize.cz/")

    /** Zkoušky dosazují vlastní zdroj chráněného vysílání. */
    @Volatile internal var zdrojChraneny: ((Stanice) -> Vysilani)? = null

    /** Adresa chráněného vysílání. Ptá se po síti, nevolat z hlavního vlákna. */
    fun chranene(c: Context, s: Stanice, d: Dotaz? = null): Vysilani = zdrojChraneny?.let { it(s) } ?: if (zdroj != null) throw NejdeException("zkouška chráněné vysílání nedosadila") else try {
        rozborChraneneho(Kino.sit(c).data(KDE + s.id + JAK_CHRANENE, cekej = 10_000, nejvys = 200_000, drz = { d?.drz(it) }).toString(Charsets.UTF_8))
    } catch (e: NenalezenoException) { throw NejdeException("ČT stanici ${s.jmeno} pod tímhle označením nezná") }

    fun rozborChraneneho(odpoved: String): Vysilani {
        val adresy = try { JSONObject(odpoved).optJSONObject("streamUrls") } catch (e: JSONException) { null }
            ?: throw NejdeException("ČT odpověděla jinak, než aplikace čeká")
        if (adresy.optBoolean("isBlocked")) throw NejdeException("ČT tenhle přenos na tomhle připojení nepouští")
        val a = adresy.optString("main").takeIf { it.startsWith("https://") } ?: throw NejdeException("ČT odpověděla jinak, než aplikace čeká")
        return Vysilani(a, chranene = true, hls = false, dash = true, zalozni = adresy.optString("timeshift").takeIf { it.startsWith("https://") && it != a })
    }

    /**
     * Jak se chráněné vysílání zkouší pustit. Začíná se tím nejobyčejnějším: bez hlaviček webu, bez stropu kvality,
     * z hlavní adresy. [strop] 0 = bez omezení, jinak nejvyšší výška obrazu.
     */
    class Zpusob(val hlavicky: Boolean = false, val strop: Int = 0, val zalozni: Boolean = false) {
        override fun equals(other: Any?) = other is Zpusob && other.hlavicky == hlavicky && other.strop == strop && other.zalozni == zalozni
        override fun hashCode() = strop * 4 + (if (hlavicky) 2 else 0) + (if (zalozni) 1 else 0)
        override fun toString() = "Zpusob($hlavicky, $strop, $zalozni)"
    }

    private val STROPY = listOf(0, 720, 540, 360)

    /**
     * Přehrávač skončil chybou [kod] (číslo z PlaybackException). Co zkusit dál, null = už nic.
     * - Licence nepřišla: jednou znovu s hlavičkami webu ČT.
     * - Licence přišla ([licenci] > 0) a přesto to spadlo na ochraně nebo dekódování: licence nejspíš nestačí na
     *   nejvyšší kvalitu, zkusí se nižší.
     * - Vysílání nešlo načíst nebo přečíst: jednou druhá adresa.
     */
    fun dalsiZpusob(ted: Zpusob, kod: Int, licenci: Int, maZalozni: Boolean): Zpusob? = when {
        kod == PlaybackException.ERROR_CODE_DRM_LICENSE_ACQUISITION_FAILED -> if (ted.hlavicky) null else Zpusob(true, ted.strop, ted.zalozni)
        licenci > 0 && kod in 4000..6999 -> STROPY.getOrNull(STROPY.indexOf(ted.strop) + 1)?.let { Zpusob(ted.hlavicky, it, ted.zalozni) }
        kod in 2000..3999 && maZalozni && !ted.zalozni -> Zpusob(ted.hlavicky, ted.strop, true)
        else -> null
    }

    /** Chyby, po kterých nemá cenu zkoušet ochranu u dalších stanic: projektor ji neumí nebo ho Widevine odmítá. */
    private val OCHRANA_NIKDY = setOf(PlaybackException.ERROR_CODE_DRM_SCHEME_UNSUPPORTED, PlaybackException.ERROR_CODE_DRM_PROVISIONING_FAILED, PlaybackException.ERROR_CODE_DRM_DEVICE_REVOKED)

    /**
     * Co udělá lístek Televize, když chráněné vysílání spadne. Právě jedno z toho:
     * [jinak] = zkusit chráněně jinak, [znovu] = zeptat se ČT znovu a hrát dál chráněně, jinak hrát obyčejné vysílání
     * ([nikdy] = a u dalších stanic už ochranu nezkoušet).
     */
    class Krok(val jinak: Zpusob? = null, val znovu: Boolean = false, val nikdy: Boolean = false)

    /**
     * Televize se na rozdíl od zkoušky za web ČT nevydává: když licence bez jeho hlaviček nepřijde, hraje obyčejně.
     * Výpadek při načítání za ochranu nemůže, proto se poprvé jen zkusí znovu ([opravenoNedavno] = už se zkoušelo).
     */
    fun poChraneneChybe(jak: Zpusob, kod: Int, licenci: Int, maZalozni: Boolean, opravenoNedavno: Boolean): Krok {
        if (kod in OCHRANA_NIKDY) return Krok(nikdy = true)
        dalsiZpusob(jak, kod, licenci, maZalozni)?.takeIf { !it.hlavicky }?.let { return Krok(jinak = it) }
        return Krok(znovu = kod in 2000..3999 && !opravenoNedavno)
    }

    /** Dotaz spadl, protože projektor je bez internetu nebo server neodpovídá. */
    fun bezSite(e: Exception) = generateSequence<Throwable>(e) { it.cause }.take(8).any { it is UnknownHostException || it is ConnectException || it is SocketTimeoutException }

    /** Proč chráněné vysílání nejde, bez adres. Co tahle funkce nepozná, popíše [proc]. */
    @OptIn(UnstableApi::class)
    fun procChranene(e: Exception): String {
        val retez = generateSequence<Throwable>(e) { it.cause }.take(8).toList()
        retez.filterIsInstance<androidx.media3.exoplayer.drm.MediaDrmCallbackException>().firstOrNull()?.let { m ->
            val kod = generateSequence<Throwable>(m) { it.cause }.take(4).filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()?.responseCode
            return if (kod != null) "server licencí odpověděl $kod" else "server licencí neodpovídá (${m.cause?.javaClass?.simpleName ?: "neznámá chyba"})"
        }
        val pricina = retez.drop(1).firstOrNull()?.javaClass?.simpleName
        return when ((e as? PlaybackException)?.errorCode) {
            PlaybackException.ERROR_CODE_DRM_SCHEME_UNSUPPORTED -> "projektor tuhle ochranu neumí"
            PlaybackException.ERROR_CODE_DRM_PROVISIONING_FAILED -> "projektor se nepodařilo přihlásit k Widevine"
            PlaybackException.ERROR_CODE_DRM_LICENSE_ACQUISITION_FAILED -> "licenci se nepodařilo získat" + (pricina?.let { " ($it)" } ?: "")
            PlaybackException.ERROR_CODE_DRM_DISALLOWED_OPERATION -> "licence tohle přehrání nedovoluje"
            PlaybackException.ERROR_CODE_DRM_CONTENT_ERROR -> "ve vysílání chybí údaje o klíči, které přehrávač čeká"
            PlaybackException.ERROR_CODE_DRM_DEVICE_REVOKED -> "Widevine tenhle projektor odmítá"
            PlaybackException.ERROR_CODE_DRM_LICENSE_EXPIRED -> "licence vypršela"
            PlaybackException.ERROR_CODE_DRM_SYSTEM_ERROR, PlaybackException.ERROR_CODE_DRM_UNSPECIFIED -> "ochrana v projektoru hlásí chybu" + (pricina?.let { " ($it)" } ?: "")
            else -> proc(e)
        }
    }

    /**
     * Media3 píše do záznamu Androidu celé výjimky a v nich bývá adresa, třeba řádek vadného seznamu vysílání.
     * Od téhle chvíle se z něj do záznamu dostane jen to, odkud chyba je a jakého je druhu. Text zprávy nikdy.
     */
    @OptIn(UnstableApi::class)
    fun bezpecnyZaznam() = Log.setLogger(object : Log.Logger {
        override fun d(tag: String, message: String, throwable: Throwable?) = Unit
        override fun i(tag: String, message: String, throwable: Throwable?) = Unit
        override fun w(tag: String, message: String, throwable: Throwable?) = zapis(tag, throwable)
        override fun e(tag: String, message: String, throwable: Throwable?) = zapis(tag, throwable)
        private fun zapis(tag: String, t: Throwable?) {
            val druh = generateSequence(t) { it.cause }.take(4).joinToString(" < ") { (it as? PlaybackException)?.errorCodeName ?: it.javaClass.simpleName }
            android.util.Log.w("FukiKino", "přehrávač vysílání: $tag $druh")
        }
    })

    /** Na obrazovku jen bezpečný popis. Zpráva výjimky může obsahovat adresu vysílání, proto se nevypisuje. */
    fun proc(e: Exception): String {
        val retez = generateSequence<Throwable>(e) { it.cause }.take(8).toList()
        retez.firstOrNull { it is NejdeException }?.let { return it.message!! }
        retez.filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()?.let { return "server vysílání odpověděl ${it.responseCode}" }
        return when {
            retez.any { it is SSLException } -> "projektor nevěří certifikátu serveru"
            retez.any { it is UnknownHostException || it is ConnectException || it is SocketTimeoutException } -> "projektor je bez internetu nebo server neodpovídá"
            e is PlaybackException -> when (e.errorCode) {
                PlaybackException.ERROR_CODE_DECODER_INIT_FAILED, PlaybackException.ERROR_CODE_DECODING_FAILED, PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
                PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED -> "projektor tenhle obraz nebo zvuk neumí dekódovat (${e.errorCodeName})"
                else -> "přehrávač hlásí ${e.errorCodeName}"
            }
            e is IOException && e.message?.startsWith("Server odpověděl") == true -> "ČT: ${e.message}"
            else -> e.javaClass.simpleName
        }
    }

    /** S jak rychlým připojením přehrávač počítá, než si ho změří sám. */
    const val ODHAD_RYCHLOSTI = 20_000_000L

    /**
     * Přehrávač si kvalitu vybírá podle rychlosti připojení. Než ji změří, vychází z opatrného odhadu a začínal by
     * nejhorším obrazem (na plátně bylo vidět asi 180 řádků), lepší by přidával až po desítkách vteřin. S tímhle odhadem
     * začne rovnou nejlepší kvalitou. Když na ni připojení nestačí, ubere sám jako dřív.
     */
    @OptIn(UnstableApi::class)
    fun meric(c: Context): androidx.media3.exoplayer.upstream.DefaultBandwidthMeter =
        androidx.media3.exoplayer.upstream.DefaultBandwidthMeter.Builder(c).setInitialBitrateEstimate(ODHAD_RYCHLOSTI).build()

    // ---- program: co stanice právě vysílá a co bude následovat ----

    /** [konec] 0 = čas není znám. [hratelny] false = ČT ten pořad na internetu nevysílá, na stanici je místo něj jen cedule. */
    class Porad(val nazev: String, val od: Long, val konec: Long, val hratelny: Boolean = true)
    class Radek(val stanice: Stanice, val ted: Porad, val pak: Porad?)

    private const val PROGRAM = "https://api.ceskatelevize.cz/graphql/?client=iVysilaniWeb&version=1.131.1&query="
    private const val DOTAZ = "{ liveBroadcastFind { current { encoder channelSettings { channelName } title startsAt endsAt isExtra isPlayable } " +
        "next { encoder title startsAt endsAt isPlayable } } }"

    /** Zkoušky dosazují vlastní program. */
    @Volatile internal var zdrojProgramu: (() -> List<Radek>)? = null

    /**
     * Co ČT právě vysílá, i s přenosy ČT sport Plus. Ptá se po síti, nevolat z hlavního vlákna.
     * Stejný dotaz používá doplněk iVysílání pro Kodi. Když se zkouškám dosadí vysílání a program ne, je program prázdný:
     * zkouška na internet nesahá.
     */
    fun program(c: Context): List<Radek> = zdrojProgramu?.invoke() ?: if (zdroj != null) emptyList() else try {
        rozborProgramu(String(Kino.sit(c).data(PROGRAM + java.net.URLEncoder.encode(DOTAZ, "UTF-8"), cekej = 10_000, nejvys = 400_000), Charsets.UTF_8))
    } catch (e: JSONException) { throw IOException("ČT poslala program jinak, než aplikace čeká") }

    private val OZNACENI = Regex("CH_[A-Za-z0-9]{1,12}")

    /** Řádky, kterým aplikace nerozumí, přeskočí. Vadná odpověď jako celek vyhodí JSONException. */
    fun rozborProgramu(odpoved: String): List<Radek> {
        val vse = JSONObject(odpoved).getJSONObject("data").getJSONArray("liveBroadcastFind")
        fun porad(o: JSONObject?): Porad? {
            val nazev = o?.optString("title").orEmpty().replace(Regex("\\s+"), " ").trim().take(90)
            if (o == null || nazev.isEmpty()) return null
            val od = cas(o.optString("startsAt"))
            val konec = cas(o.optString("endsAt"))
            // Čas, který nedává smysl, se neukazuje vůbec. Vymyšlený čas je horší než žádný.
            return Porad(nazev, if (od > 0 && konec > od) od else 0, if (od > 0 && konec > od) konec else 0, o.optBoolean("isPlayable", true))
        }
        return (0 until vse.length()).mapNotNull { i ->
            val o = vse.optJSONObject(i) ?: return@mapNotNull null
            val ted = o.optJSONObject("current") ?: return@mapNotNull null
            val id = ted.optString("encoder").takeIf { OZNACENI.matches(it) } ?: return@mapNotNull null
            val plus = ted.optBoolean("isExtra")
            val jmeno = VSECHNY.firstOrNull { it.id == id }?.jmeno ?: ted.optJSONObject("channelSettings")?.optString("channelName").orEmpty().trim().take(24).ifEmpty { if (plus) "ČT sport Plus" else return@mapNotNull null }
            Radek(Stanice(id, jmeno, plus), porad(ted) ?: return@mapNotNull null, porad(o.optJSONObject("next")))
        }.distinctBy { it.stanice.id }
    }

    /** „2026-12-18T09:27:00.000Z“ na milisekundy, 0 = nejde přečíst. */
    internal fun cas(s: String): Long = try {
        if (s.length < 19 || !s.endsWith("Z")) 0 else java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.ROOT).apply { timeZone = java.util.TimeZone.getTimeZone("UTC"); isLenient = false }.parse(s.take(19))?.time ?: 0
    } catch (e: java.text.ParseException) { 0 }

    /**
     * Program stárne. Co v [ted] už skončilo, se neukazuje. Další pořad nastoupí jen tehdy, když má známý začátek
     * i konec a [ted] do nich patří. Pořad, který ČT sama označila za právě běžící, platí i bez časů.
     */
    fun aktualni(r: Radek?, ted: Long): Radek? = when {
        r == null -> null
        r.ted.konec == 0L || ted < r.ted.konec -> r
        r.pak != null && r.pak.od > 0 && r.pak.konec > r.pak.od && ted >= r.pak.od && ted < r.pak.konec -> Radek(r.stanice, r.pak, null)
        else -> null
    }

    private fun hodina(t: Long) = java.text.SimpleDateFormat("H:mm", java.util.Locale.ROOT).format(java.util.Date(t))

    /** Dva řádky pod jméno stanice: co běží a do kdy, a co bude potom. Prázdné = neví se. */
    fun popis(r: Radek?, ted: Long): Pair<String, String> {
        val a = aktualni(r, ted) ?: return "" to ""
        val prvni = a.ted.nazev + if (a.ted.konec > 0) "  ·  do ${hodina(a.ted.konec)}" else ""
        val potom = a.pak?.let { "Pak " + (if (it.od > 0) hodina(it.od) + "  " else "") + it.nazev }.orEmpty()
        return prvni to if (a.ted.hratelny) potom else "Tenhle pořad ČT na internetu nevysílá" + if (potom.isEmpty()) "" else ". $potom"
    }

    /** Kolik z běžícího pořadu už uběhlo, 0 až 1. Null = neví se. */
    fun prubeh(r: Radek?, ted: Long): Float? = aktualni(r, ted)?.ted?.takeIf { it.konec > it.od && it.od > 0 }?.let { ((ted - it.od).toFloat() / (it.konec - it.od)).coerceIn(0f, 1f) }

    /**
     * Co jde naladit: pevné stanice a za nimi souběžné přenosy (ČT sport Plus), které právě běží. Přenosy stejného jména
     * jsou u sebe. [drz] v seznamu zůstane, i kdyby z programu zmizela. [navic] jde na konec, viz [NA_POROVNANI].
     */
    fun nabidka(program: List<Radek>, drz: Stanice?, navic: List<Stanice> = emptyList()): List<Stanice> {
        val plus = program.filter { it.stanice.plus && VSECHNY.none { s -> s.id == it.stanice.id } }.map { it.stanice }.sortedBy { it.jmeno }
        return (VSECHNY + plus).let { v -> if (drz == null || (v + navic).any { it.id == drz.id }) v else v + drz } + navic
    }

    /**
     * Stanice teď nevysílá (ČT :D v noci, ČT art přes den). Tvrdí se to jen o stanici, která přestávky opravdu mívá,
     * a jen když je program celý: jsou v něm všechny stanice, které vysílají pořád, a aspoň jedna z těch, které se
     * střídají. ČT :D a ČT art se dělí o den, takže když chybí obě, program je děravý a neví se o žádné z nich.
     * Chybějící řádek v neúplném programu není pauza ve vysílání. Jestli program není starý, hlídá ten, kdo se ptá.
     */
    fun nevysila(program: Map<String, Radek>, s: Stanice) = s.prestavky && s.id !in program &&
        VSECHNY.all { it.prestavky || it.id in program } && VSECHNY.any { it.prestavky && it.id in program }

    /**
     * Sousední stanice v seznamu, za poslední zase první. Stanice, která v seznamu není, se bere jako první.
     * [mlci] = které se mají přeskočit. Když by se přeskočily všechny, vrátí se ta, ze které se vyšlo.
     */
    fun vedle(stanice: List<Stanice>, id: String, krok: Int, mlci: (Stanice) -> Boolean = { false }): Stanice {
        val odkud = stanice.indexOfFirst { it.id == id }.coerceAtLeast(0)
        var i = odkud
        repeat(stanice.size) {
            i = (i + krok + stanice.size) % stanice.size
            if (!mlci(stanice[i])) return stanice[i]
        }
        return stanice[odkud]
    }

    fun rozbor(odpoved: String): Vysilani {
        val adresy = try { JSONObject(odpoved).optJSONObject("streamUrls") } catch (e: JSONException) { null }
            ?: throw NejdeException("ČT odpověděla jinak, než aplikace čeká")
        if (adresy.optBoolean("isBlocked")) throw NejdeException("ČT tenhle přenos na tomhle připojení nepouští")
        val a = adresy.optString("main").takeIf { it.startsWith("https://") } ?: throw NejdeException("ČT odpověděla jinak, než aplikace čeká")
        // ČT chráněný přenos značí přímo v adrese. Podle názvu pořadu se to nehádá.
        return Vysilani(a, a.substringAfter('?', "").split('&').any { it.equals("drmOnly=true", ignoreCase = true) })
    }
}
