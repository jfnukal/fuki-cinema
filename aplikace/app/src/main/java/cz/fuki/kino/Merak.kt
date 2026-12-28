package cz.fuki.kino

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Každou minutu zapíše teploty, viz [Mereni]. Běží, dokud běží Kino: jako hlavní plocha nebo se zapnutou službou [Domu]
 * pořád, i při hraní. Se zhasnutým projektorem se neměří. Jen čte ze stejných souborů jako obrazovka teplot.
 */
internal object Merak {
    fun slozka(c: Context) = File(c.filesDir, "teploty")
    private var hodiny: Handler? = null

    /** Volá [Vpredu], jakmile se Kino spustí. Vlastní vlákno: kdyby ovladač neodpověděl, stojí jen měření. */
    @Synchronized fun spust(c: Context) {
        if (hodiny != null) return
        val h = Handler(HandlerThread("mereni", Process.THREAD_PRIORITY_BACKGROUND).apply { start() }.looper)
        hodiny = h
        val tik = object : Runnable {
            override fun run() {
                try { zmer(c) } catch (e: Exception) { android.util.Log.w("FukiKino", "Měření: ${e.javaClass.simpleName}") }
                h.postDelayed(this, Mereni.PO_MS)
            }
        }
        // Těsně po startu má projektor dost práce sám se sebou.
        h.postDelayed(tik, 10_000)
    }

    /** Jedno měření. Vrací číslo spuštění, ke kterému patří, nebo null = nezapsalo se nic. */
    fun zmer(c: Context, kdy: Long = System.currentTimeMillis(), odStartu: Long = SystemClock.elapsedRealtime()): Int? {
        val v = Volby(c)
        if (!v.mereni || !(c.getSystemService(Context.POWER_SERVICE) as PowerManager).isInteractive) return null
        val h = Teploty.nacti().mapNotNull { u -> u.stupne?.let { Mereni.Hodnota(u.klic, u.jmeno, it) } } + listOfNotNull(
            Teploty.ventilator()?.let { Mereni.Hodnota(Mereni.VENTILATOR, "Ventilátor", it.toDouble()) },
            Signal.jas()?.podil?.let { Mereni.Hodnota(Mereni.JAS, "Jas laseru", Math.round(it * 100).toDouble()) })
        return Mereni.zapis(slozka(c), kdy, odStartu, PoZapnuti.znackaBehu().orEmpty(), v.mereniNazev, h)
    }

    /** Přibývá do tohohle spuštění ještě? */
    fun bezi(b: Mereni.Beh) = Mereni.pokracuje(b, PoZapnuti.znackaBehu().orEmpty(), SystemClock.elapsedRealtime())

    /**
     * Právě běžící spuštění dostane název z nastavení. Bere se až tady: při rychlém listování názvy doběhnou zápisy
     * v jiném pořadí a poslední by jinak nemusel být ten, který je vidět.
     */
    @Synchronized fun prejmenujBezici(c: Context) {
        val s = slozka(c); val n = Volby(c).mereniNazev
        Mereni.seznam(s).firstOrNull()?.let { Mereni.nacti(s, it) }?.takeIf { bezi(it) && it.nazev != n }?.let { Mereni.pojmenuj(s, it.cislo, n) }
    }

    private val CS = Locale("cs", "CZ")
    private fun cas(tvar: String, ms: Long) = SimpleDateFormat(tvar, CS).format(Date(ms))
    fun kdy(b: Mereni.Beh): String = if (b.datumZnam) cas("EEEE d. M. H:mm", b.zacatek) else "datum neznámé"
    fun odDo(b: Mereni.Beh): String = if (b.datumZnam) "${kdy(b)} až ${cas("H:mm", b.konec)}" else "datum neznámé, projektor nebyl na internetu"
    fun csv(behy: List<Mereni.Beh>) = Mereni.csv(behy) { cas("dd.MM.yyyy", it) to cas("HH:mm", it) }

    /** Jeden řádek do seznamu v nastavení a v telefonu. Celá měření by v paměti zabrala desítky megabajtů. */
    class Souhrn(val cislo: Int, val nazev: String, val kdy: String, val provozMs: Long, val laser: String)
    private val pamet = HashMap<Int, Pair<Long, Souhrn>>()

