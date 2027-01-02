package cz.fuki.kino

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.SpannableString
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Vlastní plocha podle návrhu 4b: video, lístky ve skle, hodiny, počasí a dnešní události.
 * O stránku níž je rozkoukané a nové z Plexu. Funguje i bez internetu a bez připojeného čehokoli.
 */
class Plocha : Platno() {
    private lateinit var v: Vzhled
    private lateinit var volby: Volby
    private lateinit var plex: Plex
    private lateinit var obrazky: Obrazky
    internal lateinit var video: VideoPozadi
    private lateinit var fotka: ImageView
    private lateinit var obsah: FrameLayout
    private lateinit var listky: LinearLayout
    private lateinit var rady: LinearLayout
    private lateinit var hodiny: TextView
    private lateinit var datum: TextView
    private lateinit var pocasi: TextView
    /** Malé značky vlevo od hodin: nová verze, nový vzkaz, přibylo v nákupu. */
    internal lateinit var znamky: LinearLayout
    private lateinit var odpocet: TextView
    private lateinit var panel: LinearLayout
    /** Vzhled „Promítání“, viz [Promitani]: velké jméno lístku, věta pod ním, světlo podle videa a sklo karty Dnes. */
    internal lateinit var napis: Napis
    internal lateinit var veta: TextView
    internal lateinit var dodatek: TextView
    internal lateinit var svetlo: Svetlo
    private lateinit var podJmenem: LinearLayout
    internal lateinit var rozevreni: Rozevreni
    private val skloDnes by lazy { SkloVidea(v, v.px(96), v.px(64), resources.displayMetrics.widthPixels, vyska) }
    private val tmaveSklo by lazy { v.sklo(28) }
    private var promitani: Boolean? = null
    private var den: Dnes.Den? = null
    private var videoVidet: String? = null
    private var program: Map<String, Tv.Radek> = emptyMap()
    private var jmenaAplikaci = emptyList<String>()
    private var teploty = emptyList<Teploty.Udaj>()
    private var vybranyTitul: Titul? = null
    private var uvod: Uvod? = null
    /** Karta s novinkami po nové verzi. Null = není co ukázat nebo už ji člověk zavřel. */
    private var novinky: View? = null
    /** Pro zkoušky: karta čeká na zavření, a jestli je zrovna na plátně (v klidu a ve tmě se schovává). */
    internal val novinkyVidet get() = novinky != null
    internal val novinkyNaPlatne get() = novinky?.visibility == View.VISIBLE
    private lateinit var koren: FrameLayout
    /** Řada „Stihnu do…“: nadpis, karta s časem a plakáty za ní. */
    private class RadaStihnu(val nadpis: TextView, val karta: KartaCasu, val pas: LinearLayout)
    private var radaStihnu: RadaStihnu? = null
    internal var vyberCasu: VyberCasu? = null
        private set
    private lateinit var dnes: LinearLayout
    private lateinit var napoveda: TextView
    private lateinit var nazev: TextView
    private lateinit var radek: TextView
    private lateinit var popis: TextView
    /** Pozadí nad řadami filmů: tma jako dřív, nebo barvy vybraného plakátu, viz [Styl]. */
    private lateinit var tmaFilmu: View
    internal lateinit var barvaFilmu: BarvaFilmu
    private lateinit var hlavaFilmu: LinearLayout
    private val casovac = Handler(Looper.getMainLooper())
    private val prace = Executors.newSingleThreadExecutor()
    /** Procházení velké knihovny trvá, ostatní obnovy na něj nesmějí čekat. */
    private val hledani = Executors.newSingleThreadExecutor()
    private val hledaSe = java.util.concurrent.atomic.AtomicBoolean()
    private var vyska = 0
    private var strana = 0
    internal var vKlidu = false
        private set
    private var ukazaneListky: Pair<List<Listek>, Podoba>? = null
    /** Video, které si Fuki pustil z nastavení. Dokud nesáhne na ovladač, lístek ho svým videem nepřebije. */
    private var ukazka: Uri? = null
    /** Od kterého lístku začíná řada velkých. Ostatní jsou útržky, viz [Podoba.velkych]. */
    private var odVelkych = 0
    /** Sklo pod lístky. Odstín má z Nastavení → Plocha a aplikace → Vzhled plochy. */
    internal lateinit var pruh: HorizontalScrollView
    private var otevrena = 0L
    /** Plocha není na plátně. Nový pokyn pro zastavenou plochu přijde dřív než její nový start. */
    private var zastavena = true
    /** Od kdy je plocha po posledním otevření vidět a má ovladač. Na rozdíl od [naPopredi] ji krátká pauza nevynuluje. */
    private var vpreduOd = 0L
    /** Kdy plocha naposledy ustoupila do pozadí. 0 = je vpředu. */
    private var pauzaOd = 0L
    /** Číslo samočinného otevření po zapnutí, které má plocha potvrdit. 0 = otevřel ji člověk. */
    private var pokus = 0L

