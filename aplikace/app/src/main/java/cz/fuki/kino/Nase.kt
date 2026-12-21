package cz.fuki.kino

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager

/**
 * Naše další aplikace v projektoru. Kino o nich ví: pozná, že vyšla novější verze, a umí je otevřít.
 * Neinstaluje je ani nestahuje, aktualizaci si každá udělá sama po otevření. Další aplikace = řádek ve [VSECHNY].
 */
object Nase {
    /** Vydání v [repo] mají ve značce číslo „fukiNN“ a stejné číslo nese i verze nainstalované aplikace. */
    class Aplikace(val jmeno: String, val balicek: String, val repo: String)

    /** [mam] = číslo verze v projektoru, [vydana] = poslední vydaná, 0 = zatím se nezjistila. */
    class Stav(val a: Aplikace, val mam: Int, val vydana: Int) {
        val nova get() = mam in 1 until vydana
        val popis get() = if (nova) "fuki$mam → fuki$vydana" else "fuki$mam"
    }

    val TITULKY = Aplikace("TitulkyCZ", "cz.titulky.tv.fuki", "jfnukal/TitulkyCZ_Fuki")
    val VSECHNY = listOf(TITULKY)

    /** Zkoušky dosazují, jaká verze je v projektoru (null = žádná) a jaká je venku. Na síť ani na seznam aplikací se pak nesahá. */
    @Volatile internal var instalace: ((Aplikace) -> String?)? = null
    @Volatile internal var zdroj: ((Aplikace) -> Int)? = null

    private val CISLO = Regex("fuki(\\d{1,6})")

    /** „0.20.1-fuki55“ i „…/releases/tag/v0.20.1-fuki55“ → 55. Co číslo nemá, je 0. */
    fun cislo(verze: String?): Int = verze?.let { CISLO.find(it)?.groupValues?.get(1)?.toInt() } ?: 0

    private fun pamet(c: Context) = c.getSharedPreferences("nase", Context.MODE_PRIVATE)

    private fun mam(c: Context, a: Aplikace): Int {
        instalace?.let { return cislo(it(a)) }
        return try { cislo(c.packageManager.getPackageInfo(a.balicek, 0).versionName) } catch (e: PackageManager.NameNotFoundException) { 0 }
    }

    /** Jen ty, které v projektoru opravdu jsou. Na síť nesahá. */
    fun stav(c: Context): List<Stav> = VSECHNY.map { Stav(it, mam(c, it), pamet(c).getInt(it.balicek, 0)) }.filter { it.mam > 0 }

    /**
     * Zjistí poslední vydání těch, které tu jsou. Nevolat z hlavního vlákna. Co se nezjistí, zůstane poslední známé.
     * Neptá se přes API GitHubu (to dovolí jen 60 dotazů za hodinu), ale stránky „poslední vydání“: ta jen pošle dál
     * na adresu se značkou verze.
     */
    fun zjisti(c: Context) {
        for (a in VSECHNY) {
            if (mam(c, a) == 0) continue
            val n = try { zdroj?.let { it(a) } ?: cislo(Kino.sit(c).kam(Zdroj().posledni(a.repo))) }
            catch (e: java.io.IOException) { android.util.Log.w("FukiKino", "${a.jmeno}: ${e.javaClass.simpleName}"); continue }
            if (n > 0) pamet(c).edit().putInt(a.balicek, n).apply()
        }
    }

    /** Okno, kterým se aplikace otevře. Null = v projektoru není, nebo nemá co otevřít. */
    fun otevri(c: Context, a: Aplikace): Intent? =
        (c.packageManager.getLeanbackLaunchIntentForPackage(a.balicek) ?: c.packageManager.getLaunchIntentForPackage(a.balicek))?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}
