package cz.fuki.kino

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Teploty projektoru na jedné obrazovce (Fuki 28. 12.: „Ty teploty udělej nějak fajn. Vizuálně… aby se tam krásně
 * projektor zobrazoval a k němu teploty.“). Vlevo projektor shora jako ve Fukiho studii chlazení, vpravo čísla.
 *
 * Čísla schválně nejsou přišpendlená na místa v kresbě: kde uvnitř laser a barevné kolo sedí, nevíme, a Fuki podle té
 * obrazovky upravuje chlazení. Kresba ukazuje jen to, co víme: paprsek k plátnu, vpravo sání, vlevo výdech (podle jeho
 * studie) a jak moc projektor hřeje.
 *
 * Jen ke čtení, nic se tu nevybírá, OK otevře záznam ([GrafObrazovka]). Měří se, dokud je obrazovka vidět. Projektoru se nedovolí usnout nejvýš [bdiMs],
 * ať zapomenutá obrazovka nenechá laser svítit celou noc.
 */
class TeplotyObrazovka : Activity() {
    private val hodiny = Handler(Looper.getMainLooper())
    private lateinit var v: Vzhled
    private lateinit var obraz: ProjektorObraz
    private lateinit var svetlo: LinearLayout
    private lateinit var vzduch: LinearLayout
    private lateinit var prazdno: TextView

