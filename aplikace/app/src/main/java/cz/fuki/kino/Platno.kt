package cz.fuki.kino

import android.app.Activity
import android.view.Menu

/**
 * Základ všech obrazovek Kina. Tlačítko ☰ (KEYCODE_MENU), které si obrazovka nevezme, by jinak dostal Android a po druhém
 * zmáčknutí otevřel svou starou nabídku. Kino v ní nic nemá, takže není vidět, ale klávesy od té chvíle bere ona.
 */
open class Platno : Activity() {
    override fun onCreateOptionsMenu(menu: Menu) = false
}