    /** Volat mimo hlavní vlákno. */
    @Synchronized fun prehled(c: Context, nejvys: Int = Int.MAX_VALUE): List<Souhrn> {
        val s = slozka(c); val cisla = Mereni.seznam(s)
        pamet.keys.retainAll(cisla.toSet())
        return cisla.take(nejvys).mapNotNull { n ->
            // Do souboru se jen připisuje, takže stejná velikost znamená stejný obsah.
            val velikost = File(s, "%05d.txt".format(Locale.ROOT, n)).length()
            pamet[n]?.takeIf { it.first == velikost }?.second ?: Mereni.nacti(s, n)?.let { b ->
                Souhrn(n, b.nazev, kdy(b), b.provoz, b.hlavni()?.let { (j, x) -> "$j průměr ${Math.round(x.prumer)} °C, nejvíc ${Math.round(x.nejvic)} °C" }.orEmpty()).also { pamet[n] = velikost to it }
            }
        }
    }
}

/**
 * Graf jednoho spuštění projektoru a tabulka vedle něj. Šipky vlevo a vpravo přejdou na starší a novější, OK změní název.
 * Tabulka je zároveň legenda: barva u jména je barva čáry.
 */
class GrafObrazovka : Activity() {
    private val hodiny = Handler(Looper.getMainLooper())
    private lateinit var v: Vzhled
    private lateinit var nadpis: TextView
    private lateinit var kdy: TextView
    private lateinit var graf: GrafTeplot
    private lateinit var tabulka: LinearLayout
    private lateinit var napoveda: TextView
    private lateinit var telo: View
    private var beh: Mereni.Beh? = null
    private var cisla: List<Int> = emptyList()
    /** Které spuštění se ukazuje. Nula = nejnovější. */
    private var cislo = 0
    private var cte = false
    /** Kam se má přejít, až se dočte to, co se právě čte. */
    private var pak: Int? = null
    /** Měření právě přibývá, graf se proto občas načte znovu. */
    private val obnova = object : Runnable { override fun run() { if (!cte) nacti(cislo); hodiny.postDelayed(this, 10_000) } }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        v = Vzhled(this)
        cislo = b?.getInt(CISLO) ?: intent.getIntExtra(CISLO, 0)
        nadpis = v.text(64, tucne = true, co = "Záznam teplot")
        kdy = v.text(30, Vzhled.TLUMENA, co = "Čtu…")
        graf = GrafTeplot(this)
        tabulka = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        napoveda = v.text(26, Vzhled.DATUM)
        fun karta(uvnitr: View) = LinearLayout(this).apply {
            background = GradientDrawable().apply { cornerRadius = v.px(24).toFloat(); setColor(GrafTeplot.PODKLAD) }
            setPadding(v.px(28), v.px(28), v.px(28), v.px(28))
            addView(uvnitr, LinearLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        }
        telo = LinearLayout(this).apply {
            visibility = View.INVISIBLE
            addView(karta(graf), LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
            addView(karta(tabulka), LinearLayout.LayoutParams(v.px(700), WRAP_CONTENT).apply { leftMargin = v.px(32) })
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.nahradni)
            setPadding(v.px(90), v.px(56), v.px(90), v.px(48))
            addView(nadpis)
            addView(kdy, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = v.px(12) })
            addView(telo, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f).apply { topMargin = v.px(32) })
            addView(napoveda, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = v.px(28) })
        })
    }

    override fun onSaveInstanceState(b: Bundle) { super.onSaveInstanceState(b); b.putInt(CISLO, cislo) }
    override fun onResume() { super.onResume(); obnova.run() }
    override fun onPause() { hodiny.removeCallbacks(obnova); super.onPause() }

    /** Čte se mimo hlavní vlákno. Rychlé mačkání šipky si pamatuje jen poslední cíl. */
    private fun nacti(ktere: Int) {
        if (cte) { pak = ktere; return }
        cte = true
        val s = Merak.slozka(this)
        Thread({
            val vse = Mereni.seznam(s)
            val n = if (ktere in vse) ktere else vse.firstOrNull()
            val b = try { n?.let { Mereni.nacti(s, it) } } catch (e: Exception) { null }
            runOnUiThread {
                cte = false
                if (isDestroyed) return@runOnUiThread
                val dal = pak; pak = null
                if (dal != null && dal != ktere) return@runOnUiThread nacti(dal)
                cisla = vse; beh = b; if (b != null) cislo = b.cislo
                ukaz()
            }
        }, "graf").apply { isDaemon = true }.start()
    }

    override fun onKeyDown(kod: Int, e: KeyEvent): Boolean {
        when (kod) {
            KeyEvent.KEYCODE_DPAD_LEFT -> posun(1)
            KeyEvent.KEYCODE_DPAD_RIGHT -> posun(-1)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (e.repeatCount == 0) dalsiNazev()
            else -> return super.onKeyDown(kod, e)
        }
        return true
    }

    /** Seznam jde od nejnovějšího, vlevo se jde do minulosti. */
    private fun posun(o: Int) { cisla.getOrNull(cisla.indexOf(pak ?: cislo) + o)?.let(::nacti) }

    private fun dalsiNazev() {
        val b = beh ?: return
        val nabidka = Mereni.NAZVY.toList().let { n -> if (b.nazev in n) n else listOf(b.nazev) + n }
        val dalsi = nabidka[(nabidka.indexOf(b.nazev) + 1) % nabidka.size]
        if (Mereni.pojmenuj(Merak.slozka(this), b.cislo, dalsi)) { nadpis.text = Mereni.popis(dalsi).replaceFirstChar { it.uppercase() }; nacti(b.cislo) }
    }

    private fun ukaz() {
        val b = beh
        telo.visibility = if (b == null) View.INVISIBLE else View.VISIBLE
        if (b == null) {
            nadpis.text = "Záznam teplot"
            kdy.text = if (Volby(this).mereni) "Zatím nic. První měření přibude do minuty, když projektor teploty hlásí." else "Zapisování je vypnuté. Zapneš ho v Nastavení → Projektor → Záznam teplot."
            napoveda.text = ""
            return
        }
        nadpis.text = Mereni.popis(b.nazev).replaceFirstChar { it.uppercase() }
        val bezi = Merak.bezi(b)
        kdy.text = "${Merak.odDo(b)}   svítil ${Mereni.doba(b.provoz)}${if (bezi) ", ještě měřím" else ""}"
        val i = cisla.indexOf(b.cislo)
        napoveda.text = listOfNotNull(if (i < cisla.size - 1) "‹ starší" else null, if (i > 0) "novější ›" else null, "OK změní název").joinToString("      ")
        graf.beh = b
        nakresliTabulku(b)
    }

    private fun nakresliTabulku(b: Mereni.Beh) {
        tabulka.removeAllViews()
        fun radek(barva: Int?, jmeno: String, hodnoty: List<String>, hlavicka: Boolean = false) = tabulka.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, v.px(if (hlavicka) 0 else 15), 0, v.px(if (hlavicka) 8 else 15))
            addView(View(context).apply { if (barva != null) background = GradientDrawable().apply { cornerRadius = v.px(5).toFloat(); setColor(barva) } }, LinearLayout.LayoutParams(v.px(26), v.px(10)).apply { rightMargin = v.px(14) })
            addView(v.text(if (hlavicka) 22 else 30, if (hlavicka) Vzhled.DATUM else Vzhled.BILA, co = jmeno).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            for (h in hodnoty) addView(v.text(if (hlavicka) 22 else 32, if (hlavicka) Vzhled.DATUM else Vzhled.BILA, co = h).apply { gravity = Gravity.END; maxLines = 1 }, LinearLayout.LayoutParams(v.px(96), WRAP_CONTENT))
        })
        fun cisla(klic: String) = b.cisla(klic)?.let { x -> listOf(x.nejmin, x.prumer, x.nejvic, x.ustalene).map { it?.let { d -> "${Math.round(d)}" } ?: "–" } }
        radek(null, "°C", listOf("nejmíň", "průměr", "nejvíc", "zahřátý"), hlavicka = true)
        for ((k, j) in b.teploty) cisla(k)?.let { radek(GrafTeplot.barva(b, k), j, it) }
        for ((k, j) in b.cidla) if (k == Mereni.VENTILATOR || k == Mereni.JAS) cisla(k)?.let { radek(null, if (k == Mereni.JAS) "$j v %" else "$j, stupeň", it) }
        tabulka.addView(v.text(22, Vzhled.TLUMENA, co = "Zahřátý = průměr od půlhodiny dál. Podle něj porovnávej, průměr z celku snižuje náběh.").apply { setLineSpacing(0f, 1.3f) }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = v.px(20) })
    }

    companion object {
        /** Číslo spuštění, které se má ukázat. Chybí = nejnovější. */
        const val CISLO = "cislo"
        fun otevri(a: Activity, cislo: Int = 0) = a.startActivity(Intent(a, GrafObrazovka::class.java).putExtra(CISLO, cislo))
    }
}

