package cz.fuki.kino

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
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
    /** To, co v okně přijíždí a odjíždí. Obsah se v něm vyměňuje, výjezd se tím nepřeruší. */
    private var vnitrek: FrameLayout? = null
    /** Zavřený panel, který ještě odjíždí. */
    private var odjizdi: FrameLayout? = null
    private var mrizka: Mrizka? = null
    private val obrazky = HashMap<Int, Bitmap>()
    private var doma: Doma.Stav? = null
    private var nacita = false
    private var chyba = false
    private var pokus = 0
    private var listky = emptyList<Listek>()
    internal var vyber = 0
        private set
    private var okDole = false
    private val schovat = Runnable { schovej() }
    private val tik = object : Runnable { override fun run() { if (okno != null) { kresli(); ui.postDelayed(this, 15_000) } } }

    val videt get() = okno != null
    /** Jak dopadl lístek Nastavení: vysunulo se přes obraz, patří sem velké, nebo Android okno odmítl. */
    internal enum class Nastaveni { PRES_OBRAZ, VELKE, ODMITNUTO }
    internal var naNastaveni: () -> Nastaveni = { Nastaveni.VELKE }
    internal val nabidka get() = listky.map { it.jmeno }

    /** Ukáže panel a zeptá se domácího panelu. Co bylo načtené minule, je vidět hned. Sám se po chvíli schová. */
    fun ukaz() {
        if (okno != null) return
        // Dva panely přes sebe ne.
        BocniMenu.zavriOtevrene()
        val v = Vzhled(c)
        odjizdi?.let(::zrus)
        // Okno sahá až k okraji plátna, ať panel přijede zpoza něj a nevynoří se z ničeho.
        val sirka = v.px(SIRKA + OKRAJ)
        val posuvny = FrameLayout(c).apply { setPadding(0, 0, v.px(OKRAJ), 0); clipToPadding = false; clipChildren = false; translationX = sirka.toFloat() }
        val obal = FrameLayout(c).apply { contentDescription = "panel přes hru"; addView(posuvny, MATCH_PARENT, WRAP_CONTENT) }
        val kde = WindowManager.LayoutParams(sirka, WRAP_CONTENT, typOkna,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.RIGHT or Gravity.CENTER_VERTICAL
        }
        try { (c.getSystemService(Context.WINDOW_SERVICE) as WindowManager).addView(obal, kde) }
        catch (e: RuntimeException) { android.util.Log.w("FukiKino", "Panel: ${e.javaClass.simpleName}"); return }
        okno = obal
        vnitrek = posuvny
        chyba = false
        // Co pod panelem běží, se nenabízí (Fuki: „snad vím, kde jsem“). Zpátky k tomu vede tlačítko Zpět.
        val tady = kdeJsem(Spousteni.posledni, Domu.spusteno, Vpredu.obrazovka)
        listky = Spousteni.listky(c).filter { tady == null || it.druh != tady.druh || it.cil != tady.cil }
        vyber = 0
        okDole = false
        mrizka = if (listky.isEmpty()) null else Mrizka(c, listky, obrazky).also { it.vyber(vyber) }
        nacita = Doma.pripojeno(c)
        kresli()
        posuvny.animate().translationX(0f).setDuration(PRIJEZD_MS).setInterpolator(DecelerateInterpolator(1.6f)).start()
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
                mrizka?.vyber(vyber)
                // Kdo vybírá, tomu panel pod rukama nezhasne.
                ui.removeCallbacks(schovat); ui.postDelayed(schovat, dobaMs)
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
        // Panel se zavírá, až když je jasné, co přijde místo něj. Velké nastavení by člověka po odmítnutém okně odvedlo ze hry.
        if (l?.druh == "nastaveni") when (naNastaveni()) {
            Nastaveni.PRES_OBRAZ -> { schovej(); return }
            Nastaveni.ODMITNUTO -> {
                okDole = false
                ui.removeCallbacks(schovat); ui.postDelayed(schovat, dobaMs)
                android.widget.Toast.makeText(c, "Nastavení se teď přes obraz otevřít nedalo. Zkus OK ještě jednou.", android.widget.Toast.LENGTH_LONG).show()
                return
            }
            Nastaveni.VELKE -> Unit
        }
        schovej()
        if (l == null) return
        Spousteni.spust(c, l)?.let { android.widget.Toast.makeText(c, "${l.jmeno}: $it", android.widget.Toast.LENGTH_LONG).show() }
    }

    /** Zavře panel. Klávesy od té chvíle nedostává, obraz ještě odjede. [hned] = bez odjezdu (služba končí). */
    fun schovej(hned: Boolean = false) {
        ui.removeCallbacks(schovat); ui.removeCallbacks(tik)
        pokus++
        val o = okno
        val v = vnitrek
        okno = null; vnitrek = null; mrizka = null
        if (hned) odjizdi?.let(::zrus)
        if (o == null || v == null) return
        if (hned) { zrus(o); return }
        odjizdi = o
        // Okno se ruší až po animaci a mimo ni, rušit ho uprostřed kreslení Android nesnese.
        v.animate().translationX(o.width.toFloat()).setDuration(ODJEZD_MS).setInterpolator(AccelerateInterpolator()).withEndAction { ui.post { zrus(o) } }.start()
    }

    private fun zrus(o: FrameLayout) {
        if (odjizdi === o) odjizdi = null
        try { (c.getSystemService(Context.WINDOW_SERVICE) as WindowManager).removeViewImmediate(o) } catch (e: IllegalArgumentException) { /* už tam není */ }
    }

    private fun kresli() {
        val o = vnitrek ?: return
        val ted = System.currentTimeMillis()
        o.removeAllViews()
        o.addView(pohled(c, obsah(doma, Doma.pripojeno(c), nacita, chyba, Znamky.vydana(c), BuildConfig.VERSION_CODE, Nase.stav(c), ted), ted, mrizka), MATCH_PARENT, WRAP_CONTENT)
    }

    companion object {
        internal const val SIRKA = 600
        private const val OKRAJ = 54
        /** Vnitřní okraj panelu vlevo a vpravo. */
        private const val VNITRNI = 36
        private const val PRIJEZD_MS = 260L
        private const val ODJEZD_MS = 180L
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
         * Lístek, který pod panelem opravdu běží. Null = nevíme, nebo je vepředu některá obrazovka Kina (Nastavení,
         * Doma, seznam aplikací): tam jde dojít i z panelu a lístek, ze kterého se přišlo, už pod ním není.
         */
        internal fun kdeJsem(posledni: Listek?, spusteno: Long, vpredu: Class<*>?): Listek? = when {
            spusteno == 0L -> null
            vpredu == null -> posledni
            vpredu == TvObrazovka::class.java -> posledni?.takeIf { it.druh == "tv" }
            else -> null
        }

        /** Do šesti lístků tři vedle sebe, víc jich je menších po čtyřech, ať se panel vejde na výšku i s dvanácti. */
        fun sloupcu(pocet: Int) = if (pocet <= 6) 3 else 4

        /** Šipka, která nemá kam, nechá výběr stát. Dolů na neúplný poslední řádek to jde ze všech sloupců. */
        fun posun(vyber: Int, kod: Int, pocet: Int): Int {
            if (pocet <= 0) return 0
            val s = sloupcu(pocet)
            val kam = when (kod) {
                KeyEvent.KEYCODE_DPAD_LEFT -> if (vyber % s > 0) vyber - 1 else vyber
                KeyEvent.KEYCODE_DPAD_RIGHT -> if (vyber % s < s - 1) vyber + 1 else vyber
                KeyEvent.KEYCODE_DPAD_UP -> vyber - s
                KeyEvent.KEYCODE_DPAD_DOWN -> if (vyber + s >= pocet && vyber / s < (pocet - 1) / s) pocet - 1 else vyber + s
                else -> vyber
            }
            return if (kam in 0 until pocet) kam else vyber
        }

        /** Nakreslený panel. Je to obyčejný pohled, zkoušky si ho dají do vlastního okna. [mrizka] se jen přestěhuje, obrázky se znovu nenačítají. */
        internal fun pohled(c: Context, o: Obsah, ted: Long, mrizka: Mrizka? = null): View {
            val v = Vzhled(c)
            return LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                // Vybraný lístek září a kousek přesahuje.
                clipChildren = false; clipToPadding = false
                setPadding(v.px(VNITRNI), v.px(30), v.px(VNITRNI), v.px(30))
                background = GradientDrawable().apply { cornerRadius = v.px(30).toFloat(); setColor(0xE6161C24.toInt()); setStroke(v.px(2), 0x40FFFFFF) }
                addView(LinearLayout(c).apply {
                    gravity = Gravity.BOTTOM
                    addView(v.text(76, tucne = true, co = SimpleDateFormat("H:mm", CESKY).format(Date(ted))))
                    addView(v.text(26, Vzhled.DATUM, co = SimpleDateFormat("EEEE d. MMMM", CESKY).format(Date(ted))), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { leftMargin = v.px(22); bottomMargin = v.px(10) })
                })
                fun radek(t: String, velikost: Int, barva: Int, nahore: Int, radku: Int) = addView(v.text(velikost, barva, co = t).apply { maxLines = radku; ellipsize = TextUtils.TruncateAt.END; setLineSpacing(v.px(6).toFloat(), 1f) },
                    LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = v.px(nahore) })
                for ((n, t) in o.nove.withIndex()) radek(t, 28, Vzhled.JANTAR, if (n == 0) 22 else 8, 1)
                if (mrizka != null) {
                    (mrizka.parent as? ViewGroup)?.removeView(mrizka)
                    addView(mrizka, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = v.px(26) })
                }
                for ((nadpis, t, radku) in listOf(Triple("Vzkazy", o.vzkazy, 3), Triple("Nákup", o.nakup, if ((mrizka?.radku ?: 0) > 2) 1 else 2), Triple("Myčka", o.mycka, 1))) {
                    if (t.isEmpty()) continue
                    radek(nadpis, 22, Vzhled.TLUMENA, 26, 1)
                    radek(t, 28, Vzhled.BILA, 8, radku)
                }
                if (o.poznamka.isNotEmpty()) radek(o.poznamka, 24, Vzhled.DATUM, 24, 2)
                radek(if (mrizka == null) "Zpět nebo podržet Domů: zavřít  •  Domů: plocha Kino" else "Šipky a OK: přepnout  •  Zpět: zavřít  •  Domů: plocha Kino", 20, Vzhled.TLUMENA, 30, 1)
            }
        }
    }

    /** Zmenšené lístky z plochy a pod nimi, co udělá OK. Kreslí se jednou, šipky jen přehodí výběr. */
    internal class Mrizka(c: Context, private val listky: List<Listek>, obrazky: HashMap<Int, Bitmap>) : LinearLayout(c) {
        private val pohledy = ArrayList<ListekView>()
        private val popis: TextView
        val radku: Int

        init {
            val v = Vzhled(c)
            val podoba = Volby(c).podoba
            val s = sloupcu(listky.size)
            val mezera = if (s == 3) 14 else 12
            val sirka = (SIRKA - 2 * VNITRNI - (s - 1) * mezera) / s
            orientation = VERTICAL
            clipChildren = false; clipToPadding = false
            val rady = listky.chunked(s)
            radku = rady.size
            for ((n, rada) in rady.withIndex()) addView(LinearLayout(c).apply {
                clipChildren = false; clipToPadding = false
                for ((i, l) in rada.withIndex()) {
                    val ikona = if (l.druh == "app") try { c.packageManager.getApplicationIcon(l.cil) } catch (e: PackageManager.NameNotFoundException) { null } else null
                    addView(ListekView(c, l, ikona, podoba, obrazky).apply { isFocusable = false; isClickable = false; naoko = false }.also { pohledy += it },
                        LayoutParams(v.px(sirka), v.px(sirka * 9 / 16)).apply { if (i < rada.size - 1) rightMargin = v.px(mezera) })
                }
            }, LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { if (n > 0) topMargin = v.px(mezera) })
            popis = v.text(24, Vzhled.DATUM).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
            addView(popis, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = v.px(16) })
        }

        fun vyber(n: Int) {
            for ((i, p) in pohledy.withIndex()) if (p.naoko != (i == n)) p.naoko = i == n
            val l = listky.getOrNull(n)
            popis.text = if (l == null) "" else "OK otevře: ${l.jmeno}"
        }
    }
}
