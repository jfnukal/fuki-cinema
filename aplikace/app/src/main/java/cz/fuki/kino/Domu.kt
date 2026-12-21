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
 * Tlačítko Domů otevře plochu Kino místo Projectivy. Jiný způsob bez rootu není, než služba usnadnění, stejně to dělá
 * i Projectivy. Obsah obrazovky číst nesmí (res/xml/domu.xml) a kromě Domů všechny klávesy pouští dál.
 */
class Domu : AccessibilityService() {
    override fun onKeyEvent(e: KeyEvent): Boolean {
        if (e.keyCode != KeyEvent.KEYCODE_HOME || !Volby(this).domu) return false
        if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) { stisk = SystemClock.uptimeMillis(); naPlochu() }
        return true
    }

    /**
     * Android 6 dá klávesu jen jedné službě a Projectivy má taky svou. Když se po stisku nebo po odchodu z aplikace
     * spuštěné z plochy Kino ukáže domovská obrazovka Projectivy, plocha se jednou vrátí navrch.
     */
    override fun onAccessibilityEvent(e: AccessibilityEvent) {
        if (e.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || e.className != DOMOV_PROJECTIVY) return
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

    private fun naPlochu() = startActivity(Intent(this, Plocha::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    override fun onInterrupt() = Unit

    private val spanek = PoZapnuti.Spanek()
    override fun onServiceConnected() { super.onServiceConnected(); spanek.prihlas(this); ziva = this; titulky() }
    override fun onDestroy() { ziva = null; prijem?.zavri(); prijem = null; ukazTitulek(null); spanek.odhlas(this); super.onDestroy() }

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

        private const val DOMOV_PROJECTIVY = "com.spocky.projengmenu.ui.home.MainActivity"

        /** Kdy se naposledy stisklo Domů. Nula = nebylo, už se vyřídilo, nebo si člověk mezitím něco spustil. */
        @Volatile internal var stisk = 0L

        /** Kdy se z plochy Kino naposledy něco spustilo. 0 = plocha je vidět nebo se odešlo jinak. */
        @Volatile internal var spusteno = 0L

        /** Má se plocha Kino vrátit přes Projectivy, která se právě ukázala? Nula = nic takového nebylo. */
        internal fun vratit(ted: Long, stisk: Long, spusteno: Long): Boolean =
            // Hned po spuštění ne: zkratka na HDMI patří Projectivy a její obrazovka může problesknout.
            (stisk != 0L && ted - stisk < 2_500) || odesel(ted, spusteno)

        /** Z plochy se něco pustilo a teď je vidět Projectivy: člověk z toho odešel. Hned po spuštění ne, to Projectivy jen problikne. */
        internal fun odesel(ted: Long, spusteno: Long): Boolean = spusteno != 0L && ted - spusteno > 4_000

        /** Zapnout ji může jen člověk v nastavení projektoru. */
        fun povolena(c: Context): Boolean = Settings.Secure.getString(c.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
            .split(':').any { ComponentName.unflattenFromString(it) == ComponentName(c, Domu::class.java) }

        /** Vrátí null, když se nastavení projektoru otevřelo, jinak větu pro člověka. */
        fun otevriNastaveni(c: Context): String? = try {
            c.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); null
        } catch (e: ActivityNotFoundException) { "Projektor nemá nastavení Usnadnění" } catch (e: SecurityException) { "Projektor nedovolil otevřít Usnadnění" }
    }
}
