package cz.fuki.kino

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent

/**
 * Jeden řádek nastavení. Hodnota se mění až po OK, šipka nikdy nic nepřepne.
 *
 * [podpis] = věta dole na obrazovce, když na řádku stojí ovladač. [text] = delší obsah přímo v řádku (hlášení, novinky).
 * [oddil] = mezititulek, pod který řádek patří. [dal] = řádek otevírá další stránku. [odchod] = řádek otevře něco přes celé
 * plátno; boční menu se před ním zeptá, protože by přerušil to, co zrovna běží. [zapnuto] = řádek je vypínač.
 * [video] = snímek tohohle videa se ukáže v náhledu, [podoba] = takhle by v něm vypadala plocha. [dlazdice] = místo řádku
 * dlaždice se snímkem, [znacka] je číslo v jejím rohu. [klic] = podle čeho se řádek najde, když se seznam změnil.
 */
internal class Radek(val popis: String, val hodnota: () -> String = { "" }, val podpis: String = "", val ikona: Int = 0, val oddil: String = "",
    val dal: Boolean = false, val odchod: Boolean = false, val zapnuto: (() -> Boolean)? = null, val text: String = "", val video: Uri? = null,
    val podoba: Podoba? = null, val dlazdice: Boolean = false, val znacka: String = "", val tlumene: Boolean = false, val klic: String = "", val ok: () -> Unit = {}) {
    fun napsano(): String = zapnuto?.let { if (it()) "zapnuto" else "vypnuto" } ?: hodnota()
}

/** Velké číslo pod nadpisem stránky, třeba teplota laseru. */
internal class Cislo(val jmeno: String, val hodnota: String, val barva: Int)

/**
 * Jedna stránka nastavení. [ted] = popis, který se mění (jinak platí [co]). [nahled] = nahoře je zmenšený kus plochy.
 * [teploty] = stránka ukazuje teploty, takže se na ní měří. [stoji] = klíč řádku, na kterém má ovladač začít.
 * [otevreno] se zavolá při každém příchodu na stránku.
 */
internal class Stranka(var nadpis: String, var co: String = "", val klic: String = "", val nahled: Boolean = false, val teploty: Boolean = false,
    val cisla: (() -> List<Cislo>)? = null, val ted: (() -> String)? = null, val stoji: (() -> String?)? = null, val otevreno: () -> Unit = {}, val radky: () -> List<Radek>) {
    var misto = 0
    /** [Radek.klic] řádku, na kterém ovladač stojí. Má přednost před [misto]: to po změně seznamu ukazuje jinam. */
    var vybrane: String? = null
    fun popis() = ted?.invoke() ?: co
}

/** Sekce nastavení. Stejných osm jich má velké nastavení vlevo i boční menu na první stránce. */
internal class Sekce(val klic: String, val skupina: String, val jmeno: String, val ikona: Int, val kresba: Int, val stranka: Stranka)

/** Rozdělaný přesun řádku: šipky hýbou položkou, OK ji položí a Zpět vrátí. */
internal interface Presun {
    fun klavesa(k: Int)
    /** Nastavení se zavírá uprostřed přesunu: zahodit rozdělané, nic neukládat ani nekreslit. */
    fun zrus()
}

/**
 * Společný chod velkého nastavení a bočního menu: která stránka je otevřená, co je pod ní a co se zrovna říká. Co na
 * stránkách je, ví [Obsah], takže obě podoby mají stejné volby. Jak to vypadá, ví ten, kdo to kreslí.
 *
 * [pres] = kreslí se přes běžící obraz.
 */
internal abstract class Prochazeni(val c: Context, val pres: Boolean) {
    val v = Vzhled(c)
    val volby = Volby(c)
    val ui = Handler(Looper.getMainLooper())
    protected abstract val seznam: SeznamRadku
    val cesta = ArrayList<Stranka>()
    val tady get() = cesta.last()
    var presun: Presun? = null
    var zprava = ""
        private set
    val obsah by lazy { Obsah(this) }
    /** Práce na pozadí má ještě kam napsat výsledek. */
    abstract val zije: Boolean
    /** Je to teď vidět? Kdo odešel jinam, tomu se nic samo neotevře. */
    abstract val naPlatne: Boolean