    private val tik = object : Runnable {
        override fun run() {
            val ted = Date()
            hodiny.text = SimpleDateFormat("H:mm", CESKY).format(ted)
            datum.text = SimpleDateFormat("EEEE d. MMMM", CESKY).format(ted)
            odpocet.text = if (volby.vanoce) Vanoce.veta().orEmpty() else ""
            odpocet.visibility = if (odpocet.text.isEmpty()) View.GONE else View.VISIBLE
            noc.text = hodiny.text
            napisRadek()
            procistiStihnu()
            vyberCasu?.obnov()
            // Teploty stárnou, s každou minutou se čtou znovu. I konec pořadu v televizi se mění s časem.
            zmerTeploty()
            napisVetu()
            casovac.postDelayed(this, 60_000 - System.currentTimeMillis() % 60_000)
        }
    }
    private val pravidelne = object : Runnable { override fun run() { nactiNovinky(); casovac.postDelayed(this, TimeUnit.MINUTES.toMillis(15)) } }
    /** Síť bývá hlášená o chvilku dřív, než se přes ni opravdu dá ptát. Proto dvakrát. */
    private val internet by lazy { Internet(this) { Zaznam.pis(this, "internet naběhl"); for (za in listOf(1_500L, 20_000L)) casovac.postDelayed({ nactiNovinky() }, za) } }
    private val uklidnit = Runnable { klid(true) }
    private val zhasnout = Runnable { zhasni(true) }
    private lateinit var noc: TextView
    internal var zhasnuto = false
        private set(ano) { field = ano; tma = ano }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        pokus = intent?.getLongExtra(PoZapnuti.POKUS, 0) ?: 0
        // Kdo Kino právě udělal hlavní plochou, má pod ním ještě tu, kterou si předtím otevřel jako aplikaci.
        // Zničenou ne: tu nahradila tahle po změně nastavení systému (při startu projektoru běžně) a pro Android jsou obě
        // jedna a táž, takže by zavřela sama sebe.
        ziva?.get()?.takeIf { it !== this && !it.isFinishing && !it.isDestroyed }?.finish()
        ziva = java.lang.ref.WeakReference(this)
        if (Pojistka.spadlaOpakovane(this)) {
            val proc = Pojistka.proc(this)
            Zaznam.pis(this, "pojistka: místo plochy nastavení ($proc)")
            startActivity(Intent(this, Obrazovka::class.java).putExtra(Pojistka.PROC, proc))
            return finish()
        }
        v = Vzhled(this)
        volby = Volby(this)
        plex = Plex(Kino.sit(this), volby)
        obrazky = Obrazky(plex::obrazek)
        vyska = resources.displayMetrics.heightPixels
        setContentView(sestav())
        Kino.naplanuj(applicationContext)
        listky.viewTreeObserver.addOnGlobalFocusChangeListener { _, novy -> novy?.let(::vybrano) }
    }

    private fun sestav(): View {
        koren = FrameLayout(this).apply { clipChildren = false; setBackgroundColor(Color.BLACK) }
        video = VideoPozadi(this).apply { videtVideo = { obarvi(Video.popis(it.lastPathSegment.orEmpty())) } }
        svetlo = Svetlo(this)
        fotka = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; alpha = 0f }
        koren.addView(video, MATCH_PARENT, MATCH_PARENT)
        koren.addView(fotka, MATCH_PARENT, MATCH_PARENT)
        // Ztmavení dole pod lístky a nahoře pod hodinami, aby šlo číst na každém videu.
        koren.addView(View(this).apply { background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(0xB0000000.toInt(), 0x30000000, 0, 0)) }, MATCH_PARENT, MATCH_PARENT)
        koren.addView(View(this).apply { background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x90000000.toInt(), 0)) }, MATCH_PARENT, v.px(340))
        // Pravý horní roh je místo pro hodiny a počasí, musí být čitelný i přes světlé video. Vrstva je vysoká jako celé
        // ztmavení: nižší ho dole usekla a na světlém videu byla vidět čára.
        koren.addView(View(this).apply { background = GradientDrawable().apply { gradientType = GradientDrawable.RADIAL_GRADIENT; gradientRadius = v.px(1150).toFloat(); setGradientCenter(1f, 0f); colors = intArrayOf(0xB8000000.toInt(), 0x70000000, 0) } },
            FrameLayout.LayoutParams(v.px(1400), v.px(1150), Gravity.TOP or Gravity.END))

        koren.addView(svetlo, MATCH_PARENT, MATCH_PARENT)
        obsah = FrameLayout(this).apply { clipChildren = false; clipToPadding = false }
        koren.addView(obsah, FrameLayout.LayoutParams(MATCH_PARENT, vyska * 2))
        obsah.addView(prvniStrana(), FrameLayout.LayoutParams(MATCH_PARENT, vyska))
        obsah.addView(druhaStrana(), FrameLayout.LayoutParams(MATCH_PARENT, vyska).apply { topMargin = vyska })

        hodiny = v.text(96, Vzhled.BILA, true)
        datum = v.text(32, Vzhled.DATUM)
        pocasi = v.text(28, Vzhled.BILA)
        odpocet = v.text(28, Vzhled.JANTAR).apply { visibility = View.GONE }
        panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
            znamky = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
            addView(LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL; addView(znamky); addView(hodiny) }, mezera())
            addView(datum, mezera(nahore = 10)); addView(pocasi, mezera(nahore = 14)); addView(odpocet, mezera(nahore = 14))
        }
        koren.addView(panel, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.END).apply { topMargin = v.px(64); rightMargin = v.px(96) })
        rozevreni = Rozevreni(this, v)
        koren.addView(rozevreni, MATCH_PARENT, MATCH_PARENT)
        // Novinky jsou pod tmou i pod úvodem: zhasnutá plocha je černá celá a po úvodu se ukážou samy.
        Novinky.neprectene(this).takeIf { it.isNotEmpty() }?.let { nove -> novinky = Novinky.karta(this, v, nove) { zavriNovinky() }.also { koren.addView(it, MATCH_PARENT, MATCH_PARENT) } }
        noc = v.text(150, NOC).apply { setBackgroundColor(Color.BLACK); gravity = Gravity.CENTER; setShadowLayer(0f, 0f, 0f, 0); alpha = 0f; visibility = View.GONE }
        koren.addView(noc, MATCH_PARENT, MATCH_PARENT)
        if (Uvod.maSeUkazat(this)) uvod = Uvod(this, v).also { koren.addView(it, MATCH_PARENT, MATCH_PARENT) }
        return koren
    }

    private fun prvniStrana() = FrameLayout(this).apply {
        clipChildren = false
        napis = Napis(context, v)
        addView(napis, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.BOTTOM or Gravity.START).apply { leftMargin = v.px(96 - Napis.OKRAJ); bottomMargin = v.px(PATA_JMENA - Napis.OKRAJ) })
        veta = v.text(38, Vzhled.BILA, true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END; maxWidth = v.px(1150) }
        dodatek = v.text(30, Vzhled.TLUMENA).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END; maxWidth = v.px(520) }
        podJmenem = LinearLayout(context).apply { gravity = Gravity.BOTTOM; addView(veta); addView(dodatek) }
        addView(podJmenem, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.BOTTOM or Gravity.START).apply { leftMargin = v.px(98); bottomMargin = v.px(354) })
        listky = LinearLayout(context).apply { clipChildren = false; clipToPadding = false; setPadding(v.px(34), v.px(32), v.px(34), v.px(32)) }
        val posuv = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = false
            isFocusable = false
            clipToPadding = false
            overScrollMode = View.OVER_SCROLL_NEVER
            background = v.sklo()
            clipToOutline = true
            addView(listky, WRAP_CONTENT, WRAP_CONTENT)
        }
        pruh = posuv
        addView(posuv, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.BOTTOM or Gravity.START).apply { leftMargin = v.px(96); rightMargin = v.px(96); bottomMargin = v.px(92) })
        dnes = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE; background = v.sklo(28); setPadding(v.px(32), v.px(24), v.px(36), v.px(26)) }
        addView(dnes, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.START).apply { leftMargin = v.px(96); topMargin = v.px(64) })
        napoveda = v.text(24, Vzhled.TLUMENA, co = "").apply { visibility = View.GONE; maxLines = 1; ellipsize = TextUtils.TruncateAt.END; maxWidth = v.px(1600) }
        addView(napoveda, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.BOTTOM or Gravity.START).apply { leftMargin = v.px(130); bottomMargin = v.px(44) })
    }

    private fun druhaStrana() = FrameLayout(this).apply {
        clipChildren = false
        nazev = v.text(64, Vzhled.BILA, true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        radek = v.text(30, Vzhled.DATUM).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        popis = v.text(28, Vzhled.BILA).apply { ellipsize = TextUtils.TruncateAt.END; setLineSpacing(0f, 1.3f) }
        // Pozadí z Plexu bývá světlé: vlevo a dole přitmavit, aby šlo číst.
        tmaFilmu = View(context).apply { background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0xC8000000.toInt(), 0x98000000.toInt(), 0x80000000.toInt())) }
        barvaFilmu = BarvaFilmu(context)
        addView(tmaFilmu, MATCH_PARENT, MATCH_PARENT)
        addView(barvaFilmu, MATCH_PARENT, MATCH_PARENT)
        hlavaFilmu = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(nazev); addView(radek, mezera(nahore = 14)); addView(popis, mezera(nahore = 16))
        }
        addView(hlavaFilmu, FrameLayout.LayoutParams(v.px(1100), WRAP_CONTENT).apply { leftMargin = v.px(96); topMargin = v.px(NAHORE) })
        rady = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; clipChildren = false }
        addView(rady, MATCH_PARENT, 0)
    }

    private fun mezera(nahore: Int = 0, vpravo: Int = 0) = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = v.px(nahore); rightMargin = v.px(vpravo) }

    override fun onStart() {
        super.onStart()
        zastavena = false
        if (isFinishing) return
        otevrena = android.os.SystemClock.uptimeMillis()
        Domu.spusteno = 0
        Domu.nechat = false
        // Lístek TV přibude po aktualizaci sám, jednou.
        Tv.nabidni(this)
        nakresliListky()
        nastavPromitani()
        if (promitani == true) jmena.spust()
        cerstveTeploty()
        if (strana == 0) ukazOdlozene()
        video.stoji = false
        video.stridani = volby.stridani
        video.zvuk = volby.zvuk
        video.plynule = volby.plynule
        video.nahodne = volby.videaNahodne
        video.nastav(Kino.naPlochu(this))
        // Nastavení → Pozadí a videa → Videa → Přehrát na ploše: tohle video hraje hned, i kdyby bylo vypnuté. Jednou.
        ukazka = ukazat
        ukazat = null
        ukazka?.let { video.ukazka(it) }
        // První výběr a návrat z jiné aplikace nehlásí změnu výběru, video k lístku by se nepustilo.
        listky.post { if (currentFocus == null) listky.getChildAt(0)?.requestFocusFromTouch(); currentFocus?.let(::vybrano) }
        tik.run()
        pravidelne.run()
        internet.hlidej()
        hlidejKlid()
        // Číslo pokusu platné teď. Kdyby ho časovač četl až při doběhnutí, potvrdil by i pokus, který přišel později.
        val cislo = pokus
        casovac.postDelayed({ Pojistka.vporadku(this); PoZapnuti.povedloSe(this, cislo) }, drziMs)
    }

    /** OK na lístku: útržek se utrhne a z lístku vyroste karta přes celé plátno. Spouští se za ní, necelou půlvteřinu po stisku. */
    private fun spustZ(w: ListekView) {
        if (promitani != true || w.width == 0) return spust(w.listek)
        if (rozevreni.drzi) return
        // Pojistky z minulého otevření patřily jemu. Tuhle kartu by zavřely uprostřed a nic by se nespustilo.
        casovac.removeCallbacks(nestihlo); casovac.removeCallbacks(uklidit)
        val l = w.listek
        val vlastni = l.druh in VLASTNI
        val m = IntArray(2).also(w::getLocationInWindow); val n = IntArray(2).also(koren::getLocationInWindow)
        val x = (m[0] - n[0]).toFloat(); val y = (m[1] - n[1]).toFloat()
        w.utrhni()
        rozevreni.otevri(android.graphics.RectF(x, y, x + w.width * w.scaleX, y + w.height * w.scaleY), if (vlastni) "" else l.jmeno) {
            // Domů, zhasnutí projektoru nebo jiná obrazovka mezitím: co si člověk už nepřeje, to se neotevře.
            if (zastavena || isFinishing || naPopredi == 0L) return@otevri rozevreni.schovej()
            if (vlastni) Platno.zListkuV = android.os.SystemClock.uptimeMillis()
            spust(l, android.app.ActivityOptions.makeCustomAnimation(this, 0, 0).toBundle())
            // Aplikace, která se neotevřela ani po chvíli, nesmí nechat plochu zakrytou.
            if (rozevreni.drzi) casovac.postDelayed(nestihlo, cekaMs)
        }
    }
    /** Karta se vrátí do lístku. Pojistka ji odklidí, i kdyby se pohyb z jakéhokoli důvodu nerozběhl: nic nesmí zůstat zakryté. */
    private fun odkryj() {
        casovac.removeCallbacks(nestihlo)
        zacelListky()
        if (!rozevreni.drzi) return
        rozevreni.schovej()
        casovac.postDelayed(uklidit, 1_200)
    }
    private val nestihlo = Runnable { if (naPopredi != 0L) odkryj() }
    private val uklidit = Runnable { if (!rozevreni.drzi) rozevreni.zhasni() }
    private fun zacelListky() { for (i in 0 until listky.childCount) (listky.getChildAt(i) as ListekView).zacel() }

    private fun spust(l: Listek, jak: Bundle? = null) {
        // Televize potřebuje dekodér hned. Pozadí se proto zavře před jejím otevřením, ne až plocha zmizí z plátna.
        if (l.druh == "tv") video.stoji = true
        Spousteni.spust(this, l, jak)?.let { t ->
            odkryj()
            if (!zhasnuto) video.stoji = false
            Toast.makeText(this, "${l.jmeno}: $t", Toast.LENGTH_LONG).show()
        }
    }

    /** Kdo se z televize vrátí dřív, než plocha stihla zmizet, nedostane nový start. Pozadí se proto pouští i tady. */
    override fun onResume() {
        super.onResume()
        naPopredi = android.os.SystemClock.uptimeMillis()
        if (vpreduOd == 0L) vpreduOd = naPopredi
        pauzaOd = 0
        if (!::obsah.isInitialized) return
        odkryj()
        if (!zhasnuto) video.stoji = false
    }

    /**
     * Po čerstvém zapnutí si Android může myslet, že se ovládá dotykem, a výběr při zobrazení plochy zruší. Žádný lístek
     * by pak nesvítil až do prvního stisku. Výběr se proto vrátí na lístek, na kterém byl.
     */
    override fun onWindowFocusChanged(ano: Boolean) {
        super.onWindowFocusChanged(ano)
        if (!ano || !::obsah.isInitialized) return
        listky.post {
            if (currentFocus == null && strana == 0) (0 until listky.childCount).map(listky::getChildAt).let { l -> l.firstOrNull { (it as ListekView).listek == jmenovany } ?: l.firstOrNull() }?.requestFocusFromTouch()
        }
    }

    override fun onPause() { naPopredi = 0; pauzaOd = android.os.SystemClock.uptimeMillis(); super.onPause() }

    /**
     * Tlačítko Domů: návrat z filmu nechá výběr tam, kde byl. Teprve na otevřené ploše něco udělá: vrátí tam, odkud se
     * přišlo, nebo skočí na začátek, viz [poDomu].
     */
    override fun onNewIntent(z: Intent?) {
        super.onNewIntent(z)
        // Plocha už byla vidět a potvrzení dávno proběhlo: nový samočinný pokus potřebuje vlastní.
        z?.getLongExtra(PoZapnuti.POKUS, 0)?.takeIf { it != 0L }?.let { cislo -> pokus = cislo; casovac.postDelayed({ PoZapnuti.povedloSe(this, cislo) }, drziMs) }
        // Pokyn pro plochu, která je vpředu, ji pozastaví jen na okamžik doručení. Starší pauza znamená, že plocha
        // ustoupila něčemu spuštěnému a teprve se vrací: čas „vidět od“ se bude počítat znovu.
        val ted = android.os.SystemClock.uptimeMillis()
        val bylaVpredu = !zastavena && pauzaOd != 0L && ted - pauzaOd < 250
        if (!bylaVpredu) vpreduOd = 0
        // Návrat odjinud (plocha stála, nebo se právě otevřela) nic dalšího nedělá. Jinak by první Domů ze hry rovnou vrátilo do hry.
        if (!::obsah.isInitialized || zastavena || ted - otevrena < 1_000) return
        // Plocha už je otevřená. Rozhoduje se podle stavu před probuzením.
        val kam = Spousteni.posledni
        val bezi = uvod?.takeIf { !it.konci }
        // Stisk, který přišel dřív, než byla plocha pořádně vidět (dvojí Domů, pomalý start), patří ještě k cestě sem.
        val stisk = z?.getLongExtra(Domu.STISKEM, 0) ?: 0
        val naPlose = bylaVpredu && stisk != 0L && vpreduOd != 0L && stisk - vpreduOd >= DOMU_NEJDRIV_MS
        val co = poDomu(naPlose, vKlidu, bezi != null, novinky != null, vyberCasu != null, volby.domuZpet, kam)
        klid(false)
        hlidejKlid()
        if (rozevreni.drzi) return odkryj()
        when (co) {
            PoDomu.UVOD -> bezi?.zavri()
            PoDomu.NOVINKY -> zavriNovinky()
            // Stejnou cestou jako OK na lístku: Televize potřebuje nejdřív zastavit video na pozadí.
            PoDomu.ZPET -> spust(kam!!)
            PoDomu.ZACATEK -> { zavriVyber(); listky.getChildAt(0)?.requestFocusFromTouch() }
        }
    }

    override fun onStop() {
        super.onStop()
        internet.konec()
        if (!isFinishing && !isChangingConfigurations) HlavniPlocha.prekryto(this)
        zastavena = true
        vpreduOd = 0
        zavriVyber()
        casovac.removeCallbacksAndMessages(null)
        if (!::obsah.isInitialized) return
        // Ze zhasnuté plochy se odchází potichu: video pustí až návrat, ne odchod.
        if (zhasnuto) { zhasnuto = false; noc.animate().cancel(); noc.alpha = 0f; noc.visibility = View.GONE }
        klid(false)
        // Kdo plochu v klidu opustil, tomu nespadla. Jinak by tři rychlá otevření vypadala jako tři pády.
        Pojistka.vporadku(this)
        PoZapnuti.povedloSe(this, pokus)
    }
    override fun onDestroy() { super.onDestroy(); prace.shutdownNow(); hledani.shutdownNow(); mereni.konec(); vety.konec(); jmena.konec(); if (::obrazky.isInitialized) obrazky.konec() }

    private fun nakresliListky() {
        val nove = Spousteni.listky(this)
        // Vzhled se mění v nastavení, tedy mimo plochu. Po návratu se lístky nakreslí znovu, jen když se něco změnilo.
        val podoba = volby.podoba
        if (nove to podoba == ukazaneListky) return
        // Výběr zůstane na lístku, na kterém byl: kdo si podrženým OK změnil Xboxu vstup, nesmí se vrátit na první
        // lístek a dalším OK pustit něco jiného. Lístek se hledá sám; když se změnil (jiný vstup), platí jeho místo.
        val byl = listky.focusedChild?.let { listky.indexOfChild(it) } ?: -1
        val stary = ukazaneListky?.first?.getOrNull(byl)
        ukazaneListky = nove to podoba
        pruh.background = v.sklo(pruh = podoba.pruh)
        // Místo pro utržený útržek se bere z okraje plátna, ne z lístků: ty zůstávají, kde byly. Jinak by šipka dolů
        // z prvního lístku skočila na druhý plakát místo na první.
        listky.setPadding(v.px(34 + podoba.vlevo), v.px(32), v.px(34), v.px(32))
        (pruh.layoutParams as FrameLayout.LayoutParams).leftMargin = v.px(96 - podoba.vlevo)
        listky.removeAllViews()
        odVelkych = 0
        val velkych = podoba.velkych(nove.size)
        for ((i, l) in nove.withIndex()) {
            val ikona = if (l.druh == "app") try { packageManager.getApplicationIcon(l.cil) } catch (e: android.content.pm.PackageManager.NameNotFoundException) { null } else null
            listky.addView(ListekView(this, l, ikona, podoba).apply {
                maly = i >= velkych
                setOnClickListener { spustZ(this) }
                // Podržené OK: nastavení právě tohohle lístku. Kde není co nastavit, zůstává to obyčejné OK.
                setOnLongClickListener { Spousteni.poPodrzeni(l)?.let { kam -> startActivity(Intent(this@Plocha, Obrazovka::class.java).putExtra(Spousteni.KAM, kam).putExtra(Spousteni.KTERY, i)); true } ?: false }
            }, LinearLayout.LayoutParams(v.px(if (i < velkych) podoba.sirka else podoba.utrzek), v.px(podoba.vyska)).apply { if (i < nove.size - 1) rightMargin = v.px(podoba.mezera) })
        }
        val kam = when { byl < 0 -> 0; stary != null && stary in nove -> nove.indexOf(stary); else -> byl.coerceAtMost(nove.size - 1) }
        listky.getChildAt(kam)?.requestFocusFromTouch()
    }

    /**
     * Když se lístky nevejdou vedle sebe, je jich velkých jen pár a ostatní jsou útržky. Dojede-li ovladač na útržek,
     * ten se zvětší a velký na opačném konci řady se zmenší. Vybraný lístek je tak vždycky celý.
     */
    private fun rozdelListky(vybrany: Int) {
        val p = ukazaneListky?.second ?: return
        val pocet = listky.childCount
        val velkych = p.velkych(pocet)
        odVelkych = Podoba.okno(odVelkych, vybrany, velkych, pocet)
        var zmena = false
        for (i in 0 until pocet) (listky.getChildAt(i) as ListekView).let { l ->
            val maly = i !in odVelkych until odVelkych + velkych
            val sirka = v.px(if (maly) p.utrzek else p.sirka)
            if (l.maly != maly || l.layoutParams.width != sirka) { l.maly = maly; l.layoutParams = l.layoutParams.apply { width = sirka }; zmena = true }
        }
        // Hodně velkých lístků se nevejde ani takhle a pruh se posouvá. Kam, se dá spočítat až po rozložení nových
        // šířek: dřív by se počítalo se starými a vybraný lístek by mohl zůstat napůl za okrajem.
        if (zmena) listky.addOnLayoutChangeListener(object : View.OnLayoutChangeListener {
            override fun onLayoutChange(x: View, l: Int, t: Int, r: Int, b: Int, sl: Int, st: Int, sr: Int, sb: Int) {
                listky.removeOnLayoutChangeListener(this)
                val listek = listky.getChildAt(vybrany) ?: return
                // Okraj pruhu zůstává vidět i vedle vybraného lístku: vyčnívá do něj útržek a záře.
                val odkud = listek.left - listky.paddingLeft
                val kam = listek.right + listky.paddingRight
                // Šipka už pruh plynule posouvá podle starých šířek. Tohle ten posun nahradí novým cílem, i když je stejný
                // jako teď: jinak by starý posun doběhl a vybraný lístek nechal bez okraje nebo napůl schovaný.
                pruh.smoothScrollTo(when { odkud < pruh.scrollX -> odkud; kam > pruh.scrollX + pruh.width -> kam - pruh.width; else -> pruh.scrollX }, 0)
            }
        })
    }

    // ---- Promítání: velké jméno lístku, co v něm je a barva podle videa ----

    /** Přepnutí z nastavení platí hned po návratu na plochu, nic se kvůli němu neotvírá znovu. */
    private fun nastavPromitani() {
        val ano = volby.promitani
        if (ano == promitani) return
        promitani = ano
        fun velikost(t: TextView, px: Int) = t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, v.px(px).toFloat())
        velikost(hodiny, if (ano) 150 else 96); velikost(datum, if (ano) 34 else 32); velikost(pocasi, if (ano) 30 else 28)
        datum.setTextColor(if (ano) Vzhled.BILA else Vzhled.DATUM)
        for (w in listOf(napis, podJmenem, svetlo)) w.visibility = if (ano) View.VISIBLE else View.GONE
        dnes.background = if (ano) skloDnes else tmaveSklo
        dnes.setPadding(v.px(32), v.px(24), v.px(36), v.px(26))
        nastavFilmy(ano)
        if (ano) { obarvi(videoVidet); jmenovany?.let { napis.ukaz(it.jmeno); napisVetu() } }
        ukazDnes(den)
    }

    /** Totéž pro filmy: velký název, pod ním menší popis a řádek, a barvy podle plakátu místo jednotné tmy. */
    private fun nastavFilmy(ano: Boolean) {
        tmaFilmu.visibility = if (ano) View.GONE else View.VISIBLE
        barvaFilmu.visibility = if (ano) View.VISIBLE else View.GONE
        nazev.tag = null
        fun velikost(t: TextView, px: Int) = t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, v.px(px).toFloat())
        velikost(nazev, if (ano) NAZEV else 64); velikost(radek, if (ano) 34 else 30)
        radek.setTextColor(if (ano) Vzhled.TLUMENA else Vzhled.DATUM)
        popis.setTextColor(if (ano) 0xFFDCE2E9.toInt() else Vzhled.BILA)
        fun nad(t: View, px: Int) { t.layoutParams = (t.layoutParams as LinearLayout.LayoutParams).apply { topMargin = v.px(px) } }
        nad(radek, if (ano) 2 else 14); nad(popis, if (ano) 10 else 16)
        popis.maxWidth = v.px(1100)
        hlavaFilmu.layoutParams = (hlavaFilmu.layoutParams as FrameLayout.LayoutParams).apply { width = v.px(if (ano) SIRKA_NAZVU else 1100); topMargin = v.px(if (ano) 30 else NAHORE) }
        for (i in 0 until rady.childCount) pas(i).let { p -> for (j in 0 until p.childCount) (p.getChildAt(j) as? Karta)?.styl = ano }
        radkyPopisu()
        vybranaRada = -1
        nazvyRad(0)
        vybranyTitul?.let { pisNazev(it.nazev); napisRadek() }
    }

    /** Popis smí mít jen tolik řádků, kolik se vejde nad nadpis první řady (ten má nad sebou ještě 18). */
    private fun radkyPopisu() {
        val naStrance = minOf(rady.childCount, 2)
        fun nad(t: View) = (t.layoutParams as LinearLayout.LayoutParams).topMargin
        val nahore = (hlavaFilmu.layoutParams as FrameLayout.LayoutParams).topMargin
        // Dlouhý název je menší než [NAZEV]. Počítá se vždycky s velkým, ať řádků popisu není pokaždé jinak.
        val vysNazvu = if (promitani == true) Math.ceil(v.px(NAZEV) * RADEK_PISMA).toInt() else nazev.lineHeight
        val misto = vyska - v.px(40) - v.px(RADA) * naStrance - nahore - vysNazvu - radek.lineHeight - nad(radek) - nad(popis) + v.px(14)
        popis.maxLines = (misto / popis.lineHeight).coerceIn(1, 8)
    }

    private fun pisNazev(co: String) { if (promitani == true) Styl.vejdi(nazev, v, co, NAZEV, 64, SIRKA_NAZVU) else nazev.text = co }

    private var vybranaRada = -1
    /** Řada, ve které ovladač stojí, má nadpis plný, ostatní tlumený. */
    private fun nazvyRad(i: Int) {
        if (vybranaRada == i) return
        vybranaRada = i
        for (n in 0 until rady.childCount) ((rady.getChildAt(n) as LinearLayout).getChildAt(0) as TextView).run {
            val tady = promitani != true || n == i
            typeface = Vzhled.pismo(context, promitani == true && tady)
            setTextColor(if (tady) Vzhled.BILA else Vzhled.TLUMENA)
        }
    }

    /** Barva podle plakátu. Obrázek filmu z Plexu, který je už vidět, pod ní zůstává, dokud nepřijde nový. */
    private fun obarviFilm(t: Titul?, obrazek: Boolean) {
        if (promitani != true) return
        val plakat = (currentFocus as? Plakat)?.takeIf { it.titul == t }?.obrazek?.drawable as? android.graphics.drawable.BitmapDrawable
        barvaFilmu.ukaz(plakat?.bitmap, obrazek)
    }

    private fun obarvi(jmeno: String?) {
        videoVidet = jmeno
        Styl.video = jmeno
        if (promitani != true) return
        skloDnes.obraz(Promitani.obrazek(this, jmeno))
        val nova = Promitani.barva(jmeno)
        if (nova == svetlo.barva) return
        svetlo.barva = nova
        den?.let(::ukazDnes)
    }

    /** Světlo a ztmavení patří k lístkům. Nad filmy a v klidu jen překážejí. */
    private fun rozsvit(ms: Long) { svetlo.animate().alpha(if (strana == 0 && !vKlidu) 1f else 0f).setDuration(ms).start() }

    private var jmenovany: Listek? = null
    private fun ukazJmeno(l: Listek) {
        if (l == jmenovany) return
        jmenovany = l
        if (promitani != true) return
        napis.ukaz(l.jmeno)
        cerstveTeploty()
        napisVetu()
        podJmenem.animate().cancel()
        podJmenem.alpha = 0f
        podJmenem.animate().alpha(1f).setDuration(300).setStartDelay(120).start()
    }

    private fun napisVetu() {
        val l = jmenovany ?: return
        if (promitani != true) return
        val ted = System.currentTimeMillis()
        fun prvni(druh: String) = ukazane.rady.firstOrNull { it.first.druh == druh }?.second?.firstOrNull()
        val s = if (l.druh == "tv") Tv.podleOznaceni(volby.tvStanice, if (volby.tvPrima) Tv.NA_POROVNANI else emptyList()) else null
        val x = Promitani.veta(l, Promitani.Data(prvni("rozkoukane"), prvni("nove"), s?.jmeno.orEmpty(), Tv.popis(program[s?.id], ted), Znamky.doma, jmenaAplikaci, teploty), ted)
        veta.text = x.hlavni
        dodatek.text = x.vedle
        dodatek.setPadding(if (x.hlavni.isEmpty()) 0 else v.px(28), 0, 0, v.px(2))
    }

    /** Čte soubory ovladače, proto mimo hlavní vlákno, a jen když je co ukázat. Na síť ani na nic jiného nečeká. */
    private fun zmerTeploty() { if (promitani == true && jmenovany?.druh == "nastaveni" && !vKlidu) mereni.spust() }
    /** Kolikrát se staré údaje zahodily. Odečet, který začal dřív, už se neukáže. */
    @Volatile private var zahozeno = 0
    private val mereni = Jednou {
        val platne = zahozeno
        val t = Teploty.nacti()
        runOnUiThread { if (platne == zahozeno) { teploty = t; napisVetu() } }
    }

    /** Po návratu, probuzení a novém výběru: číslo z dřívějška by vypadalo jako dnešní. Radši chvilku nic. */
    private fun cerstveTeploty() {
        zahozeno++
        teploty = emptyList()
        napisVetu()
        zmerTeploty()
    }

    private val vety = Jednou { doplnVety() }
    private val jmena = Jednou { napis.priprav(Spousteni.listky(this).map { it.jmeno }) }

    /** Co běží v televizi a jaké aplikace v projektoru jsou. Ptá se jen kvůli lístkům, které na ploše opravdu jsou. Mimo hlavní vlákno. */
    private fun doplnVety() {
        if (!volby.promitani) return
        val druhy = Spousteni.listky(this).map { it.druh }
        val p = if ("tv" in druhy) zkus { Tv.program(this) }?.associateBy { it.stanice.id } else null
        val a = if ("vse" in druhy) SeznamAplikaci.rozdel(Spousteni.aplikace(this), volby.aplikaceHlavni, volby.aplikaceSkryte).let { it.hlavni + it.ostatni }.take(5).map { it.jmeno } else emptyList()
        runOnUiThread { p?.let { program = it }; jmenaAplikaci = a; napisVetu() }
    }

    /** Karta Dnes nad velkým jménem: čas v barvě videa a vedle, co se děje. */
    private fun ukazDnesKratce(u: Dnes.Den) {
        dnes.addView(LinearLayout(this).apply {
            addView(v.text(30, tucne = true, co = u.nadpis))
            if (u.svatek.isNotEmpty()) addView(v.text(28, Vzhled.TLUMENA, co = u.svatek), mezera().apply { leftMargin = v.px(20) })
        })
        val radky = Promitani.dnes(u)
        val casy = radky.map { (cas, _) -> v.text(30, if (cas == "zítra") Vzhled.TLUMENA else svetlo.barva, true, cas) }
        // Časy pod sebou jsou stejně široké, ať názvy začínají v jedné čáře.
        val sirka = casy.filter { it.text.isNotEmpty() }.maxOfOrNull { it.paint.measureText("${it.text}") }?.let { Math.ceil(it.toDouble()).toInt() + v.px(20) } ?: 0
        for ((i, r) in radky.withIndex()) dnes.addView(LinearLayout(this).apply {
            addView(casy[i], LinearLayout.LayoutParams(sirka, WRAP_CONTENT))
            addView(v.text(30, if (r.first.isEmpty() || r.first == "zítra") Vzhled.TLUMENA else Vzhled.BILA, co = r.second).apply { maxLines = 1; maxWidth = v.px(560); ellipsize = TextUtils.TruncateAt.END })
        }, mezera(nahore = if (i == 0) 12 else 8))
    }

    /** Podle toho, co je vybrané, se mění strana, popis i pozadí. */
    private fun vybrano(co: View) {
        if (co is ListekView) listky.indexOfChild(co).takeIf { it >= 0 }?.let(::rozdelListky)
        val t = (co as? Plakat)?.titul
        (co as? Karta)?.let { naRadu(it.rada) }
        naStranu(if (co is Karta) 1 else if (co is ListekView) 0 else return)
        casovac.removeCallbacksAndMessages(SCENA)
        if (co is ListekView) ukazJmeno(co.listek)
        if (co is KartaCasu) return popisCasu()
        if (t != null) {
            vybranyTitul = t; pisNazev(t.nazev); napisRadek(); popis.text = t.popis
            // Film bez vlastního obrázku nesmí zůstat na obrázku toho předchozího.
            if (t.pozadi.isEmpty()) { fotka.tag = null; fotka.animate().alpha(0f).setDuration(300).start() }
            obarviFilm(t, t.pozadi.isNotEmpty() && fotka.alpha > .5f)
            za(250) { obrazky.dej(fotka, Plex.obrazekZ(t, t.pozadi), 1280, 720) { b -> if (strana == 1) { fotka.setImageBitmap(b); fotka.animate().alpha(1f).setDuration(400).start(); obarviFilm(t, true) } } }
        } else {
            fotka.tag = null
            fotka.animate().alpha(0f).setDuration(300).start()
            // Při rychlém přejíždění se video nemění s každým lístkem.
            if (volby.podleKarty && ukazka == null) za(700) { (co as ListekView).listek.let { l -> video.scena(Kino.scena(this, l.cil.takeIf { l.druh == "app" }, l.jmeno, if (l.druh == "hdmi") "HDMI ${l.cil}" else null)) } }
        }
    }

    private fun popisCasu() {
        val cas = Stihnu.cas(volby)
        vybranyTitul = null
        pisNazev(if (cas == null) "Stihnu do…" else "Stihnu do ${Stihnu.slovy(cas)}")
        obarviFilm(null, false)
        radek.text = if (cas == null) "" else when (ukazane.stihnu) {
            Stihnu.Stav.HLEDA -> "Hledám filmy…"
            Stihnu.Stav.CHYBA -> "Plex teď neodpovídá, zkus to za chvíli"
            else -> {
                val ted = Stihnu.ted()
                Stihnu.kolik(filmyStihnu(ukazane).count { Stihnu.vejdeSe(it, cas, ted) }) + if (ukazane.stihnu == Stihnu.Stav.CAST) "  •  část Plexu neodpověděla, může jich být víc" else ""
            }
        }
        popis.text = if (cas == null) "Dej OK a nastav, kdy chceš končit. V řadě se ukážou neviděné a rozkoukané filmy, které do té doby stihneš dokoukat."
            else "Neviděné a rozkoukané filmy, které do té doby stihneš dokoukat. OK změní čas."
        fotka.tag = null
        fotka.animate().alpha(0f).setDuration(300).start()
    }

    private fun napisRadek() {
        val t = vybranyTitul ?: return
        val s = listOfNotNull(t.radek.ifEmpty { null }, if (t.doKonce > 0) Plex.skonci(t.doKonce, Calendar.getInstance()) else null, if ((currentFocus as? Plakat)?.nestihne == true) "už ho nestihneš" else null).joinToString("  •  ")
        radek.text = if (promitani != true) s else SpannableString(s).apply {
            // Kolik z filmu zbývá, je to hlavní, ostatní je vedle toho tlumené.
            Regex("zbývá [^•]+").find(s)?.range?.let { r -> setSpan(ForegroundColorSpan(Vzhled.BILA), r.first, r.last + 1, 0); setSpan(Rez(Vzhled.pismo(this@Plocha, true)), r.first, r.last + 1, 0) }
        }
    }

    private fun za(ms: Long, co: () -> Unit) = casovac.postAtTime({ co() }, SCENA, android.os.SystemClock.uptimeMillis() + ms)

    private fun naStranu(s: Int) {
        if (s == strana) return
        strana = s
        video.ticho = vKlidu || s == 1
        rozsvit(320)
        obsah.animate().translationY(-s * vyska.toFloat()).setDuration(320).start()
        // Až plakáty odjedou z obrazovky.
        if (s == 0) casovac.postDelayed({ if (strana == 0) { ukazOdlozene(); procistiStihnu() } }, 400)
    }

    /** Na obrazovku se vejdou dvě řady. Vybraná je vždy celá, ty nad ní by ležely přes popis filmu a ty pod ní by dole vykukovaly, proto zmizí. */
    private fun naRadu(i: Int, hned: Boolean = false) {
        nazvyRad(i)
        val prvni = minOf(i, rady.childCount - 2).coerceAtLeast(0)
        val posun = -prvni * v.px(RADA).toFloat()
        if (hned) rady.translationY = posun else rady.animate().translationY(posun).setDuration(220).start()
        for (n in 0 until rady.childCount) (if (n in prvni..prvni + 1) 1f else 0f).let { a -> rady.getChildAt(n).run { if (hned) alpha = a else animate().alpha(a).setDuration(180).start() } }
    }

    // ---- data zvenku: co se nepovede, to nechá na ploše poslední stav ----

    /** Značky se kreslí znovu, jen když se změnily. */
    private fun ukazZnamky(co: List<Znamky.Druh>) {
        if (co.map { it.popis } == (0 until znamky.childCount).map { znamky.getChildAt(it).contentDescription }) return
        znamky.removeAllViews()
        for (d in co) znamky.addView(Znamka(this, d, Vzhled.JANTAR), LinearLayout.LayoutParams(v.px(40), v.px(40)).apply { rightMargin = v.px(22) })
    }

    internal fun nactiNovinky() {
        if (prace.isShutdown) return
        prace.execute {
            var nactene = emptyList<Titul>()
            val venku = volby.cidlo.ifEmpty { null }?.let { zkus { Cidlo(Kino.sit(this)).ted(it) } }
            if (volby.poloha.isNotEmpty()) zkus { Pocasi(Kino.sit(this)).ted(volby.poloha) }?.let { s -> runOnUiThread { pocasi.text = if (venku != null) s.sCidlem(venku) else s.toString() } }
            else runOnUiThread { pocasi.text = venku?.let(Cidlo::slovy) ?: "" }
            val u = Dnes.nacti(this)
            runOnUiThread { ukazDnes(u) }
            val z = zkus { Znamky.zjisti(this) }.orEmpty()
            runOnUiThread { ukazZnamky(z); napisVetu() }
            // Vedle, ať pomalá odpověď televize nezdrží filmy.
            vety.spust()
            if (plex.prihlasen) {
                val r = volby.rady.toMutableList()
                // V prosinci přibude sama: hned za rozkoukané, jinak první.
                val vanoce = volby.vanoce && Vanoce.jsou()
                if (vanoce) r.add(if (r.first().druh == "rozkoukane") 1 else 0, Rada("vanoce", "", "Vánoční filmy"))
                val cislo = cisloHledani
                val n = plex.rady(r)
                nactene = n.rady.flatMap { it.second.orEmpty() }
                runOnUiThread {
                    val stare = odlozene ?: ukazane
                    val stejny = stare.kdo == n.kdo
                    val nova = Nabidka(n.kdo, Plex.sloucit(n.rady, stare.rady, stejny), when {
                        n.rady.none { it.first.druh == "stihnu" && it.second == null } -> if (n.stihnuCele) Stihnu.Stav.CELE else Stihnu.Stav.CAST
                        // Řada teď neodpověděla: zůstala v ní dřívější nabídka, nebo nic.
                        stejny && filmyStihnu(stare).isNotEmpty() -> stare.stihnu
                        else -> Stihnu.Stav.CHYBA
                    })
                    // Čas se mezitím změnil. Tahle nabídka je ještě ke starému, o novou si řeklo hledání.
                    ukazTituly(if (cislo == cisloHledani) nova else zmenStihnu(nova, filmyStihnu(stare), stare.stihnu))
                }
                if (hledaSe.compareAndSet(false, true)) zkus { hledani.execute {
                    val nove = try { listOf(zkus { plex.obnovDalsi() }, if (vanoce) zkus { plex.obnovVanocni() } else null).any { it == true } } finally { hledaSe.set(false) }
                    if (nove) runOnUiThread { nactiNovinky() }
                } } ?: hledaSe.set(false)
            } else runOnUiThread { ukazTituly(PRAZDNA) }
            val videa = Kino.naPlochu(this)
            runOnUiThread { video.nastav(videa) }
            doplnZnacky(nactene)
        }
    }

    /** Český zvuk a HDR se ptají na každý film zvlášť, proto až po plakátech. Volá se mimo hlavní vlákno. */
    private fun doplnZnacky(t: List<Titul>) {
        if (!plex.prihlasen || t.isEmpty()) return
        zkus { plex.zjistiZnacky(t) }
        runOnUiThread { for (i in 0 until rady.childCount) pas(i).let { p -> for (j in 0 until p.childCount) (p.getChildAt(j) as? Plakat)?.let { it.oznac(plex.znacky(it.titul)) } } }
    }
    private fun pas(i: Int) = ((rady.getChildAt(i) as LinearLayout).getChildAt(1) as HorizontalScrollView).getChildAt(0) as LinearLayout

    private fun <T> zkus(co: () -> T): T? = try { co() } catch (e: Exception) { android.util.Log.w("FukiKino", e.javaClass.simpleName); null }

    private fun ukazDnes(u: Dnes.Den?) {
        den = u
        dnes.visibility = if (u == null) View.GONE else View.VISIBLE
        if (u == null) return
        dnes.removeAllViews()
        if (promitani == true) return ukazDnesKratce(u)
        dnes.addView(v.text(26, Vzhled.DATUM, co = u.nadpis))
        if (u.svatek.isNotEmpty()) dnes.addView(v.text(26, Vzhled.TLUMENA, co = u.svatek), mezera(nahore = 8))
        if (u.udalosti.isEmpty()) dnes.addView(v.text(32, co = u.prazdno), mezera(nahore = 14))
        fun radek(x: Udalost, velikost: Int) = dnes.addView(v.text(velikost, co = if (x.cas.isEmpty()) x.nazev else "${x.cas}  ${x.nazev}").apply { maxLines = 1; maxWidth = v.px(640); ellipsize = TextUtils.TruncateAt.END }, mezera(nahore = 14))
        for (x in u.udalosti.take(4)) radek(x, 32)
        val dal = u.udalosti.size - 4
        if (dal > 0) dnes.addView(v.text(26, Vzhled.TLUMENA, co = "a ještě $dal"), mezera(nahore = 14))
        if (u.zitra.isNotEmpty()) {
            dnes.addView(v.text(26, Vzhled.DATUM, co = "Zítra"), mezera(nahore = 26))
            for (x in u.zitra.take(2)) radek(x, 28)
            if (u.zitra.size > 2) dnes.addView(v.text(24, Vzhled.TLUMENA, co = "a ještě ${u.zitra.size - 2}"), mezera(nahore = 12))
        }
    }

    /** Řady filmů a čí jsou, viz [Plex.Server.kdo]. */
    private data class Nabidka(val kdo: String, val rady: List<Pair<Rada, List<Titul>>>, val stihnu: Stihnu.Stav)
    private val PRAZDNA = Nabidka("", emptyList(), Stihnu.Stav.CELE)
    private var ukazane = PRAZDNA
    private var odlozene: Nabidka? = null
    private fun ukazOdlozene() { odlozene?.let(::ukazTituly) }

    private fun ukazTituly(n: Nabidka) {
        // Kdo vybírá film, tomu se řady pod rukama nezmění. Nové přijdou po návratu k lístkům.
        odlozene = n.takeIf { strana == 1 && it != ukazane }
        if (strana == 1 || n == ukazane) return
        ukazane = n
        napisVetu()
        val t = n.rady
        rady.removeAllViews()
        radaStihnu = null
        val naStrance = minOf(t.size, 2)
        rady.layoutParams = FrameLayout.LayoutParams(MATCH_PARENT, v.px(RADA) * t.size).apply { topMargin = vyska - v.px(40) - v.px(RADA) * naStrance }
        for ((i, x) in t.withIndex()) {
            val (co, r) = x
            val sloupec = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; clipChildren = false }
            rady.addView(sloupec, MATCH_PARENT, v.px(RADA))
            val nadpis = v.text(30, co = co.jmeno).apply { maxLines = 1 }
            sloupec.addView(nadpis, mezera(nahore = 18).apply { leftMargin = v.px(96) })
            val rada = LinearLayout(this).apply { clipChildren = false; clipToPadding = false; setPadding(v.px(96), v.px(16), v.px(96), v.px(10)) }
            if (co.druh == "stihnu") {
                val karta = KartaCasu(this, v, i).apply { styl = promitani == true; setOnClickListener { otevriVyber() } }
                rada.addView(karta, rozmer())
                radaStihnu = RadaStihnu(nadpis, karta, rada)
                naplnStihnu(r)
                procistiStihnu()
            } else for (x in r) rada.addView(plakat(x, i), rozmer())
            sloupec.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; isFocusable = false; clipToPadding = false; clipChildren = false; overScrollMode = View.OVER_SCROLL_NEVER; addView(rada) }, MATCH_PARENT, WRAP_CONTENT)
        }
        radkyPopisu()
        vybranaRada = -1
        naRadu(0, hned = true)
        napoveda.text = "Dolů: ${t.joinToString(", ") { it.first.jmeno }}"
        napoveda.visibility = if (rady.childCount > 0) View.VISIBLE else View.GONE
    }

    private fun rozmer() = LinearLayout.LayoutParams(v.px(168), v.px(252)).apply { rightMargin = v.px(22) }
    private fun plakat(x: Titul, i: Int) = Plakat(this, v, x, i).apply {
        oznac(plex.znacky(x))
        styl = promitani == true
        obrazky.dej(obrazek, Plex.obrazekZ(x, x.plakat), 184, 276) { b -> obrazek.setImageBitmap(b); if (isFocused && strana == 1) obarviFilm(x, barvaFilmu.sObrazkem) }
        setOnClickListener { Spousteni.plex(this@Plocha, x.server, x.klic)?.let { t -> Toast.makeText(context, t, Toast.LENGTH_LONG).show() } }
    }

    // ---- Stihnu do… ----

    /** Každá změna času má svoje číslo, ať pozdní odpověď ke starému času nepřepíše novou. */
    @Volatile private var cisloHledani = 0

    private fun filmyStihnu(n: Nabidka) = n.rady.firstOrNull { it.first.druh == "stihnu" }?.second.orEmpty()
    private fun zmenStihnu(n: Nabidka, filmy: List<Titul>, stav: Stihnu.Stav) = n.copy(rady = n.rady.map { if (it.first.druh == "stihnu") it.first to filmy else it }, stihnu = stav)

    private fun nadepisStihnu() {
        val cas = Stihnu.cas(volby)
        radaStihnu?.run { nadpis.text = if (cas == null) Rada.STIHNU.jmeno else "Stihneš do ${Stihnu.slovy(cas)}"; karta.ukaz(cas, ukazane.stihnu == Stihnu.Stav.HLEDA) }
    }

    /** Karta s časem zůstává na místě, mění se jen plakáty za ní. */
    private fun naplnStihnu(filmy: List<Titul>) {
        nadepisStihnu()
        val x = radaStihnu ?: return
        if ((1 until x.pas.childCount).map { (x.pas.getChildAt(it) as Plakat).titul } == filmy) return
        x.pas.removeViews(1, x.pas.childCount - 1)
        for (t in filmy) x.pas.addView(plakat(t, x.karta.rada), rozmer())
    }

    /** Čas běží: co se už nestihne, z řady zmizí. Když Fuki vybírá film, zůstanou plakáty na místě a jen zešednou. */
    private fun procistiStihnu() {
        val x = radaStihnu ?: return
        val ted = Stihnu.ted()
        val cas = Stihnu.cas(volby, ted)
        fun stihne(t: Titul) = cas != null && Stihnu.vejdeSe(t, cas, ted)
        if (strana == 0) {
            val jsou = filmyStihnu(ukazane)
            val zbyly = jsou.filter(::stihne)
            if (zbyly != jsou) ukazane = zmenStihnu(ukazane, zbyly, ukazane.stihnu)
            return naplnStihnu(zbyly)
        }
        nadepisStihnu()
        for (j in 1 until x.pas.childCount) (x.pas.getChildAt(j) as Plakat).let { it.nestihne = !stihne(it.titul) }
        if (currentFocus is KartaCasu) popisCasu() else napisRadek()
    }

    private fun otevriVyber() {
        val ted = Stihnu.ted()
        zavriVyber()
        vyberCasu = VyberCasu(this, v, Stihnu.cas(volby, ted)?.let { Stihnu.posun(it, 0, ted) } ?: Stihnu.navrh(ted)) { cas -> zavriVyber(); if (cas != null) hledejStihnu(cas) }
            .also { koren.addView(it, MATCH_PARENT, MATCH_PARENT) }
    }

    private fun zavriVyber() { vyberCasu?.let(koren::removeView); vyberCasu = null }

    private fun hledejStihnu(cas: Long) {
        volby.stihnuDo = cas
        val cislo = ++cisloHledani
        fun ukaz(f: List<Titul>, stav: Stihnu.Stav) {
            ukazane = zmenStihnu(ukazane, f, stav)
            odlozene = odlozene?.let { zmenStihnu(it, f, stav) }
            naplnStihnu(f)
            if (currentFocus is KartaCasu) popisCasu()
        }
        ukaz(emptyList(), Stihnu.Stav.HLEDA)
        zkus { prace.execute {
            if (cislo != cisloHledani) return@execute
            // Server mohl mezitím dostat jinou adresu.
            val n = zkus { plex.stihnu(cas) } ?: zkus { plex.najdiServer(); plex.stihnu(cas) }
            runOnUiThread { if (cislo == cisloHledani) ukaz(n?.filmy.orEmpty(), if (n == null) Stihnu.Stav.CHYBA else if (n.cele) Stihnu.Stav.CELE else Stihnu.Stav.CAST) }
            if (n != null) doplnZnacky(n.filmy)
        } }
    }

    // ---- klid: bez ovladače zůstane jen video a velké hodiny s teplotou ----

    private fun hlidejKlid() {
        casovac.removeCallbacks(uklidnit)
        casovac.removeCallbacks(zhasnout)
        if (volby.klid > 0) casovac.postDelayed(uklidnit, volby.klid * minuta)
        if (volby.zhasnout > 0) casovac.postDelayed(zhasnout, volby.zhasnout * minuta)
    }

    /** Nikdo tu dlouho není: černo, tlumené hodiny a žádné video. Probudí ho první stisk jako klidovou obrazovku. */
    internal fun zhasni(ano: Boolean) {
        if (ano == zhasnuto) return
        zhasnuto = ano
        if (ano) klid(true)
        noc.animate().cancel()
        if (ano) {
            noc.visibility = View.VISIBLE
            // Video skončí, až když ho tma zakryje.
            noc.animate().alpha(1f).setDuration(3_000).withEndAction { if (zhasnuto) video.stoji = true }.start()
        } else {
            video.stoji = false
            noc.animate().alpha(0f).setDuration(400).withEndAction { noc.visibility = View.GONE }.start()
        }
    }

    internal fun klid(ano: Boolean) {
        if (!ano) zhasni(false)
        if (ano == vKlidu) return
        vKlidu = ano
        // Klidová a zhasnutá plocha nemá svítit textem. Karta se jen schová: přečtená je, až ji člověk zavře.
        novinky?.visibility = if (ano) View.GONE else View.VISIBLE
        video.ticho = ano || strana == 1
        if (ano) zavriVyber() else cerstveTeploty()
        obsah.animate().alpha(if (ano) 0f else 1f).setDuration(if (ano) 1_200 else 200).start()
        if (strana == 1) fotka.animate().alpha(if (ano) 0f else 1f).setDuration(600).start()
        rozsvit(if (ano) 1_200 else 200)
        // Hodiny v Promítání jsou větší už na ploše. V klidu mají být velké stejně jako dřív.
        val krat = if (promitani == true) KLID_PROMITANI else KLID
        panel.pivotX = panel.width.toFloat()
        panel.pivotY = 0f
        panel.animate().scaleX(if (ano) krat else 1f).scaleY(if (ano) krat else 1f).setDuration(if (ano) 1_200 else 200).start()
    }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (!::obsah.isInitialized) return super.dispatchKeyEvent(e)
        if (e.action == KeyEvent.ACTION_DOWN) ukazka = null
        hlidejKlid()
        // Karta z lístku zakrývá plochu a něco se otevírá. Zpět to vzdá, ostatní klávesy nemají co ovládat.
        if (rozevreni.drzi) {
            if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0 && e.keyCode == KeyEvent.KEYCODE_BACK) { odkryj(); spolknout = e.keyCode }
            return true
        }
        uvod?.takeIf { !it.konci }?.let { if (e.action == KeyEvent.ACTION_DOWN) { it.zavri(); spolknout = e.keyCode }; return true }
        // První stisk jen probudí plochu, nesmí nic omylem spustit. Spolkne se i jeho puštění.
        if (vKlidu || spolknout == e.keyCode) {
            spolknout = if (e.action == KeyEvent.ACTION_DOWN) e.keyCode else 0
            klid(false)
            return true
        }
        // Novinky zavře jakékoli tlačítko a nic dalšího tím nespustí. Držené tlačítko je pořád jeden stisk.
        if (novinky != null) {
            if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) { zavriNovinky(); spolknout = e.keyCode }
            return true
        }
        vyberCasu?.let { if (e.action == KeyEvent.ACTION_DOWN) it.klavesa(e.keyCode); return true }
        return super.dispatchKeyEvent(e)
    }
    private var spolknout = 0

    /** Zavřením jsou novinky přečtené. Stejnou cestou jde tlačítko ovladače i kliknutí myší. */
    private fun zavriNovinky() { novinky?.let { koren.removeView(it); Novinky.precteno(this) }; novinky = null }

    @Deprecated("Android 6 jiný způsob nemá")
    /** Z hlavní plochy není kam zpátky: Android by ji zavřel a hned otevřel znovu. */
    override fun onBackPressed() {
        if (strana == 1 || HlavniPlocha.zapnuta(this)) listky.getChildAt(0)?.requestFocusFromTouch() else @Suppress("DEPRECATION") super.onBackPressed()
    }

    internal enum class PoDomu { ZACATEK, UVOD, NOVINKY, ZPET }

    companion object {
        /** Naposledy otevřená plocha. Naráz smí být jen jedna. */
        private var ziva: java.lang.ref.WeakReference<Plocha>? = null

        /**
         * Co udělá Domů na už otevřené ploše. První stisk v klidu nebo ve tmě plochu jen probudí, úvod a novinky jen
         * zavře, stejně jako každé jiné tlačítko. Zpátky do hry vede, až když plocha přijímá běžnou volbu.
         * [stiskem] ne = plochu vrací služba nebo zapnutí projektoru: to nesmí nic spustit ani zavřít.
         */
        internal fun poDomu(stiskem: Boolean, spi: Boolean, uvod: Boolean, novinky: Boolean, vyber: Boolean, zapnuto: Boolean, posledni: Listek?): PoDomu = when {
            !stiskem || spi -> PoDomu.ZACATEK
            uvod -> PoDomu.UVOD
            novinky -> PoDomu.NOVINKY
            vyber || !zapnuto || posledni == null -> PoDomu.ZACATEK
            else -> PoDomu.ZPET
        }

        /** Jak dlouho musí být plocha vidět, než na ní Domů něco udělá. */
        internal const val DOMU_NEJDRIV_MS = 700L
        /** Od kdy je plocha vidět a má ovladač. 0 = není. Čte to služba [Domu]: na otevřené ploše se panel přes hru neotevírá. */
        @Volatile internal var naPopredi = 0L
        /** Plocha je zhasnutá: na plátně je jen tma a tlumené hodiny. Štítek s teplotou ([Stitek]) se v ní schová. */
        @Volatile internal var tma = false
        /** Video, které má plocha pustit hned po otevření. Nastaví ho nastavení těsně před tím, než plochu otevře. */
        @Volatile internal var ukazat: Uri? = null
        private val CESKY = Locale.forLanguageTag("cs-CZ")
        private val SCENA = Any()
        /** Minuta nečinnosti, zkoušky ji zkracují. */
        internal var minuta = 60_000L
        /** Po jak dlouhé době se plocha bere za rozběhnutou, zkoušky to zkracují. */
        internal var drziMs = 8_000L
        /** Hodiny po zhasnutí: přečíst jdou, místnost neosvítí. */
        private val NOC = 0xFF4A4843.toInt()
        /** Výška jedné řady plakátů i s nadpisem. */
        private const val RADA = 344
        /** Kolikrát se v klidu zvětší hodiny. */
        private const val KLID = 1.9f
        private const val KLID_PROMITANI = 1.35f
        /** Obrazovky Kina, které na kartu z lístku naváží stejným pozadím. Televize má své černé plátno. */
        private val VLASTNI = setOf("doma", "vse", "nastaveni")
        /** Jak dlouho se čeká, že spuštěná aplikace plochu vystřídá. */
        internal var cekaMs = 4_000L
        /** Jak vysoko nad spodkem plátna stojí velké jméno. */
        private const val PATA_JMENA = 424
        /** Odkud shora začíná název filmu. */
        private const val NAHORE = 48
        /** Největší název filmu ve vzhledu Promítání a kolik má místa vlevo od hodin. */
        private const val NAZEV = 112
        private const val SIRKA_NAZVU = 1220
        /** Kolikrát je řádek písma Antonio vyšší než jeho velikost. */
        private const val RADEK_PISMA = 1.3f
    }
}

