package cz.fuki.kino

import android.app.Activity
import android.os.Bundle
import android.os.SystemClock
import android.view.Menu
import android.view.View
import android.view.ViewGroup

/**
 * Základ všech obrazovek Kina. Tlačítko ☰ (KEYCODE_MENU), které si obrazovka nevezme, by jinak dostal Android a po druhém
 * zmáčknutí otevřel svou starou nabídku. Kino v ní nic nemá, takže není vidět, ale klávesy od té chvíle bere ona.
 */
open class Platno : Activity() {
    override fun onCreateOptionsMenu(menu: Menu) = false

    /** Kdo přišel z lístku, tomu obsah vystoupí z karty, která z něj vyrostla, viz [Rozevreni]. */
    override fun onPostCreate(b: Bundle?) {
        super.onPostCreate(b)
        val zListku = SystemClock.uptimeMillis() - zListkuV < 3_000
        zListkuV = 0
        if (!zListku || b != null || isFinishing) return
        zKarty = true
        val karta = View(this).apply { setBackgroundResource(R.drawable.nahradni); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
        addContentView(karta, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        karta.animate().alpha(0f).setDuration(260).withEndAction { (karta.parent as? ViewGroup)?.removeView(karta) }.start()
    }

    /** Pod ní čeká plocha zakrytá stejnou kartou. Systémové stmívání by mezi ně vložilo černou. */
    override fun finish() { super.finish(); if (zKarty) overridePendingTransition(0, 0) }
    private var zKarty = false

    companion object {
        /** Kdy plocha naposledy otevřela z lístku obrazovku Kina. 0 = obrazovka se otevírá odjinud. */
        internal var zListkuV = 0L
    }
}
