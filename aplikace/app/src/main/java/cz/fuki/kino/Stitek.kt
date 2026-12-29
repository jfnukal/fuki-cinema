package cz.fuki.kino

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.TextView

/**
 * Malý štítek s teplotou laseru v rohu přes cokoli, co je na plátně (Fuki 28. 12.: „Chci mít možnost zobrazit tu teplotu
 * na popředí… a dát ji někam do rohu“). K ní volitelně rozlišení a jas laseru, viz [Signal].
 *
 * Kreslí ho služba usnadnění ([Domu]) jako titulky a panel přes hru. Na nic nesahá a klávesy pouští dál. Zapíná se
 * v Nastavení → Teploty → Údaje v rohu, běží jen, dokud je zapnutý.
 */
internal class Stitek(private val c: Context, private val typOkna: Int = WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY) {
    private val ui = Handler(Looper.getMainLooper())
    private var okno: TextView? = null
    private var roh = 0
    private var chciObraz = false
    private var chciJas = false

    private var teploty: List<Teploty.Udaj> = emptyList()
    private var obraz: Signal.Udaj? = null
    private var jas: Signal.Jas? = null
    private var meri = false
    private var zmereno = 0L
    private var kolikaty = 0
    /** Odkud šel obraz při posledním měření. Jakmile se to změní, rozlišení se čte hned. */
    private var odkud: Any? = null

    private val tik = object : Runnable { override fun run() { mer(); kresli(); ui.postDelayed(this, OBNOVA_MS) } }

    /** Pravý kraj zabírá boční menu široké [posun] bodů, štítek vpravo se postaví vedle něj. Nula = zpátky do rohu. */
    private var posun = 0
    fun uhni(kolik: Int) {
        if (posun == kolik) return
        posun = kolik
        val o = okno ?: return
        try { okna().updateViewLayout(o, (o.layoutParams as WindowManager.LayoutParams).apply { x = okraj() }) } catch (e: IllegalArgumentException) { /* už tam není */ }
    }
    private fun okraj() = Vzhled(c).px(24) + if (roh == VPRAVO_NAHORE || roh == VPRAVO_DOLE) posun else 0

    /** Jak daleko od kraje štítek stojí. Pro zkoušky. */
    internal val odKraje get() = (okno?.layoutParams as? WindowManager.LayoutParams)?.x
    val napsano get() = okno?.takeIf { it.visibility == View.VISIBLE }?.text?.toString()

    /** Ukáže, přesune nebo schová štítek podle nastavení. */
    fun nastav() {
        val v = Volby(c)
        chciObraz = v.rohRozliseni; chciJas = v.rohJas
        if (v.roh != roh || (v.roh != 0 && okno == null)) { zrus(); roh = v.roh; if (roh != 0) otevri() }
        if (okno == null) return
        kolikaty = 0
        ui.removeCallbacks(tik); tik.run()
    }

    fun konec() { roh = 0; zrus() }

