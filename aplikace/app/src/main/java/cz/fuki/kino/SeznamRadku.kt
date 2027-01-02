package cz.fuki.kino

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Handler
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView

/**
 * Řádky jedné stránky nastavení. Kreslí je stejně velké nastavení ([Obrazovka]) i boční menu přes obraz ([BocniMenu]).
 *
 * Výběr si drží samo, ne podle zaměření Androidu: okno bočního menu zaměření mít nesmí, jinak by ho přišla o přehrávač
 * nebo hru pod ním. Klávesy proto dostává od toho, kdo ho kreslí ([posun]).
 */
internal class SeznamRadku(c: Context, private val v: Vzhled, private val uzky: Boolean, private val snimky: SnimkyVidei?,
    private val naVyber: () -> Unit, private val proved: (Radek) -> Unit) : ScrollView(c) {

    /** Řádek nebo dlaždice na obrazovce. */
    private interface Polozka { val r: Radek; fun obnov(); fun zvyrazni(ano: Boolean); fun prekresli() }

    private val sloupec = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; setPadding(0, v.px(4), 0, v.px(24)) }
    private val polozky = ArrayList<Polozka>()
    private var stranka: Stranka? = null
    /** Kam se seznam posouvá. Posun je plynulý, [getScrollY] je proto při držení šipky pozadu. */
    private var cil = 0
    private var ukazHned = false

    /** Stojí ovladač tady? Ve velkém nastavení může stát vlevo na sekci, pak se tu nezvýrazní nic. */
    var drzi = true
        set(ano) { if (field != ano) { field = ano; zvyrazni() } }
    /** Vzhled společný s plochou Promítání, viz [Styl]: plné řádky a záře kolem vybraného. */
    var styl = false
        set(ano) {
            if (field == ano) return
            field = ano
            // Záře jde přes okraj řádku. Ořezává ji až okraj seznamu, proto se seznam o kousek rozšíří a řádky zůstanou, kde byly.
            sloupec.clipChildren = !ano
            sloupec.clipToPadding = !ano
            val o = if (ano) v.px(ZARE) else 0
            val nad = if (ano) v.px(ZARE_NAD) else 0
            sloupec.setPadding(o, v.px(4) + nad, o, v.px(24))
            (layoutParams as? android.view.ViewGroup.MarginLayoutParams)?.let { it.leftMargin = -o; it.rightMargin = -o; it.topMargin = v.px(MEZERA_NAD) - nad; layoutParams = it }
            for (p in polozky) p.prekresli()
        }
    /** Je na stránce mřížka videí? Vpravo nahoře pak bude snímek a nadpis vedle něj nemá poskakovat. */
    val maVidea get() = polozky.any { it.r.video != null }
    val vybrany: Radek? get() = if (drzi) naRadku else null
    /** Řádek, na který by ovladač přišel, i když zrovna stojí jinde. */
    val naRadku: Radek? get() = polozky.getOrNull(stranka?.misto ?: 0)?.r
    /** Popis vybraného řádku, jak ho čtou zkoušky: „Zvuk videí: naplno“. */
    val popisVybraneho get() = (polozky.getOrNull(stranka?.misto ?: 0) as? View)?.contentDescription?.toString().orEmpty()
    /** Kde je vybraný řádek na plátně. Pro zkoušky. */
    internal fun kde() = IntArray(2).also { (polozky.getOrNull(stranka?.misto ?: 0) as? View)?.getLocationOnScreen(it) }.let { it[0] to it[1] }

    init {
        isVerticalScrollBarEnabled = false
        isFocusable = false
        isFocusableInTouchMode = false
        descendantFocusability = FOCUS_BLOCK_DESCENDANTS
        overScrollMode = OVER_SCROLL_NEVER
        // Co je za okrajem, mizí do ztracena: je vidět, že seznam pokračuje.
        isVerticalFadingEdgeEnabled = true
        setFadingEdgeLength(v.px(46))
        addView(sloupec, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        // Až po rozložení, ne během něj: nasazení obrázku by si jinak řeklo o další rozložení uprostřed toho běžícího.
        val dohled = Runnable { snimkyVDohledu() }
        fun prepocitej() { removeCallbacks(dohled); post(dohled) }
        if (snimky != null) {
            setOnScrollChangeListener { _, _, _, _, _ -> prepocitej() }
            sloupec.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> prepocitej() }
        }
    }

    // Pozadí pod seznamem je průsvitné nebo má přechod, okraj se proto nesmí začernit.
    override fun getSolidColor() = 0

    override fun onLayout(jine: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(jine, l, t, r, b)
        if (ukazHned || jine) { ukazHned = false; ukazVybrany(hned = true) }
    }

    /** Nakreslí stránku. Výběr drží klíč řádku: seznam se mohl mezitím změnit nebo přerovnat, místo je až záloha. */
    fun ukaz(s: Stranka) {
        val radky = s.radky()
        val misto = s.vybrane?.let { k -> radky.indexOfFirst { it.klic == k }.takeIf { it >= 0 } } ?: s.misto
        val nova = stranka !== s
        stranka = s
        sloupec.removeAllViews()
        polozky.clear()
        // Dlaždice jdou vedle sebe, řádky přes celou šířku.
        var rada: LinearLayout? = null
        // Neúplná řada se doplní prázdnými místy, ať dlaždice nejsou roztažené.
        fun dopln() { rada?.let { x -> while (x.childCount < SLOUPCU) x.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f).apply { leftMargin = v.px(MEZERA) }) }; rada = null }
        var oddil = ""
        for (r in radky) {
            if (!r.dlazdice || uzky) {
                dopln()
                if (r.oddil.isNotEmpty() && r.oddil != oddil) {
                    oddil = r.oddil
                    sloupec.addView(v.text(if (uzky) 21 else 23, Vzhled.DATUM, co = oddil), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = v.px(if (sloupec.childCount == 0) 0 else 20); bottomMargin = v.px(10); leftMargin = v.px(VNITRNI) })
                }
                sloupec.addView(RadekView(r, polozky.size).also { polozky += it }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = v.px(6) })
                continue
            }
            if (rada?.childCount == SLOUPCU) dopln()
            val kam = rada ?: LinearLayout(context).also { rada = it; sloupec.addView(it, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = v.px(MEZERA) }) }
            kam.addView(DlazdiceView(r, polozky.size).also { polozky += it }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { if (kam.childCount > 0) leftMargin = v.px(MEZERA) })
        }
        dopln()
        s.misto = misto.coerceIn(0, maxOf(0, polozky.size - 1))
        if (nova) { cil = 0; scrollTo(0, 0) }
        zvyrazni()
        ukazHned = true
    }

    fun obnov() { for (p in polozky) p.obnov() }

    private fun zvyrazni() { val m = stranka?.misto ?: 0; for ((i, p) in polozky.withIndex()) p.zvyrazni(drzi && i == m) }

    /** Šipka. Vrací false, když v tom směru nic není a rozhodne ten, kdo seznam kreslí (třeba krok zpátky). */
    fun posun(k: Int): Boolean {
        val i = stranka?.misto ?: return false
        val tady = polozky.getOrNull(i) as? View ?: return false
        fun dlazdice(n: Int) = polozky.getOrNull(n) is DlazdiceView
        if (dlazdice(i)) {
            var od = i; while (dlazdice(od - 1)) od--
            var po = i; while (dlazdice(po + 1)) po++
            vyber(when (k) {
                // Vlevo a vpravo se jde po videích, jak jdou za sebou, i přes konec řady. Před prvním a za posledním nic není.
                KeyEvent.KEYCODE_DPAD_LEFT -> maxOf(od, i - 1)
                KeyEvent.KEYCODE_DPAD_RIGHT -> minOf(po, i + 1)
                KeyEvent.KEYCODE_DPAD_UP -> if (i - SLOUPCU >= od) i - SLOUPCU else od - 1
                else -> if (i + SLOUPCU <= po) i + SLOUPCU else if ((i - od) / SLOUPCU < (po - od) / SLOUPCU) po else po + 1
            })
            return true
        }
        val dolu = when (k) { KeyEvent.KEYCODE_DPAD_UP -> false; KeyEvent.KEYCODE_DPAD_DOWN -> true; else -> return false }
        // Řádek delší než seznam (hlášení projektoru) se napřed dočte do konce, teprve pak se jde dál.
        val o = obdelnik(tady)
        if (dolu && o.bottom > cil + height + v.px(4) && o.height() > height - 2 * v.px(OKRAJ)) { posunNa(minOf(cil + height * 2 / 3, o.bottom - height + v.px(OKRAJ))); return true }
        if (!dolu && o.top < cil - v.px(4)) { posunNa(maxOf(cil - height * 2 / 3, o.top - v.px(OKRAJ))); return true }
        // Z řádku nahoru do mřížky se vchází na začátek její poslední řady, ne doprostřed.
        if (!dolu && dlazdice(i - 1)) { var od = i - 1; while (dlazdice(od - 1)) od--; vyber(od + (i - 1 - od) / SLOUPCU * SLOUPCU) }
        else vyber(if (dolu) i + 1 else i - 1)
        return true
    }

    private fun vyber(n: Int) {
        val s = stranka ?: return
        if (n !in polozky.indices || n == s.misto && drzi) return
        s.misto = n
        s.vybrane = polozky[n].r.klic.ifEmpty { null }
        zvyrazni()
        ukazVybrany(hned = false)
        naVyber()
    }

    private fun obdelnik(w: View) = Rect().also { w.getDrawingRect(it); offsetDescendantRectToMyCoords(w, it) }

    private fun posunNa(kam: Int, hned: Boolean = false) {
        cil = kam.coerceIn(0, maxOf(0, sloupec.height - height))
        if (hned) scrollTo(0, cil) else smoothScrollTo(0, cil)
    }

    private fun ukazVybrany(hned: Boolean) {
        val m = stranka?.misto ?: return
        val w = polozky.getOrNull(m) as? View ?: return
        if (height == 0) return
        val o = obdelnik(w)
        val okraj = v.px(OKRAJ)
        posunNa(when {
            m == 0 -> 0
            o.top - okraj < cil -> o.top - okraj
            o.bottom + okraj > cil + height -> minOf(o.bottom + okraj - height, o.top - okraj)
            else -> cil
        }, hned)
    }

    private fun plocha(vybrane: Boolean): android.graphics.drawable.Drawable = if (styl && vybrane) Zarici(v, 16, 0xFF2B3442.toInt()) else GradientDrawable().apply {
        cornerRadius = v.px(16).toFloat()
        setColor(if (vybrane) 0xF22B3543.toInt() else if (styl) 0xE61A2029.toInt() else 0x14FFFFFF)
        setStroke(v.px(4), if (vybrane) Vzhled.JANTAR else Color.TRANSPARENT)
    }

    private inner class RadekView(override val r: Radek, private val kolikaty: Int) : LinearLayout(context), Polozka {
        private val nazev = v.text(if (uzky) 29 else 32, if (r.tlumene) Vzhled.TLUMENA else Vzhled.BILA, co = r.popis)
        private val hodnota = v.text(if (uzky) 25 else 28, Vzhled.DATUM).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END; gravity = Gravity.END }
        private val ikona = if (r.ikona == 0) null else ImageView(context).apply { setImageResource(r.ikona); scaleType = ImageView.ScaleType.FIT_CENTER }
        private val spinac = r.zapnuto?.let { Spinac(context, v) }
        private val sipka = if (r.dal) ImageView(context).apply { setImageResource(R.drawable.ic_chevron_right) } else null
        private var ukazane: Boolean? = null

        init {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(v.px(VNITRNI), v.px(12), v.px(if (uzky) 18 else 22), v.px(14))
            minimumHeight = v.px(if (uzky) 68 else 74)
            if (ikona != null) addView(ikona, LayoutParams(v.px(if (uzky) 32 else 36), v.px(if (uzky) 32 else 36)).apply { rightMargin = v.px(if (uzky) 18 else 24) })
            addView(LinearLayout(context).apply {
                orientation = VERTICAL
                // V úzkém menu se dlouhá hodnota vedle jména nevejde, proto je pod ním.
                addView(nazev)
                if (r.text.isNotEmpty()) addView(v.text(if (uzky) 21 else 24, Vzhled.TLUMENA, co = r.text).apply { setLineSpacing(0f, 1.3f) }, LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = v.px(8) })
                if (uzky) addView(hodnota, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = v.px(4) })
            }, LayoutParams(0, WRAP_CONTENT, 1f))
            if (uzky) hodnota.gravity = Gravity.START
            else addView(hodnota, LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { leftMargin = v.px(30) })
            if (spinac != null) addView(spinac, LayoutParams(v.px(58), v.px(32)).apply { leftMargin = v.px(18) })
            if (sipka != null) addView(sipka, LayoutParams(v.px(30), v.px(30)).apply { leftMargin = v.px(14) })
            // Pro myš a dotyk. Ovladač jde přes [posun] a [proved].
            setOnClickListener { vyber(kolikaty); proved(r) }
            isFocusable = false
            obnov()
            zvyrazni(false)
        }

        override fun obnov() {
            val h = r.napsano()
            if (hodnota.text.toString() != h) hodnota.text = h
            hodnota.visibility = if (h.isEmpty()) GONE else VISIBLE
            r.zapnuto?.let { spinac?.nastav(it()) }
            contentDescription = listOf(r.popis, h).filter { it.isNotEmpty() }.joinToString(": ")
        }

        override fun prekresli() { val ano = ukazane == true; ukazane = null; zvyrazni(ano) }
        override fun zvyrazni(ano: Boolean) {
            if (ukazane == ano) return
            ukazane = ano
            background = plocha(ano)
            val barva = ColorStateList.valueOf(if (ano) Vzhled.JANTAR else Vzhled.TLUMENA)
            ikona?.imageTintList = barva
            sipka?.imageTintList = barva
        }
    }

    /** Video v mřížce: snímek, číslo pořadí, jméno a jestli hraje. */
    private inner class DlazdiceView(override val r: Radek, private val kolikaty: Int) : LinearLayout(context), Polozka {
        private val obrazek = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        private val stavVidea = v.text(21, Vzhled.TLUMENA).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        private var ukazane: Boolean? = null

        init {
            orientation = VERTICAL
            setPadding(v.px(8), v.px(8), v.px(8), v.px(14))
            addView(FrameLayout(context).apply {
                background = GradientDrawable().apply { cornerRadius = v.px(12).toFloat(); setColor(0xFF0B0E13.toInt()) }
                clipToOutline = true
                addView(obrazek, MATCH_PARENT, MATCH_PARENT)
                if (r.znacka.isNotEmpty()) addView(v.text(22, tucne = true, co = r.znacka).apply {
                    gravity = Gravity.CENTER
                    minWidth = v.px(40)
                    setPadding(v.px(10), v.px(3), v.px(10), v.px(5))
                    background = GradientDrawable().apply { cornerRadius = v.px(20).toFloat(); setColor(0xCC090C11.toInt()) }
                }, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.START).apply { leftMargin = v.px(10); topMargin = v.px(10) })
            }, LayoutParams(MATCH_PARENT, v.px(DLAZDICE)))
            addView(v.text(28, co = r.popis).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = v.px(10); leftMargin = v.px(8); rightMargin = v.px(8) })
            addView(stavVidea, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = v.px(2); leftMargin = v.px(8); rightMargin = v.px(8) })
            // Video, které teď nehraje, je v mřížce ztlumené.
            obrazek.alpha = if (r.tlumene) 0.35f else 1f
            setOnClickListener { vyber(kolikaty); proved(r) }
            isFocusable = false
            obnov()
            zvyrazni(false)
        }

        private val klic = r.video?.let(SnimkyVidei::klic)
        private var chce = false

        /** [videt] = dlaždice je na obrazovce nebo těsně vedle. Jinak snímek pustí. Vrací klíč snímku, o který stojí. */
        fun snimek(videt: Boolean): String? {
            val u = r.video
            if (u == null || klic == null || snimky == null) return null
            if (videt != chce) {
                chce = videt
                if (videt) snimky.chci(u, klic) { b -> if (chce) obrazek.setImageBitmap(b) } else obrazek.setImageBitmap(null)
            }
            return klic.takeIf { videt }
        }

        fun drzi() = (obrazek.drawable as? BitmapDrawable)?.bitmap

        override fun obnov() {
            val h = r.napsano()
            if (stavVidea.text.toString() != h) stavVidea.text = h
            contentDescription = listOf(r.popis, h).filter { it.isNotEmpty() }.joinToString(": ")
        }

        override fun prekresli() { val ano = ukazane == true; ukazane = null; zvyrazni(ano) }
        override fun zvyrazni(ano: Boolean) { if (ukazane != ano) { ukazane = ano; background = plocha(ano) } }
    }

    /**
     * Snímek dostanou jen dlaždice, které jsou vidět nebo kousek za okrajem. Ostatní ho pustí a z fronty vypadnou.
     * Volá se po každém rozložení a posunu seznamu.
     */
    private fun snimkyVDohledu() {
        val s = snimky ?: return
        if (height == 0) return
        val od = scrollY - v.px(REZERVA)
        val po = scrollY + height + v.px(REZERVA)
        s.jen(polozky.filterIsInstance<DlazdiceView>().mapNotNull { p -> obdelnik(p).let { o -> p.snimek(o.bottom >= od && o.top <= po) } })
    }

    /** Pro zkoušky: které snímky z videí dlaždice právě drží. */
    internal fun drzene(): List<Bitmap> = polozky.filterIsInstance<DlazdiceView>().mapNotNull { it.drzi() }

    companion object {
        /** Mezera mezi hlavičkou velkého nastavení a prvním řádkem. */
        const val MEZERA_NAD = 18
        /** Mřížka videí: kolik vedle sebe, mezera mezi nimi a výška snímku v dlaždici. */
        private const val SLOUPCU = 3
        private const val MEZERA = 16
        private const val DLAZDICE = 196
        /** Jak daleko za okrajem má dlaždice ještě snímek: asi půl řady. */
        private const val REZERVA = 150
        /** Kolik má být vidět nad a pod vybraným řádkem, ať je znát, co je dál. */
        private const val OKRAJ = 78
        private const val VNITRNI = 24
        /** Kolik místa má záře vybraného řádku po stranách. */
        private const val ZARE = 26
        private const val ZARE_NAD = 14
    }
}

