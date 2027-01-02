package cz.fuki.kino

import android.app.Activity
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.URI
import java.net.URISyntaxException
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
        // Mění se jen poslední díl cesty. Jméno serveru ani nic za otazníkem se přepsat nesmí, jinak by klíč odešel jinam.
        val u = uri(kalendar.substringBefore('#')) ?: return null
        val cesta = u.rawPath.orEmpty()
        if (u.rawQuery != null || !cesta.endsWith("/kalendarProjektor")) return null
        return "https://" + u.host + (if (u.port >= 0) ":${u.port}" else "") + cesta.removeSuffix("kalendarProjektor") + "domaProjektor" +
            if ('#' in kalendar) "#" + kalendar.substringAfter('#') else ""
    }

    /** Jen https se jménem serveru a bez přihlašovacích údajů v adrese. */
    private fun uri(a: String): URI? = try { URI(a).takeIf { it.scheme == "https" && !it.host.isNullOrEmpty() && it.rawUserInfo == null } } catch (e: URISyntaxException) { null }

    /** Klíč smí dostat jen server, ke kterému patří: stejné jméno i port. */
    internal fun stejnyServer(a: String, b: String): Boolean {
        val x = uri(a.substringBefore('#')) ?: return false
        val y = uri(b.substringBefore('#')) ?: return false
        fun port(u: URI) = if (u.port < 0) 443 else u.port
        return x.host.equals(y.host, ignoreCase = true) && port(x) == port(y)
    }

    fun pripojeno(c: Context) = zdroj != null || adresa(Volby(c).kalendar) != null

    /** Ptá se po síti, nevolat z hlavního vlákna. */
    fun nacti(c: Context): Stav {
        zdroj?.let { return it(c) }
        val kalendar = Volby(c).kalendar
        val a = adresa(kalendar) ?: throw IOException("Domácí panel není připojený")
        val klic = a.substringAfter('#', "")
        if (!stejnyServer(kalendar, a)) throw IOException("Domácí panel není připojený")
        return try { rozbor(String(Kino.sit(c).data(a.substringBefore('#'), hlavicky = if (klic.isEmpty()) emptyMap() else mapOf("Authorization" to "Bearer $klic"), nejvys = 200_000))) }
        catch (e: JSONException) { throw IOException("Panel odpověděl jinak, než aplikace čeká") }
    }

    /**
     * Panel posílá jen to, co smí na plátno. Tady se hlídá tvar a délka. Odpověď jiného tvaru (třeba hlášení o chybě)
     * je výpadek, ne prázdná nástěnka: vyhodí JSONException.
     */
    fun rozbor(json: String): Stav {
        val o = JSONObject(json)
        if (o.has("chyba")) throw JSONException("panel hlásí chybu")
        val v = o.getJSONArray("vzkazy")
        val n = o.getJSONObject("nakup")
        val p = n.getJSONArray("polozky")
        val zbyva = n.getInt("zbyva")
        if (zbyva < 0) throw JSONException("záporný počet")
        val m = if (o.isNull("mycka")) null else o.getJSONObject("mycka")
        return Stav(
            (0 until v.length()).mapNotNull { i -> v.optJSONObject(i)?.let { Vzkaz(it.optString("kdo").take(24), it.optString("text").take(200), it.optLong("kdy")) }?.takeIf { it.text.isNotBlank() } }.take(5),
            zbyva,
            (0 until p.length()).map { p.optString(it).take(60) }.filter { it.isNotBlank() }.take(12),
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
        // Plná plocha: panelu se zatím neptat, zkusí se to zase za hodinu.
        if (Spousteni.listky(c).let { l -> l.size >= Listek.NEJVYS && l.none { it.druh == "doma" } }) return
        try { nacti(c) } catch (e: IOException) { return }
        // Než panel odpověděl, mohl člověk lístek přidat i odebrat, panel odpojit nebo plochu zaplnit. Proto všechno znovu
        // a pod stejným zámkem, pod kterým lístky ukládá ovladač i telefon.
        synchronized(Volby.LISTKY) {
            if (volby.domaZna || !pripojeno(c)) return
            val ted = Spousteni.listky(c)
            if (ted.none { it.druh == "doma" }) {
                if (ted.size >= Listek.NEJVYS) return
                // Před Aplikace a Nastavení, ty bývají na konci.
                val kam = ted.indexOfFirst { it.druh == "vse" || it.druh == "nastaveni" }.let { if (it < 0) ted.size else it }
                volby.listky = ted.take(kam) + LISTEK + ted.drop(kam)
            }
            volby.domaZna = true
        }
    }

    val LISTEK = Listek("doma", "", "Doma", "doma")
}

/**
 * Obrazovka Doma: tři sloupce, jen ke čtení. Obnovuje se sama, dokud je vidět. Co se do sloupce nevejde, tím se listuje
 * šipkami nahoru a dolů, mezi sloupci doleva a doprava.
 */
