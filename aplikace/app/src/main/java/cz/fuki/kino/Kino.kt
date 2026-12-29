package cz.fuki.kino

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import tv.projectivy.plugin.wallpaperprovider.api.WallpaperProviderContract
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/** Společné věci aplikace: kde leží videa, kdy se kontroluje, jak se o změně dozví Projectivy. */
object Kino {
    const val PROJECTIVY = "com.spocky.projengmenu"
    internal const val PRAVIDELNE = 1
    internal const val HNED = 2
    internal const val PRIPOMINKA = 3

    /** Zkoušky si sem dají sebe a kratší čekání. */
    internal var prijemce = PROJECTIVY
    internal var pripominkaPoMs = TimeUnit.MINUTES.toMillis(1)

    fun sit(c: Context) = Sit(c.resources.openRawResource(R.raw.koreny).use { it.readBytes().toString(Charsets.UTF_8) })

    /**
     * Vnitřní složka aplikace, do které smějí ostatní aplikace nahlédnout. Jednotlivé soubory jim zpřístupní
     * až [Sit.stahni]. Sdílené úložiště nejde: projektor do něj aplikaci nepustil (EACCES), i když by měl.
     */
    fun slozka(c: Context, jmeno: String = "videa"): File {
        val s = File(c.filesDir, jmeno)
        if (!s.isDirectory && !s.mkdirs()) throw IOException("Složka $jmeno nejde vytvořit")
        s.setExecutable(true, false)
        return s
    }

    /** Videa pro Projectivy. Zapíše si, co předalo, aby se to nesmazalo pod rukama. */
    fun predej(c: Context, karta: String? = null): List<Uri> = Seznam(slozka(c)).predej(karta).map(Uri::fromFile)

    /** Video k vybrané kartě pro Projectivy. Stejná evidence jako u [predej]. */
    fun predejKarte(c: Context, video: Uri): Uri? = video.lastPathSegment?.let { Seznam(slozka(c)).predejKarte(it) }?.let(Uri::fromFile)

    /** Pro vlastní plochu a k zobrazení. Plocha drží soubor otevřený, smazání přehrávání nepřeruší. Projectivy ale patří [predej]. */
    fun videa(c: Context): List<Uri> {
        val v = try { Seznam(slozka(c)).hraje().map(Uri::fromFile) } catch (e: IOException) { emptyList() }
        poCteni?.invoke()
        return v
    }

    /** Zkoušky si tím mezi dvě čtení seznamu vloží výměnu videa, jakou za běhu dělá kontrola GitHubu. */
    internal var poCteni: (() -> Unit)? = null

    /** Jedno video v projektoru: z GitHubu, nebo vlastní ze složky. [klic] viz [Polozka]. */
    private class Kus(val klic: String, val video: Uri, val zGitHubu: Boolean)

    /**
     * Všechna videa v projektoru v pořadí, v jakém se na ploše střídají: vlastní proložená mezi ta z GitHubu,
     * a když si je Fuki přerovnal ([Volby.videaPoradi]), tak po jeho.
     */
    private fun vsechna(c: Context): List<Kus> = Volby(c).let { v ->
        serad(Vlastni.prolozit(videa(c).map { Kus(Video.popis(it.lastPathSegment!!), it, true) }, Vlastni.videa(v.vlastni).map { Kus(it.name, Uri.fromFile(it), false) }), v.videaPoradi) { it.klic }
    }

    /** [vse] v pořadí podle [poradi]. Co v něm není, zůstává za tím, v pořadí, v jakém přišlo. */
    internal fun <T> serad(vse: List<T>, poradi: List<String>, klic: (T) -> String): List<T> =
        if (poradi.isEmpty()) vse else vse.sortedBy { poradi.indexOf(klic(it)).let { i -> if (i < 0) Int.MAX_VALUE else i } }

    /**
     * Která z [kusy] se teď smějí střídat: bez těch, která Fuki vypnul nebo nemají období. Počítá se z jednoho přečtení
     * seznamu. Kontrola GitHubu ho může kdykoli vyměnit, a nová verzi videa má jiné jméno souboru: dvě čtení
     * by se pak neshodla a video by na chvíli vypadlo.
     */
    private fun hrajici(c: Context, kusy: List<Kus>): Set<Uri> {
        val vypnuta = Volby(c).videaVypnuta
        val smi = vSezone(c, kusy.filter { it.zGitHubu }.map { it.video }).toSet()
        return kusy.filter { if (it.zGitHubu) it.video in smi else it.klic !in vypnuta }.map { it.video }.toSet()
    }

    /** Všechno, co se střídá na ploše Kino, i s vlastními videi z projektoru. Bez těch, která Fuki vypnul nebo nemají období. */
    fun naPlochu(c: Context): List<Uri> = vsechna(c).let { kusy -> hrajici(c, kusy).let { h -> kusy.map { it.video }.filter { it in h } } }