/** Vypínač vpravo v řádku. Jen ukazuje stav, přepíná ho OK na celém řádku. */
internal class Spinac(c: Context, v: Vzhled) : View(c) {
    private var ano = false
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()
    private val okraj = v.px(4).toFloat()

    fun nastav(ano: Boolean) { if (this.ano != ano) { this.ano = ano; invalidate() } }

    override fun onDraw(k: Canvas) {
        val h = height.toFloat()
        r.set(0f, 0f, width.toFloat(), h)
        p.color = if (ano) Vzhled.JANTAR else 0x40FFFFFF
        k.drawRoundRect(r, h / 2, h / 2, p)
        p.color = if (ano) 0xFF1B1206.toInt() else Vzhled.TLUMENA
        k.drawCircle(if (ano) width - h / 2 else h / 2, h / 2, h / 2 - okraj, p)
    }
}

/**
 * Snímky z videí pro mřížku a velký náhled. Čtou se jeden po druhém: dekódovat několik 4K videí najednou by projektor
 * zahltilo. Na řadě je nejdřív video, na kterém stojí ovladač. Snímek chtějí jen dlaždice, které jsou vidět nebo těsně
 * vedle ([jen]), ostatní ho pouštějí: s desítkami videí by jinak paměť rostla bez konce. Všechno kromě čtení samého
 * běží na hlavním vlákně.
 */
