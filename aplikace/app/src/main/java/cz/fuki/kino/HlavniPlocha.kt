package cz.fuki.kino

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.media.tv.TvInputManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings

/**
 * Kino jako hlavní plocha Androidu: projektor do něj naběhne rovnou a Domů ho otevře i bez služby usnadnění.
 *
 * Hlásí se o to zvláštní vstup `.Hlavni` v manifestu, který je vypnutý, dokud ho Fuki nezapne. Kdo pak opravdu vyhraje,
 * rozhoduje Android 6 takhle (PackageManagerService, chooseBestActivity):
 * 1. kandidát s vyšší předností vyhrává vždycky; vyšší než nula smí mít jen aplikace výrobce,
 * 2. při stejné přednosti ten, u kterého člověk zvolil „Vždy“,
 * 3. jinak se Android zeptá.
 * Volbu „Vždy“ Android zapomene, když hlavní plocha jednou spadne nebo když přibude či ubude kandidát. Pak se zeptá znovu.
 *
 * Kdyby se přesto ukázala jiná plocha, Kino se přes ni otevře samo. Pozná to dvěma způsoby: služba [Domu] vidí Projectivy,
 * a plocha Xiaomi, která na Androidu 6 službě usnadnění nic nehlásí, se pozná podle toho, že Kino po startu něco
 * překrylo ([prekryto]).
 */
object HlavniPlocha {
    /** Plocha výrobce na projektorech Xiaomi (batman.v2.json v repozitáři autora Projectivy). */
    const val XIAOMI = "com.mitv.tvhome"

    enum class Kdo { KINO, ZEPTA_SE, JINA, NIKDO }
    class Stav(val kdo: Kdo, val jmeno: String)
    /** [trida] je jméno vstupu v manifestu, [cil] skutečná obrazovka, kterou otevře. */
    data class Kandidat(val balicek: String, val trida: String, val cil: String, val prednost: Int)