    /**
     * Jedno video v přehledu Nastavení → Pozadí a videa → Videa. [klic] se ukládá do [Volby.videaVypnuta], [Volby.videaSmazana]
     * a [Volby.videaPoradi]. [stav] říká člověku, jestli a kdy hraje.
     */
    data class Polozka(val klic: String, val jmeno: String, val video: Uri, val zGitHubu: Boolean, val stav: String, val hraje: Boolean) {
        val vypnute get() = stav == VYPNUTE
    }
    const val VYPNUTE = "vypnuté"

    /** Všechna videa v projektoru, i vypnutá a ta mimo období, v pořadí střídání. */
    fun prehled(c: Context): List<Polozka> {
        val v = Volby(c)
        val vypnuta = v.videaVypnuta
        val kusy = vsechna(c)
        // „Hraje“ je to, co plocha opravdu střídá (stejný výpočet jako [naPlochu]), ne odhad. Video lístku se na ploše
        // Kino střídá taky, navíc ho pustí jeho lístek; jen Projectivy ho ze střídání vynechává.
        val hraje = hrajici(c, kusy)
        val scen = if (v.podleKarty) karty(c).values.toSet() else emptySet()
        return kusy.map { k ->
            Polozka(k.klic, if (k.zGitHubu) k.klic else k.klic.substringBeforeLast('.'), k.video, k.zGitHubu,
                when { k.klic in vypnuta -> VYPNUTE; k.video !in hraje -> "mimo období"; k.zGitHubu && k.klic in scen -> "hraje i u lístku"; else -> "hraje" }, k.video in hraje)
        }
    }

    /**
     * Posune video ve střídání o místo dřív ([o] = −1) nebo později (+1). Vrací jeho nové místo počítané od jedné,
     * 0 = dál už to nejde. Projectivy pořadí neřeší, tomu se nic neříká.
     */
    fun posun(c: Context, klic: String, o: Int): Int {
        val klice = vsechna(c).map { it.klic }.toMutableList()
        val i = klice.indexOf(klic)
        if (i < 0 || i + o !in klice.indices) return 0
        java.util.Collections.swap(klice, i, i + o)
        Volby(c).videaPoradi = klice
        return i + o + 1
    }

    /** Vypne nebo zapne video na ploše a řekne to i Projectivy. */
    fun vypni(c: Context, klic: String, ano: Boolean) {
        Volby(c).let { it.videaVypnuta = if (ano) it.videaVypnuta + klic else it.videaVypnuta - klic }
        ohlas(c)
    }

    /**
     * Smaže video z GitHubu z projektoru a zapamatuje si, že se nemá stahovat znovu. Může chvíli trvat: čeká na
     * rozdělanou kontrolu. Volat mimo hlavní vlákno.
     */
    fun smaz(c: Context, klic: String) {
        if (Synchronizace.smaz(slozka(c), klic) { Volby(c).let { it.videaSmazana = it.videaSmazana + klic; it.videaVypnuta = it.videaVypnuta - klic } }) ohlas(c)
    }

    /** Smazaná videa se smějí stáhnout znovu. Může chvíli trvat jako [smaz], volat mimo hlavní vlákno. */
    fun vratSmazana(c: Context) = Synchronizace.podZamkem { Volby(c).videaSmazana = emptySet() }

    private fun karty(c: Context) = mapa(c, "karty")
    private fun mapa(c: Context, klic: String): Map<String, String> = try {
        JSONObject(pamet(c).getString(klic, "{}")!!).let { o -> o.keys().asSequence().associateWith { o.getString(it) } }
    } catch (e: JSONException) { emptyMap() }

    /**
     * Video k vybrané kartě podle prvního jména, které nastaveni.json zná. Null = žádné vlastní nemá, nebo ho teď
     * hrát nemá: Fuki ho vypnul, není jeho období nebo jsou vypnuté Vánoce. Lístek pak nechá hrát, co hraje.
     */
    fun scena(c: Context, vararg jmena: String?): Uri? {
        val k = karty(c)
        val video = jmena.firstNotNullOfOrNull { j -> j?.let { k[Vyber.klic(it)] } } ?: return null
        return vSezone(c, videa(c)).firstOrNull { Video.popis(it.lastPathSegment!!) == video }
    }

    /** Bez videí, která mají období a teď není, a bez těch, která Fuki vypnul jednotlivě. */
    private fun vSezone(c: Context, vse: List<Uri>): List<Uri> = Volby(c).videaVypnuta.let { vypnuta -> vObdobi(c, vse).filter { Video.popis(it.lastPathSegment!!) !in vypnuta } }

