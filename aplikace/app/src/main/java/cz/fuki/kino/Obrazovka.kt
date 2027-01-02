package cz.fuki.kino

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Velké nastavení ovladačem (návrh Codexu v issue #70, Fuki 29. 12.: „Projdi to a zpracuj“). Vlevo je pořád všech osm
 * sekcí ve třech skupinách, vpravo obsah té vybrané. Nahoru a dolů se vybírá, doprava nebo OK se vchází do sekce,
 * vlevo nebo Zpět se vrací na řádek, ze kterého se přišlo. Hodnoty mění jen OK.
 *
 * Co na stránkách je, ví [Obsah]. Nezávisí na ploše, je to záchranná cesta k aktualizaci.
 */
class Obrazovka : Platno() {
    private lateinit var v: Vzhled
    private lateinit var nadpis: TextView
    private lateinit var co: TextView
    private lateinit var cisla: LinearLayout
    private lateinit var kresba: ImageView
    private lateinit var pozadi: View
    private lateinit var sloupecSekci: View
    private lateinit var hlavicka: View
    private val jmenaSkupin = ArrayList<Pair<TextView, String>>()
    /** Vzhled společný s plochou Promítání, viz [Styl]. Null = ještě se nenastavil. */
    private var styl: Boolean? = null
    private lateinit var zprava: TextView
    private lateinit var veta: TextView
    private lateinit var napoveda: TextView
    /** Kus plochy nebo snímek z videa vpravo nahoře. Jinde je místo něj kresba sekce. */
    internal lateinit var nahled: FrameLayout
    /** Co náhled zrovna ukazuje: vzhled a lístky, nebo video. */
    private var ukazanyNahled: Any? = ZADNY
    private var nahledObrazek: ImageView? = null
    private lateinit var snimky: SnimkyVidei
    private lateinit var radky: SeznamRadku
    private lateinit var chod: Chod
    private val menu = ArrayList<PolozkaMenu>()

    /** Nastavení není vidět (Domů, jiná aplikace): snímky z videí se nečtou a nic se samo neotevírá, dokud se Fuki nevrátí. */
    internal var zastaveno = false
        private set
    internal val internet by lazy { Internet(this) { chod.obsah.hledejZnovuZa(2_000) } }
    internal fun hledejNovou() = chod.obsah.hledejNovou()

    /** Která položka vlevo je vybraná. Nula = Otevřít plochu Kino, pak sekce. */
    private var kde = 1
    /** Ovladač stojí vlevo na sekci. */
    private var vlevo = true
    /** Kolik stránek bylo otevřených, když se sem přišlo rovnou z plochy. 0 = běžná cesta přes sekce. */
    private var vstup = 0
    /** Proč se místo plochy otevřelo nastavení. Null = otevřel ho člověk. */
    private var posledniPad: String? = null

    /** Na čem ovladač stojí, jak to čtou zkoušky: vlevo jméno sekce, vpravo „řádek: hodnota“. */
    internal val vybrano get() = if (vlevo) menu[kde].jmeno else radky.popisVybraneho
    internal val radek get() = if (vlevo) null else radky.vybrany
    internal val vlevoVybrano get() = menu[kde].jmeno
    internal val kdeNaPlatne get() = radky.kde()
    /** Sekce, u kterých svítí tečka nové verze. */
    internal val stecky get() = menu.filter { it.svitiTecka }.map { it.jmeno }

    private inner class Chod : Prochazeni(this@Obrazovka, pres = false) {
        override val seznam get() = radky
        override val zije get() = !isDestroyed
        override val naPlatne get() = !zastaveno
        /** Řádky se staví znovu: o snímky pro ty staré už nikdo nestojí a náhled si o svůj řekne sám. */
        override fun predRadky() { snimky.zapomen(); ukazanyNahled = ZADNY }
        override fun kresliOkolo() = this@Obrazovka.kresliOkolo()
        override fun kresliZnacky() { for ((i, m) in menu.withIndex()) if (i > 0) m.tecka(obsah.maNove(obsah.sekce[i - 1])) }
        /**
         * Jakmile se tím opustí stránka, na kterou se přišlo rovnou z plochy (třeba Přesunout se vrací do seznamu
         * lístků), zkratka končí: další stránky ve stejné hloubce už jsou běžné nastavení a Zpět z nich nezavírá.
         */
        override fun zpet(): Boolean = super.zpet().also { if (it && cesta.size < vstup) vstup = 0 }

        /** Sekce [n] vpravo. Ovladač zůstává, kde je. */
        fun ukaz(n: Int) { zrusPresun(); cesta.clear(); cesta += if (n == 0) uvitani else obsah.sekce[n - 1].stranka; prisel() }
        fun ok() { radky.vybrany?.let(::proved) }
        fun presouva(e: KeyEvent) = doPresunu(e)

        /** Stránka u položky Otevřít plochu Kino. Když sem místo plochy poslala pojistka, ať je vidět proč, a ne jen že. */
        private val uvitani = Stranka("Fuki Kino", "OK otevře plochu s lístky.", klic = "kino") { listOfNotNull(
            posledniPad?.let { Radek("Plocha se nerozběhla", text = "$it.\nPodrobnosti jsou v Projektor a síť → Dostupné plochy, vyfoť je Claudovi.", ikona = R.drawable.ic_triangle_alert) }) }
    }

    /** Kontrola na pozadí obrazovce nic neříká, proto se stav čte znovu každé dvě vteřiny. */
    private val obnova = object : Runnable { override fun run() { chod.obsah.merTeploty(); chod.obnov(); chod.kresliZnacky(); veta.postDelayed(this, 2_000) } }

    override fun onResume() { super.onResume(); chod.kresli(); obnova.run(); chod.tady.otevreno(); Klavesy.posluchac = { chod.obsah.klavesa(it, zeSluzby = true) } }
    override fun onPause() { Klavesy.posluchac = null; if (::veta.isInitialized) veta.removeCallbacks(obnova); super.onPause() }

    override fun onStart() { super.onStart(); zastaveno = false; snimky.stoji = false; internet.hlidej(); chod.obsah.poNavratu() }

    /** Návrat na plochu: Projectivy potřebuje chvilku, než začne upozornění poslouchat. */
    override fun onStop() {
        super.onStop()
        internet.konec()
        zastaveno = true
        if (::snimky.isInitialized) snimky.stoji = true
        val c = applicationContext
        Handler(Looper.getMainLooper()).postDelayed({ Kino.pripomen(c) }, 3_000)
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val zKina = referrer?.host == packageName
        v = Vzhled(this)
        snimky = SnimkyVidei(this, Handler(Looper.getMainLooper())) { !isDestroyed }
        radky = SeznamRadku(this, v, uzky = false, snimky = snimky, naVyber = ::kresliOkolo) { chod.ok() }
        chod = Chod()
        if (b == null && HlavniPlocha.radsiPlochu(this, intent, zKina)) { startActivity(HlavniPlocha.otevrit(this)); return finish() }
        posledniPad = intent.getStringExtra(Pojistka.PROC)
        setContentView(sestav())
        // Ikona Fuki Kino v Projectivy vede sem: jedno OK pak otevře plochu. Kdo přišel z Kina, začne v první sekci.
        kde = if (posledniPad != null || !zKina && intent.action == Intent.ACTION_MAIN) 0 else 1
        if (!rovnouNa(intent.getStringExtra(Spousteni.KAM), intent.getIntExtra(Spousteni.KTERY, -1))) prejdi(kde)
        // Uložené snímky videí, která už v projektoru nejsou, by tu zůstávaly navždy.
        Thread { try { Vzhled.uklidNahledu(java.io.File(cacheDir, "nahledy"), Kino.prehled(applicationContext).mapNotNull { it.video.path }.map { java.io.File(it) }) } catch (e: Exception) { /* nevadí, zkusí se příště */ } }.start()
        Kino.naplanuj(applicationContext)
        chod.obsah.hledejPriOtevreni()
    }

    // ---- co je na plátně ----

    private fun sestav(): View {
        nadpis = v.text(66, tucne = true).apply { maxLines = 2 }
        co = v.text(28, Vzhled.TLUMENA).apply { setLineSpacing(0f, 1.3f); maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END }
        cisla = LinearLayout(this).apply { visibility = View.GONE }
        kresba = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_END; adjustViewBounds = true }
        nahled = FrameLayout(this).apply { visibility = View.GONE; clipChildren = false }
        zprava = v.text(28, Vzhled.JANTAR).apply { visibility = View.GONE; setLineSpacing(0f, 1.25f) }
        veta = v.text(27, Vzhled.BILA).apply { gravity = Gravity.CENTER_VERTICAL; setLineSpacing(0f, 1.25f); maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END }
        napoveda = v.text(23, Vzhled.TLUMENA)

        val sekce = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(v.px(44), v.px(46), v.px(26), 0)
            setBackgroundColor(0x66060809)
            addView(v.text(48, tucne = true, co = "Nastavení"), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { leftMargin = v.px(20); bottomMargin = v.px(20) })
            var skupina = ""
            fun pridej(m: PolozkaMenu) { menu += m; addView(m, LinearLayout.LayoutParams(MATCH_PARENT, v.px(66)).apply { bottomMargin = v.px(4) }) }
            pridej(PolozkaMenu("Otevřít plochu Kino", R.drawable.ic_house, 0))
            for (s in chod.obsah.sekce) {
                if (s.skupina != skupina) {
                    skupina = s.skupina
                    addView(v.text(21, Vzhled.DATUM).also { jmenaSkupin += it to s.skupina }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { leftMargin = v.px(20); topMargin = v.px(20); bottomMargin = v.px(10) })
                }
                pridej(PolozkaMenu(s.jmeno, s.ikona, menu.size))
            }
        }
        val obsah = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(v.px(64), v.px(46), v.px(72), v.px(34))
            // Záře vybraného řádku jde o kousek za okraj obsahu.
            clipToPadding = false
            addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(nadpis)
                    addView(co, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = v.px(14) })
                    hlavicka = this
                    // Nadpis drží nahoře, ať při chůzi po sekcích neposkakuje podle délky popisu.
                }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { rightMargin = v.px(40); gravity = Gravity.TOP; topMargin = v.px(16) })
                addView(FrameLayout(context).apply {
                    clipChildren = false
                    addView(kresba, FrameLayout.LayoutParams(v.px(KRESBA), v.px(184), Gravity.END or Gravity.CENTER_VERTICAL))
                    addView(nahled, FrameLayout.LayoutParams(v.px(NAHLED), MATCH_PARENT, Gravity.END or Gravity.CENTER_VERTICAL))
                }, LinearLayout.LayoutParams(WRAP_CONTENT, MATCH_PARENT))
            }, LinearLayout.LayoutParams(MATCH_PARENT, v.px(HLAVA)))
            addView(cisla, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = v.px(6) })
            addView(radky, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f).apply { topMargin = v.px(SeznamRadku.MEZERA_NAD) })
            addView(View(context).apply { setBackgroundColor(0x24FFFFFF) }, LinearLayout.LayoutParams(MATCH_PARENT, v.px(2).coerceAtLeast(1)))
            addView(zprava, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = v.px(14) })
            addView(veta, LinearLayout.LayoutParams(MATCH_PARENT, v.px(84)))
            addView(napoveda)
        }
        sloupecSekci = sekce
        return LinearLayout(this).apply {
            pozadi = this
            addView(sekce, LinearLayout.LayoutParams(v.px(566), MATCH_PARENT))
            addView(obsah, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
        }
    }

    /** Sekce vlevo. Stojí-li na ní ovladač, je celá jantarová. Když je ovladač vpravo, zůstane jí jen proužek. */
    private inner class PolozkaMenu(val jmeno: String, ikona: Int, kolikata: Int) : FrameLayout(this@Obrazovka) {
        private val prouzek = View(context).apply { background = GradientDrawable().apply { cornerRadius = v.px(4).toFloat(); setColor(Vzhled.JANTAR) } }
        private val obrazek = ImageView(context).apply { setImageResource(ikona) }
        private val text = v.text(31, co = jmeno)
        private val znacka = View(context).apply { visibility = View.GONE }
        val svitiTecka get() = znacka.visibility == View.VISIBLE

        init {
            contentDescription = jmeno
            addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(v.px(22), 0, v.px(20), 0)
                addView(obrazek, LinearLayout.LayoutParams(v.px(34), v.px(34)).apply { rightMargin = v.px(22) })
                addView(text, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                addView(znacka, LinearLayout.LayoutParams(v.px(16), v.px(16)))
            }, MATCH_PARENT, MATCH_PARENT)
            addView(prouzek, LayoutParams(v.px(7), v.px(40), Gravity.START or Gravity.CENTER_VERTICAL))
            setOnClickListener { prejdi(kolikata); dovnitr() }
        }

        fun ukaz(vybrana: Boolean, ovladac: Boolean) {
            val plna = vybrana && ovladac
            background = GradientDrawable().apply { cornerRadius = v.px(16).toFloat(); setColor(if (plna) Vzhled.JANTAR else if (vybrana) 0x1FFFFFFF else 0) }
            prouzek.visibility = if (vybrana && !ovladac) View.VISIBLE else View.GONE
            text.typeface = Vzhled.pismo(context, vybrana)
            text.setTextColor(if (plna) TMAVA else if (vybrana) Vzhled.BILA else Vzhled.TLUMENA)
            if (plna) text.setShadowLayer(0f, 0f, 0f, 0) else text.setShadowLayer(v.px(8).toFloat(), 0f, v.px(2).toFloat(), 0xB0000000.toInt())
            obrazek.imageTintList = ColorStateList.valueOf(if (plna) TMAVA else if (vybrana) Vzhled.JANTAR else Vzhled.TLUMENA)
            znacka.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(if (plna) TMAVA else Vzhled.JANTAR) }
        }
        fun tecka(ano: Boolean) { znacka.visibility = if (ano) View.VISIBLE else View.GONE; contentDescription = if (ano) "$jmeno: nová verze" else jmeno }
    }

    private fun kresliMenu() { for ((i, m) in menu.withIndex()) m.ukaz(i == kde, vlevo); radky.drzi = !vlevo }

    /** Přepnutí Nastavení → Vzhled plochy → Plocha platí i tady a hned. */
    private fun nastavStyl() {
        val ano = Styl.zapnuty(this)
        if (ano == styl) return
        styl = ano
        pozadi.background = Styl.pozadi(this)
        sloupecSekci.setBackgroundColor(if (ano) 0xB0060809.toInt() else 0x66060809)
        for ((t, jmeno) in jmenaSkupin) {
            t.text = if (ano) jmeno else jmeno.uppercase()
            t.letterSpacing = if (ano) 0f else 0.08f
            t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, v.px(if (ano) 25 else 21).toFloat())
        }
        (hlavicka.layoutParams as LinearLayout.LayoutParams).let { it.topMargin = if (ano) 0 else v.px(16); hlavicka.layoutParams = it }
        nadpis.tag = null
        if (!ano) { nadpis.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, v.px(66).toFloat()); (co.layoutParams as LinearLayout.LayoutParams).let { it.topMargin = v.px(14); co.layoutParams = it } }
        radky.styl = ano
    }

    /**
     * Velký nadpis sekce. Když jsou pod ním dva řádky popisu nebo vedle něj náhled, je menší: hlavička má pevnou výšku
     * a řádky pod ní nesmějí poskakovat. Dlouhý nadpis zůstane na dvou řádcích jako v původním vzhledu.
     */
    private fun kresliNadpis(s: Stranka) {
        val popis = s.popis()
        val vedle = if (s.nahled) NAHLED else if (radky.maVidea) KRESBA else 0
        if (styl != true) { if (nadpis.text.toString() != s.nadpis) nadpis.text = s.nadpis; return }
        val sirka = SIRKA_OBSAHU - vedle
        val dvaRadky = co.paint.measureText(popis) > v.px(sirka) * .98f
        val nejvic = if (dvaRadky) 80 else 106
        Styl.vejdi(nadpis, v, s.nadpis, nejvic, 66, sirka)
        (co.layoutParams as LinearLayout.LayoutParams).let { l -> v.px(if (dvaRadky) 2 else 10).let { if (l.topMargin != it) { l.topMargin = it; co.layoutParams = l } } }
    }

    private fun kresliOkolo() {
        if (!::nadpis.isInitialized || chod.cesta.isEmpty()) return
        val s = chod.tady
        nastavStyl()
        // Stejný text se znovu nenastavuje: obnova běží každé dvě vteřiny a rozložení by se zbytečně počítalo.
        fun pis(t: TextView, co: String) { if (t.text.toString() != co) t.text = co }
        kresliNadpis(s)
        pis(co, s.popis())
        val c = s.cisla?.invoke().orEmpty()
        if (cisla.childCount != c.size) { cisla.removeAllViews(); for (x in c) cisla.addView(LinearLayout(this).apply { gravity = Gravity.BOTTOM; addView(v.text(30, Vzhled.TLUMENA, co = x.jmeno)); addView(v.text(66, tucne = true), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { leftMargin = v.px(20) }) }, LinearLayout.LayoutParams(v.px(420), WRAP_CONTENT)) }
        for ((i, x) in c.withIndex()) ((cisla.getChildAt(i) as LinearLayout).getChildAt(1) as TextView).let { pis(it, x.hodnota); it.setTextColor(x.barva) }
        cisla.visibility = if (c.isEmpty()) View.GONE else View.VISIBLE
        pis(zprava, chod.zprava)
        zprava.visibility = if (chod.zprava.isEmpty()) View.GONE else View.VISIBLE
        val r = radky.vybrany
        pis(veta, r?.podpis ?: if (kde == 0) "Plocha s lístky, hodinami a filmy." else "")
        pis(napoveda, when {
            chod.presun != null -> "▲ ▼ přesunout      OK položit      Zpět vrátit"
            vlevo -> if (kde == 0) "OK otevřít plochu      ▲ ▼ sekce      Zpět zavřít" else "▲ ▼ sekce      ► nebo OK dovnitř      Zpět zavřít"
            r == null -> "◄ nebo Zpět o krok zpátky"
            else -> listOf(if (r.dlazdice) "▲ ▼ ◄ ► vybrat" else "▲ ▼ vybrat", Prochazeni.ok(r), if (r.dlazdice) "Zpět o krok zpátky" else "◄ nebo Zpět o krok zpátky").filter { it.isNotEmpty() }.joinToString("      ")
        })
        kresliNahled()
    }

    /**
     * Vpravo nahoře je kresba sekce, nebo zmenšený kus plochy (stránka Vzhled plochy), nebo snímek z videa, na jehož
     * řádku stojí ovladač. Staví se znovu, jen když se změní, co má ukazovat.
     */
    private fun kresliNahled() {
        val s = chod.tady
        val r = radky.vybrany
        val p: Any? = if (s.nahled) (r?.podoba ?: chod.volby.podoba) to Spousteni.listky(this) else r?.video
        nahled.visibility = if (p == null) View.GONE else View.VISIBLE
        // V novém vzhledu je vpravo nahoře místo pro velký nadpis. Kresba zůstává, jen kde se střídá se snímky videí.
        kresba.visibility = if (p != null) View.INVISIBLE else if (styl == true && !radky.maVidea) View.GONE else View.VISIBLE
        val k = if (kde == 0) R.drawable.kresba_plocha else chod.obsah.sekce[kde - 1].kresba
        if (kresba.tag != k) { kresba.tag = k; kresba.setImageResource(k) }
        if (p == ukazanyNahled) return
        ukazanyNahled = p
        nahled.removeAllViews()
        // Snímek z videa je stejně široký jako kresba, ať nadpis vedle něj neposkakuje.
        nahled.layoutParams = nahled.layoutParams.apply { width = v.px(if (p is Uri) HLAVA * 16 / 9 else NAHLED) }
        snimky.vNahledu = null
        nahledObrazek = null
        when (p) {
            is Uri -> nahled.addView(snimekVidea(p), MATCH_PARENT, MATCH_PARENT)
            is Pair<*, *> -> nahled.addView(v.nahled(p.first as Podoba, Spousteni.listky(this)) { l -> if (l.druh == "app") try { packageManager.getApplicationIcon(l.cil) } catch (e: android.content.pm.PackageManager.NameNotFoundException) { null } else null })
        }
    }

    /** Snímek z videa se čte na pozadí: u velkého videa to chvíli trvá a nastavení mezitím nesmí stát. */
    private fun snimekVidea(u: Uri) = FrameLayout(this).apply {
        background = GradientDrawable().apply { cornerRadius = v.px(20).toFloat(); setColor(0xFF0B0E13.toInt()); setStroke(v.px(2).coerceAtLeast(1), 0x30FFFFFF) }
        clipToOutline = true
        val obrazek = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        val popisek = v.text(20, Vzhled.TLUMENA, co = "Načítám náhled…")
        addView(obrazek, MATCH_PARENT, MATCH_PARENT)
        addView(popisek, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.START).apply { leftMargin = v.px(18); topMargin = v.px(12) })
        nahledObrazek = obrazek
        val k = SnimkyVidei.klic(u)
        snimky.vNahledu = k
        // Ovladač na tom videu stojí: jeho snímek jde na řadu před ostatní dlaždice.
        if (k != null) snimky.chci(u, k, hned = true) { b -> obrazek.setImageBitmap(b); popisek.text = if (b == null) "Náhled se nepovedlo načíst" else "Náhled" }
    }

    /** Pro zkoušky: kolik různých snímků z videí nastavení právě drží, ať v paměti, v dlaždicích nebo v náhledu. */
    internal fun drzenychSnimku(): Int {
        val ruzne = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<android.graphics.Bitmap, Boolean>())
        ruzne += snimky.vPameti()
        ruzne += radky.drzene()
        (nahledObrazek?.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap?.let { ruzne += it }
        return ruzne.size
    }

    // ---- chůze ----

    /** Vlevo na jinou sekci. Její obsah se vpravo ukáže hned, ovladač do něj vstoupí až šipkou nebo OK. */
    private fun prejdi(n: Int) { kde = n.coerceIn(menu.indices); vlevo = true; vstup = 0; kresliMenu(); chod.ukaz(kde); chod.kresliZnacky() }

    private fun dovnitr() {
        // Nezáleží na tom, co je vpravo: po pádu plochy tam stojí hlášení a OK ji i tak musí zkusit otevřít.
        if (kde == 0) { chod.spust(HlavniPlocha.otevrit(this))?.let(chod::rekni); return }
        vlevo = false
        kresliMenu(); kresliOkolo()
    }

    /** O krok zpátky: stránka výš, a z první stránky sekce doleva na její jméno. */
    private fun krokZpet() { if (!chod.zpet()) { vlevo = true; vstup = 0; kresliMenu(); chod.rekni("") } }

    /** Kdo přišel z plochy podržením OK na lístku, toho Zpět vrací rovnou na plochu, ne přes celé nastavení. */
    @Deprecated("Android 6 jiný způsob nemá")
    override fun onBackPressed() { if (vlevo || chod.cesta.size == vstup) @Suppress("DEPRECATION") super.onBackPressed() else krokZpet() }

    /**
     * Podržené OK na lístku na ploše otevírá nastavení právě toho lístku ([Spousteni.poPodrzeni]). Stránky nad ní se
     * poskládají jako při běžné cestě: Přesunout se z ní vrací do seznamu lístků a potřebuje ho pod sebou.
     */
    private fun rovnouNa(kam: String?, ktery: Int): Boolean {
        val o = chod.obsah
        fun sekce(klic: String) { prejdi(1 + o.sekce.indexOfFirst { it.klic == klic }); vlevo = false; kresliMenu() }
        when (kam) {
            "tv", "videa" -> sekce(kam)
            "aplikace" -> { sekce("plocha"); chod.otevri(o.aplikaceJedna(intent.getStringExtra(Spousteni.BALICEK)) ?: o.aplikaceVse()) }
            "plex" -> { sekce("tv"); o.otevriRady() }
            "listek" -> { sekce("plocha"); chod.otevri(o.listky.stranka); o.listky.polozka(ktery)?.let(chod::otevri) }
            "klavesy" -> { sekce("start"); o.otevriKlavesy() }
            else -> return false
        }
        vstup = chod.cesta.size
        kresliOkolo()
        return true
    }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (!::nadpis.isInitialized) return super.dispatchKeyEvent(e)
        if (chod.presouva(e)) return true
        val dolu = e.action == KeyEvent.ACTION_DOWN
        val k = e.keyCode
        when {
            Prochazeni.jeSipka(k) -> if (dolu) sipka(k)
            // Přidržené OK je pořád jeden stisk a platí až po puštění. Puštění, jehož stisk patřil jiné obrazovce, nic nedělá.
            Prochazeni.jeOk(k) -> if (dolu) { if (e.repeatCount == 0) okDole = true } else if (okDole) { okDole = false; if (!e.isCanceled) if (vlevo) dovnitr() else chod.ok() }
            k != KeyEvent.KEYCODE_BACK && chod.obsah.zkousiKlavesy -> { if (dolu && e.repeatCount == 0) chod.obsah.klavesa(k, zeSluzby = false); return super.dispatchKeyEvent(e) }
            else -> return super.dispatchKeyEvent(e)
        }
        return true
    }
    private var okDole = false

    private fun sipka(k: Int) {
        if (vlevo) when (k) {
            KeyEvent.KEYCODE_DPAD_UP -> if (kde > 0) prejdi(kde - 1)
            KeyEvent.KEYCODE_DPAD_DOWN -> if (kde < menu.size - 1) prejdi(kde + 1)
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (kde > 0) dovnitr()
        }
        // Doleva je krok zpátky, doprava nic: hodnoty mění jen OK.
        else if (!radky.posun(k) && k == KeyEvent.KEYCODE_DPAD_LEFT) krokZpet()
    }

    override fun onRequestPermissionsResult(kod: Int, prava: Array<String>, vysledky: IntArray) =
        if (Vlastni.povoleno(this)) chod.obsah.otevriSlozky() else chod.rekni("Bez povolení vlastní videa ukázat nejdou")

    private companion object {
        /** Písmo a ikona na jantarové ploše. */
        const val TMAVA = 0xFF17110A.toInt()
        /** Výška hlavičky s kresbou a šířka náhledu vpravo nahoře. */
        const val HLAVA = 214
        const val NAHLED = 640
        const val KRESBA = 400
        /** Kolik místa na šířku má hlavička bez náhledu a mezery před ním. */
        const val SIRKA_OBSAHU = 1920 - 566 - 64 - 72 - 40
        /** Náhled se má postavit znovu, ať ukazoval cokoli. */
        val ZADNY = Any()
    }
}

/** Klávesy, které viděla služba usnadnění. Poslouchá je jen otevřená Zkouška tlačítek, jinak se nikam nedávají. */
internal object Klavesy { @Volatile var posluchac: ((Int) -> Unit)? = null }
