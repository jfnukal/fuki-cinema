package cz.fuki.kino

import android.app.Activity
import android.graphics.Color
import android.media.MediaDrm
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import android.view.Gravity
import android.view.KeyEvent
import android.view.SurfaceView
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Locale
import javax.net.ssl.SSLException
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Zkouška, jestli projektor přehraje živé vysílání ČT. Nic nenastavuje a nic neukládá, jen pustí stanici a napíše,
 * co naměřila: obraz, zvuk, plynulost, ochranu přenosu a co umí plátno. Podle výsledku se teprve postaví obrazovka TV.
 *
 * Hraje vždycky jen jeden přehrávač a běží nejvýš jeden dotaz na ČT. Při přepnutí platí jen poslední volba.
 */
@OptIn(UnstableApi::class)
class ZkouskaTv : Activity() {
    internal class Rezim(val id: Int, val sirka: Int, val vyska: Int, val hz: Float)

    companion object {
        /** Zkoušky dosazují vlastní plátno a kratší měření. */
        internal var rezimyPro: (() -> Pair<Rezim, List<Rezim>>)? = null
        /** Jak dlouho musí obraz souvisle běžet, aby se počítal za úspěch. */
        internal var staciMs = 10_000L
    }

    private val hodiny = Handler(Looper.getMainLooper())
    private lateinit var platno: SurfaceView
    internal lateinit var popis: TextView
        private set
    internal var p: ExoPlayer? = null
        private set
    internal var kolikata = 0
        private set
    /** Pro zkoušky: kolik přehrávačů vzniklo a kolik se jich zase uvolnilo. */
    internal var vzniklo = 0
        private set
    internal var uvolneno = 0
        private set

    private var videt = false
    private var cislo = 0
    private var dotaz: Tv.Dotaz? = null
    private var ceka = false
    private var stav = ""
    private var nejde = false
    private var chranene: Boolean? = null
    private var dekoder = ""
    private var zacatek = 0L
    private var prvniObraz = -1L

    // Měření plynulosti. Začíná prvním snímkem a znovu při každé změně režimu plátna.
    private var meriOd = 0L
    private var snimkuOd = 0
    private var zahozenoOd = 0
    private var videno = 0
    private var videnoKdy = 0L
    private var hraloMs = 0L
    private var dobre: String? = null
    private val okno = ArrayDeque<Pair<Long, Int>>()
    private var merenyRezim: Rezim? = null