    /** Bez videí, která mají období a teď není, nebo má Fuki vypnuté Vánoce. */
    private fun vObdobi(c: Context, vse: List<Uri>): List<Uri> {
        val o = mapa(c, "obdobi")
        val dnes = Vanoce.dnes()
        val chce = Volby(c).vanoce
        return vse.filter { u -> o[Video.popis(u.lastPathSegment!!)]?.let { chce && Obdobi.z(it)?.obsahuje(dnes) == true } ?: true }
    }

    /** Videa pro běžné střídání: bez těch, která patří ke kartám. Když by nezbylo nic, tak všechna. */
    fun bezKaret(c: Context, vsechna: List<Uri>): List<Uri> {
        val vse = vSezone(c, vsechna)
        if (!Volby(c).podleKarty) return vse
        val scen = karty(c).values.toSet()
        return vse.filter { Video.popis(it.lastPathSegment!!) !in scen }.ifEmpty { vse }
    }

    fun pozadi(c: Context): List<Uri> = bezKaret(c, videa(c))

    /** Jedna kontrola GitHubu. Nikdy nevyhodí chybu, jen ji zapíše pro obrazovku aplikace. */
    fun zkontroluj(c: Context, zdroj: Zdroj = Zdroj(), stop: () -> Boolean = { false }): Boolean {
        var vporadku = false
        val zprava = try {
            val v = Synchronizace(slozka(c), sit(c), zdroj, vynechat = { Volby(c).videaSmazana }).spust(stop)
            var jineKarty = false
            for ((klic, nove) in listOf("karty" to v.karty, "obdobi" to v.obdobi)) if (nove != null && nove != mapa(c, klic)) {
                pamet(c).edit().putString(klic, JSONObject(nove).toString()).apply()
                jineKarty = true
            }
            if (v.zmena || jineKarty) {
                pamet(c).edit().putInt("pripominek", 0).apply()
                ohlas(c)
                naplanujPripominku(c)
            }
            vporadku = true
            v.zprava
        } catch (e: Exception) { nepovedlo(e) }
        pamet(c).edit().putLong("kdy", System.currentTimeMillis()).putString("zprava", zprava).apply()
        return vporadku
    }

    /** Nejčastější chyba po zapnutí je, že Wi-Fi ještě neběží. Anglická věta o jménu serveru k tomu nic neřekne. */
    fun nepovedlo(e: Exception): String = "Nepovedlo se: " + when {
        bezSite(e) -> "projektor teď není na internetu"
        priciny(e).any { it is java.net.SocketTimeoutException || it is java.net.ConnectException } -> "server neodpověděl"
        else -> e.message ?: e.javaClass.simpleName
    }
    fun bezSite(e: Exception): Boolean = priciny(e).any { it is java.net.UnknownHostException }
    private fun priciny(e: Exception) = generateSequence<Throwable>(e) { it.cause }.take(8)

    fun posledni(c: Context): String {
        val kdy = pamet(c).getLong("kdy", 0)
        if (kdy == 0L) return "Ještě neproběhla"
        return "${SimpleDateFormat("d. M. HH:mm", Locale.US).format(Date(kdy))} – ${pamet(c).getString("zprava", "")}"
    }

    /** Řekne Projectivy, že si má seznam vzít znovu hned a nečekat na vypršení. */
    private fun ohlas(c: Context) = c.sendBroadcast(
        Intent(WallpaperProviderContract.ACTION_WALLPAPER_PROVIDER_UPDATED).setPackage(prijemce)
            .putExtra(WallpaperProviderContract.EXTRA_PROVIDER_ID, c.getString(R.string.uuid))
            .putExtra(WallpaperProviderContract.EXTRA_UPDATE_REASON, WallpaperProviderContract.UpdateReason.DATA_CHANGED))

    /**
     * Projectivy upozornění zužitkuje, jen když je zrovna na obrazovce. Když běží film nebo tahle aplikace, jen si
     * ho poznamená a po návratu hraje dál staré video. Proto se opakuje, dokud si nový seznam opravdu nevezme.
     */
    fun pripomen(c: Context) {
        val kolik = pamet(c).getInt("pripominek", 0)
        if (kolik >= NEJVYS_PRIPOMINEK || !Seznam(slozka(c)).cekaNaPrevzeti()) return
        pamet(c).edit().putInt("pripominek", kolik + 1).apply()
        ohlas(c)
        naplanujPripominku(c)
    }

    private fun naplanujPripominku(c: Context) {
        (c.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler).schedule(
            JobInfo.Builder(PRIPOMINKA, ComponentName(c, Kontrola::class.java)).setMinimumLatency(pripominkaPoMs)
                .setOverrideDeadline(pripominkaPoMs * 2).build())
    }