    private fun vstup(c: Context) = ComponentName(c, "cz.fuki.kino.Hlavni")
    private fun domu() = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)

    /** Chce Fuki, aby Kino bylo hlavní plochou? Jestli jí opravdu je, říká [stav]. */
    fun zapnuta(c: Context) = c.packageManager.getComponentEnabledSetting(vstup(c)) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED

    fun nastav(c: Context, ano: Boolean) {
        c.packageManager.setComponentEnabledSetting(vstup(c), if (ano) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
        // Kdyby po startu vyhrála jiná plocha, tohle Kino otevře přes ni.
        if (ano) { Volby(c).domu = true; PoZapnuti.nastav(c, true) }
    }

    fun kandidati(c: Context): List<Kandidat> = c.packageManager.queryIntentActivities(domu(), PackageManager.MATCH_DEFAULT_ONLY)
        .map { Kandidat(it.activityInfo.packageName, it.activityInfo.name, it.activityInfo.targetActivity ?: it.activityInfo.name, it.priority) }

    fun stav(c: Context): Stav {
        val v: ActivityInfo? = c.packageManager.resolveActivity(domu(), PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo
        val kdo = rozhodni(v?.packageName, v?.name, kandidati(c), c.packageName)
        return Stav(kdo, when (kdo) { Kdo.KINO -> "Kino"; Kdo.ZEPTA_SE -> "Android se zeptá"; Kdo.NIKDO -> "žádná"; Kdo.JINA -> jmeno(c, v!!.packageName) })
    }

    /** Android vrátí buď vítěze, nebo svoje okno s výběrem. To mezi kandidáty není. */
    internal fun rozhodni(balicek: String?, trida: String?, kandidati: List<Kandidat>, my: String): Kdo = when {
        balicek == null -> Kdo.NIKDO
        kandidati.none { it.balicek == balicek && it.trida == trida } -> Kdo.ZEPTA_SE
        balicek == my -> Kdo.KINO
        else -> Kdo.JINA
    }

    private fun jmeno(c: Context, balicek: String): String = when (balicek) {
        XIAOMI -> "plocha Xiaomi"
        Kino.PROJECTIVY -> "Projectivy"
        else -> try { c.packageManager.getApplicationLabel(c.packageManager.getApplicationInfo(balicek, 0)).toString() } catch (e: PackageManager.NameNotFoundException) { balicek }
    }

    /**
     * Otevřít plochu Kino. Hlavní plocha se otevírá stejně, jako to dělá Android sám: jinak by vedle ní vznikla druhá,
     * obyčejná, a na pozadí by hrála dvě videa.
     */
    fun otevrit(c: Context): Intent = (if (stav(c).kdo == Kdo.KINO) domu() else Intent(c, Plocha::class.java)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /**
     * Ikona „Fuki Kino“ odjakživa vede do nastavení. Když je ale Kino hlavní plochou a otevře ji projektor po startu,
     * Projectivy nebo tlačítko Otevřít po instalaci, čeká se plocha. Těsně po startu i když ji někdo otevřel jinak než
     * přes ikonu. Zevnitř Kina ([zKina]) se do nastavení dá dostat pořád, i přes [Pojistka].
     */
    internal fun radsiPlochu(c: Context, z: Intent?, zKina: Boolean, odStartu: Long = SystemClock.elapsedRealtime()): Boolean = !zKina && zapnuta(c) &&
        (odStartu < START_MS || z?.action == Intent.ACTION_MAIN && (z.hasCategory(Intent.CATEGORY_LAUNCHER) || z.hasCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)))

    // ---- je člověk jinde než v Kinu? ----

    /**
     * Fuki si z Kina něco pustil (Xbox, Plex, Projectivy) a do Kina se ještě nevrátil. Na rozdíl od [Domu.spusteno] to
     * přežije výměnu verze, při které Android proces Kina ukončí. Čte to [PoInstalaci].
     */
    fun venku(c: Context): Boolean = pamet(c).getBoolean("venku", false)
    /** Volá [Spousteni], když se z Kina odchází, a [Vpredu], když se ukáže kterákoli obrazovka Kina. */
    internal fun venku(c: Context, ano: Boolean) { if (venku(c) != ano) pamet(c).edit().putBoolean("venku", ano).apply() }
    private fun pamet(c: Context) = c.getSharedPreferences("hlavni", Context.MODE_PRIVATE)

    /** Okno Androidu, ve kterém jde Kino vybrat natrvalo. */
    fun vybrat(): Intent = domu().addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Ukázala se cizí hlavní plocha? Jen její obrazovka: okénka výrobce přes HDMI patří ke hře a nechávají se. */
    internal fun jeCizi(balicek: String?, trida: String?, kandidati: List<Kandidat>, my: String): Boolean =
        balicek != my && kandidati.any { it.balicek == balicek && (it.cil == trida || it.trida == trida) }

    /** Projectivy má v Usnadnění zapnutou svou službu. Android 6 dá tlačítko Domů jen jedné takové službě. */
    fun projectivyHlida(c: Context): Boolean = sluzby(c).any { it.substringBefore('/') == Kino.PROJECTIVY }
    private fun sluzby(c: Context) = Settings.Secure.getString(c.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty().split(':').filter { it.isNotEmpty() }

    /** Pro fotku: kdo se o hlavní plochu hlásí a co by Kino potřebovalo vědět o vstupech. Čte se mimo hlavní vlákno. */
    fun hlaseni(c: Context): List<String> {
        fun zkus(co: () -> String) = try { co() } catch (e: Exception) { e.javaClass.simpleName }
        val pm = c.packageManager
        return listOf("po Domů: ${zkus { stav(c).jmeno }}") +
            (try { kandidati(c).map { "${it.balicek}/${it.trida.substringAfterLast('.')} přednost ${it.prednost}" } } catch (e: Exception) { listOf(e.javaClass.simpleName) }) +
            listOf(
                "usnadnění: ${zkus { sluzby(c).joinToString(", ") { it.substringBefore('/') }.ifEmpty { "nic" } }}",
                "Xiaomi: ${zkus { pm.getPackageInfo(XIAOMI, 0).let { "${it.versionName}, ${it.applicationInfo?.sourceDir}" } }}",
                "ladění: ${zkus { Settings.Global.getInt(c.contentResolver, Settings.Global.ADB_ENABLED, 0).toString() }}",
                "vstupy: ${zkus { (c.getSystemService(Context.TV_INPUT_SERVICE) as? TvInputManager)?.tvInputList?.joinToString(", ") { "${it.id.substringAfterLast('/')} ${it.loadLabel(c)}" }.orEmpty().ifEmpty { "Android žádné nezná" } }}",
                "HDMI: ${zkus { Spousteni.cestyHdmi(c, 1).joinToString(", ") { it.klic } }}")
    }

    /** Jak dlouho po startu Androidu patří obraz ještě výrobci. */
    private const val START_MS = 2 * 60_000L
    private val ui by lazy { Handler(Looper.getMainLooper()) }
    /** Jedna pojistka pro oba návraty, po startu i přes službu [Domu]. Dvě by dohromady pustily dvakrát tolik. */
    internal var navraty = Navraty()

    /**
     * Plocha Kino zmizela z plátna. Projektory Xiaomi asi 20 vteřin po startu ještě jednou ukážou svou úvodní obrazovku,
     * i když je hlavní plocha jiná (poznatky k MiTV4 s Androidem 6 v projektu Aerial). Kdo si z Kina nic nepustil, tomu
     * se Kino vrátí. Později už ne: to si člověk nejspíš něco otevřel ovladačem.
     */
    internal fun prekryto(c: Context, odStartu: () -> Long = SystemClock::elapsedRealtime) {
        val a = c.applicationContext
        // Platí to teď i za vteřinu: mezitím může Fuki hlavní plochu vypnout nebo dvě minuty uplynout.
        fun plati() = odStartu() <= START_MS && zapnuta(a)
        if (!plati()) return
        ui.postDelayed({
            val sviti = (a.getSystemService(Context.POWER_SERVICE) as PowerManager).isInteractive
            if (plati() && vratitPoStartu(Vpredu.obrazovka != null, Domu.spusteno, Domu.nechat, sviti) && navraty.smi(SystemClock.uptimeMillis())) { Zaznam.pis(a, "plochu po startu něco překrylo, vracím ji"); a.startActivity(otevrit(a)) }
        }, 1_000)
    }
    internal fun vratitPoStartu(kinoVpredu: Boolean, spusteno: Long, nechat: Boolean, sviti: Boolean) = sviti && !kinoVpredu && spusteno == 0L && !nechat

    /**
     * Pojistka proti přetahování: kdyby výrobce svou plochu tvrdohlavě vracel, Kino se přes ni nejvýš třikrát za půl
     * minuty otevře a pak ji nechá být. Jinak by obraz blikal a na nic by nešlo sáhnout.
     */
    internal class Navraty {
        private val kdy = ArrayDeque<Long>()
        fun smi(ted: Long): Boolean {
            while (kdy.isNotEmpty() && ted - kdy.first() > 30_000) kdy.removeFirst()
            return (kdy.size < 3).also { if (it) kdy.addLast(ted) }
        }
    }
}
