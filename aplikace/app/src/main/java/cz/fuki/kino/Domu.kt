package cz.fuki.kino

import android.accessibilityservice.AccessibilityService
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.provider.Settings
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent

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
    override fun onServiceConnected() { super.onServiceConnected(); spanek.prihlas(this) }
    override fun onDestroy() { spanek.odhlas(this); super.onDestroy() }

    companion object {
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
