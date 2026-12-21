package cz.fuki.kino

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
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
 * Hodiny, lístky, co je nového, vzkazy, nákup a myčka se ukážou přes hru. Ze vstupu se neodchází, takže se signál znovu nehledá.
 * Lístky jsou zkratka: šipky a OK přepnou jinam bez cesty přes plochu (Fuki 21. 12. večer: „čekal jsem, že tam budou i lístky“).
 * Okno samo výběr nemá a klávesy nedostává: dokud svítí, bere si šipky, OK a Zpět služba usnadnění ([Domu]) a předá je sem.
 * Kreslit přes HDMI smí bez rootu jen ona.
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
    private var listky = emptyList<Listek>()
    /** Lístek, ze kterého se sem přišlo a který pod panelem běží. OK na něm panel jen zavře. */
    private var tady: Listek? = null
    internal var vyber = 0
        private set
    private var okDole = false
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
        listky = Spousteni.listky(c)
        tady = Spousteni.posledni.takeIf { Domu.spusteno != 0L }
        // Výběr začíná na prvním lístku, který vede jinam.
        vyber = listky.indexOfFirst { it != tady }.coerceAtLeast(0)
        okDole = false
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

    /**
     * Klávesa z ovladače, dokud panel svítí. Vrací, jestli si ji panel vzal; co si nevezme, jde dál tomu, co je pod ním.
     * OK a Zpět platí až při puštění, ať jejich puštění nedostane to, co se právě otevřelo.
     */
    fun klavesa(kod: Int, akce: Int, opakovani: Int = 0): Boolean {
        if (okno == null) return false
        val dolu = akce == KeyEvent.ACTION_DOWN
        when (kod) {
            KeyEvent.KEYCODE_BACK -> if (akce == KeyEvent.ACTION_UP) schovej()
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> if (dolu) {
                vyber = posun(vyber, kod, listky.size)
                // Kdo vybírá, tomu panel pod rukama nezhasne.
                ui.removeCallbacks(schovat); ui.postDelayed(schovat, dobaMs)
                kresli()
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                if (dolu) { if (opakovani == 0) okDole = true }
                else if (akce == KeyEvent.ACTION_UP && okDole) otevri()
            }
            else -> return false
        }
        return true
    }

    private fun otevri() {
        val l = listky.getOrNull(vyber)
        val uzTamJe = l == tady
        schovej()
        if (l == null || uzTamJe) return
        Spousteni.spust(c, l)?.let { android.widget.Toast.makeText(c, "${l.jmeno}: $it", android.widget.Toast.LENGTH_LONG).show() }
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
        o.addView(pohled(c, obsah(doma, Doma.pripojeno(c), nacita, chyba, Znamky.vydana(c), BuildConfig.VERSION_CODE, Nase.stav(c), ted), ted, listky.map { it.jmeno }, vyber, tady?.let { listky.indexOf(it) } ?: -1), MATCH_PARENT, WRAP_CONTENT)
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

        /**
         * Lístky jsou ve dvou sloupcích. Šipka, která nemá kam, nechá výběr stát. Z posledního plného řádku dolů na
         * osamělý poslední lístek to jde i z pravého sloupce.
         */
        fun posun(vyber: Int, kod: Int, pocet: Int): Int {
            if (pocet <= 0) return 0
            val kam = when (kod) {
                KeyEvent.KEYCODE_DPAD_LEFT -> if (vyber % 2 == 1) vyber - 1 else vyber
                KeyEvent.KEYCODE_DPAD_RIGHT -> if (vyber % 2 == 0) vyber + 1 else vyber
                KeyEvent.KEYCODE_DPAD_UP -> vyber - 2
                KeyEvent.KEYCODE_DPAD_DOWN -> if (vyber + 2 >= pocet && vyber / 2 < (pocet - 1) / 2) pocet - 1 else vyber + 2
                else -> vyber
            }
            return if (kam in 0 until pocet) kam else vyber
        }

        /** Nakreslený panel. Je to obyčejný pohled, zkoušky si ho dají do vlastního okna. [tady] = lístek, který pod panelem běží. */
        fun pohled(c: Context, o: Obsah, ted: Long, listky: List<String> = emptyList(), vyber: Int = -1, tady: Int = -1): View {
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
                for (dvojice in listky.indices.chunked(2)) addView(LinearLayout(c).apply {
                    for (n in dvojice) {
                        val vybrany = n == vyber
                        addView(v.text(26, if (n == tady) Vzhled.TLUMENA else Vzhled.BILA, co = listky[n] + if (n == tady) "  •  tady jsi" else "").apply {
                            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                            setPadding(v.px(18), v.px(11), v.px(14), v.px(11))
                            background = GradientDrawable().apply { cornerRadius = v.px(14).toFloat(); setColor(if (vybrany) 0xF22B3543.toInt() else 0x26FFFFFF); setStroke(v.px(3), if (vybrany) Vzhled.JANTAR else 0) }
                            contentDescription = listky[n] + if (vybrany) " (vybraný lístek)" else " (lístek)"
                        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { rightMargin = if (n % 2 == 0) v.px(10) else 0 })
                    }
                    // Lichý počet: poslední lístek zůstane široký jako ostatní.
                    if (dvojice.size == 1) addView(View(c), LinearLayout.LayoutParams(0, 0, 1f))
                }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = v.px(if (dvojice.first() == 0) 24 else 10) })
                for ((nadpis, t, radku) in listOf(Triple("Vzkazy", o.vzkazy, 4), Triple("Nákup", o.nakup, 2), Triple("Myčka", o.mycka, 1))) {
                    if (t.isEmpty()) continue
                    radek(nadpis, 22, Vzhled.TLUMENA, 26, 1)
                    radek(t, 28, Vzhled.BILA, 8, radku)
                }
                if (o.poznamka.isNotEmpty()) radek(o.poznamka, 24, Vzhled.DATUM, 24, 2)
                radek(if (listky.isEmpty()) "Zpět nebo podržet Domů: zavřít  •  Domů: plocha Kino" else "Šipky a OK: přepnout  •  Zpět: zavřít  •  Domů: plocha Kino", 20, Vzhled.TLUMENA, 30, 1)
            }
        }
    }
}
