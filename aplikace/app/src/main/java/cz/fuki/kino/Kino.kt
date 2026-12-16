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
    fun predej(c: Context): List<Uri> = Seznam(slozka(c)).predej().map(Uri::fromFile)

    /** Jen k zobrazení. */
    fun videa(c: Context): List<Uri> = try {
        Seznam(slozka(c)).hraje().map(Uri::fromFile)
    } catch (e: IOException) { emptyList() }

    /** Jedna kontrola GitHubu. Nikdy nevyhodí chybu, jen ji zapíše pro obrazovku aplikace. */
    fun zkontroluj(c: Context, zdroj: Zdroj = Zdroj(), komu: String = PROJECTIVY, stop: () -> Boolean = { false }): Boolean {
        var vporadku = false
        val zprava = try {
            val v = Synchronizace(slozka(c), sit(c), zdroj).spust(stop)
            if (v.zmena) ohlas(c, komu)
            vporadku = true
            v.zprava
        } catch (e: Exception) { "Nepovedlo se: ${e.message ?: e.javaClass.simpleName}" }
        pamet(c).edit().putLong("kdy", System.currentTimeMillis()).putString("zprava", zprava).apply()
        return vporadku
    }

    fun posledni(c: Context): String {
        val kdy = pamet(c).getLong("kdy", 0)
        if (kdy == 0L) return "Ještě neproběhla"
        return "${SimpleDateFormat("d. M. HH:mm", Locale.US).format(Date(kdy))} – ${pamet(c).getString("zprava", "")}"
    }

    /** Řekne Projectivy, že si má seznam vzít znovu hned a nečekat na vypršení. */
    private fun ohlas(c: Context, komu: String) = c.sendBroadcast(
        Intent(WallpaperProviderContract.ACTION_WALLPAPER_PROVIDER_UPDATED).setPackage(komu)
            .putExtra(WallpaperProviderContract.EXTRA_PROVIDER_ID, c.getString(R.string.uuid))
            .putExtra(WallpaperProviderContract.EXTRA_UPDATE_REASON, WallpaperProviderContract.UpdateReason.DATA_CHANGED))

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
}

/** Android ho zavolá po instalaci nové verze. */
class PoInstalaci : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) = Kino.naplanuj(c.applicationContext)
}

class Kontrola : JobService() {
    private val zastavene = java.util.Collections.synchronizedSet(HashSet<Int>())

    override fun onStartJob(p: JobParameters): Boolean {
        zastavene.remove(p.jobId)
        Thread {
            val ok = Kino.zkontroluj(applicationContext, stop = { p.jobId in zastavene })
            if (p.jobId !in zastavene) jobFinished(p, !ok)
        }.start()
        return true
    }

    override fun onStopJob(p: JobParameters): Boolean { zastavene.add(p.jobId); return true }
}
