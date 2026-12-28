package cz.fuki.kino

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings

/** Nastavení samotného projektoru. Dřív k němu vedla cesta přes Projectivy, bez ní by nebylo jak se k němu dostat. */
object MenuProjektoru {
    /** [zprava] = neotevírá se obrazovka, jen se pošle zpráva systému. */
    class Vstup(val jmeno: String, val podpis: String, val zamer: Intent, val zprava: Boolean = false)

    fun nacti(c: Context): List<Vstup> {
        val pm = c.packageManager
        return listOf(
            Vstup("Hlavní nastavení projektoru", "Obraz, zvuk, síť, jazyk", Intent(Settings.ACTION_SETTINGS)),
            Vstup("Wi-Fi", "", Intent(Settings.ACTION_WIFI_SETTINGS)),
            Vstup("Bluetooth", "Ovladač, sluchátka", Intent(Settings.ACTION_BLUETOOTH_SETTINGS)),
            Vstup("Aplikace v projektoru", "Odinstalovat, vynutit ukončení", Intent(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS)),
            Vstup("Usnadnění", "Služby, které smějí na tlačítko Domů", Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)),
        ).filter { it.zamer.resolveActivity(pm) != null } + listOfNotNull(okenko(pm), servisni(c))
    }

    /**
     * Nastavení Xiaomi je na Androidu 6 jen okénko nad jejich plochou. Pod cizí plochou se hned zavře, ale na tuhle
     * zprávu se ukáže přes cokoli (poznatek k MiTV4 a Mi Boxu 3S v projektu Aerial). Na projektoru nevyzkoušeno.
     */
    private fun okenko(pm: PackageManager): Vstup? = try {
        pm.getPackageInfo("com.xiaomi.mitv.settings", 0)
        Vstup("Okénko nastavení Xiaomi", "Zkus, když se hlavní nastavení hned samo zavře", Intent("com.xiaomi.intent.action.show.globalsetting"), zprava = true)
    } catch (e: PackageManager.NameNotFoundException) { null }

    /** Servisní menu Fengmi (teploty, barevné kolo, laser). V seznamu aplikací není, pozná se podle souboru. */
    private fun servisni(c: Context): Vstup? {
        val pm = c.packageManager
        val b = try { pm.getInstalledApplications(0).firstOrNull { it.sourceDir.orEmpty().contains(SERVISNI) }?.packageName } catch (e: RuntimeException) { null } ?: return null
        val z = pm.getLaunchIntentForPackage(b) ?: try {
            pm.getPackageInfo(b, PackageManager.GET_ACTIVITIES).activities.orEmpty().firstOrNull { it.exported }?.let { Intent(Intent.ACTION_MAIN).setComponent(ComponentName(b, it.name)) }
        } catch (e: PackageManager.NameNotFoundException) { null } catch (e: RuntimeException) { null }
        return z?.let { Vstup("Servisní menu laseru", "Čínsky. Bez důvodu v něm nic neměň.", it) }
    }

    private const val SERVISNI = "LaserProjEngMenu"
}
