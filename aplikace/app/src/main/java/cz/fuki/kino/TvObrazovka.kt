package cz.fuki.kino

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Lístek TV. Rovnou pustí stanici, která hrála naposledy, přes celé plátno. Žádná obrazovka výběru mezi tím není.
 *
 * - Šipky nahoru a dolů přepínají stanice. Stanici, která teď nevysílá, přeskočí.
 * - OK vysune vlevo seznam stanic přes obraz, vysílání pod ním běží dál. OK v seznamu přepne, Zpět ho schová.
 * - Zpět při sledování vrátí na plochu.
 * - Jméno stanice se dole ukáže jen na chvíli po naladění. Při zápase na plátně nic nezůstává.
 *
 * Hraje vždycky jen jeden přehrávač a běží nejvýš jeden dotaz na ČT. Při přepnutí platí jen poslední volba.
 *
 * Stanice ČT se hrají chráněnou cestou (Widevine), stejně jako v prohlížeči: jen tak je vidět i pořad, místo kterého
 * ČT v obyčejném vysílání pouští ceduli o ochraně. Cedule není nijak označená, proto se nečeká, až přijde, a chráněně
 * se hraje pořád. Když to nejde (licence nepřijde, projektor ochranu neumí, vysílání nejde načíst), hraje se obyčejné
 * vysílání jako dřív a v seznamu stanic je napsané proč. Jde to vypnout v Nastavení → Připojení a systém.
 *
 * Program (co běží a co bude potom) se načítá zvlášť a vysílání na něm nestojí: bez něj jsou vidět jen jména stanic.
 * Přenosy ČT sport Plus jsou v seznamu, jen dokud běží. Výběr se proto drží podle stanice, ne podle místa v seznamu.
 */
@OptIn(UnstableApi::class)
class TvObrazovka : Activity() {
    companion object {
        /** Jak dlouho po naladění zůstane dole jméno stanice. Zkoušky to zkracují. */
        internal var panelMs = 3_500L
        /** Při držení šipky se neptá na každou stanici, kolem které se jen projde. */
        internal var odkladMs = 300L
        /** Po chybě přehrávače se zkusí znovu samo, ale nejvýš jednou za tuhle dobu. Pak už rozhodne člověk. */
        internal var opravaMs = 60_000L
        /** Jak často se program načítá znovu. */
        internal var programMs = 60_000L
        /** Jak dlouho se programu věří. Starší program už o žádné stanici neříká, že nevysílá. */
        internal var programPlatiMs = 5 * 60_000L
        /** Jak často se překreslují hodiny a průběh pořadu. */
        internal var tikMs = 10_000L
        /** Zkoušky tudy sledují, kdy přehrávač vznikl a kdy se uvolnil. */
        @Volatile internal var hlas: ((String) -> Unit)? = null

        private const val SVETLA = 0xFFE8E2D5.toInt()
        private const val VEDLEJSI = 0xFFC7BDA8.toInt()
        private const val POPISEK = 0xFF7D8794.toInt()
        private val MOZNOSTI = listOf("Zkusit znovu", "Jiná stanice")
    }

    private val hodiny = Handler(Looper.getMainLooper())
    private lateinit var vzhled: Vzhled
    private lateinit var platno: SurfaceView
    private lateinit var panel: View
    private lateinit var jmeno: TextView
    private lateinit var podJmenem: TextView
    private lateinit var potom: TextView
    private lateinit var prubeh: View
    private lateinit var drahaPrubehu: View
    private lateinit var cas: TextView
    private lateinit var seznam: View
    private lateinit var radkySeznamu: LinearLayout
    private lateinit var posuv: android.widget.ScrollView
    private lateinit var karta: View
    private lateinit var kartaJmeno: TextView
    private lateinit var duvod: TextView
    private lateinit var moznosti: List<TextView>

