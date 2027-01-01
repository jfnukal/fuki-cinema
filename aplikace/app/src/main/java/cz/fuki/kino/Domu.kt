package cz.fuki.kino

import android.accessibilityservice.AccessibilityService
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.TextView

/**
 * Tlačítko Domů otevře plochu Kino místo Projectivy. Když Kino není hlavní plochou Androidu ([HlavniPlocha]), jiný
 * způsob bez rootu není, stejně to dělá i Projectivy. Obsah obrazovky číst nesmí (res/xml/domu.xml) a kromě Domů všechny
 * klávesy pouští dál. Výjimky: ☰ vysune nastavení přes obraz ([BocniMenu], jde vypnout), a dokud svítí ono nebo [Panel],
 * patří mu šipky, OK a Zpět.
 */
class Domu : AccessibilityService() {
    private val tlacitko = Tlacitko()
    private val podrzeno = Runnable { proved(tlacitko.cas(SystemClock.uptimeMillis())) }
    internal val panel by lazy { Panel(this, typOkna).also { it.naNastaveni = ::nastaveniPresObraz } }
    /** Nastavení přes hru, Plex a cokoli cizího. V Televizi má vlastní menu ona. */
    private val lineMenu = lazy { BocniMenu(this, BocniMenu.Okno(this, typOkna)) }
    internal val menu by lineMenu
    /** Teplota v rohu. Nastavení po změně zavolá [Stitek.nastav]. */
    internal val stitek by lazy { Stitek(this) }