/** Čáry teplot od zapnutí projektoru. Pauza čáru přeruší, nic se přes ni nedomýšlí. */
internal class GrafTeplot(c: Context) : View(c) {
    var beh: Mereni.Beh? = null
        set(b) { field = b; contentDescription = b?.let { "Graf teplot, ${it.teploty.joinToString { t -> t.second }}, ${Mereni.doba(it.provoz)}" }; invalidate() }

    private val u = resources.displayMetrics.widthPixels / 1920f
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pismo = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Vzhled.pismo(c, false); textSize = 26 * u; color = Vzhled.TLUMENA }
    private val cara = Path()

    override fun onDraw(k: Canvas) {
        val b = beh ?: return
        val teploty = b.teploty
        val rozsah = Mereni.rozsah(b.vzorky.flatMap { s -> teploty.mapNotNull { s.hodnoty[it.first] } })
        val doKdy = maxOf(b.vzorky.last().od, 10 * 60_000L)
        val vlevo = 78 * u; val vpravo = width - 14 * u; val nahore = 16 * u; val dole = height - 52 * u
        fun x(ms: Long) = vlevo + (vpravo - vlevo) * (ms.toFloat() / doKdy)
        fun y(t: Double) = dole - (dole - nahore) * ((t - rozsah.first) / (rozsah.last - rozsah.first)).toFloat()

        p.style = Paint.Style.STROKE; p.strokeWidth = maxOf(1f, 1.5f * u); p.color = 0x24FFFFFF
        pismo.textAlign = Paint.Align.RIGHT
        for (t in rozsah.first..rozsah.last step 10) { k.drawLine(vlevo, y(t.toDouble()), vpravo, y(t.toDouble()), p); k.drawText("$t °", vlevo - 14 * u, y(t.toDouble()) + 9 * u, pismo) }
        val krok = Mereni.krokCasu(doKdy) * 60_000
        for (ms in 0..doKdy step krok) {
            // Poslední popisek by přečníval přes okraj.
            pismo.textAlign = if (ms == 0L) Paint.Align.LEFT else if (x(ms) > vpravo - 60 * u) Paint.Align.RIGHT else Paint.Align.CENTER
            k.drawLine(x(ms), dole, x(ms), dole + 8 * u, p)
            k.drawText(if (ms == 0L) "zapnutí" else Mereni.doba(ms), x(ms), height - 10 * u, pismo)
        }

        p.strokeWidth = 4 * u; p.strokeJoin = Paint.Join.ROUND; p.strokeCap = Paint.Cap.ROUND
        for ((klic, _) in teploty) {
            val barva = barva(b, klic)
            var minule: Mereni.Vzorek? = null
            cara.reset()
            for (s in b.vzorky) {
                val t = s.hodnoty[klic] ?: continue
                val m = minule
                if (m == null || s.od - m.od > Mereni.MEZERA_MS) { cara.moveTo(x(s.od), y(t)); cara.lineTo(x(s.od), y(t)) } else cara.lineTo(x(s.od), y(t))
                minule = s
            }
            p.style = Paint.Style.STROKE; p.color = barva; k.drawPath(cara, p)
            minule?.let { m ->
                val t = m.hodnoty[klic] ?: return@let
                p.style = Paint.Style.FILL
                p.color = PODKLAD; k.drawCircle(x(m.od), y(t), 10 * u, p)
                p.color = barva; k.drawCircle(x(m.od), y(t), 7 * u, p)
            }
        }
    }

    companion object {
        const val PODKLAD = 0xFF141A23.toInt()
        /** Odstíny rozlišitelné i barvoslepým, ověřené na [PODKLAD]. Pořadí je součást ověření, neměnit. */
        private val BARVY = intArrayOf(0xFF338CED.toInt(), 0xFFE76624.toInt(), 0xFF00A888.toInt(), 0xFFD28E05.toInt(), 0xFFE24D8B.toInt(), 0xFF0AAC23.toInt(), 0xFF9887EF.toInt(), 0xFFEB6263.toInt())
        /** Čidla projektoru mají barvu napevno, ať je laser v každém měření stejný, i když jiné čidlo chybí. */
        private val NAPEVNO = mapOf("projektor2" to 0, "projektor3" to 1, "projektor1" to 2, "projektor0" to 3)
        fun barva(b: Mereni.Beh, klic: String): Int =
            BARVY.getOrElse(NAPEVNO[klic] ?: (NAPEVNO.size + b.teploty.map { it.first }.filter { it !in NAPEVNO }.indexOf(klic))) { Teploty.NEVIM }
    }
}