    internal var p: ExoPlayer? = null
        private set
    /** Co jde naladit, v pořadí seznamu: pevné stanice a za nimi běžící přenosy ČT sport Plus. */
    private var stanice: List<Tv.Stanice> = Tv.VSECHNY
    private var naladena: Tv.Stanice = Tv.VSECHNY[0]
    /** Prima sport na porovnání na konci seznamu, viz [Tv.NA_POROVNANI]. Prázdné = Fuki ji v nastavení vypnul. */
    private var navic: List<Tv.Stanice> = emptyList()
    /** Balíček aplikace prima+ v projektoru. Null = není nainstalovaná. */
    private var prima: String? = null
    /** Proč se aplikace neotevřela. */
    private var primaNejde = ""
    /** Zkoušky si dosadí, co se stane místo otevření cizí aplikace. */
    internal var spoustec: (String) -> String? = { Spousteni.aplikaci(this, it) }
    /** Která stanice je naladěná (pořadí v seznamu). */
    internal val kolikata get() = stanice.indexOfFirst { it.id == naladena.id }
    /** Označení naladěné stanice. */
    internal val ladi get() = naladena.id
    /** Program podle označení stanice. Prázdný = neví se. */
    private var program: Map<String, Tv.Radek> = emptyMap()
    private var programKdy = 0L
    /** Kdy se program naposledy opravdu načetl. */
    private var programMam = 0L
    private var programBezi = false
    private var relace = 0
    /** Pro zkoušky: kolik přehrávačů vzniklo a kolik se jich zase uvolnilo. */
    internal var vzniklo = 0
        private set
    internal var uvolneno = 0
        private set

    /** Fuki chce ČT chráněnou cestou, viz [Volby.tvChranene]. */
    private var ochrana = false
    /** Proč chráněná cesta u naladěné stanice nevyšla. Null = zkouší se, hraje, nebo se o ni nestojí. */
    private var ochranaNejde: String? = null
    /** Projektor ochranu neumí vůbec. Dokud je obrazovka otevřená, u dalších stanic se už nezkouší. */
    private var ochranaNikdy: String? = null
    /** Jak se chráněné vysílání právě zkouší pustit a kolikrát k němu přišla licence. */
    private var zpusob = Tv.Zpusob()
    private var licenci = 0
    /** Pro zkoušky: běžící přehrávač hraje chráněnou cestou. */
    internal var sLicenci = false
        private set

    private var videt = false
    private var cislo = 0
    private var dotaz: Tv.Dotaz? = null
    private var ceka = false
    /** Vysílání téhle volby už opravdu běží. */
    private var hraje = false
    /** Věta, proč to nejde. Null = jde to, nebo se to teprve zkouší. */
    private var nejde: String? = null
    private var panelDo = 0L
    private var opraveno = 0L
    private var seznamOtevreny = false
    /** Označení stanice vybrané v seznamu. */
    private var vybrana = ""
    private var volba = 0
    /** Co je v seznamu nakreslené, ať se nepřekresluje zbytečně. */
    private var nakresleno = ""

    private val nacteni = Runnable { nacti() }
    private val tik = object : Runnable { override fun run() { nactiProgram(); kresli(); hodiny.postDelayed(this, tikMs) } }
    private val schovej = Runnable { kresli() }

    // Co je na plátně, pro zkoušky.
    internal val naPanelu get() = if (panel.visibility == View.VISIBLE) "${jmeno.text}|${podJmenem.text}" else ""
    /** Druhý řádek pruhu: co bude potom, nebo proč je na stanici jen cedule. */
    internal val potomNaPanelu get() = if (panel.visibility == View.VISIBLE && potom.visibility == View.VISIBLE) potom.text.toString() else ""
    internal val prubehNaPanelu get() = if (panel.visibility == View.VISIBLE && drahaPrubehu.visibility == View.VISIBLE) prubeh.scaleX else -1f
    internal val vSeznamu get() = if (seznam.visibility == View.VISIBLE) polozky().joinToString("|") { (if (it.vybrana) "▶ " else "") + it.nadpis + (if (it.stav.isEmpty()) "" else " (${it.stav})") } else ""
    /** Totéž i s programem, jeden řádek na stanici. */
    internal val programVSeznamu get() = if (seznam.visibility == View.VISIBLE) polozky().joinToString("\n") { listOf(it.oddil, it.nadpis, it.prvni, it.druhy).joinToString(" / ") } else ""
    internal val naKarte get() = if (karta.visibility == View.VISIBLE) "${kartaJmeno.text}|${duvod.text}|▶ ${MOZNOSTI[volba]}" else ""

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // Přehrávač si vysílání stahuje sám. I on musí znát kořenové certifikáty, které Android 6 nemá.
        Kino.sit(this).iProPrehravac()
        Tv.bezpecnyZaznam()
        if (Volby(this).tvPrima) navic = Tv.NA_POROVNANI
        naladena = Tv.podleOznaceni(Volby(this).tvStanice, navic)
        val v = Vzhled(this)
        vzhled = v
        platno = SurfaceView(this)