internal class SnimkyVidei(c: Context, private val ui: Handler, private val zije: () -> Boolean) {
    private val slozka = java.io.File(c.cacheDir, "nahledy")
    /** Posledních pár snímků v paměti, ať se při každém překreslení nečtou znovu. Null = snímek se získat nepovedlo. */
    private val mam = object : LinkedHashMap<String, Bitmap?>(16, 0.75f, true) {
        override fun removeEldestEntry(nejstarsi: MutableMap.MutableEntry<String, Bitmap?>?) = size > SNIMKU
    }
    /** Klíče snímků, které někdo na obrazovce chce a ještě nejsou. První je na řadě. */
    private val fronta = ArrayList<String>()
    private val soubory = HashMap<String, java.io.File>()
    /** Kdo chce snímek ukázat, až bude. */
    private val zajemci = HashMap<String, ArrayList<(Bitmap?) -> Unit>>()
    private var cteSe: String? = null
    /** Snímek, který ukazuje velký náhled. O něj se stojí, i když jeho dlaždice vidět není. */
    var vNahledu: String? = null
    /** Nastavení není vidět (Domů, jiná aplikace): rozečtený snímek doběhne, další se nezačnou. */
    var stoji = false
        set(ano) { field = ano; if (ano) fronta.clear() }

