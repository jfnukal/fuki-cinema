package cz.fuki.kino

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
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

    /** Sdílené úložiště, protože videa otevírá Projectivy, ne tahle aplikace. */
    fun slozka(c: Context): File? =
        c.getExternalFilesDir("videa")?.takeIf { Environment.getExternalStorageState(it) == Environment.MEDIA_MOUNTED }

    /** Videa pro Projectivy. Zapíše si, co předalo, aby se to nesmazalo pod rukama. */
    fun predej(c: Context): List<Uri> = slozka(c)?.let { Seznam(it).predej().map(Uri::fromFile) } ?: emptyList()

    /** Jen k zobrazení. */
    fun videa(c: Context): List<Uri> = try {
        slozka(c)?.let { Seznam(it).hraje().map(Uri::fromFile) } ?: emptyList()
    } catch (e: IOException) { emptyList() }

    /** Jedna kontrola GitHubu. Nikdy nevyhodí chybu, jen ji zapíše pro obrazovku aplikace. */
    fun zkontroluj(c: Context, zdroj: Zdroj = Zdroj(), komu: String = PROJECTIVY, stop: () -> Boolean = { false }): Boolean {
        var vporadku = false
        val zprava = try {
            val s = slozka(c) ?: throw IllegalStateException("Úložiště projektoru není dostupné")
            val v = Synchronizace(s, sit(c), zdroj).spust(stop)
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
        if (p.allPendingJobs.none { it.id == PRAVIDELNE }) {
            p.schedule(JobInfo.Builder(PRAVIDELNE, sluzba).setPeriodic(TimeUnit.HOURS.toMillis(1))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true).build())
        }
        val stari = System.currentTimeMillis() - pamet(c).getLong("kdy", 0)
        // Záporné stáří: projektor měl po zapnutí špatné hodiny.
        if ((stari < 0 || stari > TimeUnit.MINUTES.toMillis(50)) && p.allPendingJobs.none { it.id == HNED }) {
            p.schedule(JobInfo.Builder(HNED, sluzba).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).build())
        }
    }

    private fun pamet(c: Context) = c.getSharedPreferences("kino", Context.MODE_PRIVATE)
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
