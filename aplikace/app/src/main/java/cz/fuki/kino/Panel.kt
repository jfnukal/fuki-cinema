package cz.fuki.kino

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Malý panel přes obraz z HDMI (Fuki 21. 12.: „vždy když jdu z Xboxu na Kino a chci zpět, zas ověřuje HDMI“).
 * Hodiny, co je nového, vzkazy, nákup a myčka se ukážou přes hru. Ze vstupu se neodchází, takže se signál znovu nehledá.
 * Jen ukazuje: ovladač nechává tomu, co je pod ním. Kreslit přes HDMI smí bez rootu jen služba usnadnění ([Domu]).
 */
class Panel(private val c: Context, private val typOkna: Int = WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY) {
    /** Co je na panelu napsané. Prázdný text = ten oddíl se nekreslí. */
    class Obsah(val nove: List<String>, val vzkazy: String, val nakup: String, val mycka: String, val poznamka: String)

    private val ui = Handler(Looper.getMainLooper())
    private var okno: FrameLayout? = null
    private var doma: Doma.Stav? = null
    private var nacita = false
    private var chyba = false
    private var pokus = 0
    private val schovat = Runnable { schovej() }
    private val tik = object : Runnable { override fun run() { if (okno != null) { kresli(); ui.postDelayed(this, 15_000) } } }

    val videt get() = okno != null

    /** Ukáže panel a zeptá se domácího panelu. Co bylo načtené minule, je vidět hned. Sám se po chvíli schová. */
    fun ukaz() {
        if (okno != null) return
        val v = Vzhled(c)
        val obal = FrameLayout(c).apply { contentDescription = "panel přes hru" }
        val kde = WindowManager.LayoutParams(v.px(SIRKA), WRAP_CONTENT, typOkna,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.RIGHT or Gravity.CENTER_VERTICAL
            x = v.px(54)
        }
        try { (c.getSystemService(Context.WINDOW_SERVICE) as WindowManager).addView(obal, kde) }
        catch (e: RuntimeException) { android.util.Log.w("FukiKino", "Panel: ${e.javaClass.simpleName}"); return }
        okno = obal
        chyba = false
        nacita = Doma.pripojeno(c)
        kresli()
        ui.postDelayed(schovat, dobaMs)
        ui.postDelayed(tik, 15_000)
        if (!nacita) return
        val moje = ++pokus
        val app = c.applicationContext
        Thread {
            val s = try { Doma.nacti(app) } catch (e: IOException) { null }
            ui.post {
                // Odpověď, která přišla až po zavření nebo po novém otevření, už nepatří sem.
                if (moje != pokus || okno == null) return@post
                nacita = false
                // Člověk to má před očima: značky u hodin na ploše zhasnou.
                if (s != null) { doma = s; Znamky.videl(app, s) } else chyba = true
                kresli()
            }
        }.start()
    }

    fun schovej() {
        ui.removeCallbacks(schovat); ui.removeCallbacks(tik)
        pokus++
        okno?.let { try { (c.getSystemService(Context.WINDOW_SERVICE) as WindowManager).removeView(it) } catch (e: IllegalArgumentException) { /* už tam není */ } }
        okno = null
    }

    private fun kresli() {
        val o = okno ?: return
        val ted = System.currentTimeMillis()
        o.removeAllViews()
        o.addView(pohled(c, obsah(doma, Doma.pripojeno(c), nacita, chyba, Znamky.vydana(c), BuildConfig.VERSION_CODE, Nase.stav(c), ted), ted), MATCH_PARENT, WRAP_CONTENT)
    }

    companion object {
        private const val SIRKA = 560
        private val CESKY = Locale.forLanguageTag("cs-CZ")
        /** Jak dlouho panel svítí, než se sám schová. Zkoušky to zkracují. */
        @Volatile internal var dobaMs = 30_000L

        /**
         * Co napsat. [doma] je poslední známý stav domácího panelu (null = žádný), [nacita] = dotaz běží,
         * [chyba] = poslední dotaz se nepovedl. Výpadek se nikdy neukáže jako prázdná nástěnka.
         */
        fun obsah(doma: Doma.Stav?, pripojeno: Boolean, nacita: Boolean, chyba: Boolean, verze: Int, mam: Int, nase: List<Nase.Stav>, ted: Long): Obsah {
            val nove = listOfNotNull("Nová verze Kina 0.$verze".takeIf { verze > mam }) + nase.filter { it.nova }.map { "${it.a.jmeno}: nová verze fuki${it.vydana}" }
            if (!pripojeno) return Obsah(nove, "", "", "", "")
            if (doma == null) return Obsah(nove, "", "", "", if (nacita) "Načítám vzkazy a nákup…" else if (chyba) "Domácí panel teď neodpovídá" else "")
            val vzkazy = if (doma.vzkazy.isEmpty()) "Žádný vzkaz" else doma.vzkazy.take(3).joinToString("\n") { v ->
                v.text + listOf(v.kdo, Doma.kdy(v.kdy, ted)).filter { it.isNotEmpty() }.joinToString(", ").let { if (it.isEmpty()) "" else "  ($it)" } }
            val nakup = if (doma.zbyva == 0) "Nic nechybí" else doma.nakup.take(8).joinToString(", ") + (doma.zbyva - minOf(doma.nakup.size, 8)).let { if (it > 0) " a $it dalších" else "" }
            val mycka = if (doma.naRade.isEmpty()) "" else "Na řadě je ${doma.naRade}"
            return Obsah(nove, vzkazy, nakup, mycka, if (chyba) "Panel teď neodpovídá, tohle je starší stav" else "")
        }

        /** Nakreslený panel. Je to obyčejný pohled, zkoušky si ho dají do vlastního okna. */
        fun pohled(c: Context, o: Obsah, ted: Long): View {
            val v = Vzhled(c)
            return LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(v.px(36), v.px(30), v.px(36), v.px(30))
                background = GradientDrawable().apply { cornerRadius = v.px(30).toFloat(); setColor(0xE6161C24.toInt()); setStroke(v.px(2), 0x40FFFFFF) }
                addView(LinearLayout(c).apply {
                    gravity = Gravity.BOTTOM
                    addView(v.text(76, tucne = true, co = SimpleDateFormat("H:mm", CESKY).format(Date(ted))))
                    addView(v.text(26, Vzhled.DATUM, co = SimpleDateFormat("EEEE d. MMMM", CESKY).format(Date(ted))), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { leftMargin = v.px(22); bottomMargin = v.px(10) })
                })
                fun radek(t: String, velikost: Int, barva: Int, nahore: Int, radku: Int) = addView(v.text(velikost, barva, co = t).apply { maxLines = radku; ellipsize = TextUtils.TruncateAt.END; setLineSpacing(v.px(6).toFloat(), 1f) },
                    LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = v.px(nahore) })
                for ((n, t) in o.nove.withIndex()) radek(t, 28, Vzhled.JANTAR, if (n == 0) 22 else 8, 1)
                for ((nadpis, t, radku) in listOf(Triple("Vzkazy", o.vzkazy, 7), Triple("Nákup", o.nakup, 4), Triple("Myčka", o.mycka, 1))) {
                    if (t.isEmpty()) continue
                    radek(nadpis, 22, Vzhled.TLUMENA, 26, 1)
                    radek(t, 28, Vzhled.BILA, 8, radku)
                }
                if (o.poznamka.isNotEmpty()) radek(o.poznamka, 24, Vzhled.DATUM, 24, 2)
                radek("Zpět nebo podržet Domů: zavřít  •  Domů: plocha Kino", 20, Vzhled.TLUMENA, 30, 1)
            }
        }
    }
}
