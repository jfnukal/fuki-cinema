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
    class Stanice(val id: String, val jmeno: String)

    val STANICE = listOf(Stanice("CH_4", "ČT sport"), Stanice("CH_2", "ČT2"))

    /** Lístek na plochu. Otevírá [TvObrazovka]. Jméno Televize má svůj hotový obrázek, jiné jméno by dostalo lístek bez něj. */
    val LISTEK = Listek("tv", "", "Televize", "televize")

    /** Pořadí stanice podle označení. Neznámé nebo žádné = první stanice. */
    fun kolikata(id: String) = STANICE.indexOfFirst { it.id == id }.coerceAtLeast(0)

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

    /** [chranene] = ČT přenos označila jako chráněný (DRM). [hls] false = obyčejný soubor, jen ve zkouškách. */
    class Vysilani(val adresa: String, val chranene: Boolean, val hls: Boolean = true)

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
    fun vysilani(c: Context, s: Stanice, d: Dotaz? = null): Vysilani = zdroj?.let { it(s) } ?: try {
        rozbor(Kino.sit(c).data(KDE + s.id + JAK, cekej = 10_000, nejvys = 200_000, drz = { d?.drz(it) }).toString(Charsets.UTF_8))
    } catch (e: NenalezenoException) { throw NejdeException("ČT stanici ${s.jmeno} pod tímhle označením nezná") }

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

    fun rozbor(odpoved: String): Vysilani {
        val adresy = try { JSONObject(odpoved).optJSONObject("streamUrls") } catch (e: JSONException) { null }
            ?: throw NejdeException("ČT odpověděla jinak, než aplikace čeká")
        if (adresy.optBoolean("isBlocked")) throw NejdeException("ČT tenhle přenos na tomhle připojení nepouští")
        val a = adresy.optString("main").takeIf { it.startsWith("https://") } ?: throw NejdeException("ČT odpověděla jinak, než aplikace čeká")
        // ČT chráněný přenos značí přímo v adrese. Podle názvu pořadu se to nehádá.
        return Vysilani(a, a.substringAfter('?', "").split('&').any { it.equals("drmOnly=true", ignoreCase = true) })
    }
}
