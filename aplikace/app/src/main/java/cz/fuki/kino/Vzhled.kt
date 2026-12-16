package cz.fuki.kino

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.util.TypedValue
import android.view.View
import android.widget.Button
import android.widget.TextView
import kotlin.math.roundToInt

/** Barvy, písmo a rozměry podle návrhu 4b. Všechny míry jsou v bodech plátna 1920 × 1080. */
class Vzhled(private val c: Context) {
    private val u = c.resources.displayMetrics.widthPixels / 1920f
    fun px(v: Number) = (v.toFloat() * u).roundToInt()

    fun text(velikost: Int, barva: Int = BILA, tucne: Boolean = false, co: String = "") = TextView(c).apply {
        text = co
        typeface = pismo(c, tucne)
        setTextColor(barva)
        setTextSize(TypedValue.COMPLEX_UNIT_PX, velikost * u)
        includeFontPadding = false
        setShadowLayer(8 * u, 0f, 2 * u, 0xB0000000.toInt())
    }

    /** Tmavé sklo panelu. */
    fun sklo(polomer: Int = 38) = GradientDrawable().apply {
        cornerRadius = polomer * u
        setColor(0xCC090C11.toInt())
        setStroke(px(2).coerceAtLeast(1), 0x1CFFFFFF)
    }

    fun tlacitko(popis: String, klik: () -> Unit) = Button(c).apply {
        text = popis
        isAllCaps = false
        typeface = pismo(c, false)
        setTextColor(BILA)
        setTextSize(TypedValue.COMPLEX_UNIT_PX, 34 * u)
        stateListAnimator = null
        fun plocha(vybrane: Boolean) = GradientDrawable().apply {
            cornerRadius = 20 * u
            setColor(KARTA)
            setStroke(px(4), if (vybrane) JANTAR else Color.TRANSPARENT)
        }
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), plocha(true))
            addState(intArrayOf(), plocha(false))
        }
        minHeight = 0
        minimumHeight = 0
        setPadding(px(36), px(18), px(36), px(20))
        setOnClickListener { klik() }
    }

    companion object {
        const val BILA = 0xFFF4F6F8.toInt()
        const val TLUMENA = 0xFFC3CBD5.toInt()
        const val JANTAR = 0xFFFFB057.toInt()
        const val DATUM = 0xFFFFCF95.toInt()
        const val KARTA = 0xFF1F2630.toInt()

        private val pisma = HashMap<Boolean, Typeface>()
        fun pismo(c: Context, tucne: Boolean): Typeface = pisma.getOrPut(tucne) {
            Typeface.createFromAsset(c.applicationContext.assets, "pismo/antonio-${if (tucne) 600 else 400}.ttf")
        }
    }
}

/** Kinolístek. Hotové lístky jsou obrázky, ostatní aplikace dostanou stejný tvar se svou ikonou a jménem. */
class ListekView(c: Context, val listek: Listek, ikona: Drawable?) : View(c) {
    private val obrazek: Bitmap? = VyberListku.LISTKY.firstOrNull { (_, id) -> listek.obrazek.isNotEmpty() && resources.getResourceEntryName(id) == listek.obrazek }
        // Přejmenovaný lístek musí ukázat nové jméno, ne to z obrázku.
        ?.takeIf { it.first == listek.jmeno }?.let { BitmapFactory.decodeResource(resources, it.second, BitmapFactory.Options().apply { inScaled = false }) }
    private val ikona = ikona?.mutate()
    private val plocha = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { color = Vzhled.KARTA }
    private val cara = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val pismo = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Vzhled.BILA; typeface = Vzhled.pismo(c, true); textAlign = Paint.Align.CENTER }
    private var zare: Bitmap? = null

    init {
        isFocusable = true
        isClickable = true
        contentDescription = listek.jmeno
    }

    override fun onFocusChanged(g: Boolean, d: Int, r: android.graphics.Rect?) {
        super.onFocusChanged(g, d, r)
        animate().scaleX(if (g) 1.09f else 1f).scaleY(if (g) 1.09f else 1f).setDuration(140).start()
        invalidate()
    }

    override fun onDraw(k: Canvas) {
        val m = width / SIRKA
        if (isFocused) {
            val z = zare ?: vykresliZar().also { zare = it }
            val o = OKRAJ * m
            k.drawBitmap(z, null, RectF(-o, -o, width + o, height + o), plocha)
        }
        k.save()
        k.scale(m, m)
        if (obrazek != null) k.drawBitmap(obrazek, null, RectF(0f, 0f, SIRKA, VYSKA), plocha) else nakresli(k)
        cara.pathEffect = null
        if (isFocused) { cara.color = Vzhled.JANTAR; cara.strokeWidth = 20f; k.drawPath(TVAR, cara) }
        k.restore()
    }

    private fun nakresli(k: Canvas) {
        k.drawPath(TVAR, plocha)
        cara.color = 0x24FFFFFF; cara.strokeWidth = 6f
        k.drawPath(TVAR, cara)
        plocha.color = 0x80C9D0D9.toInt()
        for (i in 0..11) k.drawCircle(UTRZEK, 122 + i * 43.4f, 7f, plocha)
        plocha.color = Vzhled.KARTA
        ikona?.let { it.setBounds(76, 250, 296, 470); it.draw(k) }
        pismo.textSize = 214f
        val misto = SIRKA - UTRZEK - 110
        val sirka = pismo.measureText(listek.jmeno)
        if (sirka > misto) pismo.textSize = (214f * misto / sirka).coerceAtLeast(96f)
        var t = listek.jmeno
        while (t.length > 2 && pismo.measureText(t) > misto) t = t.dropLast(2).trimEnd() + "…"
        k.drawText(t, UTRZEK + (SIRKA - UTRZEK) / 2 - 8, VYSKA / 2 + pismo.textSize * .37f, pismo)
    }

    /** Záře se spočítá jednou a v malém, jinak by každé překreslení zdržovalo. */
    private fun vykresliZar(): Bitmap {
        val m = 0.2f
        val b = Bitmap.createBitmap(((SIRKA + 2 * OKRAJ) * m).toInt(), ((VYSKA + 2 * OKRAJ) * m).toInt(), Bitmap.Config.ARGB_8888)
        Canvas(b).apply {
            scale(m, m); translate(OKRAJ, OKRAJ)
            drawPath(TVAR, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xB8FFA646.toInt(); maskFilter = BlurMaskFilter(80 * m, BlurMaskFilter.Blur.NORMAL) })
        }
        return b
    }

    companion object {
        private const val SIRKA = 1280f
        private const val VYSKA = 720f
        private const val UTRZEK = 372f
        private const val OKRAJ = 200f
        /** Stejná křivka, jakou mají obrázky lístků. */
        private val TVAR = Path().apply {
            moveTo(74f, 6f); lineTo(314f, 6f); arcTo(RectF(314f, -52f, 430f, 64f), 180f, -180f); lineTo(1206f, 6f)
            arcTo(RectF(1138f, 6f, 1274f, 142f), 270f, 90f); lineTo(1274f, 646f); arcTo(RectF(1138f, 578f, 1274f, 714f), 0f, 90f)
            lineTo(430f, 714f); arcTo(RectF(314f, 656f, 430f, 772f), 0f, -180f); lineTo(74f, 714f)
            arcTo(RectF(6f, 578f, 142f, 714f), 90f, 90f); lineTo(6f, 74f); arcTo(RectF(6f, 6f, 142f, 142f), 180f, 90f); close()
        }
    }
}
