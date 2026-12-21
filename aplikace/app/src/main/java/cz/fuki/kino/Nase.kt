package cz.fuki.kino

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * Naše další aplikace v projektoru. Kino o nich ví: pozná, že vyšla novější verze, a umí je otevřít.
 * Novou verzi umí i stáhnout a předat instalátoru Androidu: Kino si nese certifikáty, které Android 6 nemá, takže
 * mu stahování z GitHubu jde, i když aplikaci samotné ne. Další aplikace = řádek ve [VSECHNY].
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

    /** Instalační soubor poslední vydané verze. */
    class Balik(val cislo: Int, val url: String, val velikost: Long, val sha256: String)

    /** Zkoušky dosazují, jaká verze je v projektoru (null = žádná) a jaká je venku. Na síť ani na seznam aplikací se pak nesahá. */
    @Volatile internal var instalace: ((Aplikace) -> String?)? = null
    @Volatile internal var zdroj: ((Aplikace) -> Int)? = null
    /** Zkoušky dosazují, co se stane po OK na řádku s novou verzí. Nic se pak nestahuje. */
    @Volatile internal var instalator: ((Aplikace) -> Intent)? = null

    private val CISLO = Regex("fuki(\\d{1,6})")
    private const val SLOZKA = "nase"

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
        uklid(c)
    }

    /** Stažený instalační soubor má desítky MB. Jakmile je aplikace aktuální (nebo pryč), není k ničemu. */
    private fun uklid(c: Context) {
        val cekaji = stav(c).filter { it.nova }.map { it.a.balicek }
        File(c.filesDir, SLOZKA).listFiles()?.filter { f -> cekaji.none { f.name.startsWith(it) } }?.forEach { it.delete() }
    }

    /** Instalační soubor z odpovědi GitHubu na „poslední vydání“. Bez otisku se neinstaluje, při víc souborech se nehádá. */
    fun balik(vydani: JSONObject): Balik? {
        val cislo = cislo(vydani.optString("tag_name"))
        val soubory = vydani.optJSONArray("assets")
        if (cislo == 0 || soubory == null) return null
        return (0 until soubory.length()).map { soubory.getJSONObject(it) }
            .filter { it.optString("name").endsWith(".apk") && it.optString("state") == "uploaded" }
            .singleOrNull()?.let { s -> Vyber.otisk(s)?.let { Balik(cislo, s.getString("browser_download_url"), s.getLong("size"), it) } }
    }

    /**
     * Stáhne poslední vydanou verzi a vrátí okno Androidu, které ji nainstaluje. Nevolat z hlavního vlákna.
     * Soubor musí sedět s otiskem z GitHubu a být opravdu ta aplikace. Že je od stejného autora jako ta nainstalovaná,
     * si hlídá Android sám podle podpisu.
     */
    fun priprav(c: Context, a: Aplikace): Intent {
        instalator?.let { return it(a) }
        val sit = Kino.sit(c)
        val b = balik(JSONObject(sit.text(Zdroj().posledniVydani(a.repo)))) ?: throw IOException("Ve vydání není instalační soubor")
        if (b.cislo <= mam(c, a)) throw IOException("Novější verze venku není")
        val slozka = Kino.slozka(c, SLOZKA)
        val apk = File(slozka, "${a.balicek}-${b.cislo}.apk")
        slozka.listFiles()?.filter { !it.name.startsWith(apk.name) }?.forEach { it.delete() }
        if (!apk.isFile || Sit.otisk(apk) != b.sha256) {
            apk.delete()
            sit.stahni(b.url, apk, b.velikost, b.sha256)
        }
        if (c.packageManager.getPackageArchiveInfo(apk.path, 0)?.packageName != a.balicek) {
            apk.delete()
            throw IOException("Stažený soubor není ${a.jmeno}")
        }
        return Intent(Intent.ACTION_VIEW).setDataAndType(Uri.fromFile(apk), "application/vnd.android.package-archive").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    /** Okno, kterým se aplikace otevře. Null = v projektoru není, nebo nemá co otevřít. */
    fun otevri(c: Context, a: Aplikace): Intent? =
        (c.packageManager.getLeanbackLaunchIntentForPackage(a.balicek) ?: c.packageManager.getLaunchIntentForPackage(a.balicek))?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}