    /** Asi půl dne. Kdo si v Projectivy vybral jinou tapetu, toho nemá cenu upozorňovat věčně. */
    private const val NEJVYS_PRIPOMINEK = 720

    /** Pravidelná kontrola každou hodinu. Když je poslední stará, i jedna hned. */
    fun naplanuj(c: Context) {
        val p = c.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
        val sluzba = ComponentName(c, Kontrola::class.java)
        poAktualizaci(c, p)
        if (p.allPendingJobs.none { it.id == PRAVIDELNE }) {
            p.schedule(JobInfo.Builder(PRAVIDELNE, sluzba).setPeriodic(TimeUnit.HOURS.toMillis(1))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true).pomalu().build())
        }
        val stari = System.currentTimeMillis() - pamet(c).getLong("kdy", 0)
        // Záporné stáří: projektor měl po zapnutí špatné hodiny.
        if ((stari < 0 || stari > TimeUnit.MINUTES.toMillis(50)) && p.allPendingJobs.none { it.id == HNED }) {
            p.schedule(JobInfo.Builder(HNED, sluzba).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).pomalu().build())
        }
    }

    /** Po chybě další pokus až za čtvrt hodiny. Výchozí půlminuta vyčerpala limit GitHubu. */
    private fun JobInfo.Builder.pomalu() = setBackoffCriteria(TimeUnit.MINUTES.toMillis(15), JobInfo.BACKOFF_POLICY_LINEAR)

    /** Nová verze aplikace zahodí výsledek i plán té staré, takže se kontroluje hned a podle nových pravidel. */
    internal fun poAktualizaci(c: Context, p: JobScheduler) {
        if (pamet(c).getInt("verze", 0) == BuildConfig.VERSION_CODE) return
        p.cancelAll()
        pamet(c).edit().remove("kdy").remove("zprava").putInt("verze", BuildConfig.VERSION_CODE).apply()
    }

    private fun pamet(c: Context) = c.getSharedPreferences("kino", Context.MODE_PRIVATE)

    /** Nouzový návrat: Kino se přestane samo otevírat, ať už tlačítkem Domů, nebo po zapnutí. */
    fun nouze(c: Context) { HlavniPlocha.nastav(c, false); Volby(c).domu = false; PoZapnuti.nastav(c, false) }
}

/** Android ho zavolá po instalaci nové verze. */
class PoInstalaci : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        Kino.naplanuj(c.applicationContext)
        // Hlavní plochu Android při výměně verze zavřel a sám ji otevře až po stisku Domů. Do té doby by bylo černo.
        // Kdo si mezitím pustil hru nebo film, tomu se plocha přes to neotevře. Domů ji otevře jako vždycky.
        val jinde = HlavniPlocha.venku(c)
        Zaznam.pis(c, "nová verze ${BuildConfig.VERSION_NAME}" + if (jinde) ", běží něco jiného, plocha se neotevírá" else "")
        if (HlavniPlocha.zapnuta(c) && !jinde) c.startActivity(HlavniPlocha.otevrit(c))
    }
}

class Kontrola : JobService() {
    private val zastavene = java.util.Collections.synchronizedSet(HashSet<Int>())

    override fun onStartJob(p: JobParameters): Boolean {
        if (p.jobId == Kino.PRIPOMINKA) { Kino.pripomen(applicationContext); return false }
        zastavene.remove(p.jobId)
        Thread {
            val ok = Kino.zkontroluj(applicationContext, stop = { p.jobId in zastavene })
            // Číslo nejnovější verze pro značku u hodin. Když se nezjistí, zůstane poslední známé.
            try { Znamky.verze(applicationContext, Aktualizace.najdi(Kino.sit(applicationContext).vydani(Zdroj(), Zdroj.APLIKACE), BuildConfig.VERSION_CODE)?.cislo ?: 0) }
            catch (e: Exception) { android.util.Log.w("FukiKino", "Verze: ${e.javaClass.simpleName}") }
            // Naše další aplikace v projektoru: jestli nemají venku novější verzi.
            try { Nase.zjisti(applicationContext) } catch (e: RuntimeException) { android.util.Log.w("FukiKino", "Naše aplikace: ${e.javaClass.simpleName}") }
            // Lístek Doma, až panel poprvé odpoví. Chyba tady nesmí shodit kontrolu videí.
            try { Doma.nabidni(applicationContext) } catch (e: RuntimeException) { android.util.Log.w("FukiKino", "Doma: ${e.javaClass.simpleName}") }
            if (p.jobId !in zastavene) jobFinished(p, !ok)
        }.start()
        return true
    }

    override fun onStopJob(p: JobParameters): Boolean { zastavene.add(p.jobId); return true }
}
