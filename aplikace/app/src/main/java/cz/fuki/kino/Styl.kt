package cz.fuki.kino

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextPaint
import android.text.style.AbsoluteSizeSpan
import android.text.style.ForegroundColorSpan
import android.text.style.LeadingMarginSpan
import android.text.style.LineBackgroundSpan
import android.text.style.MetricAffectingSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.hypot

/**
 * Co mají ostatní obrazovky Kina společného s plochou [Promitani] (Fuki 2. 1. 2027 podle obrázků: „Udělej update“):
 * rozmazané video z plochy na pozadí, velké jméno, hodiny vpravo nahoře a jantarovou záři kolem vybrané věci.
 * Vypíná se s plochou jedním přepínačem v Nastavení → Vzhled plochy, viz [Volby.promitani].
 */
internal object Styl {
    fun zapnuty(c: Context) = Volby(c).promitani

    /** Jméno videa, které plocha ukázala naposledy. Ostatní obrazovky na něj navazují. */
    @Volatile var video: String? = null

    private var hotove: Pair<String, Bitmap>? = null

    /**
     * Pozadí celé obrazovky: rozmazaný obrázek videa z plochy, vlevo tmavší. [svetlejsi] je pro obrazovku s pár kartami,
     * ostatní mají hodně textu. Bez videa, které obrázek má, a v původním vzhledu je to tmavý přechod jako dřív.
     */
    fun pozadi(c: Context, svetlejsi: Boolean = false): Drawable {
        val puvodni = { c.getDrawable(R.drawable.nahradni)!! }
        if (!zapnuty(c)) return puvodni()
        val klic = "$video $svetlejsi"
        hotove?.let { (k, b) -> if (k == klic) return Roztazeny(b) }
        val zdroj = Promitani.obrazek(c, video) ?: return puvodni()
        val (vlevo, vpravo) = if (svetlejsi) .34f to .66f else .16f to .38f
        return Roztazeny(rozmaz(zdroj, 192, 108, 7) { x, _ -> Bod(vlevo + (vpravo - vlevo) * x) }.also { hotove = klic to it })
    }

    /** Kolik z barvy zůstane ([svetla] 0 až 1) a jak moc bod zakryje, co je pod ním. */
    class Bod(val svetla: Float, val kryti: Float = 1f)

    /** Nejjasnější místo pozadí, ať na něm jde číst i s videem zasněžené krajiny. */
    private const val NEJVIC = 120f

    /**
     * Malý rozmazaný obrázek, který se na plátně jen roztáhne. Rozmazat přímo obraz na plátně Android 6 neumí. Barva
     * se nikde nedostane nad [NEJVIC], světlé video tak text nepřekřičí. [jak] dostane místo 0 až 1.
     */
    fun rozmaz(zdroj: Bitmap, s: Int, v: Int, polomer: Int, jak: (Float, Float) -> Bod): Bitmap {
        // Výřez uprostřed v poměru plátna, ať se plakát na výšku neroztáhne.
        val vyrez = (zdroj.width * v / s).coerceIn(1, zdroj.height)
        val maly = Bitmap.createBitmap(s, v, Bitmap.Config.ARGB_8888)
        Canvas(maly).drawBitmap(zdroj, Rect(0, (zdroj.height - vyrez) / 2, zdroj.width, (zdroj.height + vyrez) / 2), Rect(0, 0, s, v), Paint(Paint.FILTER_BITMAP_FLAG))
        val p = IntArray(s * v).also { maly.getPixels(it, 0, s, 0, 0, s, v) }
        val barvy = Array(3) { k -> FloatArray(p.size) { i -> (p[i] shr (16 - 8 * k) and 0xFF).toFloat() } }
        // Průměr okolí třikrát po sobě vypadá jako opravdové rozostření. Zvlášť po řádcích a po sloupcích.
        for (b in barvy) repeat(3) { prumer(b, s, v, polomer, 1, s); prumer(b, v, s, polomer, s, 1) }
        var jas = 1f
        for (i in p.indices) jas = maxOf(jas, barvy[0][i] * .299f + barvy[1][i] * .587f + barvy[2][i] * .114f)
        val zeslabit = minOf(1f, NEJVIC / jas)
        for (i in p.indices) {
            val bod = jak((i % s) / (s - 1f), (i / s) / (v - 1f))
            fun slozka(k: Int, tma: Int) = (tma + barvy[k][i] * zeslabit * bod.svetla).toInt().coerceIn(0, 255)
            p[i] = ((bod.kryti * 255).toInt().coerceIn(0, 255) shl 24) or (slozka(0, 4) shl 16) or (slozka(1, 5) shl 8) or slozka(2, 8)
        }
        maly.setPixels(p, 0, s, 0, 0, s, v)
        return maly
    }