class DomaObrazovka : Platno() {
    private val hodiny = Handler(Looper.getMainLooper())
    internal lateinit var sloupce: List<TextView>
        private set
    internal lateinit var stav: TextView
        private set
    internal lateinit var posuvy: List<ScrollView>
        private set
    private lateinit var v: Vzhled
    /** Vzhled společný s plochou Promítání, viz [Styl]. */
    private var styl = false
    private lateinit var veta: TextView
    private lateinit var dodatek: TextView
    private var bezi = false
    private var mam = false
    private val obnova = object : Runnable { override fun run() { nacti(); hodiny.postDelayed(this, 120_000) } }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        v = Vzhled(this)
        styl = Styl.zapnuty(this)
        if (styl) return setContentView(novy())
        stav = v.text(28, Vzhled.TLUMENA)
        sloupce = List(3) { v.text(34, Vzhled.BILA).apply { setLineSpacing(0f, 1.3f) } }
        val nadpisy = listOf("Vzkazy", "Nákup", "Myčka")
        posuvy = sloupce.map { t -> ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            isVerticalFadingEdgeEnabled = true
            setFadingEdgeLength(v.px(70))
            isFocusable = false
            addView(t)
        } }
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
                posuvy.forEachIndexed { i, posuv ->
                    val ramecek = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        background = v.sklo(30)
                        setPadding(v.px(44), v.px(36), v.px(44), v.px(36))
                        addView(v.text(34, Vzhled.JANTAR, true, nadpisy[i]))
                        addView(posuv, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f).apply { topMargin = v.px(24) })
                    }
                    // Sloupec, kterým se právě listuje, má jantarový okraj.
                    posuv.setOnFocusChangeListener { _, ma -> ramecek.background = v.sklo(30).apply { if (ma) setStroke(v.px(3), Vzhled.JANTAR) } }
                    addView(ramecek, LinearLayout.LayoutParams(0, MATCH_PARENT, if (i == 0) 1.5f else 1f).apply { if (i > 0) leftMargin = v.px(36) })
                }
            }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f).apply { topMargin = v.px(50) })
        })
    }

    /** Velké jméno s větou, hodiny a pod nimi tři karty na rozmazaném videu z plochy. Listuje se jimi jako v původní. */
    private fun novy(): View {
        stav = v.text(28, Vzhled.TLUMENA)
        veta = v.text(42, tucne = true).apply { visibility = View.GONE }
        dodatek = v.text(35, Vzhled.TLUMENA).apply { maxLines = 1; visibility = View.GONE }
        sloupce = List(3) { v.text(34).apply { setLineSpacing(0f, 1.12f) } }
        posuvy = sloupce.map { t -> ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            isVerticalFadingEdgeEnabled = true
            setFadingEdgeLength(v.px(70))
            isFocusable = false
            addView(t)
        } }
        val karty = LinearLayout(this).apply {
            clipChildren = false
            posuvy.forEachIndexed { i, posuv ->
                val karta = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    background = v.sklo(34)
                    setPadding(v.px(42), v.px(34), v.px(42), v.px(34))
                    addView(v.text(31, Vzhled.JANTAR, true, listOf("Vzkazy", "Nákup", "Myčka")[i]))
                    addView(posuv, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f).apply { topMargin = v.px(18) })
                }
                // Sloupec, kterým se právě listuje, září jako vybraný lístek.
                posuv.setOnFocusChangeListener { _, ma -> karta.background = if (ma) Zarici(v, 34, 0xE6090C11.toInt()) else v.sklo(34) }
                addView(karta, LinearLayout.LayoutParams(0, MATCH_PARENT, listOf(800f, 460f, 404f)[i]).apply { if (i > 0) leftMargin = v.px(32) })
            }
        }
        return android.widget.FrameLayout(this).apply {
            background = Styl.pozadi(context, svetlejsi = true)
            clipChildren = false
            fun kam(s: Int, d: Int, kde: Int, l: Int = 0, n: Int = 0, p: Int = 0, dole: Int = 0) = android.widget.FrameLayout.LayoutParams(s, d, kde).apply { setMargins(v.px(l), v.px(n), v.px(p), v.px(dole)) }
            addView(v.text(155, tucne = true, co = "Doma"), kam(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.START, l = 92, n = 62))
            addView(LinearLayout(context).apply {
                gravity = Gravity.BOTTOM
                addView(veta, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { rightMargin = v.px(30) })
                addView(dodatek, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { rightMargin = v.px(30); bottomMargin = v.px(1) })
                addView(stav, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { bottomMargin = v.px(2) })
            }, kam(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.START, l = 98, n = 286))
            addView(karty, kam(MATCH_PARENT, MATCH_PARENT, Gravity.TOP, l = 96, n = 396, p = 96, dole = 64))
            addView(HodinyVRohu(context, v), kam(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.END, n = HodinyVRohu.NAHORE, p = HodinyVRohu.VPRAVO))
        }
    }

    /** Totéž co v původním vzhledu, jen nejnovější vzkaz a jméno u myčky jsou velké. */
    private fun napisNove(s: Doma.Stav, ted: Long) {
        veta.text = if (s.zbyva > 0) "V nákupu: ${Prochazeni.pocet(s.zbyva, "věc", "věci", "věcí")}" else "V nákupu nic nechybí"
        dodatek.text = "Myčka: ${s.naRade}"
        veta.visibility = View.VISIBLE
        dodatek.visibility = if (s.naRade.isBlank()) View.GONE else View.VISIBLE
        val vzkazy = Pis(this, v)
        for ((i, z) in s.vzkazy.withIndex()) {
            if (i > 0) { vzkazy.kus("\n", 26); if (i == 1) vzkazy.kus("\n", 46, vic = Cara(v)) else vzkazy.kus("\n", 20) }
            vzkazy.kus(z.text, if (i == 0) 42 else 33, tucne = i == 0)
            val kdo = listOf(z.kdo, Doma.kdy(z.kdy, ted)).filter { it.isNotEmpty() }.joinToString(", ")
            if (kdo.isNotEmpty()) vzkazy.kus("\n$kdo", 26, Vzhled.TLUMENA)
        }
        sloupce[0].text = if (s.vzkazy.isEmpty()) "Žádný vzkaz" else vzkazy.hotovo()
        val nakup = Pis(this, v)
        for ((i, x) in s.nakup.withIndex()) { if (i > 0) nakup.kus("\n", 34); nakup.kus(x, 34, vic = Tecka(v)) }
        if (s.zbyva > s.nakup.size) nakup.kus((if (s.nakup.isEmpty()) "" else "\n") + "a ${Prochazeni.pocet(s.zbyva - s.nakup.size, "další", "další", "dalších")}", 28, Vzhled.TLUMENA)
        sloupce[1].text = if (s.zbyva == 0) "Nic nechybí" else nakup.hotovo()
        sloupce[1].setLineSpacing(0f, 1.3f)
        val mycka = Pis(this, v)
        if (s.naRade.isEmpty()) mycka.kus("Nikdo není na řadě", 34) else {
            // Delší jméno se zmenší, ať zůstane na jednom řádku.
            val sirka = android.text.TextPaint().apply { typeface = Vzhled.pismo(this@DomaObrazovka, true); textSize = v.px(112).toFloat() }.measureText(s.naRade)
            mycka.kus("Na řadě je\n", 30, Vzhled.TLUMENA).kus(s.naRade, (112 * v.px(310) / maxOf(sirka, v.px(310).toFloat())).toInt().coerceAtLeast(40), tucne = true)
        }
        if (s.naposledy.isNotEmpty()) mycka.kus("\n\nNaposledy ${s.naposledy}" + Doma.kdy(s.mylKdy, ted).let { if (it.isEmpty()) "" else ", $it" }, 28, Vzhled.TLUMENA)
        sloupce[2].text = mycka.hotovo()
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
        stav.setTextColor(if (s == null && styl) Vzhled.JANTAR else Vzhled.TLUMENA)
        if (s == null) { stav.text = if (mam) "Panel teď neodpovídá, tohle je starší stav" else "Domácí panel teď neodpovídá. Zkouším to znovu."; return }
        mam = true
        // Člověk to má před očima: značky u hodin na ploše zhasnou.
        Znamky.videl(this, s)
        stav.text = "načteno v " + SimpleDateFormat("H:mm", Locale.ROOT).format(Date(ted))
        if (styl) napisNove(s, ted) else napis(s, ted)
        // Až se text rozloží: listovat jde jen sloupcem, který se nevešel, a první takový dostane výběr.
        posuvy[0].post {
            for (p in posuvy) { val ano = p.getChildAt(0).height > p.height; p.isFocusable = ano; p.isFocusableInTouchMode = ano; if (!ano) p.scrollTo(0, 0) }
            if (posuvy.none { it.isFocused }) posuvy.firstOrNull { it.isFocusable }?.requestFocus()
        }
    }

    private fun napis(s: Doma.Stav, ted: Long) {
        sloupce[0].text = if (s.vzkazy.isEmpty()) "Žádný vzkaz" else s.vzkazy.joinToString("\n\n") { v -> v.text + listOf(v.kdo, Doma.kdy(v.kdy, ted)).filter { it.isNotEmpty() }.joinToString(", ").let { if (it.isEmpty()) "" else "\n$it" } }
        sloupce[1].text = if (s.zbyva == 0) "Nic nechybí" else s.nakup.joinToString("\n") + if (s.zbyva > s.nakup.size) "\na ${Prochazeni.pocet(s.zbyva - s.nakup.size, "další", "další", "dalších")}" else ""
        sloupce[2].text = if (s.naRade.isEmpty()) "Nikdo není na řadě" else "Na řadě je ${s.naRade}" +
            if (s.naposledy.isEmpty()) "" else "\n\nNaposledy ${s.naposledy}" + Doma.kdy(s.mylKdy, ted).let { if (it.isEmpty()) "" else ", $it" }
    }
}
