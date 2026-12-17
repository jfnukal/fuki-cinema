package cz.fuki.kino

import android.app.Activity
import android.graphics.Color
import android.media.MediaDrm
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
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
 * Hraje vždycky jen jeden přehrávač. Při přepnutí platí jen poslední požadavek, opožděná odpověď starého se zahodí.
 */
@OptIn(UnstableApi::class)
class ZkouskaTv : Activity() {
    private val hodiny = Handler(Looper.getMainLooper())
    private lateinit var platno: SurfaceView
    internal lateinit var popis: TextView
        private set
    internal var p: ExoPlayer? = null
        private set
    internal var kolikata = 0
        private set

    private var cislo = 0
    private var stav = ""
    private var nejde = false
    private var chranene: Boolean? = null
    private var dekoder = ""
    private var zacatek = 0L
    private var prvniObraz = -1L
    private var hrajeOd = 0L
    private var snimkuOd = 0
    private var zahozenoOd = 0
    private val mereni = ArrayDeque<Pair<Long, Int>>()
    private var widevine = "zjišťuji…"
    private var padesat = false
    private var hlaska = ""
    private val vysledky = LinkedHashMap<String, String>()
    private val tik = object : Runnable { override fun run() { kresli(); hodiny.postDelayed(this, 1_000) } }
    private val nacteni = Runnable { nacti() }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // Přehrávač si vysílání stahuje sám. I on musí znát kořenové certifikáty, které Android 6 nemá.
        Kino.sit(this).iProPrehravac()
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
            addView(popis, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.START).apply { leftMargin = v.px(60); topMargin = v.px(50) })
        })
        Thread { val w = zjistiWidevine(); runOnUiThread { widevine = w } }.start()
    }

    override fun onStart() { super.onStart(); pust(kolikata, hned = true); tik.run() }

    /** I tlačítko Domů: po odchodu nesmí hrát zvuk ani se nic stahovat. */
    override fun onStop() { cislo++; hodiny.removeCallbacksAndMessages(null); zavri(); super.onStop() }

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
        zavri()
        stav = "Ptám se ČT na vysílání…"; nejde = false; chranene = null; dekoder = ""; prvniObraz = -1; hlaska = ""
        kresli()
        // Při držení šipky se neptá na každou stanici, kolem které se jen projde.
        hodiny.removeCallbacks(nacteni)
        hodiny.postDelayed(nacteni, if (hned) 0 else 300)
    }

    private fun nacti() {
        val moje = cislo
        val s = Tv.STANICE[kolikata]
        val c = applicationContext
        zacatek = SystemClock.elapsedRealtime()
        Thread {
            val v: Any = try { Tv.vysilani(c, s) } catch (e: Exception) { e }
            runOnUiThread { if (moje == cislo) { if (v is Tv.Vysilani) hraj(v, moje) else chyba(proc(v as Exception)) } }
        }.start()
    }

    private fun hraj(v: Tv.Vysilani, moje: Int) {
        chranene = v.chranene
        // Ochrana se neobchází. Jestli ji projektor umí řádnou cestou, ukáže řádek Widevine.
        if (v.chranene) return chyba("Tenhle přenos je chráněný (DRM), zkouška ho nepouští")
        stav = "Načítám vysílání…"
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

    /** Odtud se počítá plynulost: od prvního snímku a znovu po přepnutí plátna. */
    private fun odTed(exo: ExoPlayer) {
        hrajeOd = SystemClock.elapsedRealtime()
        mereni.clear()
        exo.videoDecoderCounters?.let { it.ensureUpdated(); snimkuOd = it.renderedOutputBufferCount; zahozenoOd = it.droppedBufferCount }
    }

    private fun chyba(proc: String) { zavri(); nejde = true; stav = "Nejde: $proc"; zapisVysledek(); kresli() }

    private fun zavri() { p?.release(); p = null }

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

    private fun rezimy() = @Suppress("DEPRECATION") windowManager.defaultDisplay.let { d -> d.mode to d.supportedModes.toList() }

    /** OK přepíná plátno na 50 Hz a zpět. Vysílání má 50 snímků, na 60 Hz proto při švenku kamery cuká. */
    private fun prepniPlatno() {
        val (ted, vse) = rezimy()
        val cil = vse.firstOrNull { it.physicalWidth == ted.physicalWidth && it.physicalHeight == ted.physicalHeight && abs(it.refreshRate - 50f) < 0.6f }
        if (cil == null) { hlaska = "Plátno v tomhle rozlišení 50 Hz nenabízí"; return kresli() }
        padesat = !padesat
        window.attributes = window.attributes.apply { preferredDisplayModeId = if (padesat) cil.modeId else 0 }
        hlaska = if (padesat) "Požádáno o 50 Hz" else "Vráceno na výchozí"
        p?.let(::odTed)
        kresli()
    }

    private fun zjistiWidevine(): String = try {
        if (!MediaDrm.isCryptoSchemeSupported(C.WIDEVINE_UUID)) "nemá"
        else MediaDrm(C.WIDEVINE_UUID).run { try { "úroveň " + getPropertyString("securityLevel") } finally { @Suppress("DEPRECATION") release() } }
    } catch (e: Exception) { "nezjištěno (${e.javaClass.simpleName})" }

    // ---- výpis ----

    private class Zmereno(val snimku: Int, val zahozeno: Int, val zaVterinu: Float?)

    private fun zmer(): Zmereno? {
        val k = p?.videoDecoderCounters ?: return null
        k.ensureUpdated()
        val ted = SystemClock.elapsedRealtime()
        if (mereni.lastOrNull()?.first != ted) mereni.addLast(ted to k.renderedOutputBufferCount)
        while (mereni.size > 6) mereni.removeFirst()
        val (od, prvni) = mereni.first()
        return Zmereno(k.renderedOutputBufferCount - snimkuOd, k.droppedBufferCount - zahozenoOd, if (ted - od >= 2_000) (k.renderedOutputBufferCount - prvni) * 1000f / (ted - od) else null)
    }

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

    /** Krátký řádek ke stanici, který zůstane na obrazovce i po přepnutí. Jedna fotka pak stačí na obě. */
    private fun zapisVysledek() {
        val s = Tv.STANICE[kolikata].jmeno
        if (nejde) { vysledky[s] = stav.removePrefix("Nejde: ").let { "nejde, $it" }; return }
        val exo = p ?: return
        val m = zmer() ?: return
        if (prvniObraz < 0 || SystemClock.elapsedRealtime() - hrajeOd < 10_000) return
        val f = exo.videoFormat ?: return
        vysledky[s] = "hraje ${f.width}×${f.height}" + (m.zaVterinu?.let { ", ${hezky(it)} sn./s" } ?: "") + ", zvuk ${if (exo.audioFormat != null) "ano" else "NE"}" +
            ", zahozeno ${m.zahozeno} z ${m.snimku + m.zahozeno}" + if (padesat) ", při 50 Hz" else ""
    }

    private fun kresli() {
        zapisVysledek()
        val s = Tv.STANICE[kolikata]
        val exo = p
        val m = zmer()
        val (ted, vse) = rezimy()
        val jine = vse.filter { it.modeId != ted.modeId }.map { "${it.physicalWidth}×${it.physicalHeight} při ${hezky(it.refreshRate)} Hz" }.distinct()
        val radky = ArrayList<String>()
        radky += "Zkouška TV:  ${s.jmeno}  (${kolikata + 1} ze ${Tv.STANICE.size})"
        radky += "Stav:  $stav" + if (exo != null && prvniObraz >= 0) ", ${(SystemClock.elapsedRealtime() - hrajeOd) / 1000} s" else ""
        if (exo != null) {
            radky += "Obraz:  ${obraz(exo.videoFormat, m)}"
            if (dekoder.isNotEmpty()) radky += "Dekodér:  $dekoder"
            radky += "Zvuk:  ${zvuk(exo.audioFormat)}"
            if (m != null && prvniObraz >= 0) radky += "Plynulost:  zahozeno ${m.zahozeno} z ${m.snimku + m.zahozeno} snímků, první obraz za ${hezky(prvniObraz / 1000f)} s"
        }
        chranene?.let { radky += "Přenos:  ${if (it) "chráněný (DRM)" else "nechráněný"}" }
        radky += "Projektor:  Widevine $widevine"
        radky += "Plátno:  ${ted.physicalWidth}×${ted.physicalHeight} při ${hezky(ted.refreshRate)} Hz" + if (jine.isEmpty()) ", jiný režim nenabízí" else ", umí i ${jine.joinToString(", ")}"
        if (hlaska.isNotEmpty()) radky += hlaska
        if (vysledky.isNotEmpty()) { radky += ""; vysledky.forEach { (k, v) -> radky += "$k:  $v" } }
        radky += ""
        radky += "Šipky: druhá stanice     OK: zkusit 50 Hz     Zpět: konec"
        popis.text = radky.joinToString("\n")
    }
}
