package cz.fuki.kino

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.os.SystemClock
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Krátký deník: co se s Kinem dělo kolem zapnutí projektoru. K projektoru se nedá připojit počítač, tak si to Kino píše
 * samo a ukáže to v Nastavení → Projektor → Hlavní plocha → Co projektor hlásí. Zůstává jen v projektoru.
 *
 * Píšou se jen jména obrazovek, aplikací a druhy chyb. Texty chyb ne, bývají v nich adresy s klíči.
 */
object Zaznam {
    private const val NEJVYS = 60
    private fun soubor(c: Context) = File(c.filesDir, "denik.txt")

    fun pis(c: Context, co: String) = synchronized(this) {
        try {
            val radky = precti(c)
            soubor(c).writeText((radky + radek(System.currentTimeMillis(), SystemClock.elapsedRealtime(), co)).takeLast(NEJVYS).joinToString("\n"))
        } catch (e: java.io.IOException) { android.util.Log.w("FukiKino", "Deník: ${e.javaClass.simpleName}") }
    }

    fun precti(c: Context): List<String> = synchronized(this) { try { soubor(c).readLines().filter { it.isNotBlank() } } catch (e: java.io.IOException) { emptyList() } }

    /** Čas od startu Androidu je důležitější než hodiny: ty se po zapnutí teprve srovnávají podle internetu. */
    internal fun radek(ted: Long, odStartu: Long, co: String) =
        "${SimpleDateFormat("d. M. H:mm:ss", Locale.ROOT).format(Date(ted))}  (${if (odStartu < 10 * 60_000) "${odStartu / 1000} s po startu" else "běží ${odStartu / 60_000} min"})  $co"

    /** Druh chyby a místo v Kinu, kde vznikla. */
    internal fun popis(e: Throwable): String {
        val puvod = generateSequence(e) { it.cause }.take(8).last()
        val misto = generateSequence(e) { it.cause }.take(8).flatMap { it.stackTrace.asSequence() }.firstOrNull { it.className.startsWith("cz.fuki.kino") }
        return puvod.javaClass.simpleName + misto?.let { " v ${it.fileName}:${it.lineNumber}" }.orEmpty()
    }

    /** Kdo obrazovku otevřel: Android sám, Kino, nebo jiná aplikace. */
    internal fun odKoho(a: Activity): String = when (val kdo = a.referrer?.host) { null -> "Android"; a.packageName -> "Kino"; else -> kdo }

    /** Než Kino spadne, zapíše proč. Pád samotný nechá na Androidu. */
    fun hlidejPady(c: Context) {
        val dal = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { vlakno, e ->
            try { pis(c, "PÁD: ${popis(e)}"); Pojistka.pad(c, popis(e)) } catch (x: Throwable) { /* hlavně nezdržet původní pád */ }
            dal?.uncaughtException(vlakno, e)
        }
    }
}

/**
 * Řekne, až projektor dostane internet. Kino jako hlavní plocha naběhne dřív než Wi-Fi, a bez tohohle by počasí, Plex
 * a kalendář čekaly na další pravidelné načtení čtvrt hodiny.
 */
internal class Internet(private val c: Context, private val nabehl: () -> Unit) : BroadcastReceiver() {
    private var byl = true
    private var hlida = false

    fun hlidej() { if (hlida) return; hlida = true; byl = je(c); @Suppress("DEPRECATION") c.registerReceiver(this, IntentFilter(ConnectivityManager.CONNECTIVITY_ACTION)) }
    fun konec() { if (!hlida) return; hlida = false; c.unregisterReceiver(this) }

    override fun onReceive(c: Context, i: Intent) = zmena(je(c))
    internal fun zmena(ted: Boolean) { val novy = ted && !byl; byl = ted; if (novy) nabehl() }

    companion object {
        @Suppress("DEPRECATION")
        fun je(c: Context): Boolean = (c.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).activeNetworkInfo?.isConnected == true
    }
}