/**
 * Když plocha dvakrát po sobě spadne hned po otevření, otevře se místo ní nastavení, kde jde aplikaci aktualizovat.
 *
 * Nerozběhnutá plocha ale nemusí být pád: po startu projektoru může Kino ukončit systém. Dokud o pádu není zápis
 * ([pad]), zkouší se to pětkrát, ne dvakrát. Úplně bez konce ne, pád přehrávače mimo Kotlin se zapsat nestihne.
 */
object Pojistka {
    /** Pod tímhle jménem dostane nastavení vysvětlení, proč se otevřelo místo plochy. */
    const val PROC = "cz.fuki.kino.PROC"
    private fun p(c: Context) = c.getSharedPreferences("pojistka", Context.MODE_PRIVATE)
    fun spadlaOpakovane(c: Context): Boolean {
        val n = p(c).getInt("pokusu", 0)
        val dost = n >= if (p(c).contains("pad")) 2 else 5
        p(c).edit().putInt("pokusu", if (dost) 0 else n + 1).commit()
        startuje = !dost
        return dost
    }
    /** Plocha se právě otevírá a ještě nepotvrdila, že drží. Pád čehokoli jiného v Kinu (televize) její pokusy neubírá. */
    @Volatile private var startuje = false
    fun pad(c: Context, co: String) { if (startuje) p(c).edit().putString("pad", co).commit() }
    fun proc(c: Context): String = p(c).getString("pad", null)?.let { "Naposledy spadla: $it" } ?: "Pětkrát po sobě ji něco zavřelo hned po otevření"
    fun vporadku(c: Context) { startuje = false; p(c).edit().putInt("pokusu", 0).remove("pad").apply() }
}

