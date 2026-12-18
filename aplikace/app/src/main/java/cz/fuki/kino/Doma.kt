package cz.fuki.kino

import android.app.Activity
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Co je doma nového: vzkazy, nákupní seznam a myčka z domácího panelu (iottuyapp, funkce domaProjektor). Jen čte.
 * Adresa i klíč se berou z adresy kalendáře, je to tentýž panel. Fuki proto nic nového nenastavuje.
 */
object Doma {
    class Vzkaz(val kdo: String, val text: String, val kdy: Long)
    class Stav(val vzkazy: List<Vzkaz>, val zbyva: Int, val nakup: List<String>, val naRade: String, val naposledy: String, val mylKdy: Long)

    /** Zkoušky dosazují vlastní zdroj, na internet nesahají. */
    @Volatile internal var zdroj: ((Context) -> Stav)? = null

    /** Null = kalendář z domácího panelu připojený není, takže ani Doma. Klíč zůstává za #. */
    fun adresa(kalendar: String): String? {
        val bez = kalendar.substringBefore('#')
        if (!bez.startsWith("https://") || !bez.endsWith("/kalendarProjektor")) return null
        return bez.removeSuffix("kalendarProjektor") + "domaProjektor" + if ('#' in kalendar) "#" + kalendar.substringAfter('#') else ""
    }

    fun pripojeno(c: Context) = zdroj != null || adresa(Volby(c).kalendar) != null

    /** Ptá se po síti, nevolat z hlavního vlákna. */
    fun nacti(c: Context): Stav {
        zdroj?.let { return it(c) }
        val a = adresa(Volby(c).kalendar) ?: throw IOException("Domácí panel není připojený")
        val klic = a.substringAfter('#', "")
        return try { rozbor(String(Kino.sit(c).data(a.substringBefore('#'), hlavicky = if (klic.isEmpty()) emptyMap() else mapOf("Authorization" to "Bearer $klic"), nejvys = 200_000))) }
        catch (e: JSONException) { throw IOException("Panel odpověděl jinak, než aplikace čeká") }
    }

    /** Panel posílá jen to, co smí na plátno. Tady se hlídá už jen tvar a délka. */
    fun rozbor(json: String): Stav {
        val o = JSONObject(json)
        val v = o.optJSONArray("vzkazy")
        val n = o.optJSONObject("nakup")
        val p = n?.optJSONArray("polozky")
        val m = o.optJSONObject("mycka")
        return Stav(
            (0 until (v?.length() ?: 0)).mapNotNull { i -> v!!.optJSONObject(i)?.let { Vzkaz(it.optString("kdo").take(24), it.optString("text").take(200), it.optLong("kdy")) }?.takeIf { it.text.isNotBlank() } }.take(5),
            n?.optInt("zbyva") ?: 0,
            (0 until (p?.length() ?: 0)).map { p!!.optString(it).take(60) }.filter { it.isNotBlank() }.take(12),
            m?.optString("naRade").orEmpty().take(24), m?.optString("naposledy").orEmpty().take(24), m?.optLong("kdy") ?: 0)
    }

    /** „před 20 min“, „dnes v 7:40“, „včera“, „v úterý“, „5. 12.“ */
    fun kdy(kdy: Long, ted: Long): String {
        if (kdy <= 0 || kdy > ted + 60_000) return ""
        val minut = (ted - kdy) / 60_000
        // Dny podle hodin projektoru, i přes Nový rok.
        fun den(t: Long) = Math.floorDiv(t + java.util.TimeZone.getDefault().getOffset(t), 86_400_000L)
        val dni = (den(ted) - den(kdy)).toInt()
        return when {
            minut < 1 -> "právě teď"
            minut < 60 -> "před $minut min"
            dni == 0 -> "dnes v " + SimpleDateFormat("H:mm", Locale.ROOT).format(Date(kdy))
            dni == 1 -> "včera"
            dni in 2..6 -> listOf("v neděli", "v pondělí", "v úterý", "ve středu", "ve čtvrtek", "v pátek", "v sobotu")[java.util.Calendar.getInstance().apply { timeInMillis = kdy }.get(java.util.Calendar.DAY_OF_WEEK) - 1]
            else -> SimpleDateFormat("d. M.", Locale.ROOT).format(Date(kdy))
        }
    }

