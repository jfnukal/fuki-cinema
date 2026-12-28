package cz.fuki.kino

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.io.File
import java.io.IOException
import kotlin.math.abs

/**
 * Plocha Kino sama po zapnutí projektoru, když hlavní plochou Androidu je jiná (Projectivy, Xiaomi). Když je jí Kino
 * ([HlavniPlocha]), otevírá ho Android a tohle je jen záloha.
 *
 * Cesty jsou tři, každé zapnutí otevře plochu nejvýš jednou a plocha potvrzuje právě ten pokus, kterým byla otevřena:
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
    /** Signály, které přijdou takhle brzy po sobě, patří k jednomu zapnutí a sdílejí jeden pokus. */
    private const val SPOLECNY_MS = 20_000L
    /** Pod tímhle jménem dostane plocha číslo pokusu, který má potvrdit. */
    const val POKUS = "cz.fuki.kino.POKUS"

    /** Zkoušky dosazují vlastní čas od startu Androidu. */
    @Volatile internal var odStartu: () -> Long = { SystemClock.elapsedRealtime() }
    /** Značka tohohle běhu Androidu, po každém restartu jiná. Null = projektor ji nevydal. Zkoušky dosazují vlastní. */
    @Volatile internal var beh: () -> String? = ::znackaBehu

    /** Linux ji při každém startu vylosuje znovu. Na hodinách nezávisí. */
    internal fun znackaBehu(): String? = try { File("/proc/sys/kernel/random/boot_id").readText().trim().takeIf { it.length >= 8 } }
        catch (e: IOException) { null } catch (e: SecurityException) { null }

    private fun p(c: Context) = c.getSharedPreferences("pozapnuti", Context.MODE_PRIVATE)

    /**
     * Je tohle start, na který se ještě nereagovalo? Rozhoduje značka běhu: dva restarty krátce po sobě jsou dva starty
     * a srovnání hodin žádný nový start nevyrobí. Bez značky zbývá odhad: čas od startu se vrátil zpátky (jistý restart),
     * nebo se vypočtený okamžik startu liší aspoň o 10 minut.
     */
    internal fun novyStart(beh: String?, vyrizenyBeh: String?, start: Long, vyrizeny: Long, odStartu: Long, vyrizenoPo: Long): Boolean =
        odStartu < PO_STARTU_MS && jinyBeh(beh, vyrizenyBeh, start, vyrizeny, odStartu, vyrizenoPo)

    /** Běží Android od té doby znovu? Dvě chybějící značky nejsou „tentýž běh“, rozhodne odhad z hodin. */
    internal fun jinyBeh(beh: String?, minulyBeh: String?, start: Long, minulyStart: Long, odStartu: Long, minuleOdStartu: Long): Boolean =
        if (beh != null && minulyBeh != null) beh != minulyBeh else odStartu < minuleOdStartu || abs(start - minulyStart) >= 10 * 60_000

    /** Po kolika nepotvrzených otevřeních za sebou se už neotevírá. Vrací, kolik jich teď je, nebo null = dost. */
    internal fun pokus(cekaNaPotvrzeni: Boolean, nezdaru: Int): Int? = (if (cekaNaPotvrzeni) nezdaru + 1 else 0).takeIf { it < 2 }

    /** Projektor se právě zapnul. Start si odškrtne a plochu otevře. Vrací true, když ji otevřela. */
    fun poStartu(c: Context): Boolean {
        if (!Volby(c).poZapnuti) return false
        synchronized(this) {
            val uplynulo = odStartu()
            val start = System.currentTimeMillis() - uplynulo
            val b = beh()
            val p = p(c)
            if (!novyStart(b, p.getString("beh", null), start, p.getLong("start", 0), uplynulo, p.getLong("po", 0))) return false
            // Nový start: minulý pokus k němu nepatří, takže ho nesmí potlačit jako „už se otevírá“. Nezdary se počítají dál.
            p.edit().putString("beh", b).putLong("start", start).putLong("po", uplynulo).remove("pokusKdy").commit()
        }
        // Zpráva o startu umí přijít pozdě. Kdo si mezitím z plochy něco pustil, tomu se plocha přes to nevrátí.
        if (Domu.spusteno != 0L) return false
        // Kino jako hlavní plocha naběhlo dřív, než zpráva o startu dorazila.
        if (HlavniPlocha.zapnuta(c) && Vpredu.obrazovka != null) return false
        return otevri(c)
    }

    /**
     * Plátno se rozsvítilo po [vypnutoMs] tmy. Kdo si z plochy něco pustil a ještě se nevrátil (film, Xbox na HDMI),
     * tomu se plocha přes to neotevře. Vrací true, když ji otevřela.
     */
    fun poProbuzeni(c: Context, vypnutoMs: Long): Boolean = Volby(c).poZapnuti && vypnutoMs >= SPANEK_MS && Domu.spusteno == 0L && otevri(c)

    /**
     * Jediné místo, které plochu samo otevírá. Zpráva o startu, Projectivy i probuzení se mohou sejít během pár vteřin:
     * otevře se jednou a případný nezdar se počítá jednou. Na tom, jestli plocha první pokus mezitím potvrdila, to nezávisí.
     * Každé otevření zároveň odškrtne start tohohle běhu, takže opožděná zpráva o startu už nic neotevře.
     */
    private fun otevri(c: Context): Boolean {
        val cislo = synchronized(this) {
            val p = p(c)
            val ted = odStartu()
            val b = beh()
            val ceka = p.getBoolean("ceka", false)
            val start = System.currentTimeMillis() - ted
            if (p.contains("pokusKdy") && ted - p.getLong("pokusKdy", 0) in 0 until SPOLECNY_MS &&
                !jinyBeh(b, p.getString("pokusBeh", null), start, p.getLong("pokusStart", 0), ted, p.getLong("pokusKdy", 0))) return false
            val n = pokus(ceka, p.getInt("nezdaru", 0))
            if (n == null) {
                // Dvakrát se plocha nerozběhla. Projektor příště zůstane u Projectivy a nastavení řekne proč.
                Volby(c).poZapnuti = false
                p.edit().putBoolean("ceka", false).putInt("nezdaru", 0).putBoolean("vypnulaPojistka", true).commit()
                return false
            }
            (p.getLong("cislo", 0) + 1).also { p.edit().putBoolean("ceka", true).putInt("nezdaru", n).putLong("cislo", it).putString("pokusBeh", b).putLong("pokusKdy", ted).putLong("pokusStart", start)
                .putString("beh", b).putLong("start", start).putLong("po", ted).commit() }
        }
        c.startActivity(HlavniPlocha.otevrit(c).putExtra(POKUS, cislo))
        return true
    }

    /**
     * Plocha je vidět a drží. Volá ji sama plocha s číslem pokusu, kterým byla otevřena. Ruční otevření číslo nemá (0)
     * a nezdar samočinného otevření nesmaže.
     */
    fun povedloSe(c: Context, cislo: Long) = synchronized(this) {
        val p = p(c)
        if (cislo != 0L && p.getBoolean("ceka", false) && p.getLong("cislo", 0) == cislo) p.edit().putBoolean("ceka", false).putInt("nezdaru", 0).apply()
    }

    /** Volbu vypnula pojistka, ne člověk. Platí, dokud ji člověk znovu nezapne. */
    fun vypnulaPojistka(c: Context) = p(c).getBoolean("vypnulaPojistka", false)

    fun nastav(c: Context, ano: Boolean) {
        Volby(c).poZapnuti = ano
        p(c).edit().putBoolean("vypnulaPojistka", false).putBoolean("ceka", false).putInt("nezdaru", 0).apply()
    }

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
            hodiny.postDelayed({ poProbuzeni(a, tma) }, 1_500)
        }

        fun prihlas(c: Context) = c.registerReceiver(this, IntentFilter().apply { addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_SCREEN_ON) })
        fun odhlas(c: Context) { hodiny.removeCallbacksAndMessages(null); try { c.unregisterReceiver(this) } catch (e: IllegalArgumentException) { /* nebyl přihlášený */ } }
    }
}

/** Android ho zavolá, když projektor nastartuje. */
class PoStartu : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action != Intent.ACTION_BOOT_COMPLETED && i.action != "android.intent.action.QUICKBOOT_POWERON") return
        val otevrelo = PoZapnuti.poStartu(c.applicationContext)
        Zaznam.pis(c, "Android hlásí konec startu, " + if (otevrelo) "otevírám plochu" else "plocha se neotevírá")
    }
}