    /** Klouzavý průměr podél řádku ([krok] 1) nebo sloupce ([krok] = šířka). Za krajem platí krajní hodnota. */
    private fun prumer(b: FloatArray, delka: Int, kolik: Int, polomer: Int, krok: Int, dalsi: Int) {
        val rada = FloatArray(delka)
        for (r in 0 until kolik) {
            val od = r * dalsi
            for (i in 0 until delka) rada[i] = b[od + i * krok]
            fun x(i: Int) = rada[i.coerceIn(0, delka - 1)]
            var soucet = 0f
            for (i in -polomer..polomer) soucet += x(i)
            for (i in 0 until delka) { b[od + i * krok] = soucet / (2 * polomer + 1); soucet += x(i + polomer + 1) - x(i - polomer) }
        }
    }

    /**
     * Napíše [co] co největším písmem od [nejvic] po [nejmin], aby se vešlo na [sirka] bodů plátna. Stejný text se znovu
     * nenastavuje: obrazovky se obnovují po vteřinách a rozložení by se počítalo zbytečně.
     */
    fun vejdi(t: TextView, v: Vzhled, co: CharSequence, nejvic: Int, nejmin: Int, sirka: Int) {
        val klic = "$co|$nejvic|$sirka"
        if (t.tag == klic) return
        t.tag = klic
        val sila = TextPaint(t.paint).apply { textSize = v.px(nejvic).toFloat() }.measureText(co.toString())
        val velikost = if (sila <= v.px(sirka)) v.px(nejvic).toFloat() else maxOf(v.px(nejmin).toFloat(), v.px(nejvic) * v.px(sirka) / sila)
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, Math.floor(velikost.toDouble()).toFloat())
        t.text = co
    }

    /** „Lyžování  ·  do 20:10“: pořad velký a tučný, zbytek za tečkou menší a tlumený. Znění se nemění. */
    fun hlavniAVedle(c: Context, v: Vzhled, co: String, hlavni: Int, vedle: Int): CharSequence {
        val kde = co.indexOf("  ·  ").let { if (it < 0) co.length else it }
        return Pis(c, v).kus(co.take(kde), hlavni, Vzhled.BILA, true).kus(co.drop(kde), vedle, Vzhled.TLUMENA).hotovo()
    }
}

/** Text poskládaný z kusů různě velkých a barevných. */
internal class Pis(private val c: Context, private val v: Vzhled) {
    private val t = SpannableStringBuilder()
    fun kus(co: String, velikost: Int, barva: Int = Vzhled.BILA, tucne: Boolean = false, vic: Any? = null) = apply {
        if (co.isEmpty()) return@apply
        val od = t.length
        t.append(co)
        for (s in listOfNotNull(AbsoluteSizeSpan(v.px(velikost)), ForegroundColorSpan(barva), Rez(Vzhled.pismo(c, tucne)), vic)) t.setSpan(s, od, t.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
    fun hotovo(): CharSequence = t
}

/** Jiný řez písma uprostřed textu. */
internal class Rez(private val rez: Typeface) : MetricAffectingSpan() {
    override fun updateDrawState(p: TextPaint) { p.typeface = rez }
    override fun updateMeasureState(p: TextPaint) { p.typeface = rez }
}

/** Jantarová tečka před položkou seznamu. */
internal class Tecka(private val v: Vzhled) : LeadingMarginSpan {
    override fun getLeadingMargin(prvni: Boolean) = v.px(32)
    override fun drawLeadingMargin(k: Canvas, p: Paint, x: Int, dir: Int, top: Int, zaklad: Int, bottom: Int, t: CharSequence, od: Int, po: Int, prvni: Boolean, l: android.text.Layout?) {
        // U položky na dva řádky jen před prvním.
        if (!prvni) return
        val barva = p.color
        p.color = Vzhled.JANTAR
        k.drawCircle(x + v.px(7).toFloat(), zaklad - p.textSize * .36f, v.px(6).toFloat(), p)
        p.color = barva
    }
}

/** Slabá čára přes prázdný řádek. */
internal class Cara(private val v: Vzhled) : LineBackgroundSpan {
    override fun drawBackground(k: Canvas, p: Paint, l: Int, r: Int, top: Int, zaklad: Int, bottom: Int, t: CharSequence, od: Int, po: Int, radek: Int) {
        val barva = p.color
        p.color = 0x26FFFFFF
        val y = (top + bottom) / 2f
        k.drawRect(l.toFloat(), y, r.toFloat(), y + v.px(2).coerceAtLeast(1), p)
        p.color = barva
    }
}

/** Malý obrázek roztažený přes celou obrazovku. */
internal class Roztazeny(private val b: Bitmap) : Drawable() {
    private val p = Paint(Paint.FILTER_BITMAP_FLAG)
    override fun draw(k: Canvas) { k.drawBitmap(b, null, bounds, p) }
    override fun setAlpha(a: Int) { p.alpha = a }
    override fun setColorFilter(f: ColorFilter?) { p.colorFilter = f }
    @Deprecated("Android 6 to chce") override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/**
 * Jantarový rámeček se září, jakou má vybraný lístek. Záře se kreslí jen ven za okraj, rodiče proto nesmějí ořezávat.
 * Rozostření se počítá jednou pro malý čtverec a na velikost rámečku se pak jen roztáhnou jeho strany. [vypln] 0 = jen rámeček.
 */
internal class Zarici(private val v: Vzhled, private val polomer: Number, private val vypln: Int = 0) : Drawable() {
    private val r = v.px(polomer).toFloat()
    private val kam = RectF()
    private val tah = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Vzhled.JANTAR; strokeWidth = v.px(4).toFloat() }
    private val plocha = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = vypln }
    private val obraz = Paint(Paint.FILTER_BITMAP_FLAG)
    /** Záře přesahuje ven o [ven], roh sahá dovnitř rámečku o [roh]. */
    private val ven = v.px(VEN)
    private val roh = maxOf(v.px(polomer), v.px(ROH))
    private val zare = HOTOVE.getOrPut("$ven $roh $r") {
        val cely = 2 * (ven + roh) + 2
        // Poloviční stačí, rozmazaný okraj jemnost nepotřebuje. Hardwarové plátno rozostřit neumí, obrázek ano.
        Bitmap.createBitmap(cely / 2, cely / 2, Bitmap.Config.ARGB_8888).also { b -> Canvas(b).apply {
            scale(b.width / cely.toFloat(), b.height / cely.toFloat())
            drawRoundRect(RectF(ven.toFloat(), ven.toFloat(), (cely - ven).toFloat(), (cely - ven).toFloat()), r, r, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xD0FFA646.toInt(); maskFilter = android.graphics.BlurMaskFilter(ven * .62f, android.graphics.BlurMaskFilter.Blur.OUTER) })
        } }
    }
    private val odkud = Rect(); private val sem = Rect()