    private fun okna() = c.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    private fun otevri() {
        val v = Vzhled(c)
        val t = v.text(28, Vzhled.BILA).apply {
            setPadding(v.px(18), v.px(8), v.px(18), v.px(8))
            background = GradientDrawable().apply { cornerRadius = v.px(14).toFloat(); setColor(Color.argb(0xA6, 6, 8, 12)) }
            contentDescription = "teplota v rohu"
        }
        val kde = WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, typOkna,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT).apply {
            gravity = when (roh) { VLEVO_NAHORE -> Gravity.TOP or Gravity.LEFT; VLEVO_DOLE -> Gravity.BOTTOM or Gravity.LEFT; VPRAVO_DOLE -> Gravity.BOTTOM or Gravity.RIGHT; else -> Gravity.TOP or Gravity.RIGHT }
            x = okraj(); y = v.px(14)
        }
        try { okna().addView(t, kde); okno = t }
        catch (e: RuntimeException) { android.util.Log.w("FukiKino", "Štítek: ${e.javaClass.simpleName}") }
    }

    private fun zrus() {
        ui.removeCallbacks(tik)
        okno?.let { try { okna().removeViewImmediate(it) } catch (e: IllegalArgumentException) { /* už tam není */ } }
        okno = null
    }

    /** Pustil Fuki z Kina vstup HDMI? Null = nevíme, třeba vstup nebo aplikaci otevřel jinudy. */
    private fun zHdmi(): Boolean? = if (Vpredu.obrazovka != null) false else Panel.kdeJsem(Spousteni.posledni, Domu.spusteno, null)?.let { it.druh == "hdmi" }

    private fun mer() {
        // Se zhasnutým projektorem není co ukazovat ani proč ovladač budit.
        if (meri || !(c.getSystemService(Context.POWER_SERVICE) as PowerManager).isInteractive) return
        meri = true
        val hdmi = zHdmi(); val mimo = Vpredu.obrazovka == null
        val ted = Vpredu.obrazovka to hdmi
        // Rozlišení se mění málokdy, stačí ho číst každé třetí měření a hned po přepnutí jinam.
        val iObraz = chciObraz && (kolikaty++ % 3 == 0 || ted != odkud)
        odkud = ted
        val iJas = chciJas
        Thread({
            val t = try { Teploty.nacti() } catch (e: Exception) { emptyList() }
            val o = if (iObraz) try { Signal.nacti(hdmi) } catch (e: Exception) { null } else null
            val j = if (iJas) try { Signal.jas() } catch (e: Exception) { null } else null
            if (iObraz && mimo) try { Signal.mimoKino = System.currentTimeMillis() to (listOf("z Kina puštěné HDMI: " + when (hdmi) { true -> "ano"; false -> "ne"; null -> "neví se" }) + Signal.syrove()) } catch (e: Exception) { /* příště */ }
            ui.post {
                meri = false
                teploty = t; if (iObraz) obraz = o; jas = j; zmereno = Teploty.hodiny()
                kresli()
            }
        }, "stitek").apply { isDaemon = true }.start()
    }

    private fun kresli() {
        val o = okno ?: return
        // Na obrazovce teplot jsou čísla velká a zhasnutá plocha má být černá celá.
        val videt = Vpredu.obrazovka != TeplotyObrazovka::class.java && !Plocha.tma
        if ((o.visibility == View.VISIBLE) != videt) o.visibility = if (videt) View.VISIBLE else View.GONE
        val cerstve = Teploty.cerstve(Teploty.hodiny(), zmereno)
        val s = napis(if (cerstve) teploty else emptyList(), obraz.takeIf { cerstve && chciObraz }, jas.takeIf { cerstve && chciJas })
        if (o.text.toString() != s.toString()) o.text = s
    }

    companion object {
        private const val OBNOVA_MS = 2_000L
        const val VLEVO_NAHORE = 1
        const val VPRAVO_NAHORE = 2
        const val VLEVO_DOLE = 3
        const val VPRAVO_DOLE = 4
        val ROHY = listOf(0 to "vypnuto", VPRAVO_NAHORE to "vpravo nahoře", VLEVO_NAHORE to "vlevo nahoře", VLEVO_DOLE to "vlevo dole", VPRAVO_DOLE to "vpravo dole")

        /** Teplota v barvě tepla, za ní zbytek. Co se nedozvíme, prostě chybí; místo teploty jsou tři tečky. */
        internal fun napis(t: List<Teploty.Udaj>, obraz: Signal.Udaj?, jas: Signal.Jas?): CharSequence {
            val hlavni = Teploty.shrnuti(t)
            val teplota = hlavni.slovy.ifEmpty { "…" }
            val barva = Teploty.barva(hlavni.stupne)
            return SpannableStringBuilder(teplota).apply {
                setSpan(ForegroundColorSpan(barva), 0, teplota.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                if (jas != null) append("   jas ").append(jas.slovy)
                if (obraz != null) append("   ").append(obraz.slovy)
            }
        }
    }
}
