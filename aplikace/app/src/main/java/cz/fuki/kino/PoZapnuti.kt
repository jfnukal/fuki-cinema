package cz.fuki.kino

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import kotlin.math.abs

/**
 * Plocha Kino sama po zapnutí projektoru. Hlavní plochou Androidu zůstává Projectivy: kdyby se Kino nerozběhlo, je kam se vrátit.
 *
 * Cesty jsou tři a každé zapnutí otevře plochu nejvýš jednou:
 * 1. Android po startu rozešle zprávu ([PoStartu]). Nepotřebuje službu usnadnění.
 * 2. Služba [Domu] uvidí, že se krátce po startu ukázala domovská obrazovka Projectivy.
 * 3. Služba [Domu] uvidí, že se plátno po delší pauze zase rozsvítilo (projektor jen spal).
 *
 * Pojistka: když se plocha po samočinném otevření dvakrát za sebou nerozběhne, volba se sama vypne.
 */
object PoZapnuti {
    /** Jak dlouho po startu Androidu se ještě otevírá. Později už si člověk něco pustil sám. */
    private const val PO_STARTU_MS = 5 * 60_000L
    /** Kratší zhasnutí plátna není nové zapnutí. */
    private const val SPANEK_MS = 30_000L

    /** Zkoušky dosazují vlastní čas od startu Androidu. */
    @Volatile internal var odStartu: () -> Long = { SystemClock.elapsedRealtime() }

    private fun p(c: Context) = c.getSharedPreferences("pozapnuti", Context.MODE_PRIVATE)

    /** Je tohle start, na který se ještě nereagovalo? Hodiny se po zapnutí mohou o chvíli srovnat, proto s vůlí. */
    internal fun novyStart(start: Long, vyrizeny: Long, odStartu: Long) = odStartu < PO_STARTU_MS && abs(start - vyrizeny) >= 10 * 60_000

    /** Po kolika nepotvrzených otevřeních za sebou se už neotevírá. Vrací, kolik jich teď je, nebo null = dost. */
    internal fun pokus(cekaNaPotvrzeni: Boolean, nezdaru: Int): Int? = (if (cekaNaPotvrzeni) nezdaru + 1 else 0).takeIf { it < 2 }

    /** Projektor se právě zapnul. Vrací true, když se má otevřít plocha, a start si tím odškrtne. */
    fun poStartu(c: Context): Boolean {
        if (!Volby(c).poZapnuti) return false
        val uplynulo = odStartu()
        val start = System.currentTimeMillis() - uplynulo
        if (!novyStart(start, p(c).getLong("start", 0), uplynulo)) return false
        p(c).edit().putLong("start", start).commit()
        return smi(c)
    }

    /** Plátno se rozsvítilo po [vypnutoMs] tmy. */
    fun poProbuzeni(c: Context, vypnutoMs: Long): Boolean = Volby(c).poZapnuti && vypnutoMs >= SPANEK_MS && smi(c)

    private fun smi(c: Context): Boolean {
        val n = pokus(p(c).getBoolean("ceka", false), p(c).getInt("nezdaru", 0))
        if (n == null) {
            // Dvakrát se plocha nerozběhla. Projektor příště zůstane u Projectivy a nastavení řekne proč.
            Volby(c).poZapnuti = false
            p(c).edit().putBoolean("ceka", false).putInt("nezdaru", 0).putBoolean("vypnulaPojistka", true).commit()
            return false
        }
        p(c).edit().putBoolean("ceka", true).putInt("nezdaru", n).commit()
        return true
    }

    /** Plocha je vidět a drží. Volá ji sama plocha. */
    fun povedloSe(c: Context) { if (p(c).getBoolean("ceka", false)) p(c).edit().putBoolean("ceka", false).putInt("nezdaru", 0).apply() }

    /** Volbu vypnula pojistka, ne člověk. Platí, dokud ji člověk znovu nezapne. */
    fun vypnulaPojistka(c: Context) = p(c).getBoolean("vypnulaPojistka", false)

    fun nastav(c: Context, ano: Boolean) {
        Volby(c).poZapnuti = ano
        p(c).edit().putBoolean("vypnulaPojistka", false).putBoolean("ceka", false).putInt("nezdaru", 0).apply()
    }

    fun otevri(c: Context) = c.startActivity(Intent(c, Plocha::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    /** Hlídá zhasnutí a rozsvícení plátna. Takový příjemce jde přihlásit jen za běhu, proto ho drží služba [Domu]. */
    class Spanek : BroadcastReceiver() {
        private var zhaslo = 0L
        private val hodiny = Handler(Looper.getMainLooper())

        override fun onReceive(c: Context, i: Intent) {
            if (i.action == Intent.ACTION_SCREEN_OFF) { zhaslo = SystemClock.elapsedRealtime(); hodiny.removeCallbacksAndMessages(null); return }
            if (i.action != Intent.ACTION_SCREEN_ON || zhaslo == 0L) return
            val tma = SystemClock.elapsedRealtime() - zhaslo
            zhaslo = 0
            // Chvilku počkat, až se projektor probere. Kdyby mezitím zase zhasl, nic se neotevře.
            val a = c.applicationContext
            hodiny.postDelayed({ if (poProbuzeni(a, tma)) otevri(a) }, 1_500)
        }

        fun prihlas(c: Context) = c.registerReceiver(this, IntentFilter().apply { addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_SCREEN_ON) })
        fun odhlas(c: Context) { hodiny.removeCallbacksAndMessages(null); try { c.unregisterReceiver(this) } catch (e: IllegalArgumentException) { /* nebyl přihlášený */ } }
    }
}

/** Android ho zavolá, když projektor nastartuje. */
class PoStartu : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action != Intent.ACTION_BOOT_COMPLETED && i.action != "android.intent.action.QUICKBOOT_POWERON") return
        if (PoZapnuti.poStartu(c.applicationContext)) PoZapnuti.otevri(c.applicationContext)
    }
}