/** Dnešní události. Výpadek se nikdy neukáže jako prázdný den. */
object Dnes {
    class Den(val nadpis: String, val udalosti: List<Udalost>, val prazdno: String, val zitra: List<Udalost> = emptyList(), val svatek: String = "")

    fun nacti(c: Context): Den? {
        val odkaz = Volby(c).kalendar
        val soubor = File(c.filesDir, "kalendar.ics")
        val ciKalendar = File(c.filesDir, "kalendar.odkaz")
        if (odkaz.isEmpty()) { soubor.delete(); ciKalendar.delete(); return null }
        val otisk = odkaz.hashCode().toString()
        // Uložené události patří k jinému odkazu: zahodit.
        if (!ciKalendar.exists() || ciKalendar.readText() != otisk) { soubor.delete(); ciKalendar.writeText(otisk) }
        var nadpis = "Dnes"
        try {
            // Klíč se píše za #, odchází jen v hlavičce a nezůstane v záznamech serveru.
            val klic = odkaz.substringAfter('#', "")
            val t = String(Kino.sit(c).data(odkaz.substringBefore('#'), "text/calendar, application/json, */*", if (klic.isEmpty()) emptyMap() else mapOf("Authorization" to "Bearer $klic"))).trimStart('﻿', ' ', '\r', '\n')
            over(t, Calendar.getInstance())
            // Nejdřív celý vedle, pak výměna: přerušený zápis nesmí zničit poslední dobrý kalendář.
            val novy = File(c.filesDir, "kalendar.novy")
            novy.writeText(t)
            if (!novy.renameTo(soubor)) throw java.io.IOException("Kalendář nejde uložit")
        } catch (e: Exception) {
            if (!soubor.exists()) return Den("Dnes", emptyList(), "Kalendář teď neodpovídá")
            nadpis = "Dnes (kalendář z ${SimpleDateFormat("d. M. H:mm", Locale.US).format(Date(soubor.lastModified()))})"
        }
        return try { den(soubor.readText(), Calendar.getInstance(), nadpis) } catch (e: Exception) { Den("Dnes", emptyList(), "Kalendáři nerozumím") }
    }