    private class Radek(val klic: String, val cislo: TextView, val pruh: Sloupek?)
    private var radky: List<Radek> = emptyList()
    private var teploty: List<Teploty.Udaj> = emptyList()
    /** Všechna čidla, která se tu kdy ozvala, a jejich jména. Čidlo, které zmlkne, tak nepřijde o řádek a obrazovka neposkočí. */
    private val znama = LinkedHashMap<String, String>()
    private var ventilator: Int? = null
    private var jas: Signal.Jas? = null
    private var meri = false
    /** Kdy přišlo poslední měření podle [Teploty.hodiny]. Nula = ještě žádné. */
    private var zmereno = 0L
    private val obnova = object : Runnable { override fun run() { mer(); ukaz(); hodiny.postDelayed(this, 2_000) } }
    private val smiUsnout = Runnable { window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        v = Vzhled(this)
        obraz = ProjektorObraz(this).apply { contentDescription = "Projektor shora: paprsek k plátnu, vpravo sání, vlevo výdech" }
        svetlo = sloupec()
        vzduch = sloupec()
        prazdno = v.text(34, Vzhled.TLUMENA, co = "Měřím…")
        setContentView(LinearLayout(this).apply {
            setBackgroundResource(R.drawable.nahradni)
            setPadding(v.px(110), 0, v.px(110), 0)
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, v.px(70), 0, v.px(40))
                addView(v.text(72, tucne = true, co = "Teploty projektoru"))
                addView(v.text(30, Vzhled.TLUMENA, co = "Laser, kolo a vzduch sedí se servisním menu. Měří se každé dvě vteřiny."), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = v.px(14) })
                addView(obraz, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f).apply { topMargin = v.px(24) })
                addView(v.text(26, Vzhled.DATUM, co = "OK ukáže graf a záznam"), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = v.px(10) })
            }, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
                addView(prazdno)
                addView(svetlo)
                addView(vzduch, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = v.px(36) })
            }, LinearLayout.LayoutParams(v.px(680), MATCH_PARENT).apply { leftMargin = v.px(60) })
        })
    }

    override fun onResume() {
        super.onResume()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hodiny.postDelayed(smiUsnout, bdiMs)
        obnova.run()
    }
    override fun onPause() { hodiny.removeCallbacks(obnova); hodiny.removeCallbacks(smiUsnout); super.onPause() }

    override fun onKeyDown(kod: Int, e: android.view.KeyEvent): Boolean {
        if (kod != android.view.KeyEvent.KEYCODE_DPAD_CENTER && kod != android.view.KeyEvent.KEYCODE_ENTER) return super.onKeyDown(kod, e)
        if (e.repeatCount == 0) GrafObrazovka.otevri(this)
        return true
    }

    private fun sloupec() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }

    /** Čte se mimo hlavní vlákno: pomalý ovladač by jinak zasekl obrazovku. Kdyby přestal odpovídat, čísla zestárnou a zmizí. */
    private fun mer() {
        if (meri) return
        meri = true
        Thread({
            val t = try { Teploty.nacti() } catch (e: Exception) { emptyList() }
            val f = try { Teploty.ventilator() } catch (e: Exception) { null }
            val j = try { Signal.jas() } catch (e: Exception) { null }
            runOnUiThread {
                meri = false
                if (isDestroyed) return@runOnUiThread
                val kolik = znama.size
                for (u in t) if (u.klic !in znama) znama[u.klic] = u.jmeno
                if (f != null && VENTILATOR !in znama) znama[VENTILATOR] = "Ventilátor"
                if (j != null && JAS !in znama) znama[JAS] = "Jas laseru"
                val jine = zmereno == 0L || znama.size != kolik
                teploty = t; ventilator = f; jas = j; zmereno = Teploty.hodiny()
                if (jine) postav()
                ukaz()
            }
        }, "teploty").apply { isDaemon = true }.start()
    }

    /** Řádky podle toho, která čidla projektor má. Staví se znovu, jen když nějaké přibude. */
    private fun postav() {
        val nove = ArrayList<Radek>()
        fun radek(kam: LinearLayout, klic: String, jmeno: String, pruh: Boolean) {
            val cislo = v.text(56, tucne = true)
            val sloupek = if (pruh) Sloupek(this) else null
            kam.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, v.px(10), 0, 0)
                addView(LinearLayout(context).apply {
                    gravity = Gravity.BOTTOM
                    // Řádek s číslem a řádek se slovem („neměří“, tři tečky) jsou stejně vysoké, ať obrazovka neposkakuje.
                    minimumHeight = v.px(76)
                    addView(v.text(36, co = jmeno), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                    addView(cislo)
                })
                if (sloupek != null) addView(sloupek, LinearLayout.LayoutParams(MATCH_PARENT, v.px(8)).apply { topMargin = v.px(10) })
            })
            nove += Radek(klic, cislo, sloupek)
        }
        fun skupina(kam: LinearLayout, nadpis: String, co: () -> Unit) {
            kam.removeAllViews()
            kam.addView(v.text(28, Vzhled.DATUM, co = nadpis))
            co()
            kam.visibility = if (kam.childCount > 1) View.VISIBLE else View.GONE
        }
        val (odSvetla, ostatni) = znama.entries.filter { it.key != VENTILATOR && it.key != JAS }.partition { it.key in SVETLO }
        skupina(svetlo, "Světlo") {
            // Jas první: čím víc laser svítí, tím víc hřeje.
            znama[JAS]?.let { radek(svetlo, JAS, it, true) }
            for ((klic, jmeno) in odSvetla) radek(svetlo, klic, jmeno, true)
            // Čip, u kterého se dělají pruhy, projektor neměří. Ať je vidět, že tu nechybí omylem.
            if (odSvetla.isNotEmpty()) radek(svetlo, CIP, "Obrazový čip", true)
        }
        skupina(vzduch, "Vzduch a elektronika") {
            for ((klic, jmeno) in ostatni) radek(vzduch, klic, jmeno, true)
            znama[VENTILATOR]?.let { radek(vzduch, VENTILATOR, it, false) }
        }
        radky = nove
        prazdno.text = "Žádnou teplotu projektor aplikaci neukázal"
        prazdno.visibility = if (nove.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun ukaz() {
        // Staré číslo se neukazuje, vypadalo by jako dnešní teplota. Tři tečky znamenají „čekám na nové“.
        val cerstve = Teploty.cerstve(Teploty.hodiny(), zmereno)
        for (r in radky) {
            val u = teploty.firstOrNull { it.klic == r.klic }
            val stupne = u?.stupne
            when {
                r.klic == CIP -> { slovo(r.cislo, "projektor neměří"); r.pruh?.nastav(null, Teploty.NEVIM) }
                !cerstve -> { slovo(r.cislo, "…"); r.pruh?.nastav(0f, Teploty.NEVIM) }
                r.klic == VENTILATOR -> ventilator.let { f -> if (f == null) slovo(r.cislo, "neměří") else cislo(r.cislo, "stupeň $f", Vzhled.BILA, 48) }
                r.klic == JAS -> jas.let { j -> if (j == null) { slovo(r.cislo, "neměří"); r.pruh?.nastav(0f, Teploty.NEVIM) } else { cislo(r.cislo, j.slovy, Vzhled.BILA, 48); r.pruh?.nastav(j.podil ?: 0f, Vzhled.DATUM) } }
                stupne == null -> { slovo(r.cislo, "neměří"); r.pruh?.nastav(0f, Teploty.NEVIM) }
                else -> { cislo(r.cislo, u?.hodnota.orEmpty(), Teploty.barva(stupne), 56); r.pruh?.nastav(Teploty.podil(stupne), Teploty.barva(stupne)) }
            }
        }
        obraz.teplo = if (cerstve) teploty.mapNotNull { it.stupne }.maxOrNull() else null
    }

    private fun cislo(t: TextView, co: String, barva: Int, velikost: Int) {
        if (t.text.toString() != co) t.text = co
        t.setTextColor(barva); t.typeface = Vzhled.pismo(this, true); t.setTextSize(TypedValue.COMPLEX_UNIT_PX, v.px(velikost).toFloat())
    }

    private fun slovo(t: TextView, co: String) {
        if (t.text.toString() != co) t.text = co
        t.setTextColor(Teploty.NEVIM); t.typeface = Vzhled.pismo(this, false); t.setTextSize(TypedValue.COMPLEX_UNIT_PX, v.px(34).toFloat())
    }

    internal companion object {
        /** Čidla na cestě světla: laser 1, laser 2, barevné kolo. */
        private val SVETLO = setOf("projektor2", "projektor3", "projektor1")
        private const val CIP = "cip"
        private const val VENTILATOR = "ventilator"
        private const val JAS = "jas"
        /** Jak dlouho obrazovka drží projektor vzhůru. Na zkoušku chlazení to stačí. Zkoušky si čas zkracují. */
        const val BDI_MS = 3 * 60 * 60_000L
        @Volatile var bdiMs = BDI_MS
    }
}