    /**
     * Lístek Doma se na plochu přidá sám, jednou, a až když panel opravdu odpoví. Kdo ho pak odebere, tomu se nevrátí.
     * Volá hodinová kontrola, ne hlavní vlákno.
     */
    fun nabidni(c: Context) {
        val volby = Volby(c)
        if (volby.domaZna || !pripojeno(c)) return
        try { nacti(c) } catch (e: IOException) { return }
        val ted = Spousteni.listky(c)
        if (ted.none { it.druh == "doma" } && ted.size < Listek.NEJVYS) {
            // Před Aplikace a Nastavení, ty bývají na konci.
            val kam = ted.indexOfFirst { it.druh == "vse" || it.druh == "nastaveni" }.let { if (it < 0) ted.size else it }
            volby.listky = ted.take(kam) + LISTEK + ted.drop(kam)
        }
        volby.domaZna = true
    }

    val LISTEK = Listek("doma", "", "Doma")
}

/** Obrazovka Doma: tři sloupce, jen ke čtení. Obnovuje se sama, dokud je vidět. */
class DomaObrazovka : Activity() {
    private val hodiny = Handler(Looper.getMainLooper())
    internal lateinit var sloupce: List<TextView>
        private set
    internal lateinit var stav: TextView
        private set
    private var bezi = false
    private var mam = false
    private val obnova = object : Runnable { override fun run() { nacti(); hodiny.postDelayed(this, 120_000) } }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val v = Vzhled(this)
        stav = v.text(28, Vzhled.TLUMENA)
        sloupce = List(3) { v.text(34, Vzhled.BILA).apply { setLineSpacing(0f, 1.3f) } }
        val nadpisy = listOf("Vzkazy", "Nákup", "Myčka")
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.nahradni)
            setPadding(v.px(110), v.px(80), v.px(110), v.px(60))
            addView(LinearLayout(context).apply {
                gravity = Gravity.BOTTOM
                addView(v.text(72, tucne = true, co = "Doma"))
                addView(stav, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { leftMargin = v.px(40); bottomMargin = v.px(12) })
            })
            addView(LinearLayout(context).apply {
                sloupce.forEachIndexed { i, t ->
                    addView(LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        background = v.sklo(30)
                        setPadding(v.px(44), v.px(36), v.px(44), v.px(36))
                        addView(v.text(34, Vzhled.JANTAR, true, nadpisy[i]))
                        addView(t, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = v.px(24) })
                    }, LinearLayout.LayoutParams(0, MATCH_PARENT, if (i == 0) 1.5f else 1f).apply { if (i > 0) leftMargin = v.px(36) })
                }
            }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f).apply { topMargin = v.px(50) })
        })
    }

    override fun onStart() { super.onStart(); if (!mam) stav.text = "Načítám…"; obnova.run() }
    override fun onStop() { hodiny.removeCallbacksAndMessages(null); super.onStop() }

    internal fun nacti() {
        if (bezi) return
        bezi = true
        val c = applicationContext
        Thread {
            val s: Any = try { Doma.nacti(c) } catch (e: IOException) { e }
            runOnUiThread { bezi = false; if (!isFinishing) ukaz(s as? Doma.Stav) }
        }.start()
    }

    /** Výpadek se nikdy neukáže jako prázdná nástěnka: zůstane to, co bylo, a řekne se to. */
    private fun ukaz(s: Doma.Stav?) {
        val ted = System.currentTimeMillis()
        if (s == null) { stav.text = if (mam) "Panel teď neodpovídá, tohle je starší stav" else "Domácí panel teď neodpovídá. Zkouším to znovu."; return }
        mam = true
        stav.text = "načteno v " + SimpleDateFormat("H:mm", Locale.ROOT).format(Date(ted))
        sloupce[0].text = if (s.vzkazy.isEmpty()) "Žádný vzkaz" else s.vzkazy.joinToString("\n\n") { v -> v.text + listOf(v.kdo, Doma.kdy(v.kdy, ted)).filter { it.isNotEmpty() }.joinToString(", ").let { if (it.isEmpty()) "" else "\n$it" } }
        sloupce[1].text = if (s.zbyva == 0) "Nic nechybí" else s.nakup.joinToString("\n") + if (s.zbyva > s.nakup.size) "\na ${s.zbyva - s.nakup.size} dalších" else ""
        sloupce[2].text = if (s.naRade.isEmpty()) "Nikdo není na řadě" else "Na řadě je ${s.naRade}" +
            if (s.naposledy.isEmpty()) "" else "\n\nNaposledy ${s.naposledy}" + Doma.kdy(s.mylKdy, ted).let { if (it.isEmpty()) "" else ", $it" }
    }
}
