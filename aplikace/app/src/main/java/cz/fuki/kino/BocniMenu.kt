package cz.fuki.kino

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Nastavení přes běžící obraz (Fuki 29. 12., issue #70): tlačítko ☰ vysune zprava úzký panel, zbytek obrazu zůstane, jak
 * je, a hraje dál. Další ☰ panel zavře, Zpět vrací o stránku výš a z první zavírá. Stránky jsou tytéž co ve velkém
 * nastavení ([Obsah]).
 *
 * Kreslí se na dvě místa ([Misto]): v Televizi jako vrstva v její vlastní obrazovce, protože další obrazovka by zavřela
 * přehrávač, a přes hru nebo Plex jako okno služby usnadnění ([Domu]). Zaměření nemá ani v jednom, klávesy mu předává
 * ten, kdo ho drží.
 */
internal class BocniMenu(c: Context, private val misto: Misto, private val poZavreni: () -> Unit = {}) : Prochazeni(c, pres = true) {
    /** Kam se panel kreslí. */
    interface Misto {
        /** Vrátí false, když to nejde. */
        fun pridej(w: View, sirka: Int): Boolean
        fun odeber(w: View)
    }

    /** Vrstva v obrazovce Kina. Přehrávač pod ní běží dál. */
    class Vrstva(private val koren: () -> FrameLayout) : Misto {
        override fun pridej(w: View, sirka: Int): Boolean { koren().addView(w, FrameLayout.LayoutParams(sirka, MATCH_PARENT, Gravity.END)); return true }
        override fun odeber(w: View) = koren().removeView(w)
    }

    /** Vlastní okno přes cokoli. Přes cizí obraz ho smí otevřít jen služba usnadnění. */
    class Okno(private val c: Context, private val typOkna: Int = WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY) : Misto {
        private fun okna() = c.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        override fun pridej(w: View, sirka: Int): Boolean = try {
            okna().addView(w, WindowManager.LayoutParams(sirka, MATCH_PARENT, typOkna,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT).apply { gravity = Gravity.RIGHT or Gravity.TOP })
            true
        } catch (e: RuntimeException) { android.util.Log.w("FukiKino", "Boční menu: ${e.javaClass.simpleName}"); false }
        override fun odeber(w: View) { try { okna().removeViewImmediate(w) } catch (e: IllegalArgumentException) { /* už tam není */ } }
    }

    private val nadpis = v.text(48, tucne = true).apply { maxLines = 2 }
    private val co = v.text(24, Vzhled.TLUMENA).apply { setLineSpacing(0f, 1.25f); maxLines = 4; ellipsize = android.text.TextUtils.TruncateAt.END }
    private val cisla = LinearLayout(c).apply { visibility = View.GONE }
    private val zpravaDole = v.text(25, Vzhled.JANTAR).apply { visibility = View.GONE; setLineSpacing(0f, 1.25f) }
    private val veta = v.text(24, Vzhled.BILA).apply { gravity = Gravity.CENTER_VERTICAL; setLineSpacing(0f, 1.25f); maxLines = 3; ellipsize = android.text.TextUtils.TruncateAt.END }
    private val napoveda = v.text(21, Vzhled.TLUMENA)
    override val seznam = SeznamRadku(c, v, uzky = true, snimky = null, naVyber = ::kresliOkolo) { proved(it) }

    /** To, co přijíždí a odjíždí. Okolo je [okno], které sahá až ke kraji plátna. */
    private val panel = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(v.px(40), v.px(44), v.px(34), v.px(32))
        background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0xF510151C.toInt(), 0xFB0B0F14.toInt()))
        addView(nadpis)
        addView(co, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = v.px(10) })
        addView(cisla, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = v.px(16) })
        addView(seznam, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f).apply { topMargin = v.px(20) })
        addView(View(context).apply { setBackgroundColor(0x24FFFFFF) }, LinearLayout.LayoutParams(MATCH_PARENT, v.px(2).coerceAtLeast(1)))
        addView(zpravaDole, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = v.px(14) })
        addView(veta, LinearLayout.LayoutParams(MATCH_PARENT, v.px(104)))
        addView(napoveda, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = v.px(12) })
    }
    private val okno = FrameLayout(c).apply {
        contentDescription = "nastavení přes obraz"
        // Video v Televizi je díra v okně a Android kreslí jen tam, kde při rozložení něco leželo. Panel v tu chvíli stojí
        // ještě za okrajem, takže by po příjezdu nebyl vidět. Místo proto drží okolí, které se nehýbe.
        setWillNotDraw(false)
        addView(panel, MATCH_PARENT, MATCH_PARENT)
    }
    /** Okno je na plátně, i když už odjíždí. */
    private var vlozene = false

    var videt = false
        private set
    override val zije get() = videt
    override val naPlatne get() = videt
    override var otevreni = 0
        private set

    /** Co je na panelu, pro zkoušky. */
    internal val vybrano get() = if (videt) seznam.popisVybraneho else ""
    internal val radek get() = if (videt) seznam.vybrany else null
    internal val naNadpisu get() = if (videt) nadpis.text.toString() else ""
    internal val pohled: View get() = okno

    private val hlavni = Stranka("Nastavení", "Obraz hraje dál, změny platí hned.", klic = "hlavni") {
        obsah.sekce.map { s -> Radek(s.jmeno, { if (obsah.maNove(s)) "●  nová verze" else "" }, ikona = s.ikona, oddil = s.skupina, dal = true, klic = s.klic) { otevri(s.stranka) } }
    }

    private val obnova = object : Runnable { override fun run() { obsah.merTeploty(); obnov(); ui.postDelayed(this, 2_000) } }
    private val usni = Runnable { zavri() }

    /** Vysune panel na první stránce. */
    fun ukaz(): Boolean {
        if (videt) return true
        okno.animate().cancel(); panel.animate().cancel()
        if (vlozene) { misto.odeber(okno); vlozene = false }
        val sirka = v.px(SIRKA)
        if (!misto.pridej(okno, sirka)) return false
        // Dva panely přes sebe ne: tenhle vystřídá ten s lístky i menu otevřené jinde. Až když se opravdu vešel na plátno,
        // jinak by po odmítnutém okně nezůstal žádný.
        Domu.ziva?.panel?.schovej(hned = true)
        zavriOtevrene()
        vlozene = true
        videt = true
        otevreni++
        otevrene = java.lang.ref.WeakReference(this)
        // Štítek s teplotou v pravém rohu uhne vedle panelu, ať je vidět i při jeho nastavování.
        Domu.ziva?.stitek?.uhni(sirka)
        cesta.clear()
        otevri(hlavni)
        panel.translationX = sirka.toFloat()
        panel.animate().translationX(0f).setDuration(PRIJEZD_MS).setInterpolator(DecelerateInterpolator(1.6f)).start()
        obnova.run()
        odlozSpanek()
        return true
    }

    /** Klávesy od té chvíle nedostává, obraz ještě odjede. [hned] = bez odjezdu. */
    fun zavri(hned: Boolean = false) {
        if (!videt) { if (hned && vlozene) uklid(); return }
        videt = false
        if (otevrene?.get() === this) otevrene = null
        ui.removeCallbacks(obnova); ui.removeCallbacks(usni)
        okDole = false; zpetDole = false
        zrusPresun()
        Domu.ziva?.stitek?.uhni(0)
        if (hned) uklid()
        // Okno se ruší až po animaci a mimo ni, rušit ho uprostřed kreslení Android nesnese.
        else panel.animate().translationX(okno.width.toFloat()).setDuration(ODJEZD_MS).setInterpolator(AccelerateInterpolator()).withEndAction { ui.post { if (!videt) uklid() } }.start()
        poZavreni()
    }

    private fun uklid() { panel.animate().cancel(); if (vlozene) { vlozene = false; misto.odeber(okno) } }

    override fun odesel() = zavri(hned = true)

    private var okDole = false
    private var zpetDole = false

    /**
     * Klávesa z ovladače, dokud panel svítí. Vrací, jestli si ji vzal; co si nevezme (hlasitost), jde dál. OK a Zpět
     * platí až při puštění, ať jejich puštění nedostane to, co se právě otevřelo nebo co je pod panelem.
     */
    fun klavesa(e: KeyEvent): Boolean {
        if (!videt) return false
        val dolu = e.action == KeyEvent.ACTION_DOWN
        val k = e.keyCode
        val prvni = dolu && e.repeatCount == 0
        when {
            k == volby.menuKod -> if (prvni) zavri()
            k == KeyEvent.KEYCODE_BACK -> if (presun != null) doPresunu(e) else if (prvni) zpetDole = true else if (!dolu && zpetDole) { zpetDole = false; if (!e.isCanceled && !zpet()) zavri() }
            jeSipka(k) || jeOk(k) -> when {
                doPresunu(e) -> Unit
                jeSipka(k) -> if (dolu && !seznam.posun(k) && k == KeyEvent.KEYCODE_DPAD_LEFT) zpet()
                prvni -> okDole = true
                !dolu && okDole -> { okDole = false; if (!e.isCanceled) seznam.vybrany?.let(::proved) }
            }
            else -> return false
        }
        if (videt) odlozSpanek()
        return true
    }

    private fun odlozSpanek() { ui.removeCallbacks(usni); ui.postDelayed(usni, dobaMs) }

    override fun kresliOkolo() {
        val s = tady
        fun pis(t: TextView, co: String) { if (t.text.toString() != co) t.text = co }
        pis(nadpis, s.nadpis)
        pis(co, s.popis())
        val c = s.cisla?.invoke().orEmpty()
        if (cisla.childCount != c.size) { cisla.removeAllViews(); for (x in c) cisla.addView(LinearLayout(cisla.context).apply { orientation = LinearLayout.VERTICAL; addView(v.text(23, Vzhled.TLUMENA, co = x.jmeno)); addView(v.text(52, tucne = true)) }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)) }
        for ((i, x) in c.withIndex()) ((cisla.getChildAt(i) as LinearLayout).getChildAt(1) as TextView).let { pis(it, x.hodnota); it.setTextColor(x.barva) }
        cisla.visibility = if (c.isEmpty()) View.GONE else View.VISIBLE
        pis(zpravaDole, zprava)
        zpravaDole.visibility = if (zprava.isEmpty()) View.GONE else View.VISIBLE
        val r = seznam.vybrany
        pis(veta, r?.podpis.orEmpty())
        // Bez věty dole zbude víc místa na řádky.
        veta.visibility = if (veta.text.isEmpty()) View.GONE else View.VISIBLE
        pis(napoveda, if (presun != null) "▲ ▼ přesunout     OK položit     Zpět vrátit" else if (cesta.size == 1) "OK otevřít     Zpět nebo ☰ zavřít" else "${ok(r)}     Zpět o krok     ☰ zavřít")
    }

    companion object {
        /** Třetina plátna. */
        internal const val SIRKA = 640
        private const val PRIJEZD_MS = 240L
        private const val ODJEZD_MS = 170L
        /** Po jaké době bez ovladače se zapomenuté menu samo zavře. Zkoušky to zkracují. */
        @Volatile internal var dobaMs = 3 * 60_000L

        /** Menu, které právě svítí, ať ho otevřel kdokoli. */
        private var otevrene: java.lang.ref.WeakReference<BocniMenu>? = null
        /** Zavře menu, ať je v Televizi nebo přes hru. */
        fun zavriOtevrene(hned: Boolean = true) { otevrene?.get()?.zavri(hned) }
    }
}