    override fun draw(k: Canvas) {
        val b = bounds
        // Roh, strana, roh: z obrázku se na délku roztáhne jen jeho prostředek.
        val rohX = minOf(roh, b.width() / 2); val rohY = minOf(roh, b.height() / 2)
        val x = intArrayOf(b.left - ven, b.left + rohX, b.right - rohX, b.right + ven)
        val y = intArrayOf(b.top - ven, b.top + rohY, b.bottom - rohY, b.bottom + ven)
        val n = zare.width; val kraj = (ven + roh) / 2
        val z = intArrayOf(0, kraj, n - kraj, n)
        for (i in 0..2) for (j in 0..2) if (i != 1 || j != 1) {
            odkud.set(z[i], z[j], maxOf(z[i] + 1, z[i + 1]), maxOf(z[j] + 1, z[j + 1])); sem.set(x[i], y[j], x[i + 1], y[j + 1])
            if (!sem.isEmpty) k.drawBitmap(zare, odkud, sem, obraz)
        }
        kam.set(b)
        if (vypln != 0) k.drawRoundRect(kam, r, r, plocha)
        val o = tah.strokeWidth / 2
        kam.inset(o, o)
        k.drawRoundRect(kam, r - o, r - o, tah)
    }
    override fun setAlpha(a: Int) = Unit
    override fun setColorFilter(f: ColorFilter?) = Unit
    @Deprecated("Android 6 to chce") override fun getOpacity() = PixelFormat.TRANSLUCENT
    private companion object {
        const val VEN = 26
        const val ROH = 30
        /** Hotové záře, jsou jen tři nebo čtyři různé. Používá se z hlavního vlákna. */
        val HOTOVE = HashMap<String, Bitmap>()
    }
}

/** Hodiny a datum vpravo nahoře, jako je má plocha, jen menší. Běží, dokud jsou na obrazovce. */
internal class HodinyVRohu(c: Context, v: Vzhled) : LinearLayout(c) {
    val cas = v.text(112, Vzhled.BILA, true)
    private val datum = v.text(34)
    private val ui = Handler(Looper.getMainLooper())
    private val tik = object : Runnable { override fun run() {
        val ted = Date()
        cas.text = SimpleDateFormat("H:mm", Locale.ROOT).format(ted)
        datum.text = SimpleDateFormat("EEEE d. MMMM", Locale.forLanguageTag("cs-CZ")).format(ted)
        ui.postDelayed(this, 60_000 - System.currentTimeMillis() % 60_000)
    } }
    init {
        orientation = VERTICAL
        gravity = Gravity.END
        // Šířku má každý svou: výchozí je šířka rodiče a delší čas by se podle kratšího data zalomil.
        addView(cas, LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        addView(datum, LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = v.px(2) })
    }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); tik.run() }
    override fun onDetachedFromWindow() { ui.removeCallbacksAndMessages(null); super.onDetachedFromWindow() }

    companion object {
        /** Kde hodiny stojí od horního a pravého okraje. */
        const val NAHORE = 48
        const val VPRAVO = 96
        /** Ztmavení rohu přes živý obraz. Do nuly doběhne dřív, než prvek končí: uříznuté by na světlém obrazu udělalo čáru. */
        fun stin(c: Context, v: Vzhled) = View(c).apply {
            background = GradientDrawable().apply { gradientType = GradientDrawable.RADIAL_GRADIENT; gradientRadius = v.px(STIN).toFloat(); setGradientCenter(1f, 0f); colors = intArrayOf(0xB8000000.toInt(), 0x70000000, 0) }
        }
        const val STIN = 880
    }
}

