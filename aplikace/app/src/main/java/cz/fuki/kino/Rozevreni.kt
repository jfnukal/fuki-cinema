package cz.fuki.kino

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import android.view.animation.PathInterpolator

/**
 * Po OK vyroste z lístku karta přes celé plátno a teprve za ní se otevře, co lístek spouští. Při návratu se do lístku
 * zase schová.
 *
 * Android by to uměl sám (makeClipRevealAnimation), ale systém Xiaomi přechody mezi obrazovkami zahazuje (Fuki 1. 1.:
 * „jen naskočí jako dřív“). Tohle kreslí plocha ve svém vlastním okně, takže do toho systém nemluví.
 */
internal class Rozevreni(c: Context, private val v: Vzhled) : View(c) {
    private enum class Stav { ZAVRENO, ROSTE, CELE, SCHOVAVA }
    private var stav = Stav.ZAVRENO
    /** Karta roste nebo zakrývá plochu a čeká se na spuštěnou aplikaci. Ovladač do té doby ploše nepatří. */
    val drzi get() = stav == Stav.ROSTE || stav == Stav.CELE
    private val odkud = RectF()
    private val kde = RectF()
    private var jmeno = ""
    private var k = 0f
    private var beh: Animator? = null
    private val vypln = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val hrana = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Vzhled.JANTAR }
    private val pismo = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Vzhled.BILA; typeface = Vzhled.pismo(c, true); textAlign = Paint.Align.CENTER; textSize = v.px(130).toFloat() }

    init { visibility = GONE; importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    /** [co] = jméno doprostřed karty, prázdné u obrazovek Kina, které naváží samy. [potom] se zavolá, až je karta celá. */
    fun otevri(z: RectF, co: String, potom: () -> Unit) {
        zhasni()
        pripravVypln()
        odkud.set(z); jmeno = co; k = 0f; stav = Stav.ROSTE
        visibility = VISIBLE
        pohyb(0f, 1f, ROSTE_MS, 0) { stav = Stav.CELE; potom() }
    }

    /** Karta se schová zpátky do lístku. Plocha je pod ní celou dobu hotová. */
    fun schovej() {
        if (!drzi) return
        stav = Stav.SCHOVAVA
        jmeno = ""
        pohyb(k, 0f, SCHOVA_MS, 60) { zhasni() }
    }

    /** Hned pryč. */
    fun zhasni() {
        beh?.let { beh = null; it.cancel() }
        stav = Stav.ZAVRENO
        visibility = GONE
    }

    private fun pohyb(z: Float, na: Float, ms: Long, zaMs: Long, konec: () -> Unit) {
        beh?.let { beh = null; it.cancel() }
        beh = ValueAnimator.ofFloat(z, na).apply {
            duration = ms; startDelay = zaMs; interpolator = PathInterpolator(.35f, 0f, .15f, 1f)
            addUpdateListener { k = it.animatedValue as Float; postInvalidateOnAnimation() }
            addListener(object : AnimatorListenerAdapter() {
                // Zrušený pohyb už není ten platný a nic spustit nesmí.
                override fun onAnimationEnd(a: Animator) { if (beh === a) { beh = null; konec() } }
            })
        }
        beh?.start()
    }

    /** Jaké pozadí je teď ve výplni. Mění se s videem na ploše a se vzhledem. */
    private var nakresleno: Any? = null

    /** Stejné pozadí jako obrazovky Kina, ať mezi kartou a novou obrazovkou není vidět předěl. Přechod stačí čtvrtinový. */
    private fun pripravVypln() {
        val klic = Triple(width, Styl.zapnuty(context), Styl.video)
        if (klic == nakresleno || width == 0 || height == 0) return
        nakresleno = klic
        val s = width; val d = height
        val m = Bitmap.createBitmap(maxOf(1, s / 4), maxOf(1, d / 4), Bitmap.Config.ARGB_8888)
        Styl.pozadi(context).run { setBounds(0, 0, m.width, m.height); draw(Canvas(m)) }
        vypln.shader = BitmapShader(m, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(Matrix().apply { setScale(s / m.width.toFloat(), d / m.height.toFloat()) }) }
    }

    override fun onDraw(p: Canvas) {
        // Prvek mohl ještě nemít velikost, když se karta otevírala.
        if (vypln.shader == null) pripravVypln()
        kde.set(odkud.left * (1 - k), odkud.top * (1 - k), odkud.right + (width - odkud.right) * k, odkud.bottom + (height - odkud.bottom) * k)
        val r = v.px(20) * (1 - k)
        // Na začátku karta z lístku teprve vystupuje, ne aby ho rovnou přelepila.
        vypln.alpha = (minOf(1f, k * 7) * 255).toInt()
        p.drawRoundRect(kde, r, r, vypln)
        if (k < 1f) for ((sirka, sila) in HRANY) {
            hrana.strokeWidth = v.px(sirka).toFloat()
            hrana.alpha = (minOf(1f, k * 7) * (1 - k) * sila).toInt()
            p.drawRoundRect(kde, r, r, hrana)
        }
        if (jmeno.isEmpty() || k < .55f) return
        pismo.alpha = ((k - .55f) / .45f * 255).toInt()
        p.drawText(jmeno, kde.centerX(), kde.centerY() - (pismo.ascent() + pismo.descent()) / 2, pismo)
    }

    private companion object {
        const val ROSTE_MS = 420L
        const val SCHOVA_MS = 340L
        /** Tenká jasná hrana a kolem ní dvě slabší, dohromady vypadají jako záře lístku. */
        val HRANY = listOf(26 to 40, 12 to 90, 3 to 255)
    }
}