    /** Vadná nebo useknutá odpověď vyhodí chybu dřív, než přepíše poslední dobrou. */
    internal fun over(t: String, ted: Calendar) {
        fun chyba(): Nothing = throw java.io.IOException("Není celý kalendář")
        if (t.startsWith("BEGIN:VCALENDAR")) {
            if (!Kalendar.cely(t)) chyba()
        } else {
            val o = org.json.JSONObject(t)
            val dny = o.getJSONArray("dny")
            for (i in 0 until dny.length()) {
                val d = dny.getJSONObject(i)
                if (!Regex("\\d{4}-\\d{2}-\\d{2}").matches(d.getString("datum"))) chyba()
                val u = d.getJSONArray("udalosti")
                for (j in 0 until u.length()) u.getJSONObject(j).let { if ((it.get("nazev") as? String).isNullOrBlank() || it.get("cas") !is String) chyba() }
            }
            if (zPanelu(o, ted) == null) chyba()
        }
        den(t, ted)
    }

    internal fun den(ical: String, ted: Calendar, nadpis: String = "Dnes"): Den {
        val minuta = ted.get(Calendar.HOUR_OF_DAY) * 60 + ted.get(Calendar.MINUTE)
        // Co začalo před víc než dvěma hodinami, už nikdo nepotřebuje.
        val zitrek = (ted.clone() as Calendar).apply { add(Calendar.DAY_OF_MONTH, 1) }
        val vse: List<Udalost>; val zitra: List<Udalost>; var svatek = ""
        if (ical.startsWith("{")) {
            val o = org.json.JSONObject(ical)
            vse = zPanelu(o, ted) ?: return Den(nadpis, emptyList(), "Kalendář teď neodpovídá")
            zitra = zPanelu(o, zitrek).orEmpty()
            svatek = svatky(o, ted)
        } else {
            vse = Kalendar.udalosti(ical, Kalendar.den(ted), ted.timeZone)
            zitra = Kalendar.udalosti(ical, Kalendar.den(zitrek), ted.timeZone)
        }
        val zbyva = vse.filter { (it.minuta ?: 1440) >= minuta - 120 }
        return Den(nadpis, zbyva, if (vse.isEmpty()) "Nic v plánu" else "Dnes už nic", zitra, svatek)
    }

