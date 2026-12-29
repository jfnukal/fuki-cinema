package cz.fuki.kino

import android.app.Activity
import android.app.Application
import android.os.Bundle

/** Která obrazovka Kina je zrovna vepředu. Null = žádná: běží vstup HDMI nebo cizí aplikace. */
class Vpredu : Application(), Application.ActivityLifecycleCallbacks {
    override fun onCreate() { super.onCreate(); registerActivityLifecycleCallbacks(this); Zaznam.hlidejPady(this); Zaznam.pis(this, "Kino se spustilo, verze ${BuildConfig.VERSION_NAME}"); Merak.spust(this) }

    override fun onActivityResumed(a: Activity) { obrazovka = a.javaClass; HlavniPlocha.venku(this, false) }
    // Další obrazovka se ukáže až po téhle pauze, ale pro jistotu se maže jen to, co opravdu odchází.
    override fun onActivityPaused(a: Activity) { if (obrazovka == a.javaClass) obrazovka = null }
    override fun onActivityCreated(a: Activity, b: Bundle?) {
        if (a !is Plocha && a !is Obrazovka) return
        Zaznam.pis(this, "${if (a is Plocha) "plocha" else "nastavení"}, otevírá ${Zaznam.odKoho(a)}${if (a.intent?.hasCategory(android.content.Intent.CATEGORY_HOME) == true) " jako hlavní plochu" else ""}")
    }
    override fun onActivityStarted(a: Activity) = Unit
    override fun onActivityStopped(a: Activity) = Unit
    override fun onActivitySaveInstanceState(a: Activity, b: Bundle) = Unit
    override fun onActivityDestroyed(a: Activity) = Unit

    companion object { @Volatile internal var obrazovka: Class<out Activity>? = null }
}