/** Proužek pod číslem: jak daleko je teplota na stupnici [Teploty.podil]. Null = čárkovaně, tady se neměří. */
internal class Sloupek(c: Context) : View(c) {
    private var podil: Float? = 0f
    private var barva = Teploty.NEVIM
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()

    fun nastav(podil: Float?, barva: Int) { if (podil != this.podil || barva != this.barva) { this.podil = podil; this.barva = barva; invalidate() } }

    override fun onDraw(k: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val kolik = podil
        if (kolik == null) {
            p.color = 0x24FFFFFF
            var x = 0f
            while (x < w) { r.set(x, 0f, minOf(x + h * 1.25f, w), h); k.drawRect(r, p); x += h * 2.75f }
            return
        }
        p.color = 0x1CFFFFFF; r.set(0f, 0f, w, h); k.drawRoundRect(r, h / 2, h / 2, p)
        if (kolik > 0f) { p.color = barva; r.set(0f, 0f, maxOf(h, w * kolik), h); k.drawRoundRect(r, h / 2, h / 2, p) }
    }
}

/**
 * Projektor shora, jak stojí pod plátnem: nahoře stěna s plátnem, dole strana ke gauči. Okolo těla svítí barva podle
 * nejteplejšího čidla ([teplo], null = neví se). Míry jsou v bodech návrhu [SIRKA] × [VYSKA], kresba se do plochy vejde celá.
 */