    /** Den z domácího panelu (iottuyapp, funkce kalendarProjektor). Null = panel tenhle den neposlal. */
    private fun denPanelu(o: org.json.JSONObject, c: Calendar): org.json.JSONObject? {
        val d = "%04d-%02d-%02d".format(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
        val p = o.getJSONArray("dny")
        return (0 until p.length()).map { p.getJSONObject(it) }.firstOrNull { it.optString("datum") == d }
    }

    private fun zPanelu(o: org.json.JSONObject, c: Calendar): List<Udalost>? = denPanelu(o, c)?.getJSONArray("udalosti")?.let { p ->
        (0 until p.length()).map { p.getJSONObject(it) }.map { x ->
            Udalost(x.getString("nazev"), Regex("(\\d{1,2}):(\\d{2})").matchEntire(x.optString("cas"))?.destructured?.let { (h, m) -> h.toInt() * 60 + m.toInt() })
        }
    }

    private fun svatky(o: org.json.JSONObject, c: Calendar): String {
        val p = denPanelu(o, c)?.optJSONArray("svatek") ?: return ""
        val j = (0 until p.length()).map { p.getString(it) }.filter { it.isNotBlank() }
        return when (j.size) { 0 -> ""; 1 -> "Svátek má ${j[0]}"; else -> "Svátek mají ${j.dropLast(1).joinToString(", ")} a ${j.last()}" }
    }
}

/**
 * Seznam aplikací v projektoru: napřed hlavní v pořadí, jaké si Fuki vybral, pod nimi ostatní, skryté vůbec
 * ([SeznamAplikaci]). Podržené OK otevře nastavení právě té aplikace.
 */
class VsechnyAplikace : Platno() {
    private lateinit var v: Vzhled
    private lateinit var obsah: LinearLayout
    private lateinit var rada: TextView
    private val mrizky = ArrayList<android.widget.GridLayout>()
    private var videt: SeznamAplikaci? = null

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        v = Vzhled(this)
        val styl = Styl.zapnuty(this)
        rada = v.text(26, Vzhled.TLUMENA)
        obsah = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false; setPadding(0, v.px(10), 0, v.px(80)) }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            background = Styl.pozadi(context)
            addView(LinearLayout(context).apply {
                gravity = Gravity.BOTTOM
                addView(v.text(if (styl) 112 else 56, tucne = true, co = "Aplikace"), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                addView(rada, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { bottomMargin = v.px(12) })
            }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(v.px(110), v.px(if (styl) 26 else 60), v.px(110), v.px(10)) })
            addView(android.widget.ScrollView(context).apply { isVerticalScrollBarEnabled = false; clipChildren = false; addView(obsah) })
        })
    }

    /** I po návratu z nastavení nebo z aplikace, kterou mezitím někdo odinstaloval. Beze změny se nic nepřekreslí. */
    override fun onStart() {
        super.onStart()
        val volby = Volby(this)
        val s = SeznamAplikaci.rozdel(Spousteni.aplikace(this), volby.aplikaceHlavni, volby.aplikaceSkryte)
        if (s == videt) return
        val vybrana = (obsah.findFocus() as? ListekView)?.listek?.cil
        // Vybraná aplikace mohla zmizet: ovladač pak zůstane na stejném místě v pořadí.
        val misto = videt?.let { (it.hlavni + it.ostatni).indexOfFirst { a -> a.balicek == vybrana } } ?: 0
        videt = s
        rada.text = "Podrž OK: dopředu, posunout, skrýt" + if (s.skryte.isEmpty()) "" else "  ·  skryté ${s.skryte.size}"
        obsah.removeAllViews()
        mrizky.clear()
        if (s.hlavni.isNotEmpty()) mrizka(s.hlavni)
        if (s.hlavni.isNotEmpty() && s.ostatni.isNotEmpty()) obsah.addView(v.text(30, Vzhled.TLUMENA, co = "Ostatní"), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { setMargins(v.px(110), v.px(34), 0, 0) })
        if (s.ostatni.isNotEmpty()) mrizka(s.ostatni)
        val listky = mrizky.flatMap { m -> (0 until m.childCount).map(m::getChildAt) }
        if (listky.isEmpty()) obsah.addView(v.text(34, co = "Všechny aplikace jsou skryté. Vrátíš je v Nastavení → Plocha a aplikace → Seznam aplikací."), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { setMargins(v.px(110), v.px(60), v.px(110), 0) })
        (listky.firstOrNull { (it as ListekView).listek.cil == vybrana } ?: listky.getOrNull(misto.coerceIn(0, maxOf(0, listky.size - 1))))?.requestFocusFromTouch()
    }

    private fun mrizka(co: List<Spousteni.Aplikace>) {
        val m = android.widget.GridLayout(this).apply { columnCount = 5; clipChildren = false; clipToPadding = false; setPadding(v.px(96), v.px(14), v.px(96), 0) }
        for (a in co) {
            val l = Listek("app", a.balicek, a.jmeno)
            val ikona = try { packageManager.getApplicationIcon(a.balicek) } catch (e: android.content.pm.PackageManager.NameNotFoundException) { null }
            m.addView(ListekView(this, l, ikona).apply {
                setOnClickListener { Spousteni.spust(this@VsechnyAplikace, l)?.let { t -> Toast.makeText(context, t, Toast.LENGTH_LONG).show() } }
                setOnLongClickListener { startActivity(Intent(this@VsechnyAplikace, Obrazovka::class.java).putExtra(Spousteni.KAM, "aplikace").putExtra(Spousteni.BALICEK, a.balicek)); true }
            }, android.widget.GridLayout.LayoutParams().apply { width = v.px(316); height = v.px(178); setMargins(v.px(14), v.px(14), v.px(14), v.px(14)) })
        }
        mrizky += m
        obsah.addView(m)
    }
}
