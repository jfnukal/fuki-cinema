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
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Zkouška, jestli projektor přehraje živé vysílání ČT. Nic nenastavuje a nic neukládá, jen pustí stanici a napíše,
 * co naměřila: obraz, zvuk, plynulost, ochranu přenosu a co umí plátno. Podle výsledku se teprve postaví obrazovka TV.
 *
 * Každá stanice se zkouší dvakrát: obyčejně a chráněně (Widevine). Stejnou chráněnou cestou hraje i lístek Televize,
 * jen bez hlaviček webu. Zkouška ukáže, jestli projektor dostane licenci, na jakou kvalitu stačí a jestli je k tomu potřeba tvářit se
 * jako web ČT.
 *
 * Pátý pokus je Prima sport z vysílání pro chytré televize, viz [Tv.PRIMA_SPORT].
 *
 * Hraje vždycky jen jeden přehrávač a běží nejvýš jeden dotaz na ČT. Při přepnutí platí jen poslední volba.
 */
@OptIn(UnstableApi::class)
class ZkouskaTv : Activity() {
    internal class Rezim(val id: Int, val sirka: Int, val vyska: Int, val hz: Float)
    internal class Pokus(val stanice: Tv.Stanice, val chranene: Boolean) { val jmeno = stanice.jmeno + if (chranene) " chráněně" else "" }

    companion object {
        /** Zkoušky dosazují vlastní plátno a kratší měření. */
        internal var rezimyPro: (() -> Pair<Rezim, List<Rezim>>)? = null
        /** Jak dlouho musí obraz souvisle běžet, aby se počítal za úspěch. */
        internal var staciMs = 10_000L
        internal val POKUSY = Tv.STANICE.map { Pokus(it, false) } + Tv.STANICE.map { Pokus(it, true) } + Pokus(Tv.PRIMA_SPORT, false)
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
    /** Chráněný pokus: jak se to právě zkouší, kolikrát přišla licence a z čeho se hraje. */
    private var zpusob = Tv.Zpusob()
    private var licenci = 0
    private var zkouseno = ""
    /** Kolik zvukových úseků už dekodér předal výstupu a jestli jich přibývá. */
    private var zvukVideno = -1
    private var zvukKdy = 0L
    private var zvukBezi = false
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
        kolikata = (i + POKUSY.size) % POKUSY.size
        cislo++
        // Novou volbu spouští jen její vlastní časovač. Čekání z předchozí volby už neplatí, jinak by se zeptala dvakrát.
        ceka = false
        zavri()
        // Nový pokus začíná s čistým řádkem, starý výsledek téže stanice by mátl.
        vysledky.remove(POKUSY[kolikata].jmeno)
        // Prima sport má adresu pevnou, na ČT se kvůli ní nikdo neptá.
        stav = if (POKUSY[kolikata].stanice.id == Tv.PRIMA_SPORT.id) "Načítám Prima sport…" else "Ptám se ČT na vysílání…"; nejde = false; chranene = null; dekoder = ""; prvniObraz = -1; dobre = null; zacatek = SystemClock.elapsedRealtime()
        zpusob = Tv.Zpusob(); licenci = 0; zkouseno = ""
        zvukVideno = -1; zvukBezi = false
        kresli()
        // Při držení šipky se neptá na každou stanici, kolem které se jen projde.
        hodiny.removeCallbacks(nacteni)
        hodiny.postDelayed(nacteni, if (hned) 0 else 300)
    }

    private fun nacti() {
        // Starý dotaz se zruší a na poslední volbu se zeptá, až opravdu skončí. Dva vedle sebe neběží nikdy.
        dotaz?.let { ceka = true; it.zrus(); return }
        val moje = cislo
        val pokus = POKUSY[kolikata]
        val c = applicationContext
        val d = Tv.Dotaz()
        dotaz = d
        zacatek = SystemClock.elapsedRealtime()
        d.spust {
            val v: Any = try { if (pokus.chranene) Tv.chranene(c, pokus.stanice, d) else Tv.vysilani(c, pokus.stanice, d) } catch (e: Exception) { e }
            runOnUiThread {
                if (dotaz === d) dotaz = null
                if (ceka) { ceka = false; hodiny.removeCallbacks(nacteni); if (videt) nacti() }
                else if (moje == cislo) { if (v is Tv.Vysilani) hraj(v, moje) else chyba(Tv.proc(v as Exception)) }
            }
        }
    }

