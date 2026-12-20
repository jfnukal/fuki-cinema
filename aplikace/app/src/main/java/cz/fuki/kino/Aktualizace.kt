package cz.fuki.kino

import android.content.Context
import android.content.Intent
import android.net.Uri
import org.json.JSONArray
import java.io.File
import java.io.IOException

/** Nová verze aplikace z vydání „aplikace“. Instalaci vždy potvrzuje člověk. Cizí podpis odmítne sám Android. */
object Aktualizace {
    data class Nova(val cislo: Int, val url: String, val velikost: Long, val sha256: String)

    /** Zkoušky dosazují, jestli je venku nová verze, a kdy se to obrazovka dozví. Na GitHub se pak nesahá. */
    @Volatile internal var zdroj: (() -> Nova?)? = null

    private val JMENO = Regex("^fuki-kino-(\\d{1,9})\\.apk$")

    fun najdi(soubory: JSONArray?, mam: Int): Nova? = (0 until (soubory?.length() ?: 0)).mapNotNull { i ->
        val s = soubory!!.getJSONObject(i)
        val cislo = JMENO.find(s.getString("name"))?.groupValues?.get(1)?.toInt() ?: return@mapNotNull null
        // Bez otisku se aplikace neinstaluje.
        val sha = Vyber.otisk(s) ?: return@mapNotNull null
        if (cislo <= mam || s.optString("state") != "uploaded") null
        else Nova(cislo, s.getString("browser_download_url"), s.getLong("size"), sha)
    }.maxByOrNull { it.cislo }

    /** Stáhne instalační soubor a vrátí okno Androidu, které se má otevřít. */
    fun priprav(c: Context, n: Nova): Intent {
        val slozka = Kino.slozka(c, "aplikace")
        val apk = File(slozka, "fuki-kino-${n.cislo}.apk")
        slozka.listFiles()?.filter { !it.name.startsWith(apk.name) }?.forEach { it.delete() }
        if (!apk.isFile || Sit.otisk(apk) != n.sha256) {
            apk.delete()
            Kino.sit(c).stahni(n.url, apk, n.velikost, n.sha256)
        }
        if (c.packageManager.getPackageArchiveInfo(apk.path, 0)?.packageName != c.packageName) {
            apk.delete()
            throw IOException("Stažený soubor není Fuki Kino")
        }
        return Intent(Intent.ACTION_VIEW).setDataAndType(Uri.fromFile(apk), "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