internal class ProjektorObraz(c: Context) : View(c) {
    var teplo: Double? = null
        set(t) { if (field != t) { field = t; invalidate() } }

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pismo = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Vzhled.pismo(c, false); textSize = 26f }
    private val telo = RectF(212f, 342f, 788f, 750f)
    private val lem = RectF(224f, 354f, 776f, 738f)
    private val okno = RectF(282f, 596f, 718f, 700f)
    private val barvaTela = LinearGradient(0f, 342f, 0f, 750f, 0xFF232D3B.toInt(), 0xFF171E29.toInt(), Shader.TileMode.CLAMP)
    private val stin = RadialGradient(500f, 760f, 380f, 0x8C000000.toInt(), 0, Shader.TileMode.CLAMP)
    // Paprsek: u okna nejjasnější, k plátnu slábne.
    private val svetlo = LinearGradient(0f, 640f, 0f, 44f, intArrayOf(0x75FFF3DE, 0x33FFF3DE, 0x1AFFF3DE, 0x0DFFF3DE), floatArrayOf(0f, 0.16f, 0.5f, 1f), Shader.TileMode.CLAMP)
    private val paprsek = Path().apply { moveTo(318f, 640f); lineTo(682f, 640f); lineTo(930f, 44f); lineTo(70f, 44f); close() }
    private val sani = Path().apply { moveTo(882f, 770f); lineTo(882f, 486f); quadTo(882f, 440f, 836f, 440f); lineTo(812f, 440f); moveTo(834f, 418f); lineTo(808f, 440f); lineTo(834f, 462f) }
    private val vydech = Path().apply { moveTo(188f, 440f); lineTo(164f, 440f); quadTo(118f, 440f, 118f, 486f); lineTo(118f, 770f); moveTo(96f, 744f); lineTo(118f, 772f); lineTo(140f, 744f) }

    private fun cara(barva: Int, sirka: Float) { p.shader = null; p.style = Paint.Style.STROKE; p.strokeWidth = sirka; p.strokeCap = Paint.Cap.ROUND; p.strokeJoin = Paint.Join.ROUND; p.color = barva }
    private fun plocha(barva: Int, s: Shader? = null) { p.style = Paint.Style.FILL; p.color = barva; p.shader = s }
    private fun pruhledna(barva: Int, kolik: Int) = (barva and 0x00FFFFFF) or (kolik shl 24)

    override fun onDraw(k: Canvas) {
        val m = minOf(width / SIRKA, height / VYSKA)
        k.save()
        // Vlevo zarovnaná s nadpisem, na výšku uprostřed.
        k.translate(-OKRAJ * m, (height - VYSKA * m) / 2f)
        k.scale(m, m)

        // Plátno na stěně.
        cara(0x38FFF3DE, 18f); k.drawLine(70f, 40f, 930f, 40f, p)
        cara(0xFFFFF7EA.toInt(), 5f); k.drawLine(70f, 40f, 930f, 40f, p)
        pismo.color = Teploty.NEVIM; pismo.textAlign = Paint.Align.RIGHT; k.drawText("plátno", 884f, 92f, pismo)

        // Stín pod projektorem.
        k.save(); k.scale(1f, 46f / 380f, 500f, 760f); plocha(0xFF000000.toInt(), stin); k.drawCircle(500f, 760f, 380f, p); k.restore()

        // Tělo a záře podle tepla.
        val teplota = Teploty.barva(teplo)
        cara(pruhledna(teplota, 0x12), 52f); k.drawRoundRect(telo, 34f, 34f, p)
        cara(pruhledna(teplota, 0x21), 26f); k.drawRoundRect(telo, 34f, 34f, p)
        plocha(0xFF000000.toInt(), barvaTela); k.drawRoundRect(telo, 34f, 34f, p)
        cara(teplota, 3f); k.drawRoundRect(telo, 34f, 34f, p)
        cara(0x0FFFFFFF, 2f); k.drawRoundRect(lem, 24f, 24f, p)

        // Okno optiky a štěrbina, ze které jde světlo.
        plocha(0xFF0A0E14.toInt()); k.drawRoundRect(okno, 18f, 18f, p)
        cara(0xFF34404F.toInt(), 2f); k.drawRoundRect(okno, 18f, 18f, p)
        cara(0x59FFF3DE, 14f); k.drawLine(318f, 640f, 682f, 640f, p)
        cara(0xFFFFFFFF.toInt(), 4f); k.drawLine(318f, 640f, 682f, 640f, p)

        // Paprsek k plátnu.
        plocha(0xFF000000.toInt(), svetlo); k.drawPath(paprsek, p)
        cara(0x38FFF3DE, 2f); k.drawLine(318f, 640f, 70f, 44f, p); k.drawLine(682f, 640f, 930f, 44f, p)

        // Vzduch: vpravo sání, vlevo výdech.
        cara(SANI, 7f); k.drawPath(sani, p)
        cara(VYDECH, 7f); k.drawPath(vydech, p)
        pismo.textAlign = Paint.Align.CENTER
        pismo.color = SANI; k.drawText("sání", 882f, 806f, pismo)
        pismo.color = VYDECH; k.drawText("výdech", 118f, 806f, pismo)
        k.restore()
    }

    private companion object {
        const val SIRKA = 960f
        const val VYSKA = 820f
        /** Kresba začíná až u výdechu, prázdný kraj vlevo se nepočítá. */
        const val OKRAJ = 40f
        const val SANI = 0xFF5AA9FF.toInt()
        const val VYDECH = 0xFFFF7A3D.toInt()
    }
}