    public override fun onKeyEvent(e: KeyEvent): Boolean {
        if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) Klavesy.posluchac?.invoke(e.keyCode)
        if (klavesaMenu(e)) return true
        // Panel svítí přes hru: šipky, OK a Zpět patří jemu, vstup HDMI pod ním o nich neví. Ostatní (hlasitost) jde dál.
        if (panel.videt && panel.klavesa(e.keyCode, e.action, e.repeatCount)) return true
        val v = Volby(this)
        if (e.keyCode != KeyEvent.KEYCODE_HOME) return false
        // Kdo jde domů, menu přes obraz už nechce, ať Domů patří komukoli.
        if (e.action == KeyEvent.ACTION_DOWN) BocniMenu.zavriOtevrene()
        if (!v.domu) return false
        // Bez panelu se nečeká na puštění tlačítka: Domů zabere hned, jako vždycky.
        if (!v.panel) { if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) proved(Tlacitko.Co.KRATKE); return true }
        val ted = SystemClock.uptimeMillis()
        if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) { tlacitko.stisk(ted); ui.removeCallbacks(podrzeno); ui.postDelayed(podrzeno, Tlacitko.PODRZENI_MS) }
        // Zrušený stisk (systém si ho vzal zpátky) není stisk: neudělá krátkou ani dlouhou akci.
        if (e.action == KeyEvent.ACTION_UP) { ui.removeCallbacks(podrzeno); if (e.isCanceled) tlacitko.zrus() else proved(tlacitko.pusteno(ted)) }
        return true
    }

    /** Klávesy, jejichž stisk si vzalo menu. Jejich puštění už nesmí dostat nikdo jiný, ani když se menu mezitím zavřelo. */
    private val pohlceno = HashSet<Int>()

    private fun klavesaMenu(e: KeyEvent): Boolean {
        val v = Volby(this)
        val prvni = e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0
        val jeMenu = e.keyCode == v.menuKod && v.menu != Volby.MENU_NIKDE
        var vzal = lineMenu.isInitialized() && menu.klavesa(e)
        // Panel s lístky schová až menu, které se opravdu otevřelo ([BocniMenu.ukaz]). Když ☰ patří hře, panel zůstane.
        // Je-li vepředu obrazovka Kina, dostane klávesu ona: Televize má menu vlastní a jinde by se otevřelo dvakrát.
        if (!vzal && prvni && jeMenu && v.menu == Volby.MENU_VSUDE && Vpredu.obrazovka == null) vzal = menu.ukaz()
        if (prvni && vzal) pohlceno += e.keyCode
        else if (e.keyCode in pohlceno) { vzal = true; if (e.action == KeyEvent.ACTION_UP) pohlceno -= e.keyCode }
        return vzal
    }

    /** Lístek Nastavení na panelu s lístky: vede sem i bez tlačítka ☰. V ostatních obrazovkách Kina je velké nastavení po ruce. */
    private fun nastaveniPresObraz(): Panel.Nastaveni = when (Vpredu.obrazovka) {
        null -> if (menu.ukaz()) Panel.Nastaveni.PRES_OBRAZ else Panel.Nastaveni.ODMITNUTO
        // Televize je obrazovka Kina: když menu zrovna vysunout nejde, velké nastavení nikoho ze hry neodvede.
        TvObrazovka::class.java -> if (TvObrazovka.ziva?.get()?.otevriMenu() == true) Panel.Nastaveni.PRES_OBRAZ else Panel.Nastaveni.VELKE
        else -> Panel.Nastaveni.VELKE
    }

    private fun proved(co: Tlacitko.Co) {
        val ted = SystemClock.uptimeMillis()
        when (co) {
            Tlacitko.Co.NIC -> Unit
            // Podržení: panel přes to, co běží. Na ploše Kino je všechno vidět i bez něj.
            Tlacitko.Co.DLOUHE -> if (panel.videt) panel.schovej() else if (Plocha.naPopredi == 0L) panel.ukaz()
            // Co udělá Domů na už otevřené ploše (probudit, zavřít novinky, vrátit zpět), rozhoduje plocha: [Plocha.poDomu].
            Tlacitko.Co.KRATKE -> { panel.schovej(); stisk = ted; naPlochu(stiskem = ted) }
        }
    }

    /**
     * Android 6 dá klávesu jen jedné službě a Projectivy má taky svou. Když se po stisku nebo po odchodu z aplikace
     * spuštěné z plochy Kino ukáže domovská obrazovka Projectivy, plocha se jednou vrátí navrch.
     */
    override fun onAccessibilityEvent(e: AccessibilityEvent) {
        if (e.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        if (HlavniPlocha.zapnuta(this)) return hlavniPlocha(e)
        if (e.className != DOMOV_PROJECTIVY) return
        // Projektor právě nastartoval a ukázal svou plochu. Kdo to chce, dostane místo ní Kino.
        if (PoZapnuti.poStartu(this)) return
        if (!Volby(this).domu) {
            // Kdo z puštěné aplikace odešel na Projectivy, už v ní není. Hned po spuštění ne, to Projectivy jen problikne.
            if (odesel(SystemClock.uptimeMillis(), spusteno)) spusteno = 0
            return
        }
        if (!vratit(SystemClock.uptimeMillis(), stisk, spusteno)) return
        stisk = 0
        spusteno = 0
        naPlochu()
    }

    /** Kino má být hlavní plochou, a přesto se ukázala jiná (Projectivy nebo plocha Xiaomi): Kino se otevře přes ni. */
    private fun hlavniPlocha(e: AccessibilityEvent) {
        val b = e.packageName?.toString(); val t = e.className?.toString()
        if (t != DOMOV_PROJECTIVY && !HlavniPlocha.jeCizi(b, t, HlavniPlocha.kandidati(this), packageName)) return
        if (PoZapnuti.poStartu(this)) return
        val ted = SystemClock.uptimeMillis()
        if (!vytlacit(ted, stisk, spusteno, nechat) || !HlavniPlocha.navraty.smi(ted)) return
        stisk = 0; spusteno = 0
        Zaznam.pis(this, "ukázala se plocha $b, otevírám Kino přes ni")
        naPlochu()
    }

    /** [stiskem] = kdy člověk zmáčkl Domů. Nula = plochu vrací služba sama a nic dalšího se tím spustit nesmí. */
    private fun naPlochu(stiskem: Long = 0) = startActivity(HlavniPlocha.otevrit(this).putExtra(STISKEM, stiskem))

    override fun onInterrupt() = Unit

    private val spanek = PoZapnuti.Spanek()
    override fun onServiceConnected() { super.onServiceConnected(); spanek.prihlas(this); ziva = this; titulky(); stitek.nastav() }
    override fun onDestroy() { ziva = null; stitek.konec(); ui.removeCallbacks(podrzeno); panel.schovej(hned = true); if (lineMenu.isInitialized()) menu.zavri(hned = true); prijem?.zavri(); prijem = null; ukazTitulek(null); spanek.odhlas(this); super.onDestroy() }

    // ---- titulky ke hrám z telefonu: jen služba usnadnění smí bez rootu kreslit přes obraz z HDMI ----

    private var prijem: Titulky.Prijem? = null
    private var titulek: TextView? = null
    private val ui = Handler(Looper.getMainLooper())
    private val schovat = Runnable { ukazTitulek(null) }

    /** Příjem titulků opravdu běží. Ne = je vypnutý, nebo se nepovedl (třeba obsazený port) a zkouší to sám znovu. */
    internal val titulkyPrijima get() = prijem.let { it != null && it.chyba == null }

    /** Zapne nebo vypne příjem podle nastavení. */
    internal fun titulky() {
        val chci = Volby(this).titulky
        if (chci && prijem == null) prijem = Titulky.Prijem("Fuki Kino") { t -> ui.post { ukazTitulek(t) } }
        if (!chci) { prijem?.zavri(); prijem = null; ukazTitulek(null) }
    }

    /** Text přes cokoli, co je zrovna na plátně. Na nic nesahá a klávesy pouští dál. Null = schovat. */
    internal fun ukazTitulek(t: Titulky.Titulek?) {
        ui.removeCallbacks(schovat)
        val okna = getSystemService(WINDOW_SERVICE) as WindowManager
        if (t == null || t.text.isBlank()) {
            titulek?.let { try { okna.removeView(it) } catch (e: IllegalArgumentException) { /* už tam není */ } }
            titulek = null
            return
        }
        val m = resources.displayMetrics
        val sirka = ((t.misto?.get(2) ?: 0.7f).coerceIn(0.2f, 1f) * m.widthPixels).toInt()
        val kde = WindowManager.LayoutParams(sirka, WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.BOTTOM or Gravity.LEFT
            x = ((t.misto?.get(0) ?: 0.5f) * m.widthPixels - sirka / 2f).toInt().coerceIn(0, m.widthPixels - sirka)
            y = ((1f - (t.misto?.get(1) ?: 0.93f).coerceIn(0.1f, 1f)) * m.heightPixels).toInt()
        }
        val v = titulek ?: TextView(this).apply {
            setTextColor(Color.WHITE); gravity = Gravity.CENTER; setShadowLayer(6f, 0f, 2f, Color.BLACK)
            (m.heightPixels / 60).let { setPadding(it * 2, it, it * 2, it) }
            contentDescription = "titulek"
        }
        v.text = t.text
        v.setTextSize(TypedValue.COMPLEX_UNIT_PX, m.heightPixels / 24f * (t.misto?.get(3) ?: 1f).coerceIn(0.5f, 2.5f))
        v.background = GradientDrawable().apply { cornerRadius = m.heightPixels / 60f; setColor(Color.argb((255 * (t.pozadi ?: 0.6f)).toInt(), 0, 0, 0)) }
        try { if (titulek == null) okna.addView(v, kde) else okna.updateViewLayout(v, kde); titulek = v }
        catch (e: RuntimeException) { android.util.Log.w("FukiKino", "Titulek: ${e.javaClass.simpleName}"); titulek = null }
        ui.postDelayed(schovat, t.dobaMs)
    }

    companion object {
        /** Běžící služba. Null = v Usnadnění není zapnutá, nebo ji Android zrovna nedrží. */
        @Volatile internal var ziva: Domu? = null
        /** Okno přes cizí obraz. V emulátoru službu zapnout nejde, zkoušky si proto dosadí obyčejné. */
        @Volatile internal var typOkna = WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY

        private const val DOMOV_PROJECTIVY = "com.spocky.projengmenu.ui.home.MainActivity"

        /** Kdy se naposledy stisklo Domů. Nula = nebylo, už se vyřídilo, nebo si člověk mezitím něco spustil. */
        @Volatile internal var stisk = 0L

        /** Kdy se z plochy Kino naposledy něco spustilo. 0 = plocha je vidět nebo se odešlo jinak. */
        @Volatile internal var spusteno = 0L

        /** Fuki si z Kina schválně otevřel jinou plochu. Platí, dokud se neukáže plocha Kino. */
        @Volatile internal var nechat = false

        /**
         * Má Kino jako hlavní plocha překrýt jinou, která se ukázala? Ne, když ji člověk otevřel sám nebo když jen
         * problikla cestou na HDMI. Čerstvý stisk Domů ale platí vždycky.
         */
        internal fun vytlacit(ted: Long, stisk: Long, spusteno: Long, nechat: Boolean): Boolean =
            (stisk != 0L && ted - stisk < 2_500) || (!nechat && (spusteno == 0L || odesel(ted, spusteno)))

        /** Má se plocha Kino vrátit přes Projectivy, která se právě ukázala? Nula = nic takového nebylo. */
        internal fun vratit(ted: Long, stisk: Long, spusteno: Long): Boolean =
            // Hned po spuštění ne: zkratka na HDMI patří Projectivy a její obrazovka může problesknout.
            (stisk != 0L && ted - stisk < 2_500) || odesel(ted, spusteno)

        /** Z plochy se něco pustilo a teď je vidět Projectivy: člověk z toho odešel. Hned po spuštění ne, to Projectivy jen problikne. */
        internal fun odesel(ted: Long, spusteno: Long): Boolean = spusteno != 0L && ted - spusteno > 4_000

        /** Kdy (uptimeMillis) člověk zmáčkl Domů. Chybí nebo 0 = plochu otevírá služba sama od sebe. */
        const val STISKEM = "domuStiskem"

        /** Zapnout ji může jen člověk v nastavení projektoru. */
        fun povolena(c: Context): Boolean = Settings.Secure.getString(c.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
            .split(':').any { ComponentName.unflattenFromString(it) == ComponentName(c, Domu::class.java) }

        /** Vrátí null, když se nastavení projektoru otevřelo, jinak větu pro člověka. */
        fun otevriNastaveni(c: Context): String? = try {
            c.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); null
        } catch (e: ActivityNotFoundException) { "Projektor nemá nastavení Usnadnění" } catch (e: SecurityException) { "Projektor nedovolil otevřít Usnadnění" }
    }
}

/**
 * Krátký a dlouhý stisk jednoho tlačítka. Čas dodává volající, ať se to dá zkoušet bez hodin. Krátký stisk platí až
 * po puštění, dlouhý hned, jak uběhne [PODRZENI_MS], a puštění po něm už nic neudělá.
 */
internal class Tlacitko {
    enum class Co { NIC, KRATKE, DLOUHE }
    private var dole = 0L
    private var ceka = false

    fun stisk(ted: Long) { dole = ted; ceka = true }
    fun zrus() { ceka = false }
    /** Časovač: tlačítko se pořád drží? */
    fun cas(ted: Long): Co = if (ceka && ted - dole >= PODRZENI_MS) { ceka = false; Co.DLOUHE } else Co.NIC
    fun pusteno(ted: Long): Co = if (!ceka) Co.NIC else { ceka = false; if (ted - dole >= PODRZENI_MS) Co.DLOUHE else Co.KRATKE }

    companion object { const val PODRZENI_MS = 600L }
}
