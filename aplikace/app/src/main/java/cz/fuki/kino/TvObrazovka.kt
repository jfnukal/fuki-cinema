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
 * - Šipka doprava v seznamu stanic ukáže, co na stanici už běželo ([Zaznamy]). Šipky do stran tam mění den, OK pustí
 *   pořad z archivu ČT. V záznamu OK pozastaví, šipky do stran posouvají a Zpět vrátí do programu, odkud se přišlo.
 * - Jméno stanice se dole ukáže jen na chvíli po naladění. Při zápase na plátně nic nezůstává.
 *
 * Hraje vždycky jen jeden přehrávač a běží nejvýš jeden dotaz na ČT. Při přepnutí platí jen poslední volba.
 *
 * Stanice ČT se hrají chráněnou cestou (Widevine), stejně jako v prohlížeči: jen tak je vidět i pořad, místo kterého
 * ČT v obyčejném vysílání pouští ceduli o ochraně. Cedule není nijak označená, proto se nečeká, až přijde, a chráněně
 * se hraje pořád. Když to nejde (licence nepřijde, projektor ochranu neumí, vysílání nejde načíst), hraje se obyčejné
 * vysílání jako dřív a v seznamu stanic je napsané proč. Jde to vypnout v Nastavení → Televize a Plex.
 *
 * Program (co běží a co bude potom) se načítá zvlášť a vysílání na něm nestojí: bez něj jsou vidět jen jména stanic.
 * Přenosy ČT sport Plus jsou v seznamu, jen dokud běží. Výběr se proto drží podle stanice, ne podle místa v seznamu.
 */
@OptIn(UnstableApi::class)
class TvObrazovka : Platno() {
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
        /** Televize, která je právě na plátně. */
        @Volatile internal var ziva: java.lang.ref.WeakReference<TvObrazovka>? = null
        /** Zkoušky tudy sledují, kdy přehrávač vznikl a kdy se uvolnil. */
        @Volatile internal var hlas: ((String) -> Unit)? = null