    private var widevine = "zjišťuji…"
    private var zadano50 = false
    private var zadanoKdy = 0L
    private var vraceno = false
    private var hlaska = ""
    private val vysledky = LinkedHashMap<String, String>()
    private val tik = object : Runnable { override fun run() { kresli(); hodiny.postDelayed(this, 1_000) } }
    private val nacteni = Runnable { nacti() }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // Přehrávač si vysílání stahuje sám. I on musí znát kořenové certifikáty, které Android 6 nemá.
        Kino.sit(this).iProPrehravac()
        Tv.bezpecnyZaznam()
        val v = Vzhled(this)
        platno = SurfaceView(this)
        popis = v.text(30, Vzhled.BILA).apply {
            setLineSpacing(0f, 1.28f)
            setPadding(v.px(36), v.px(28), v.px(36), v.px(28))
            background = v.sklo(24)
        }
        setContentView(FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(platno, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(popis, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.START).apply { leftMargin = v.px(60); topMargin = v.px(50); rightMargin = v.px(60) })
        })
        Thread { val w = zjistiWidevine(); runOnUiThread { widevine = w } }.start()
    }

    override fun onStart() { super.onStart(); videt = true; pust(kolikata, hned = true); tik.run() }

    /** I tlačítko Domů: po odchodu nesmí hrát zvuk, nic se stahovat ani zůstat viset dotaz na ČT. */
    override fun onStop() {
        videt = false; cislo++; ceka = false
        dotaz?.zrus()
        hodiny.removeCallbacksAndMessages(null)
        zavri()
        super.onStop()
    }

    override fun onKeyDown(k: Int, e: KeyEvent): Boolean = when (k) {
        KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_DOWN -> { pust(kolikata + 1); true }
        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_UP -> { pust(kolikata - 1); true }
        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> { prepniPlatno(); true }
        else -> super.onKeyDown(k, e)
    }

    private fun pust(i: Int, hned: Boolean = false) {
        zapisVysledek()
        kolikata = (i + Tv.STANICE.size) % Tv.STANICE.size
        cislo++
        // Novou volbu spouští jen její vlastní časovač. Čekání z předchozí volby už neplatí, jinak by se zeptala dvakrát.
        ceka = false
        zavri()
        // Nový pokus začíná s čistým řádkem, starý výsledek téže stanice by mátl.
        vysledky.remove(Tv.STANICE[kolikata].jmeno)
        stav = "Ptám se ČT na vysílání…"; nejde = false; chranene = null; dekoder = ""; prvniObraz = -1; dobre = null; zacatek = SystemClock.elapsedRealtime()
        kresli()
        // Při držení šipky se neptá na každou stanici, kolem které se jen projde.
        hodiny.removeCallbacks(nacteni)
        hodiny.postDelayed(nacteni, if (hned) 0 else 300)
    }

    private fun nacti() {
        // Starý dotaz se zruší a na poslední volbu se zeptá, až opravdu skončí. Dva vedle sebe neběží nikdy.
        dotaz?.let { ceka = true; it.zrus(); return }
        val moje = cislo
        val s = Tv.STANICE[kolikata]
        val c = applicationContext
        val d = Tv.Dotaz()
        dotaz = d
        zacatek = SystemClock.elapsedRealtime()
        d.spust {
            val v: Any = try { Tv.vysilani(c, s, d) } catch (e: Exception) { e }
            runOnUiThread {
                if (dotaz === d) dotaz = null
                if (ceka) { ceka = false; hodiny.removeCallbacks(nacteni); if (videt) nacti() }
                else if (moje == cislo) { if (v is Tv.Vysilani) hraj(v, moje) else chyba(proc(v as Exception)) }
            }
        }
    }

    private fun hraj(v: Tv.Vysilani, moje: Int) {
        chranene = v.chranene
        // Ochrana se neobchází. Jestli ji projektor umí řádnou cestou, ukáže řádek Widevine.
        if (v.chranene) return chyba("Tenhle přenos je chráněný (DRM), zkouška ho nepouští")
        stav = "Načítám vysílání…"
        // Hrát smí jen jeden. Kdyby tu nějaký zbyl, napřed se uvolní.
        zavri()
        vzniklo++
        val exo = ExoPlayer.Builder(this, DefaultRenderersFactory(this).setEnableDecoderFallback(true))
            // Výchozí zásoba je na 2 GB paměti projektoru zbytečně velká.
            .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(10_000, 30_000, 1_500, 3_000).setTargetBufferBytes(48 * 1024 * 1024).setPrioritizeTimeOverSizeThresholds(false).build())
            .build()
        exo.addListener(object : Player.Listener {
            override fun onRenderedFirstFrame() {
                if (moje != cislo || prvniObraz >= 0) return
                prvniObraz = SystemClock.elapsedRealtime() - zacatek
                odTed(exo)
            }
            override fun onPlaybackStateChanged(s: Int) {
                if (moje != cislo || nejde) return
                stav = when (s) { Player.STATE_READY -> "Hraje"; Player.STATE_BUFFERING -> if (prvniObraz < 0) "Načítám vysílání…" else "Dočítá se"; Player.STATE_ENDED -> "Přenos skončil"; else -> stav }
                kresli()
            }
            override fun onPlayerError(e: PlaybackException) { if (moje == cislo) chyba(proc(e)) }
        })
        exo.addAnalyticsListener(object : AnalyticsListener {
            override fun onVideoDecoderInitialized(t: AnalyticsListener.EventTime, jmeno: String, kdy: Long, trvalo: Long) { if (moje == cislo) dekoder = jmeno }
        })
        exo.setMediaItem(MediaItem.Builder().setUri(v.adresa).apply { if (v.hls) setMimeType(MimeTypes.APPLICATION_M3U8) }.build())
        exo.setVideoSurfaceView(platno)
        exo.playWhenReady = true
        exo.prepare()
        p = exo
        kresli()
    }

    private fun chyba(proc: String) { zavri(); nejde = true; stav = "Nejde: $proc"; kresli() }

    private fun zavri() { p?.let { it.release(); uvolneno++ }; p = null }

    /** Na obrazovku jen bezpečný popis. Zpráva výjimky může obsahovat adresu vysílání, proto se nevypisuje. */
    private fun proc(e: Exception): String {
        val retez = generateSequence<Throwable>(e) { it.cause }.take(8).toList()
        retez.firstOrNull { it is Tv.NejdeException }?.let { return it.message!! }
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

    // ---- plátno ----

    private fun rezimy(): Pair<Rezim, List<Rezim>> = rezimyPro?.invoke() ?: @Suppress("DEPRECATION") windowManager.defaultDisplay.let { d ->
        fun r(m: Display.Mode) = Rezim(m.modeId, m.physicalWidth, m.physicalHeight, m.refreshRate)
        r(d.mode) to d.supportedModes.map(::r)
    }

    private fun je50(r: Rezim) = abs(r.hz - 50f) < 0.6f

    /**
     * OK požádá plátno o 50 Hz, další OK žádost vezme zpět. Vysílání má 50 snímků, na 60 Hz proto při švenku kamery cuká.
     * Android smí žádost přejít mlčky. Co plátno opravdu dělá, se proto čte z něj, ne z toho, oč se žádalo.
     */
    private fun prepniPlatno() {
        val (ted, vse) = rezimy()
        val cil = vse.firstOrNull { it.sirka == ted.sirka && it.vyska == ted.vyska && je50(it) }
        if (cil == null) { hlaska = "Plátno v tomhle rozlišení 50 Hz nenabízí"; return kresli() }
        zadano50 = !zadano50; vraceno = !zadano50; zadanoKdy = SystemClock.elapsedRealtime(); hlaska = ""
        if (rezimyPro == null) window.attributes = window.attributes.apply { preferredDisplayModeId = if (zadano50) cil.id else 0 }
        kresli()
    }

    private fun oPlatne(ted: Rezim): String? = when {
        hlaska.isNotEmpty() -> hlaska
        zadano50 && je50(ted) -> "Plátno běží na 50 Hz"
        zadano50 && SystemClock.elapsedRealtime() - zadanoKdy < 4_000 -> "Žádám o 50 Hz…"
        zadano50 -> "Projektor žádost o 50 Hz nevyslyšel, plátno dál běží na ${hezky(ted.hz)} Hz"
        vraceno -> "Žádost o 50 Hz vzata zpět"
        else -> null
    }

    private fun zjistiWidevine(): String = try {
        if (!MediaDrm.isCryptoSchemeSupported(C.WIDEVINE_UUID)) "nemá"
        else MediaDrm(C.WIDEVINE_UUID).run { try { "úroveň " + getPropertyString("securityLevel") } finally { @Suppress("DEPRECATION") release() } }
    } catch (e: Exception) { "nezjištěno (${e.javaClass.simpleName})" }

    // ---- měření ----

    private class Zmereno(val snimku: Int, val zahozeno: Int, val zaVterinu: Float?, val stojiMs: Long)

    /** Odtud se počítá plynulost. Co se naměřilo předtím, už neplatí. */
    private fun odTed(exo: ExoPlayer) {
        meriOd = SystemClock.elapsedRealtime()
        okno.clear(); hraloMs = 0; dobre = null
        exo.videoDecoderCounters?.let { it.ensureUpdated(); snimkuOd = it.renderedOutputBufferCount; zahozenoOd = it.droppedBufferCount }
        videno = snimkuOd; videnoKdy = meriOd
    }

    /**
     * Jiný režim plátna, jiné měření: snímky naměřené při 60 Hz o 50 Hz nic neříkají. Volá se před každým zápisem výsledku,
     * takže se staré měření k nové frekvenci nepřipíše ani při přepnutí stanice hned po změně režimu.
     */
    private fun hlidejRezim(): Rezim {
        val ted = rezimy().first
        if (merenyRezim?.id != ted.id) { if (merenyRezim != null && prvniObraz >= 0) p?.let(::odTed); merenyRezim = ted }
        return ted
    }

    /** Hraní se pozná podle přibývajících snímků, ne podle toho, co o sobě říká přehrávač. */
    private fun zmer(): Zmereno? {
        val k = p?.videoDecoderCounters ?: return null
        if (prvniObraz < 0) return null
        k.ensureUpdated()
        val ted = SystemClock.elapsedRealtime()
        val snimku = k.renderedOutputBufferCount
        if (snimku > videno) {
            if (ted - videnoKdy < 2_500) hraloMs += ted - videnoKdy else hraloMs = 0
            videno = snimku; videnoKdy = ted
        }
        if (okno.lastOrNull()?.first != ted) okno.addLast(ted to snimku)
        while (okno.size > 6) okno.removeFirst()
        val (od, prvni) = okno.first()
        return Zmereno(snimku - snimkuOd, k.droppedBufferCount - zahozenoOd, if (ted - od >= 2_000) (snimku - prvni) * 1000f / (ted - od) else null, ted - videnoKdy)
    }

    /**
     * Krátký řádek ke stanici, který zůstane na obrazovce i po přepnutí. Jedna fotka pak stačí na obě.
     * Úspěch je až souvislé hraní s přibývajícími snímky. Když se obraz zastaví, řádek to řekne.
     */
    private fun zapisVysledek() {
        hlidejRezim()
        val s = Tv.STANICE[kolikata].jmeno
        if (nejde) { vysledky[s] = "nejde, " + stav.removePrefix("Nejde: "); return }
        val exo = p ?: return
        val ted = SystemClock.elapsedRealtime()
        if (prvniObraz < 0) { if (ted - zacatek >= 15_000) vysledky[s] = "ani po ${(ted - zacatek) / 1000} s žádný obraz"; return }
        val m = zmer() ?: return
        val f = exo.videoFormat ?: return
        val rychlost = m.zaVterinu
        if (exo.isPlaying && m.stojiMs < 2_000 && rychlost != null && rychlost > 1f && hraloMs >= staciMs)
            dobre = "${f.width}×${f.height}, ${hezky(rychlost)} sn./s, zvuk ${if (exo.audioFormat != null) "ano" else "NE"}, zahozeno ${m.zahozeno} z ${m.snimku + m.zahozeno}, plátno ${hezky(merenyRezim!!.hz)} Hz"
        if (m.stojiMs >= 5_000) vysledky[s] = "obraz stojí ${m.stojiMs / 1000} s" + (dobre?.let { ", předtím hrál $it" } ?: ", souvisle nehrál ani ${staciMs / 1000} s")
        else dobre?.let { vysledky[s] = "hraje $it" }
    }

    // ---- výpis ----

    private fun obraz(f: Format?, m: Zmereno?): String {
        if (f == null) return "zatím žádný"
        val udane = f.frameRate.takeIf { it > 0 }?.let { ", zdroj udává ${hezky(it)}" } ?: ""
        val namereno = m?.zaVterinu?.let { ", ${hezky(it)} snímků za vteřinu$udane" } ?: ""
        return "${f.width}×${f.height}$namereno, ${druh(f)}"
    }

    private fun zvuk(f: Format?) = if (f == null) "zatím žádný" else listOfNotNull(druh(f), f.channelCount.takeIf { it > 0 }?.let { if (it == 1) "1 kanál" else if (it < 5) "$it kanály" else "$it kanálů" },
        f.language?.takeIf { it != "und" }?.let { if (it.startsWith("cs") || it == "cze") "česky" else it }).joinToString(", ")

    private fun druh(f: Format) = when (f.sampleMimeType) {
        MimeTypes.VIDEO_H264 -> "H.264"; MimeTypes.VIDEO_H265 -> "HEVC"; MimeTypes.AUDIO_AAC -> "AAC"; MimeTypes.AUDIO_AC3 -> "AC3"; MimeTypes.AUDIO_E_AC3 -> "E-AC3"
        else -> f.sampleMimeType?.substringAfter('/') ?: "neznámý druh"
    }

    private fun hezky(x: Float) = if (abs(x - x.roundToInt()) < 0.15f) x.roundToInt().toString() else String.format(Locale.US, "%.1f", x).replace('.', ',')

    private fun kresli() {
        zapisVysledek()
        val (ted, vse) = rezimy()
        val s = Tv.STANICE[kolikata]
        val exo = p
        val m = zmer()
        val jine = vse.filter { it.id != ted.id }.map { "${it.sirka}×${it.vyska} při ${hezky(it.hz)} Hz" }.distinct()
        val radky = ArrayList<String>()
        radky += "Zkouška TV:  ${s.jmeno}  (${kolikata + 1} ze ${Tv.STANICE.size})"
        radky += "Stav:  $stav" + when {
            m == null -> ""
            m.stojiMs >= 3_000 -> ", obraz stojí ${m.stojiMs / 1000} s"
            else -> ", měřím ${(SystemClock.elapsedRealtime() - meriOd) / 1000} s"
        }
        if (exo != null) {
            radky += "Obraz:  ${obraz(exo.videoFormat, m)}"
            if (dekoder.isNotEmpty()) radky += "Dekodér:  $dekoder"
            radky += "Zvuk:  ${zvuk(exo.audioFormat)}"
            if (m != null) radky += "Plynulost:  zahozeno ${m.zahozeno} z ${m.snimku + m.zahozeno} snímků, první obraz za ${hezky(prvniObraz / 1000f)} s"
        }
        chranene?.let { radky += "Přenos:  ${if (it) "chráněný (DRM)" else "nechráněný"}" }
        radky += "Projektor:  Widevine $widevine"
        radky += "Plátno:  ${ted.sirka}×${ted.vyska} při ${hezky(ted.hz)} Hz" + if (jine.isEmpty()) ", jiný režim nenabízí" else ", umí i ${jine.joinToString(", ")}"
        oPlatne(ted)?.let { radky += it }
        if (vysledky.isNotEmpty()) { radky += ""; vysledky.forEach { (k, v) -> radky += "$k:  $v" } }
        radky += ""
        radky += "Šipky: druhá stanice     OK: požádat o 50 Hz     Zpět: konec"
        popis.text = radky.joinToString("\n")
    }
}