        // Pruh dole: jméno stanice a hodiny. Po naladění sám zmizí.
        jmeno = v.text(64, SVETLA, true)
        podJmenem = v.text(32, VEDLEJSI).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        potom = v.text(26, POPISEK).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        prubeh = View(this).apply { setBackgroundColor(Vzhled.JANTAR); pivotX = 0f }
        drahaPrubehu = FrameLayout(this).apply { setBackgroundColor(0xFF323C4A.toInt()); addView(prubeh, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)) }
        cas = v.text(44, VEDLEJSI)
        panel = LinearLayout(this).apply {
            gravity = Gravity.BOTTOM
            background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(0xE6000000.toInt(), Color.TRANSPARENT))
            setPadding(v.px(110), v.px(90), v.px(110), v.px(56))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(jmeno)
                addView(podJmenem, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = v.px(8) })
                addView(drahaPrubehu, LinearLayout.LayoutParams(v.px(700), v.px(5)).apply { topMargin = v.px(16) })
                addView(potom, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = v.px(12) })
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(cas, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { leftMargin = v.px(60) })
        }

        // Seznam stanic vlevo přes obraz. Řádky se kreslí podle toho, co právě jde naladit.
        radkySeznamu = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        posuv = android.widget.ScrollView(this).apply { isVerticalScrollBarEnabled = false; isFocusable = false; addView(radkySeznamu) }
        seznam = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xEB090C11.toInt())
            setPadding(v.px(60), v.px(50), v.px(60), v.px(40))
            addView(posuv, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            addView(v.text(24, POPISEK, co = "OK přepnout      Zpět schovat"), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = v.px(20) })
            visibility = View.GONE
        }

        // Když to nejde: jedna věta proč a dvě možnosti.
        kartaJmeno = v.text(52, SVETLA, true)
        duvod = v.text(32, VEDLEJSI).apply { setLineSpacing(0f, 1.25f) }
        moznosti = MOZNOSTI.map { v.text(34, SVETLA, co = it).apply { setPadding(v.px(36), v.px(22), v.px(36), v.px(24)) } }
        karta = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = v.sklo(30)
            setPadding(v.px(60), v.px(50), v.px(60), v.px(50))
            addView(kartaJmeno)
            addView(duvod, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = v.px(14); bottomMargin = v.px(16) })
            for (m in moznosti) addView(m, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = v.px(18) })
            visibility = View.GONE
        }

        setContentView(FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(platno, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(panel, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM))
            addView(karta, FrameLayout.LayoutParams(v.px(900), WRAP_CONTENT, Gravity.CENTER))
            addView(seznam, FrameLayout.LayoutParams(v.px(680), MATCH_PARENT, Gravity.START))
        })
    }

    /**
     * Přehrávač žije, jen dokud je obrazovka navrchu. Plocha, na kterou se člověk vrací, si svoje video otevírá dřív,
     * než tahle obrazovka úplně zmizí. Kdyby se čekalo až na zmizení, potkaly by se na chvíli dva přehrávače.
     */
    override fun onResume() {
        super.onResume(); videt = true; relace++; seznamOtevreny = false
        // Fuki mohl mezitím aplikaci prima+ nainstalovat, nebo se z ní právě vrátil.
        prima = if (navic.isEmpty()) null else Tv.primaAplikace(this); primaNejde = ""
        ochrana = Volby(this).tvChranene; ochranaNikdy = null
        pust(naladena, hned = true); tik.run()
    }

    /** I tlačítko Domů: po odchodu nesmí hrát zvuk, nic se stahovat ani zůstat viset dotaz na ČT. */
    override fun onPause() {
        videt = false; cislo++; ceka = false; relace++
        dotaz?.zrus()
        hodiny.removeCallbacksAndMessages(null)
        zavri()
        super.onPause()
    }

    override fun onKeyDown(k: Int, e: KeyEvent): Boolean {
        val ok = k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER
        val krok = when (k) { KeyEvent.KEYCODE_DPAD_UP -> -1; KeyEvent.KEYCODE_DPAD_DOWN -> 1; else -> 0 }
        // Přidržené OK je pořád jeden stisk. Jinak by seznam otevřel a hned v něm něco potvrdil. Šipky se opakují dál.
        if (ok && e.repeatCount > 0) return true
        when {
            seznamOtevreny -> when {
                krok != 0 -> { vybrana = Tv.vedle(stanice, vybrana, krok).id; kresli() }
                // OK na stanici, která už hraje, seznam jen schová. Vysílání se kvůli tomu nepřerušuje.
                ok -> { val s = stanice.firstOrNull { it.id == vybrana } ?: naladena
                    if (s.aplikace) otevriAplikaci() else { seznamOtevreny = false; if (s.id != naladena.id || nejde != null) pust(s, hned = true) else pripomen() } }
                else -> return super.onKeyDown(k, e)
            }
            nejde != null -> when {
                krok != 0 -> { volba = (volba + krok + MOZNOSTI.size) % MOZNOSTI.size; kresli() }
                ok -> if (volba == 0) pust(naladena, hned = true) else otevriSeznam()
                else -> return super.onKeyDown(k, e)
            }
            // Při sledování se přeskakují stanice, které teď nevysílají. Když není kam přepnout, vysílání se nepřerušuje.
            // Řádek, který otevírá jinou aplikaci, se šipkami nepřepíná: z televize by člověk vypadl, aniž chtěl.
            krok != 0 -> Tv.vedle(stanice, naladena.id, krok) { it.aplikace || mlci(it) }.let { if (it.id == naladena.id) pripomen() else pust(it) }
            ok -> otevriSeznam()
            // Doleva a doprava jen připomenou, co hraje a kolik je hodin.
            k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT -> pripomen()
            else -> return super.onKeyDown(k, e)
        }
        return true
    }

    /** Stanice teď nevysílá a ví se to jistě: program je celý a čerstvý. */
    private fun mlci(s: Tv.Stanice) = programMam != 0L && SystemClock.elapsedRealtime() - programMam < programPlatiMs && Tv.nevysila(program, s)

    /** Zpět schová nejdřív seznam, teprve potom se vrací na plochu. */
    override fun onBackPressed() {
        if (seznamOtevreny) { seznamOtevreny = false; kresli() } else @Suppress("DEPRECATION") super.onBackPressed()
    }

    private fun otevriSeznam() { vybrana = naladena.id; seznamOtevreny = true; primaNejde = ""; kresli() }

    /**
     * Oficiální aplikace prima+. Televize se tím opouští ([onPause] zavře přehrávač), zpátky vede tlačítko Domů.
     * Když v projektoru není nebo se neotevře, seznam zůstane a řádek řekne proč.
     */
    private fun otevriAplikaci() {
        prima = Tv.primaAplikace(this)
        primaNejde = prima?.let { spoustec(it).orEmpty() } ?: "V projektoru není nainstalovaná"
        kresli()
    }

    private fun pripomen() {
        if (hraje) { panelDo = SystemClock.elapsedRealtime() + panelMs; hodiny.removeCallbacks(schovej); hodiny.postDelayed(schovej, panelMs + 50) }
        kresli()
    }

    private fun pust(s: Tv.Stanice, hned: Boolean = false) {
        naladena = s
        // Přenos, který mezitím skončil, v seznamu zůstává, dokud je naladěný. Ten, ze kterého se odešlo, zmizí.
        stanice = Tv.nabidka(program.values.toList(), s, navic)
        cislo++
        // Novou volbu spouští jen její vlastní časovač. Čekání z předchozí volby už neplatí, jinak by se zeptala dvakrát.
        ceka = false
        zavri()
        nejde = null; hraje = false; volba = 0
        // Každá volba zkouší chráněnou cestu znovu od začátku.
        ochranaNejde = null; zpusob = Tv.Zpusob()
        kresli()
        hodiny.removeCallbacks(nacteni)
        hodiny.postDelayed(nacteni, if (hned) 0 else odkladMs)
    }

    /** Prima sport ochranu nemá. U ČT se chráněná cesta zkouší, dokud u téhle stanice nebo vůbec neselhala. */
    private fun chciOchranu(s: Tv.Stanice) = ochrana && ochranaNejde == null && ochranaNikdy == null && s.id != Tv.PRIMA_SPORT.id

    /** Proč naladěná stanice ČT nehraje chráněně, i když má. Prázdné = hraje chráněně, nebo se o to nestojí. */
    private fun bezOchranyProc(s: Tv.Stanice) = if (!ochrana || s.id == Tv.PRIMA_SPORT.id) "" else (ochranaNejde ?: ochranaNikdy).orEmpty()

    private fun nacti() {
        // Starý dotaz se zruší a na poslední volbu se zeptá, až opravdu skončí. Dva vedle sebe neběží nikdy.
        dotaz?.let { ceka = true; it.zrus(); return }
        val moje = cislo
        val s = naladena
        val c = applicationContext
        val d = Tv.Dotaz()
        dotaz = d
        val chci = chciOchranu(s)
        d.spust {
            // Chráněná adresa nejde zjistit: ve stejném dotazu se hned zeptá na obyčejnou. Dva dotazy vedle sebe neběží.
            var bezOchrany: String? = null
            var v: Any = try { if (chci) Tv.chranene(c, s, d) else Tv.vysilani(c, s, d) } catch (e: Exception) { e }
            // Bez internetu by druhý dotaz jen prodloužil čekání na stejnou chybu.
            if (chci && v is Exception && !d.zruseny && !Tv.bezSite(v)) { bezOchrany = Tv.proc(v); v = try { Tv.vysilani(c, s, d) } catch (e: Exception) { e } }
            runOnUiThread {
                if (dotaz === d) dotaz = null
                if (ceka) { ceka = false; hodiny.removeCallbacks(nacteni); if (videt) nacti() }
                // Stanice, která teď nevysílá, odpoví ČT všelijak. Důvod z programu je srozumitelnější než její chyba.
                else if (moje == cislo) {
                    if (bezOchrany != null) ochranaNejde = bezOchrany
                    if (v is Tv.Vysilani) hraj(v, moje, chci && bezOchrany == null) else chyba(if (mlci(s)) "${s.jmeno} teď podle programu nevysílá" else Tv.proc(v as Exception))
                }
            }
        }
    }

    /** [chranene] = adresa je z chráněné cesty a přehrávač si k ní řekne o licenci. */
    private fun hraj(v: Tv.Vysilani, moje: Int, chranene: Boolean) {
        // Ochrana se neobchází: chráněný přenos se pouští jen řádnou cestou, s licencí.
        if (v.chranene && !chranene) return chyba(when {
            !ochrana -> "ČT tenhle přenos pouští jen chráněně a chráněné pořady ČT jsou v nastavení vypnuté"
            else -> "ČT tenhle přenos pouští jen chráněně a to se nepovedlo: ${bezOchranyProc(naladena)}"
        })
        // Hrát smí jen jeden. Kdyby tu nějaký zbyl, napřed se uvolní.
        zavri()
        val jak = zpusob
        licenci = 0; sLicenci = chranene
        vzniklo++
        hlas?.invoke("tv+")
        val exo = ExoPlayer.Builder(this, DefaultRenderersFactory(this).setEnableDecoderFallback(true))
            // Výchozí zásoba je na 2 GB paměti projektoru zbytečně velká.
            .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(10_000, 30_000, 1_500, 3_000).setTargetBufferBytes(48 * 1024 * 1024).setPrioritizeTimeOverSizeThresholds(false).build())
            .setBandwidthMeter(Tv.meric(this))
            .build()
        exo.addListener(object : Player.Listener {
            override fun onRenderedFirstFrame() { if (moje == cislo) naladeno() }
            override fun onIsPlayingChanged(ano: Boolean) { if (ano && moje == cislo) naladeno() }
            override fun onPlaybackStateChanged(s: Int) { if (s == Player.STATE_ENDED && moje == cislo) poChybe("přenos skončil") }
            override fun onPlayerError(e: PlaybackException) { if (moje == cislo) { if (chranene) poChybeChraneneho(e, v, jak) else poChybe(Tv.proc(e)) } }
        })
        if (chranene) {
            if (jak.strop > 0) exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon().setMaxVideoSize(Int.MAX_VALUE, jak.strop).build()
            exo.addAnalyticsListener(object : AnalyticsListener {
                override fun onDrmKeysLoaded(t: AnalyticsListener.EventTime) { if (moje == cislo) licenci++ }
            })
        }
        exo.setMediaItem(MediaItem.Builder().setUri(if (chranene && jak.zalozni) v.zalozni ?: v.adresa else v.adresa).apply {
            if (v.hls) setMimeType(MimeTypes.APPLICATION_M3U8)
            if (v.dash) setMimeType(MimeTypes.APPLICATION_MPD)
            // Klíče se během vysílání střídají, každý si přehrávač vyžádá zvlášť. Hlavičky webu ČT si Televize nepůjčuje.
            if (chranene) setDrmConfiguration(MediaItem.DrmConfiguration.Builder(C.WIDEVINE_UUID).setLicenseUri(Tv.LICENCE).setMultiSession(true).build())
        }.build())
        exo.setVideoSurfaceView(platno)
        exo.playWhenReady = true
        exo.prepare()
        p = exo
    }

    /**
     * Chráněné vysílání spadlo. Nejdřív se zkusí, co má smysl zkoušet chráněně dál (nižší kvalita, když licence nestačí
     * na nejvyšší; druhá adresa, když první nejde načíst). Když už nic nezbývá, hraje se obyčejné vysílání a v seznamu
     * je napsané proč. Výpadek sítě za ochranu nemůže: poprvé se jen zeptá ČT znovu, pořád chráněně.
     */
    private fun poChybeChraneneho(e: PlaybackException, v: Tv.Vysilani, jak: Tv.Zpusob) {
        val proc = Tv.procChranene(e)
        // Věta je bez adres, viz [Tv.procChranene].
        android.util.Log.w("FukiKino", "TV chráněně nejde: $proc")
        val krok = Tv.poChraneneChybe(jak, e.errorCode, licenci, v.zalozni != null, opraveno != 0L && SystemClock.elapsedRealtime() - opraveno < opravaMs)
        krok.jinak?.let { zpusob = it; hraje = false; kresli(); return hraj(v, ++cislo, true) }
        // Příště se zase začne hlavní adresou. Strop kvality zůstává: licence na víc nestačila.
        if (krok.znovu) { zpusob = Tv.Zpusob(strop = jak.strop); return poChybe(proc) }
        if (krok.nikdy) ochranaNikdy = proc
        ochranaNejde = proc
        cislo++
        zavri()
        hraje = false
        kresli()
        hodiny.removeCallbacks(nacteni)
        hodiny.post(nacteni)
    }

    private fun naladeno() {
        if (hraje) return
        hraje = true
        // Naposledy sledovaná je ta, která opravdu hrála, ne ta, kolem které se jen prošlo. Přenos ČT sport Plus se
        // nepamatuje: zítra už pod tím označením poběží něco jiného nebo nic.
        if (!naladena.plus) Volby(this).tvStanice = naladena.id
        pripomen()
    }

    /**
     * Přehrávač spadl. Adresa vysílání platí jen chvíli a živý přenos se umí zadrhnout, proto se jednou zeptá ČT znovu
     * sám. Podruhé krátce po sobě už ne: to by se točilo dokola a člověk by neviděl proč.
     */
    private fun poChybe(proc: String) {
        val ted = SystemClock.elapsedRealtime()
        if (opraveno != 0L && ted - opraveno < opravaMs) return chyba(proc)
        opraveno = ted
        cislo++
        zavri()
        hraje = false
        kresli()
        hodiny.removeCallbacks(nacteni)
        hodiny.post(nacteni)
    }

    private fun chyba(proc: String) { zavri(); hraje = false; nejde = proc.replaceFirstChar { it.uppercase() }; volba = 0; kresli() }

    private fun zavri() { p?.let { it.release(); uvolneno++; hlas?.invoke("tv-") }; p = null; sLicenci = false }

    private fun ramecek(vybrane: Boolean) = GradientDrawable().apply {
        cornerRadius = vzhled.px(20).toFloat()
        setColor(if (vybrane) 0xF22B3543.toInt() else 0xD91F2630.toInt())
        if (vybrane) setStroke(vzhled.px(4), Vzhled.JANTAR)
    }

    /**
     * Program se načítá na pozadí a nejvýš jeden dotaz naráz. Odpověď, která přijde po odchodu z obrazovky, se zahodí.
     * Když se načíst nepovede, zůstane ten starý: co v něm mezitím skončilo, se samo přestane ukazovat.
     */
    private fun nactiProgram() {
        val ted = SystemClock.elapsedRealtime()
        if (programBezi || !videt || (programKdy != 0L && ted - programKdy < programMs)) return
        programBezi = true
        programKdy = ted
        val moje = relace
        val c = applicationContext
        Thread {
            val p: List<Tv.Radek>? = try { Tv.program(c) } catch (e: Exception) { android.util.Log.w("FukiKino", "program TV: ${e.javaClass.simpleName}"); null }
            runOnUiThread {
                programBezi = false
                // Odpověď z minulé návštěvy obrazovky se zahodí a zeptá se znovu hned, ne až za minutu.
                if (moje != relace) { programKdy = 0; return@runOnUiThread }
                if (p == null) return@runOnUiThread
                programMam = SystemClock.elapsedRealtime()
                program = p.associateBy { it.stanice.id }
                stanice = Tv.nabidka(p, naladena, navic)
                if (stanice.none { it.id == vybrana }) vybrana = naladena.id
                kresli()
            }
        }.start()
    }

    private class Polozka(val id: String, val oddil: String, val nadpis: String, val prvni: String, val druhy: String, val stav: String, val vybrana: Boolean, val tlumena: Boolean = false)

    /** Řádky seznamu. U souběžného přenosu (ČT sport Plus) je nadpisem pořad, jméno stanice je nadpis oddílu. */
    private fun polozky(): List<Polozka> {
        val ted = System.currentTimeMillis()
        return stanice.map { s ->
            val r = program[s.id]
            val (prvni, druhy) = Tv.popis(r, ted)
            // Když má stanice hrát chráněně a nehraje, je to tu napsané: místo pořadu může být vidět cedule ČT.
            val stav = when { s.id != naladena.id -> ""; nejde != null -> "nejde naladit"; hraje -> "právě hraje" + bezOchranyProc(s).let { if (it.isEmpty()) "" else ", chráněně ne: $it" }; else -> "ladí se" }
            // Naladěná stanice, která hraje, vysílá, ať si program říká cokoli.
            val ticha = mlci(s) && !(s.id == naladena.id && hraje)
            // Proč se neotevřela, stojí v řádku jednou: po nepovedeném OK důvod nahradí běžný popisek.
            if (s.aplikace) Polozka(s.id, Tv.ODDIL_PRIMA, "Aplikace prima+", if (primaNejde.isNotEmpty()) "" else if (prima == null) "V projektoru není nainstalovaná" else "OK ji otevře, zpátky tlačítkem Domů",
                "Kvalita podle tarifu prima+", primaNejde, s.id == vybrana, tlumena = prima == null)
            else if (s.id == Tv.PRIMA_SPORT.id) Polozka(s.id, Tv.ODDIL_PRIMA, "Vlastní přehrávání", "Bez účtu, střední kvalita (432 řádků)", "", stav, s.id == vybrana)
            else if (ticha) Polozka(s.id, "", s.jmeno, "Teď nevysílá", "", stav, s.id == vybrana, tlumena = true)
            else if (s.plus) Polozka(s.id, s.jmeno, Tv.aktualni(r, ted)?.ted?.nazev ?: s.jmeno, Tv.aktualni(r, ted)?.ted?.konec?.takeIf { it > 0 }?.let { "do " + SimpleDateFormat("H:mm", Locale.ROOT).format(Date(it)) }.orEmpty(), "", stav, s.id == vybrana)
            else Polozka(s.id, "", s.jmeno, prvni, druhy, stav, s.id == vybrana)
        }
    }

    private fun kresliSeznam() {
        val p = polozky()
        val otisk = p.joinToString("\n") { listOf(it.id, it.oddil, it.nadpis, it.prvni, it.druhy, it.stav, it.vybrana, it.tlumena).joinToString("|") }
        if (otisk == nakresleno) return
        nakresleno = otisk
        val v = vzhled
        radkySeznamu.removeAllViews()
        var oddil = ""
        var vybranyRadek: View? = null
        for (x in p) {
            if (x.oddil != oddil) { oddil = x.oddil; radkySeznamu.addView(v.text(30, POPISEK, true, oddil), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = v.px(30) }) }
            val radek = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(v.px(32), v.px(16), v.px(32), v.px(18))
                background = ramecek(x.vybrana)
                // Šest stanic se má vejít na plátno bez posouvání, proto jsou řádky nižší než dřív.
                addView(v.text(if (x.oddil.isEmpty()) 38 else 30, if (x.tlumena) POPISEK else SVETLA, true, x.nadpis).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END })
                for ((t, barva) in listOf(x.stav to Vzhled.JANTAR, x.prvni to VEDLEJSI, x.druhy to POPISEK)) if (t.isNotEmpty())
                    addView(v.text(22, barva, co = t).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = v.px(4) })
            }
            radkySeznamu.addView(radek, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = v.px(if (radkySeznamu.childCount == 0) 0 else 14) })
            if (x.vybrana) vybranyRadek = radek
        }
        // Vybraný řádek musí být vidět, i když je přenosů víc, než se vejde.
        vybranyRadek?.let { r -> posuv.post { posuv.smoothScrollTo(0, (r.top - posuv.height / 3).coerceAtLeast(0)) } }
    }

    private fun kresli() {
        val s = naladena
        val chyba = nejde
        val ted = System.currentTimeMillis()
        val r = program[s.id]
        val (prvni, druhy) = Tv.popis(r, ted)
        // Na stanici je jen cedule: pruh zůstane a řekne proč. Jinak po naladění sám zmizí.
        val jenCedule = hraje && Tv.aktualni(r, ted)?.ted?.hratelny == false
        jmeno.text = s.jmeno
        cas.text = SimpleDateFormat("H:mm", Locale.ROOT).format(Date(ted))
        podJmenem.text = when { !hraje -> "Ladím…"; prvni.isNotEmpty() -> prvni; else -> "OK stanice      ▲ ▼ přepnout" }
        potom.text = druhy
        potom.visibility = if (hraje && druhy.isNotEmpty()) View.VISIBLE else View.GONE
        val kolik = Tv.prubeh(r, ted)
        drahaPrubehu.visibility = if (hraje && kolik != null) View.VISIBLE else View.GONE
        prubeh.scaleX = kolik ?: 0f
        // Pruh je vidět, dokud se ladí, a pak ještě chvíli. Přes seznam ani přes chybu se nekreslí.
        panel.visibility = if (chyba == null && !seznamOtevreny && (!hraje || jenCedule || SystemClock.elapsedRealtime() < panelDo)) View.VISIBLE else View.GONE

        seznam.visibility = if (seznamOtevreny) View.VISIBLE else View.GONE
        if (seznamOtevreny) kresliSeznam() else nakresleno = ""

        karta.visibility = if (chyba != null && !seznamOtevreny) View.VISIBLE else View.GONE
        kartaJmeno.text = s.jmeno
        duvod.text = chyba.orEmpty()
        for (i in moznosti.indices) moznosti[i].background = ramecek(i == volba)
    }
}