        private const val SVETLA = 0xFFE8E2D5.toInt()
        private const val VEDLEJSI = 0xFFC7BDA8.toInt()
        private const val POPISEK = 0xFF7D8794.toInt()
        private val HLASITOST = setOf(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE)
        private val MOZNOSTI = listOf("Zkusit znovu", "Jiná stanice")
        /** Nejdelší stav stanice, který se vejde vpravo vedle jejího jména („nejde naladit“). */
        private const val KRATKY_STAV = 14
        private const val NIC = "V tomhle dni tu není nic, co by šlo pustit"
        private const val ZPATKY = "Zpátky na program"
        private const val NAPOVEDA_STANIC = "OK přepnout     ► co už běželo     ◄ nastavení     Zpět"
        private const val NAPOVEDA_DNE = "OK pustit      ◄ ► jiný den      Zpět na stanice"
        /** Kolik pořadů jednoho dne se vejde na plátno. */
        private const val RADKU_DNE = 11
        /** Po posledním stisku šipky se chvíli čeká, ať se při držení neposouvá na každý mezikrok. */
        internal var posunMs = 500L
    }

    private val hodiny = Handler(Looper.getMainLooper())
    private lateinit var vzhled: Vzhled
    private lateinit var koren: FrameLayout
    private lateinit var platno: SurfaceView
    private lateinit var panel: View
    private lateinit var jmeno: TextView
    private lateinit var podJmenem: TextView
    private lateinit var potom: TextView
    private lateinit var prubeh: View
    private lateinit var drahaPrubehu: View
    private lateinit var cas: TextView
    private lateinit var seznam: View
    private lateinit var napoveda: TextView
    /** Vzhled společný s plochou Promítání, viz [Styl]: velké jméno stanice, hodiny v rohu a seznam jako karta. */
    private var styl = false
    private var roh: View? = null
    private lateinit var hlavickaSeznamu: TextView
    /** Vedle seznamu: velké jméno stanice, na které stojí ovladač, a co na ní běží. */
    internal lateinit var velke: LinearLayout
        private set
    private lateinit var velkeJmeno: TextView
    private lateinit var velkaVeta: TextView
    private lateinit var velkePak: TextView
    private var velkePatri = ""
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
    /**
     * Program jednoho dne jedné stanice. [porady] null = ještě se načítá. Den drží [poledne], ne „kolik dní zpátky“:
     * seznam otevřený přes půlnoc by jinak patřil najednou jinému datu. [chci] = začátek pořadu, na kterém má stát výběr.
     */
    private class Den(val s: Tv.Stanice, val poledne: Long, var chci: Long) { val zpet get() = Zaznamy.zpet(poledne, Zaznamy.ted()); var porady: List<Zaznamy.Porad>? = null; var chyba = ""; var vybrany = -1 }
    /** Místo seznamu stanic je otevřený program zpětně. */
    private var den: Den? = null
    private var dotazDne: Tv.Dotaz? = null
    /** Už načtené dny: kdy a co. Dnešek stárne rychle, starší dny skoro ne. */
    private val dny = HashMap<String, Pair<Long, List<Zaznamy.Porad>>>()
    private val nacteniDne = Runnable { nactiDen() }

    /** Pořad z archivu, který hraje místo živé stanice. [odkud] = kde začít nebo kde se skončilo. */
    private class Zaznam(val porad: Zaznamy.Porad, val poledne: Long, var odkud: Long) { val zpet get() = Zaznamy.zpet(poledne, Zaznamy.ted()) }
    private var zaznam: Zaznam? = null
    /** Kam se šipkami dojelo, než se tam přehrávač opravdu přesune. */
    private var posunNa: Long? = null
    private val posun = Runnable { posunNa?.let { p?.seekTo(it) }; posunNa = null; pripomen() }
    private val vterina = Runnable { kresli() }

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
    /** Otevřený program zpětně: stanice, den a pořady, které jsou vidět. V závorce, proč nejde pustit, nebo co o něm stojí. */
    internal val vDni get() = den?.takeIf { seznam.visibility == View.VISIBLE }?.let { d -> "${d.s.jmeno}|${Zaznamy.jmenoDne(d.zpet, Zaznamy.ted())}|" + (d.porady?.let { if (it.isEmpty() || d.vybrany < 0) NIC else radkyDne(d).joinToString("|") { x -> (if (x.vybrana) "▶ " else "") + "${x.stav} ${x.nadpis}" + (if (x.prvni.isEmpty()) "" else " (${x.prvni})") + (if (x.tlumena) " ✕" else "") } } ?: d.chyba.ifEmpty { "načítá se" }) } ?: ""
    internal val hrajeZaznam get() = zaznam?.porad?.idec.orEmpty()
    internal val vSeznamu get() = if (seznam.visibility == View.VISIBLE && den == null) polozky().joinToString("|") { (if (it.vybrana) "▶ " else "") + it.nadpis + (if (it.stav.isEmpty()) "" else " (${it.stav})") } else ""
    /** Totéž i s programem, jeden řádek na stanici. */
    internal val programVSeznamu get() = if (seznam.visibility == View.VISIBLE) polozky().joinToString("\n") { listOf(it.oddil, it.nadpis, it.prvni, it.druhy).joinToString(" / ") } else ""
    internal val naKarte get() = if (karta.visibility == View.VISIBLE) "${kartaJmeno.text}|${duvod.text}|▶ ${moznosti[volba].text}" else ""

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
        styl = Styl.zapnuty(this)
        platno = SurfaceView(this)

        // Pruh dole: jméno stanice a hodiny. Po naladění sám zmizí.
        jmeno = v.text(64, if (styl) Vzhled.BILA else SVETLA, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        podJmenem = v.text(32, VEDLEJSI).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        potom = v.text(26, POPISEK).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        prubeh = View(this).apply { setBackgroundColor(Vzhled.JANTAR); pivotX = 0f }
        drahaPrubehu = FrameLayout(this).apply { setBackgroundColor(0xFF323C4A.toInt()); addView(prubeh, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)) }
        cas = v.text(44, VEDLEJSI)
        panel = if (styl) LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            // Stín musí nahoře doběhnout do nuly daleko nad jménem, jinak je na světlém obrazu vidět jeho kraj.
            background = StinObrazu(seznam = false)
            setPadding(v.px(96), v.px(330), v.px(96), v.px(76))
            addView(jmeno)
            addView(podJmenem, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = v.px(2) })
            addView(drahaPrubehu.apply { setBackgroundColor(0x42FFFFFF) }, LinearLayout.LayoutParams(v.px(760), v.px(6)).apply { topMargin = v.px(18) })
            potom.setTextColor(Vzhled.TLUMENA)
            potom.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, v.px(31).toFloat())
            addView(potom, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = v.px(18) })
        } else LinearLayout(this).apply {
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
        napoveda = v.text(if (styl) 26 else 24, if (styl) Vzhled.TLUMENA else POPISEK, co = NAPOVEDA_STANIC)
        seznam = if (styl) novySeznam() else LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xEB090C11.toInt())
            setPadding(v.px(60), v.px(50), v.px(60), v.px(40))
            addView(posuv, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            addView(napoveda, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = v.px(20) })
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

        koren = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(platno, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            if (styl) roh = FrameLayout(context).apply {
                addView(HodinyVRohu.stin(context, v), FrameLayout.LayoutParams(v.px(1100), v.px(HodinyVRohu.STIN + 20), Gravity.TOP or Gravity.END))
                addView(HodinyVRohu(context, v), FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.END).apply { topMargin = v.px(HodinyVRohu.NAHORE); rightMargin = v.px(HodinyVRohu.VPRAVO) })
                visibility = View.GONE
            }.also { addView(it, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)) }
            addView(panel, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM))
            addView(karta, FrameLayout.LayoutParams(v.px(900), WRAP_CONTENT, Gravity.CENTER))
            addView(seznam, FrameLayout.LayoutParams(if (styl) MATCH_PARENT else v.px(680), MATCH_PARENT, Gravity.START))
        }
        setContentView(koren)
    }

    /** Karta se stanicemi vlevo, vedle ní velké jméno té vybrané. Vysílání za nimi běží dál a vpravo je vidět. */
    private fun novySeznam(): View {
        val v = vzhled
        hlavickaSeznamu = v.text(31, Vzhled.BILA, true, "Stanice")
        velkeJmeno = v.text(165, Vzhled.BILA, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        velkaVeta = v.text(46).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        velkePak = v.text(31, Vzhled.TLUMENA).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        velke = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; addView(velkeJmeno); addView(velkaVeta); addView(velkePak, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = v.px(12) }) }
        // Záře vybraného řádku jde přes jeho okraj. Seznam je proto o kousek širší než řádky v něm.
        radkySeznamu.clipChildren = false
        radkySeznamu.clipToPadding = false
        radkySeznamu.setPadding(v.px(26), v.px(22), v.px(26), v.px(22))
        posuv.isVerticalFadingEdgeEnabled = true
        posuv.setFadingEdgeLength(v.px(40))
        return FrameLayout(this).apply {
            background = StinObrazu(seznam = true)
            visibility = View.GONE
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background = v.sklo(34)
                setPadding(0, v.px(32), 0, v.px(14))
                addView(hlavickaSeznamu, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { leftMargin = v.px(56) })
                addView(posuv, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            }, FrameLayout.LayoutParams(v.px(560), MATCH_PARENT, Gravity.START).apply { setMargins(v.px(60), v.px(64), 0, v.px(64)) })
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(velke)
                addView(napoveda, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = v.px(30) })
            }, FrameLayout.LayoutParams(v.px(1130), WRAP_CONTENT, Gravity.BOTTOM or Gravity.START).apply { leftMargin = v.px(700); bottomMargin = v.px(64) })
        }
    }

    /** [patri] = co je vybrané. Když se změní, jméno přijede zespodu, při obnovení programu se jen přepíše. */
    private fun ukazVelke(patri: String, nazev: String, veta: String, pak: String) {
        Styl.vejdi(velkeJmeno, vzhled, nazev, 165, 72, 1130)
        velkaVeta.text = Styl.hlavniAVedle(this, vzhled, veta, 46, 36)
        velkaVeta.visibility = if (veta.isEmpty()) View.GONE else View.VISIBLE
        velkePak.text = pak
        velkePak.visibility = if (pak.isEmpty()) View.GONE else View.VISIBLE
        if (patri == velkePatri) return
        velkePatri = patri
        velke.animate().cancel()
        velke.alpha = 0f; velke.translationY = vzhled.px(26).toFloat()
        velke.animate().alpha(1f).translationY(0f).setDuration(220).setInterpolator(android.view.animation.DecelerateInterpolator()).start()
    }

    private fun pisJmeno(co: String) { if (styl) Styl.vejdi(jmeno, vzhled, co, if (zaznam == null) 165 else 130, 72, 1400) else jmeno.text = co }
    /** Pořad je velký, čas vedle něj menší. Nápověda a ladění nejsou pořad, ty zůstanou tlumené. */
    private fun pisPodJmenem(co: String, porad: Boolean) { podJmenem.text = if (!styl) co else if (porad) Styl.hlavniAVedle(this, vzhled, co, 46, 36) else Pis(this, vzhled).kus(co, 34, Vzhled.TLUMENA).hotovo() }

    /**
     * Přehrávač žije, jen dokud je obrazovka navrchu. Plocha, na kterou se člověk vrací, si svoje video otevírá dřív,
     * než tahle obrazovka úplně zmizí. Kdyby se čekalo až na zmizení, potkaly by se na chvíli dva přehrávače.
     */
    override fun onResume() {
        super.onResume(); ziva = java.lang.ref.WeakReference(this); videt = true; relace++; seznamOtevreny = false; den = null
        // Fuki mohl mezitím aplikaci prima+ nainstalovat, nebo se z ní právě vrátil.
        prima = if (navic.isEmpty()) null else Tv.primaAplikace(this); primaNejde = ""
        ochrana = Volby(this).tvChranene; ochranaNikdy = null
        // Po návratu z plochy záznam pokračuje, kde skončil.
        if (zaznam != null) zacni(hned = true) else pust(naladena, hned = true)
        tik.run()
    }

    /** I tlačítko Domů: po odchodu nesmí hrát zvuk, nic se stahovat ani zůstat viset dotaz na ČT. */
    override fun onPause() {
        ziva = null
        videt = false; cislo++; ceka = false; relace++
        if (lineMenu.isInitialized()) menu.zavri(hned = true)
        dotaz?.zrus(); dotazDne?.zrus(); dotazDne = null
        hodiny.removeCallbacksAndMessages(null)
        zavri()
        super.onPause()
    }

    // ---- nastavení přes obraz: vrstva v téhle obrazovce, přehrávač pod ní běží dál ----

    private val lineMenu = lazy { BocniMenu(this, BocniMenu.Vrstva { koren }, ::poMenu) }
    internal val menu by lineMenu
    /** Klávesy, jejichž stisk si vzalo menu. Jejich puštění televize nedostane, ani když se menu mezitím zavřelo. */
    private val pohlceno = HashSet<Int>()

    /** Vysune nastavení zprava. Volá to ☰, šipka vlevo v seznamu stanic a lístek Nastavení na panelu přes obraz. */
    internal fun otevriMenu(): Boolean {
        if (!videt) return false
        dotazDne?.zrus(); dotazDne = null; hodiny.removeCallbacks(nacteniDne)
        den = null; seznamOtevreny = false; panelDo = 0
        kresli()
        return menu.ukaz()
    }

    /** Co se v menu změnilo, platí od příštího naladění. To, co hraje, se nepřerušuje. */
    private fun poMenu() {
        val v = Volby(this)
        ochrana = v.tvChranene
        val chci = if (v.tvPrima) Tv.NA_POROVNANI else emptyList()
        if (chci != navic) {
            navic = chci
            prima = if (navic.isEmpty()) null else Tv.primaAplikace(this)
            stanice = Tv.nabidka(program.values.toList(), naladena, navic)
        }
        if (videt) kresli()
    }

    /**
     * Dokud je menu vysunuté, patří ovladač jemu: šipka nesmí přepnout stanici ani OK zastavit záznam. Dál jde jen
     * hlasitost. Když ☰ hlídá i služba usnadnění, sem ho v Televizi pustí ([Domu]), otevře se tedy jednou.
     */
    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val prvni = e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0
        val svitilo = lineMenu.isInitialized() && menu.videt
        var vzal = svitilo && menu.klavesa(e)
        if (!vzal && svitilo) vzal = e.keyCode !in HLASITOST
        if (!vzal && prvni && Volby(this).let { it.menu != Volby.MENU_NIKDE && it.menuKod == e.keyCode }) vzal = otevriMenu()
        if (prvni && vzal) pohlceno += e.keyCode
        else if (e.keyCode in pohlceno) { vzal = true; if (e.action == KeyEvent.ACTION_UP) pohlceno -= e.keyCode }
        return vzal || super.dispatchKeyEvent(e)
    }

    override fun onKeyDown(k: Int, e: KeyEvent): Boolean {
        val ok = k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER
        val krok = when (k) { KeyEvent.KEYCODE_DPAD_UP -> -1; KeyEvent.KEYCODE_DPAD_DOWN -> 1; else -> 0 }
        // Přidržené OK je pořád jeden stisk. Jinak by seznam otevřel a hned v něm něco potvrdil. Šipky se opakují dál.
        if (ok && e.repeatCount > 0) return true
        val strana = when (k) { KeyEvent.KEYCODE_DPAD_LEFT -> -1; KeyEvent.KEYCODE_DPAD_RIGHT -> 1; else -> 0 }
        val d = den
        when {
            seznamOtevreny && d != null -> when {
                krok != 0 -> { d.porady?.let { d.vybrany = Zaznamy.dalsi(it, d.vybrany, krok, Zaznamy.ted()) }; kresli() }
                // Doleva do minulosti, doprava k dnešku.
                strana != 0 -> (d.zpet - strana).let { if (it in 0..Zaznamy.DNI) otevriDen(d.s, Zaznamy.poledne(it, Zaznamy.ted()), odklad = odkladMs) }
                ok -> d.porady?.getOrNull(d.vybrany)?.let { x -> when (Zaznamy.stav(x, Zaznamy.ted())) {
                    Zaznamy.Stav.ARCHIV -> pustZaznam(d.s, x, d.poledne)
                    Zaznamy.Stav.BEZI -> { den = null; seznamOtevreny = false; if (d.s.id != naladena.id || nejde != null) pust(d.s, hned = true) else pripomen() }
                    // Pořad skončil, zatímco na něm stál výběr. Živě už běží jiný, takže se jen zeptá ČT, jestli už má záznam.
                    Zaznamy.Stav.NENI, Zaznamy.Stav.BUDE -> { d.chci = x.od; if (dotazDne == null) nactiDen() }
                } } ?: if (d.chyba.isNotEmpty()) otevriDen(d.s, d.poledne) else Unit
                else -> return super.onKeyDown(k, e)
            }
            seznamOtevreny -> when {
                // Cesta k nastavení i pro ovladač, jehož ☰ si projektor nechal pro sebe.
                strana < 0 -> { otevriMenu(); pohlceno += k }
                strana > 0 -> stanice.firstOrNull { it.id == vybrana }?.takeIf { s -> Tv.VSECHNY.any { it.id == s.id } }?.let { otevriDen(it, Zaznamy.poledne(0, Zaznamy.ted())) } ?: Unit
                krok != 0 -> { vybrana = Tv.vedle(stanice, vybrana, krok).id; kresli() }
                // OK na stanici, která už hraje, seznam jen schová. Vysílání se kvůli tomu nepřerušuje.
                ok -> { val s = stanice.firstOrNull { it.id == vybrana } ?: naladena
                    if (s.aplikace) otevriAplikaci() else { seznamOtevreny = false; if (s.id != naladena.id || nejde != null) pust(s, hned = true) else pripomen() } }
                else -> return super.onKeyDown(k, e)
            }
            nejde != null -> when {
                krok != 0 -> { volba = (volba + krok + MOZNOSTI.size) % MOZNOSTI.size; kresli() }
                ok -> if (volba == 0) zacni(hned = true) else if (zaznam != null) konecZaznamu() else otevriSeznam()
                else -> return super.onKeyDown(k, e)
            }
            zaznam != null -> when {
                ok || k == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> { p?.let { it.playWhenReady = !it.playWhenReady }; pripomen() }
                strana != 0 -> posun(strana > 0, e.repeatCount)
                krok != 0 -> pripomen()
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

    /** Zpět jde vždycky o krok: ze záznamu do programu dne, z něj na stanice, seznam se schová, a teprve pak na plochu. */
    override fun onBackPressed() {
        if (den != null) { dotazDne?.zrus(); dotazDne = null; hodiny.removeCallbacks(nacteniDne); vybrana = den!!.s.id; den = null; kresli() }
        else if (zaznam != null) konecZaznamu()
        else if (seznamOtevreny) { seznamOtevreny = false; kresli() } else @Suppress("DEPRECATION") super.onBackPressed()
    }

    // ---- program zpětně a záznamy ----

    /** [chci] = začátek pořadu, na kterém má stát výběr, když v tom dni je. [odklad] = kolem dne se třeba jen projde. */
    private fun otevriDen(s: Tv.Stanice, poledne: Long, chci: Long = 0, odklad: Long = 0) {
        val d = Den(s, poledne, chci)
        den = d
        dotazDne?.zrus(); dotazDne = null
        hodiny.removeCallbacks(nacteniDne)
        val mam = dny["${s.id} ${Zaznamy.datum(poledne)}"]?.takeIf { SystemClock.elapsedRealtime() - it.first < (if (d.zpet == 0) 5 else 60) * 60_000L }
        if (mam != null) napln(d, mam.second) else hodiny.postDelayed(nacteniDne, odklad)
        kresli()
    }

    private fun napln(d: Den, p: List<Zaznamy.Porad>) {
        d.porady = p
        d.vybrany = p.indexOfFirst { it.od == d.chci }.let { if (it >= 0) it else Zaznamy.prvniVyber(p, d.zpet, Zaznamy.ted()) }
    }

    /**
     * Odpověď na den, ze kterého se mezitím odešlo, se zahodí. Když už je den vidět a jen se obnovuje, výběr zůstane,
     * kde je, a při chybě zůstane i starý program.
     */
    private fun nactiDen() {
        val d = den ?: return
        val klic = "${d.s.id} ${Zaznamy.datum(d.poledne)}"
        val c = applicationContext
        val q = Tv.Dotaz()
        dotazDne = q
        q.spust {
            val v: Any = try { Zaznamy.den(c, d.s, d.poledne, q) } catch (e: Exception) { e }
            runOnUiThread {
                if (dotazDne !== q) return@runOnUiThread
                dotazDne = null
                @Suppress("UNCHECKED_CAST")
                if (v is Exception) d.chyba = Tv.proc(v).replaceFirstChar { it.uppercase() } else (v as List<Zaznamy.Porad>).let {
                    dny[klic] = SystemClock.elapsedRealtime() to it
                    d.porady?.getOrNull(d.vybrany)?.let { x -> d.chci = x.od }
                    napln(d, it)
                }
                if (den === d) kresli()
            }
        }
    }

    private fun pustZaznam(s: Tv.Stanice, x: Zaznamy.Porad, poledne: Long) {
        // Napřed zavřít, co hraje: jinak by se místo v živém vysílání zapsalo jako místo v tomhle pořadu.
        zavri(); hraje = false
        naladena = s; den = null; seznamOtevreny = false; opraveno = 0L
        zaznam = Zaznam(x, poledne, Zaznamy.mista(Volby(this).tvRozkoukane).firstOrNull { it.idec == x.idec }?.misto ?: 0L)
        zacni(hned = true)
    }

    /** Zpátky do programu, odkud se pořad pustil. Pod ním běží živě stanice, na které byl. */
    private fun konecZaznamu() {
        val z = zaznam ?: return
        val s = naladena
        pust(s, hned = true)
        seznamOtevreny = true
        otevriDen(s, z.poledne, z.porad.od)
    }

    /** Volat, dokud přehrávač ještě je. Co nezačalo hrát, místo nezmění. */
    private fun ulozMisto() {
        val z = zaznam ?: return
        val exo = p ?: return
        if (!hraje) return
        z.odkud = posunNa ?: exo.currentPosition
        val volby = Volby(this)
        volby.tvRozkoukane = Zaznamy.text(Zaznamy.zapamatuj(Zaznamy.mista(volby.tvRozkoukane), z.porad.idec, z.odkud, exo.duration.coerceAtLeast(0)))
    }

    private fun posun(vpred: Boolean, opakovani: Int) {
        val exo = p?.takeIf { hraje } ?: return
        val delka = exo.duration.takeIf { it > 0 } ?: return
        posunNa = ((posunNa ?: exo.currentPosition) + Zaznamy.skok(vpred, opakovani)).coerceIn(0, maxOf(0, delka - 5_000))
        hodiny.removeCallbacks(posun)
        hodiny.postDelayed(posun, posunMs)
        pripomen()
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

    /** Živá stanice. */
    private fun pust(s: Tv.Stanice, hned: Boolean = false) {
        ulozMisto()
        zaznam = null
        naladena = s
        zacni(hned)
    }

    /** Naladí, co je vybrané: živou stanici [naladena], nebo pořad [zaznam] z jejího archivu. */
    private fun zacni(hned: Boolean) {
        val s = naladena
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
        val z = zaznam
        fun najdi(chranene: Boolean) = if (z != null) Zaznamy.vysilani(c, z.porad.idec, chranene, d) else if (chranene) Tv.chranene(c, s, d) else Tv.vysilani(c, s, d)
        d.spust {
            // Chráněná adresa nejde zjistit: ve stejném dotazu se hned zeptá na obyčejnou. Dva dotazy vedle sebe neběží.
            var bezOchrany: String? = null
            var v: Any = try { najdi(chci) } catch (e: Exception) { e }
            // Bez internetu by druhý dotaz jen prodloužil čekání na stejnou chybu.
            if (chci && v is Exception && !d.zruseny && !Tv.bezSite(v) && v !is Zaznamy.JesteBeziException) { bezOchrany = Tv.proc(v); v = try { najdi(false) } catch (e: Exception) { e } }
            runOnUiThread {
                if (dotaz === d) dotaz = null
                if (ceka) { ceka = false; hodiny.removeCallbacks(nacteni); if (videt) nacti() }
                // Stanice, která teď nevysílá, odpoví ČT všelijak. Důvod z programu je srozumitelnější než její chyba.
                else if (moje == cislo) {
                    if (bezOchrany != null) ochranaNejde = bezOchrany
                    if (v is Tv.Vysilani) hraj(v, moje, chci && bezOchrany == null)
                    else if (v is Zaznamy.JesteBeziException) pust(s, hned = true)
                    else chyba(if (z == null && mlci(s)) "${s.jmeno} teď podle programu nevysílá" else Tv.proc(v as Exception))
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
            override fun onPlaybackStateChanged(s: Int) { if (s == Player.STATE_ENDED && moje == cislo) { if (zaznam != null) konecZaznamu() else poChybe("přenos skončil") } }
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
        zaznam?.odkud?.let { if (it > 0) exo.seekTo(it) }
        exo.prepare()
        p = exo
    }

    /**
     * Chráněné vysílání spadlo. Nejdřív se zkusí, co má smysl zkoušet chráněně dál (nižší kvalita, když licence nestačí
     * na nejvyšší; druhá adresa, když první nejde načíst). Když už nic nezbývá, hraje se obyčejné vysílání a v seznamu
     * je napsané proč. Výpadek sítě za ochranu nemůže: poprvé se jen zeptá ČT znovu, pořád chráněně.
     */
    private fun poChybeChraneneho(e: PlaybackException, v: Tv.Vysilani, jak: Tv.Zpusob) {
        ulozMisto()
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
        if (!naladena.plus && zaznam == null) Volby(this).tvStanice = naladena.id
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

    private fun zavri() { ulozMisto(); posunNa = null; hodiny.removeCallbacks(posun); p?.let { it.release(); uvolneno++; hlas?.invoke("tv-") }; p = null; sLicenci = false }

    private fun ramecek(vybrane: Boolean): android.graphics.drawable.Drawable? = if (styl) (if (vybrane) Zarici(vzhled, 20, Vzhled.KARTA) else null) else GradientDrawable().apply {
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
        if (styl) return kresliNovySeznam(p)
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
        posunNaRadek(vybranyRadek)
    }

    /** Vybraný řádek musí být vidět, i když je přenosů víc, než se vejde. */
    private fun posunNaRadek(r: View?) { r?.let { posuv.post { posuv.smoothScrollTo(0, (r.top - posuv.height / 3).coerceAtLeast(0)) } } }

    private fun kresliNovySeznam(p: List<Polozka>) {
        val v = vzhled
        hlavickaSeznamu.text = "Stanice"
        var oddil = ""
        var vybranyRadek: View? = null
        for (x in p) {
            if (x.oddil != oddil) { oddil = x.oddil; radkySeznamu.addView(v.text(27, Vzhled.DATUM, co = oddil), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = v.px(20); leftMargin = v.px(30); bottomMargin = v.px(4) }) }
            // Krátký stav stojí vpravo vedle jména, věta o ochraně nebo o prima+ potřebuje vlastní řádek.
            val vpravo = x.stav.length in 1..KRATKY_STAV
            val radek = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(v.px(30), v.px(11), v.px(26), v.px(14))
                background = ramecek(x.vybrana)
                addView(LinearLayout(context).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(v.text(if (x.oddil.isEmpty()) 37 else 31, if (x.tlumena) POPISEK else Vzhled.BILA, true, x.nadpis).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                    if (vpravo) addView(v.text(24, Vzhled.JANTAR, co = x.stav), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { leftMargin = v.px(16) })
                })
                for ((t, barva) in listOf((if (vpravo) "" else x.stav) to Vzhled.JANTAR, x.prvni to Vzhled.TLUMENA)) if (t.isNotEmpty())
                    addView(v.text(25, barva, co = t).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = v.px(1) })
            }
            radkySeznamu.addView(radek, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = v.px(if (radkySeznamu.childCount == 0) 0 else 6) })
            if (x.vybrana) { vybranyRadek = radek; ukazVelke(x.id, x.nadpis, x.prvni, x.druhy) }
        }
        posunNaRadek(vybranyRadek)
    }

    /** Řádky programu dne, které jsou vidět. [Polozka.stav] je čas začátku. */
    private fun radkyDne(d: Den): List<Polozka> {
        val ted = Zaznamy.ted()
        val p = d.porady.orEmpty()
        val mista = Zaznamy.mista(Volby(this).tvRozkoukane)
        return Zaznamy.okno(p.size, d.vybrany, RADKU_DNE).map { i ->
            val stav = Zaznamy.stav(p[i], ted)
            Polozka("$i", "", p[i].nazev, when {
                stav == Zaznamy.Stav.BEZI -> "právě běží, OK naladí živě"
                stav == Zaznamy.Stav.ARCHIV -> mista.firstOrNull { it.idec == p[i].idec }?.let(Zaznamy::popisMista).orEmpty()
                // Na takový pořad šipky nedojdou. Výběr na něm zůstane, jen když mezitím skončil.
                i == d.vybrany -> if (stav == Zaznamy.Stav.NENI) "skončil, ČT záznam zatím nemá, OK zkusí znovu" else "ještě nezačal"
                else -> "" },
                "", Zaznamy.hodina(p[i].od), i == d.vybrany, tlumena = !Zaznamy.jdePustit(p[i], ted))
        }
    }

    private fun kresliDen(d: Den) {
        val v = vzhled
        val r = if (d.vybrany < 0) emptyList() else radkyDne(d)
        val kdy = (if (d.zpet < Zaznamy.DNI) "◄   " else "") + Zaznamy.jmenoDne(d.zpet, Zaznamy.ted()) + if (d.zpet > 0) "   ►" else ""
        val zprava = when { d.porady != null -> if (r.isEmpty()) NIC else ""; d.chyba.isNotEmpty() -> "${d.chyba}. OK zkusí znovu."; else -> "Načítám program…" }
        val otisk = "den ${d.s.id} $kdy $zprava\n" + r.joinToString("\n") { listOf(it.nadpis, it.prvni, it.stav, it.vybrana, it.tlumena).joinToString("|") }
        if (otisk == nakresleno) return
        nakresleno = otisk
        radkySeznamu.removeAllViews()
        if (styl) {
            hlavickaSeznamu.text = d.s.jmeno
            val x = r.firstOrNull { it.vybrana }
            if (x == null) ukazVelke("den ${d.s.id}", d.s.jmeno, zprava, "") else ukazVelke("den ${d.s.id} ${d.zpet} ${x.id}", x.nadpis, "${Zaznamy.jmenoDne(d.zpet, Zaznamy.ted())} v ${x.stav}", x.prvni)
        } else radkySeznamu.addView(v.text(38, SVETLA, true, d.s.jmeno))
        radkySeznamu.addView(v.text(30, Vzhled.JANTAR, co = kdy), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = v.px(4); bottomMargin = v.px(18); leftMargin = v.px(if (styl) 30 else 0) })
        if (zprava.isNotEmpty() && !styl) radkySeznamu.addView(v.text(30, VEDLEJSI, co = zprava))
        for (x in r) radkySeznamu.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(v.px(20), v.px(10), v.px(20), v.px(12))
            background = if (x.vybrana) ramecek(true) else null
            val barva = if (x.tlumena) POPISEK else if (styl) Vzhled.BILA else SVETLA
            addView(v.text(28, if (x.tlumena) POPISEK else VEDLEJSI, co = x.stav), LinearLayout.LayoutParams(v.px(92), WRAP_CONTENT))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(v.text(30, barva, !x.tlumena, x.nadpis).apply { maxLines = if (x.vybrana) 2 else 1; ellipsize = android.text.TextUtils.TruncateAt.END })
                if (x.prvni.isNotEmpty()) addView(v.text(22, Vzhled.JANTAR, co = x.prvni).apply { maxLines = 1 })
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = v.px(4) })
        posuv.scrollTo(0, 0)
    }

    /** Pruh dole u záznamu: co hraje, kde se je a jak se to ovládá. */
    private fun kresliPruhZaznamu(z: Zaznam) {
        val exo = p
        val delka = exo?.duration?.takeIf { it > 0 } ?: 0L
        val misto = posunNa ?: exo?.currentPosition ?: 0L
        pisJmeno(z.porad.nazev)
        pisPodJmenem(if (!hraje) "Načítám záznam…" else "${if (exo?.playWhenReady == false) "Pozastaveno" else "Záznam"}  ·  ${naladena.jmeno}, ${Zaznamy.jmenoDne(z.zpet, Zaznamy.ted())} v ${Zaznamy.hodina(z.porad.od)}", hraje)
        potom.text = Zaznamy.cas(misto) + (if (delka > 0) " z ${Zaznamy.cas(delka)}" else "") + "      OK ${if (exo?.playWhenReady == false) "pokračovat" else "pauza"}      ◄ ► posun      Zpět na program"
        potom.visibility = if (hraje) View.VISIBLE else View.GONE
        drahaPrubehu.visibility = if (hraje && delka > 0) View.VISIBLE else View.GONE
        prubeh.scaleX = if (delka > 0) (misto.toFloat() / delka).coerceIn(0f, 1f) else 0f
    }

    private fun kresli() {
        val s = naladena
        val z = zaznam
        val chyba = nejde
        val ted = System.currentTimeMillis()
        val r = program[s.id]
        val (prvni, druhy) = Tv.popis(r, ted)
        // Na stanici je jen cedule: pruh zůstane a řekne proč. Jinak po naladění sám zmizí.
        val jenCedule = z == null && hraje && Tv.aktualni(r, ted)?.ted?.hratelny == false
        if (z == null) pisJmeno(s.jmeno)
        cas.text = SimpleDateFormat("H:mm", Locale.ROOT).format(Date(ted))
        if (z == null) pisPodJmenem(when { !hraje -> "Ladím…"; prvni.isNotEmpty() -> prvni; else -> "OK stanice      ▲ ▼ přepnout" }, hraje && prvni.isNotEmpty())
        potom.text = druhy
        potom.visibility = if (hraje && druhy.isNotEmpty()) View.VISIBLE else View.GONE
        val kolik = Tv.prubeh(r, ted)
        drahaPrubehu.visibility = if (hraje && kolik != null) View.VISIBLE else View.GONE
        prubeh.scaleX = kolik ?: 0f
        if (z != null) kresliPruhZaznamu(z)
        val stoji = z != null && p?.playWhenReady == false
        // Pruh je vidět, dokud se ladí, a pak ještě chvíli. Přes seznam ani přes chybu se nekreslí.
        panel.visibility = if (chyba == null && !seznamOtevreny && (!hraje || jenCedule || stoji || SystemClock.elapsedRealtime() < panelDo)) View.VISIBLE else View.GONE
        // Čas záznamu běží po vteřinách, jen dokud je pruh vidět.
        hodiny.removeCallbacks(vterina)
        if (z != null && hraje && videt && panel.visibility == View.VISIBLE) hodiny.postDelayed(vterina, 1_000)

        seznam.visibility = if (seznamOtevreny) View.VISIBLE else View.GONE
        roh?.visibility = if (panel.visibility == View.VISIBLE || seznamOtevreny) View.VISIBLE else View.GONE
        if (!seznamOtevreny) velkePatri = ""
        val d = den
        napoveda.text = if (d != null) NAPOVEDA_DNE else NAPOVEDA_STANIC
        if (!seznamOtevreny) nakresleno = "" else if (d != null) kresliDen(d) else kresliSeznam()

        karta.visibility = if (chyba != null && !seznamOtevreny) View.VISIBLE else View.GONE
        kartaJmeno.text = z?.porad?.nazev ?: s.jmeno
        moznosti[1].text = if (z != null) ZPATKY else MOZNOSTI[1]
        duvod.text = chyba.orEmpty()
        for (i in moznosti.indices) moznosti[i].background = ramecek(i == volba)
    }
}