    /** [ukaz] dostane snímek hned, když už je, jinak až se přečte. [hned] = na řadu jde jako první. */
    fun chci(u: Uri, k: String, hned: Boolean = false, ukaz: (Bitmap?) -> Unit) {
        if (k in mam) return ukaz(mam[k])
        zajemci.getOrPut(k) { ArrayList() } += ukaz
        soubory[k] = java.io.File(u.path ?: return)
        // Už se čte: nespouští se podruhé.
        if (k == cteSe) return
        if (hned) { fronta.remove(k); fronta.add(0, k) } else if (k !in fronta) fronta += k
        if (cteSe == null) dalsi()
    }

    private fun dalsi() {
        if (stoji || fronta.isEmpty()) return
        val k = fronta.removeAt(0)
        val video = soubory[k] ?: return dalsi()
        cteSe = k
        Thread {
            val b = try { Vzhled.nahledVidea(slozka, video, k) } catch (e: Exception) { null }
            ui.post {
                cteSe = null
                if (!zije()) return@post
                mam[k] = b
                zajemci.remove(k)?.forEach { it(b) }
                dalsi()
            }
        }.start()
    }

    /** Obrazovka se staví znovu: snímky pro to, co na ní bylo, už nikdo neuvidí. Rozečtený doběhne a uloží se. */
    fun zapomen() { fronta.clear(); zajemci.clear(); soubory.clear(); vNahledu = null }

    /** O jiné snímky než [klice] a ten v náhledu už nikdo nestojí. */
    fun jen(klice: List<String>) { val chtene = (klice + listOfNotNull(vNahledu)).toSet(); fronta.retainAll(chtene); zajemci.keys.retainAll(chtene) }

    internal fun vPameti(): List<Bitmap> = mam.values.filterNotNull()

    companion object {
        /** Kolik snímků se drží v paměti. Jeden má necelý megabajt, ostatní se berou ze souboru. */
        private const val SNIMKU = 12
        fun klic(u: Uri): String? = u.path?.let { Vzhled.klicNahledu(java.io.File(it)) }
    }
}