    /**
     * Kolikáté otevření to je. Boční menu je pořád jeden objekt: kdo ho zavřel a otevřel znovu, ten s instalací, kterou
     * potvrdil předtím, už nepočítá, i když je menu zase vidět.
     */
    open val otevreni = 0

    /** Nakreslí všechno kromě řádků: nadpis, popis, čísla, větu dole. */
    protected abstract fun kresliOkolo()
    open fun predRadky() {}
    /** Otevřelo se něco jiného přes celé plátno. */
    open fun odesel() {}
    /** Přibyla nebo zmizela nová verze: tečka u sekce. */
    open fun kresliZnacky() {}

    fun kresli() { if (cesta.isEmpty()) return; predRadky(); seznam.ukaz(tady); kresliOkolo() }
    /** Jen hodnoty v řádcích, výběr ani posun se nehne. */
    fun obnov() { if (cesta.isEmpty()) return; seznam.obnov(); kresliOkolo() }
    fun rekni(t: String) { zprava = t; if (cesta.isNotEmpty()) kresliOkolo() }

    protected fun zrusPresun() { presun?.zrus(); presun = null }

    fun otevri(s: Stranka) { s.misto = 0; s.vybrane = s.stoji?.invoke(); cesta += s; prisel() }
    /** O stránku výš. Vrací false, když už výš není kam. */
    open fun zpet(): Boolean { if (cesta.size < 2) return false; cesta.removeAt(cesta.size - 1); prisel(); return true }
    protected fun prisel() { zprava = ""; kresli(); tady.otevreno(); obsah.merTeploty() }

    /** OK na řádku. Přes obraz se před odchodem napřed zeptá, procházením se nikam odejít nedá. */
    protected fun proved(r: Radek) {
        if (!pres || !r.odchod) { r.ok(); obnov(); return }
        otevri(Stranka("Odejít od obrazu?", "${r.popis} se otevře přes celé plátno a to, co teď běží, se přeruší.") { listOf(
            Radek("Zůstat", ikona = R.drawable.ic_undo_2) { zavriOtazku() },
            Radek("Odejít a otevřít", ikona = r.ikona) { zavriOtazku(); r.ok(); if (zprava.isEmpty()) odesel() }) })
    }

    /**
     * Zpátky na stránku, ze které se otázka otevřela. Není to nový příchod: Telefon a aktualizace by při něm začaly
     * hledat verzi a právě potvrzená instalace by se kvůli tomu nespustila.
     */
    private fun zavriOtazku() { cesta.removeAt(cesta.size - 1); zprava = ""; kresli() }

    /** Otevře obrazovku Kina nebo projektoru. Vrátí null, když se to povedlo, jinak větu pro člověka. */
    fun spust(z: Intent): String? = try { c.startActivity(if (c is Activity) z else z.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); null }
        catch (e: ActivityNotFoundException) { "Nejde otevřít, projektor na to nic nemá" } catch (e: SecurityException) { "Projektor to nedovolil" }

    /** Rozdělaný přesun dostane všechny klávesy. Vrací, jestli nějaký je. */
    protected fun doPresunu(e: KeyEvent): Boolean {
        val p = presun ?: return false
        if (e.action == KeyEvent.ACTION_DOWN && (e.repeatCount == 0 || e.keyCode == KeyEvent.KEYCODE_DPAD_UP || e.keyCode == KeyEvent.KEYCODE_DPAD_DOWN)) p.klavesa(e.keyCode)
        return true
    }

    companion object {
        /** Co na řádku udělá OK, do nápovědy dole. */
        fun ok(r: Radek?) = when { r == null -> ""; r.dal -> "OK otevřít"; r.zapnuto != null -> "OK přepnout"; r.text.isNotEmpty() -> ""; else -> "OK potvrdit" }
        fun jeOk(k: Int) = k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER || k == KeyEvent.KEYCODE_NUMPAD_ENTER
        fun jeSipka(k: Int) = k in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_RIGHT
        fun pocet(n: Int, jeden: String, dva: String, pet: String) = "$n ${if (n == 1) jeden else if (n in 2..4) dva else pet}"
    }
}