/**
 * Ztmavení živého obrazu pod texty vlevo dole, u seznamu stanic ([seznam]) i celé levé strany. Nahoře a vpravo končí
 * v nule, ať na obrazu není vidět hrana.
 */
internal class StinObrazu(private val seznam: Boolean) : Drawable() {
    private val oval = Paint()
    private val dole = Paint()
    private val vlevo = Paint()
    override fun onBoundsChange(b: Rect) {
        val s = b.width().toFloat(); val v = b.height().toFloat()
        if (s <= 0 || v <= 0) return
        fun ovalny(x: Float, sire: Float, sila: Int) = RadialGradient(0f, 0f, 1f, intArrayOf(sila shl 24, (sila * .74f).toInt() shl 24, 0), floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP).apply {
            setLocalMatrix(Matrix().apply { setScale(sire, v); postTranslate(x, v) }) }
        oval.shader = if (seznam) ovalny(s * .5f, s * .75f, 0xD8) else ovalny(0f, s * .8f, 0xF0)
        dole.shader = LinearGradient(0f, v, 0f, v * .35f, intArrayOf(0x99000000.toInt(), 0), null, Shader.TileMode.CLAMP)
        vlevo.shader = LinearGradient(0f, 0f, s * .8f, 0f, intArrayOf(0xE6000000.toInt(), 0x8C000000.toInt(), 0), floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP)
    }
    override fun draw(k: Canvas) { if (seznam) k.drawRect(bounds, vlevo); k.drawRect(bounds, oval); k.drawRect(bounds, dole) }
    override fun setAlpha(a: Int) = Unit
    override fun setColorFilter(f: ColorFilter?) = Unit
    @Deprecated("Android 6 to chce") override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/**
 * Pozadí nad řadami filmů v barvách plakátu, na kterém ovladač stojí. Když má film v Plexu vlastní obrázek, leží pod
 * tímhle a vpravo nahoře je vidět, vlevo pod textem je tma. Nová barva přes starou jen prolne.
 */
internal class BarvaFilmu(c: Context) : View(c) {
    private var stara: Bitmap? = null
    private var nova: Bitmap? = null
    private var k = 1f
    private var beh: ValueAnimator? = null
    private val p = Paint(Paint.FILTER_BITMAP_FLAG)
    private val kam = Rect()
    private var ukazane: Any? = null
    /** Pod barvou je vidět obrázek z Plexu. */
    var sObrazkem = false
        private set

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    /** Bez plakátu ([plakat] null) zůstane jen tma, na které jde číst. */
    fun ukaz(plakat: Bitmap?, obrazek: Boolean) {
        val klic = plakat to obrazek
        if (klic == ukazane) return
        ukazane = klic
        sObrazkem = obrazek
        beh?.let { beh = null; it.cancel() }
        stara = nova
        nova = Styl.rozmaz(plakat ?: Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888), 96, 54, 5) { x, y ->
            // Světlo vpravo nahoře, kde nejsou texty ani plakáty.
            val blizko = (1f - hypot((x - .74f) / .62f, (y - .2f) / .8f)).coerceIn(0f, 1f)
            if (obrazek) Styl.Bod(.3f, .93f - .62f * minOf(1f, blizko * 1.5f)) else Styl.Bod(.12f + .95f * blizko, .97f)
        }
        k = 0f
        beh = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 320
            addUpdateListener { k = it.animatedValue as Float; postInvalidateOnAnimation() }
            addListener(object : AnimatorListenerAdapter() { override fun onAnimationEnd(a: Animator) { if (beh === a) { beh = null; k = 1f; stara = null; invalidate() } } })
            start()
        }
    }

    override fun hasOverlappingRendering() = false
    override fun onDraw(c: Canvas) {
        kam.set(0, 0, width, height)
        stara?.let { p.alpha = ((1f - k) * 255).toInt(); c.drawBitmap(it, null, kam, p) }
        nova?.let { p.alpha = (k * 255).toInt(); c.drawBitmap(it, null, kam, p) }
    }
}