    private fun hraj(v: Tv.Vysilani, moje: Int) {
        val sLicenci = POKUSY[kolikata].chranene
        chranene = v.chranene
        // Ochrana se neobchází. Chráněný přenos se pouští jen řádnou cestou, s licencí, v chráněném pokusu.
        if (v.chranene && !sLicenci) return chyba("ČT tenhle přenos pouští jen chráněně, zkus ho o dvě zkoušky dál")
        val jak = zpusob
        licenci = 0
        // Každý pokus má nový přehrávač a ten počítá zvuk od nuly.
        zvukVideno = -1; zvukBezi = false
        stav = "Načítám vysílání…"
        // Hrát smí jen jeden. Kdyby tu nějaký zbyl, napřed se uvolní.
        zavri()
        vzniklo++
        val exo = ExoPlayer.Builder(this, DefaultRenderersFactory(this).setEnableDecoderFallback(true))
            // Výchozí zásoba je na 2 GB paměti projektoru zbytečně velká.
            .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(10_000, 30_000, 1_500, 3_000).setTargetBufferBytes(48 * 1024 * 1024).setPrioritizeTimeOverSizeThresholds(false).build())
            // Začíná se nejlepší kvalitou, ať je hned vidět, na co projektor a licence stačí.
            .setBandwidthMeter(Tv.meric(this))
            .build()
        if (jak.strop > 0) exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon().setMaxVideoSize(Int.MAX_VALUE, jak.strop).build()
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
            override fun onPlayerError(e: PlaybackException) {
                if (moje != cislo) return
                if (!sLicenci) return chyba(Tv.proc(e))
                // Chráněný pokus má víc cest. Která nevyšla a proč, zůstane napsané.
                val proc = Tv.procChranene(e)
                val dal = Tv.dalsiZpusob(jak, e.errorCode, licenci, v.zalozni != null) ?: return chyba(proc)
                zkouseno += (if (zkouseno.isEmpty()) "" else "; ") + "${oZpusobu(jak)}: $proc"
                zpusob = dal
                prvniObraz = -1; dobre = null; dekoder = ""; zacatek = SystemClock.elapsedRealtime()
                hraj(v, moje)
            }
        })
        exo.addAnalyticsListener(object : AnalyticsListener {
            override fun onVideoDecoderInitialized(t: AnalyticsListener.EventTime, jmeno: String, kdy: Long, trvalo: Long) { if (moje == cislo) dekoder = jmeno }
            override fun onDrmKeysLoaded(t: AnalyticsListener.EventTime) { if (moje == cislo && p === exo) { licenci++; kresli() } }
        })
        exo.setMediaItem(MediaItem.Builder().setUri(if (jak.zalozni) v.zalozni ?: v.adresa else v.adresa).apply {
            if (v.hls) setMimeType(MimeTypes.APPLICATION_M3U8)
            if (v.dash) setMimeType(MimeTypes.APPLICATION_MPD)
            // Klíče se během vysílání střídají, každý si přehrávač vyžádá zvlášť.
            if (sLicenci) setDrmConfiguration(MediaItem.DrmConfiguration.Builder(C.WIDEVINE_UUID).setLicenseUri(Tv.LICENCE)
                .setLicenseRequestHeaders(if (jak.hlavicky) Tv.JAKO_WEB else emptyMap()).setMultiSession(true).build())
        }.build())
        exo.setVideoSurfaceView(platno)
        exo.playWhenReady = true
        exo.prepare()
        p = exo
        kresli()
    }

    private fun chyba(proc: String) { zavri(); nejde = true; stav = "Nejde: $proc"; kresli() }

    /**
     * Vybraná zvuková stopa ještě není zvuk. Tady se hlídá, jestli dekodér opravdu předává zvuk výstupu.
     * Jestli je slyšet z reproduktorů, to už musí potvrdit člověk.
     */
    private fun sledujZvuk(exo: ExoPlayer) {
        val k = exo.audioDecoderCounters ?: return
        k.ensureUpdated()
        val ted = SystemClock.elapsedRealtime()
        if (k.renderedOutputBufferCount > zvukVideno) { if (zvukVideno >= 0) zvukBezi = true; zvukVideno = k.renderedOutputBufferCount; zvukKdy = ted }
        else if (ted - zvukKdy > 3_000) zvukBezi = false
    }

    private fun oZvuku(exo: ExoPlayer) = when { exo.audioFormat == null -> "zvuková stopa NE"; zvukBezi -> "zvuková stopa ano, dekodér zvuku běží"; else -> "zvuková stopa ano, dekodér zvuku stojí" }

    private fun oZpusobu(z: Tv.Zpusob) = listOfNotNull(if (z.hlavicky) "jako web ČT" else "bez hlaviček webu", if (z.strop > 0) "nejvýš ${z.strop} řádků" else "plná kvalita",
        if (z.zalozni) "druhá adresa" else null).joinToString(", ")

    private fun oLicenci() = (if (licenci == 0) "zatím žádná" else "přišla ${licenci}×") + ", zkouší se ${oZpusobu(zpusob)}"

    private fun zavri() { p?.let { it.release(); uvolneno++ }; p = null }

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
        val s = POKUSY[kolikata].jmeno
        if (nejde) { vysledky[s] = "nejde, " + stav.removePrefix("Nejde: ") + (if (zkouseno.isEmpty()) "" else " (předtím $zkouseno)"); return }
        val exo = p ?: return
        sledujZvuk(exo)
        val ted = SystemClock.elapsedRealtime()
        if (prvniObraz < 0) { if (ted - zacatek >= 15_000) vysledky[s] = "ani po ${(ted - zacatek) / 1000} s žádný obraz"; return }
        val m = zmer() ?: return
        val f = exo.videoFormat ?: return
        val rychlost = m.zaVterinu
        if (exo.isPlaying && m.stojiMs < 2_000 && rychlost != null && rychlost > 1f && hraloMs >= staciMs)
            dobre = "${f.width}×${f.height}, ${hezky(rychlost)} sn./s, ${oZvuku(exo)}, zahozeno ${m.zahozeno} z ${m.snimku + m.zahozeno}, plátno ${hezky(merenyRezim!!.hz)} Hz" +
                if (POKUSY[kolikata].chranene) ", licence ${licenci}× (${oZpusobu(zpusob)})" + (if (zkouseno.isEmpty()) "" else "; předtím nevyšlo $zkouseno") else ""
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
        val s = POKUSY[kolikata]
        val exo = p
        val m = zmer()
        val jine = vse.filter { it.id != ted.id }.map { "${it.sirka}×${it.vyska} při ${hezky(it.hz)} Hz" }.distinct()
        val radky = ArrayList<String>()
        radky += "Zkouška TV:  ${s.jmeno}  (${kolikata + 1} ze ${POKUSY.size})"
        radky += "Stav:  $stav" + when {
            m == null -> ""
            m.stojiMs >= 3_000 -> ", obraz stojí ${m.stojiMs / 1000} s"
            else -> ", měřím ${(SystemClock.elapsedRealtime() - meriOd) / 1000} s"
        }
        if (exo != null) {
            radky += "Obraz:  ${obraz(exo.videoFormat, m)}"
            if (dekoder.isNotEmpty()) radky += "Dekodér:  $dekoder"
            radky += "Zvuk:  ${zvuk(exo.audioFormat)}" + if (exo.audioFormat == null) "" else if (zvukBezi) ", dekodér běží" else ", dekodér zatím stojí"
            if (m != null) radky += "Plynulost:  zahozeno ${m.zahozeno} z ${m.snimku + m.zahozeno} snímků, první obraz za ${hezky(prvniObraz / 1000f)} s"
        }
        chranene?.let { radky += "Přenos:  ${if (it) "chráněný (Widevine)" else "nechráněný"}" }
        if (s.chranene && chranene != null) radky += "Licence:  ${oLicenci()}"
        if (zkouseno.isNotEmpty()) radky += "Nevyšlo:  $zkouseno"
        radky += "Projektor:  Widevine $widevine"
        radky += "Plátno:  ${ted.sirka}×${ted.vyska} při ${hezky(ted.hz)} Hz" + if (jine.isEmpty()) ", jiný režim nenabízí" else ", umí i ${jine.joinToString(", ")}"
        oPlatne(ted)?.let { radky += it }
        if (vysledky.isNotEmpty()) { radky += ""; vysledky.forEach { (k, v) -> radky += "$k:  $v" } }
        radky += ""
        radky += "Šipky: další zkouška     OK: požádat o 50 Hz     Zpět: konec     Jestli je zvuk slyšet, poznáš jen ty"
        popis.text = radky.joinToString("\n")
    }
}
