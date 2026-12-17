package cz.fuki.kino

import android.content.Context
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

/** Podpis „Fuki“ při prvním otevření plochy po zapnutí. Trvá tři vteřiny, libovolná klávesa ho přeskočí. */
class Uvod(c: Context, v: Vzhled) : FrameLayout(c) {
    var konci = false
        private set

    init {
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF0B0914.toInt(), 0xFF08090E.toInt(), 0xFF06100F.toInt()))
        val jmeno = v.text(190, Color.WHITE, true, "Fuki")
        jmeno.addOnLayoutChangeListener { w, _, _, _, _, _, _, _, _ ->
            (w as TextView).paint.shader = LinearGradient(0f, 0f, w.width.toFloat(), w.height.toFloat(), intArrayOf(0xFFECE6FF.toInt(), 0xFFA99DFF.toInt(), TYRKYS), null, Shader.TileMode.CLAMP)
        }
        val carka = View(c).apply { background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0, 0xFFA99DFF.toInt(), TYRKYS, 0)) }
        val nahore = v.text(26, 0xFF9AA0B8.toInt(), co = "CREATED BY").apply { letterSpacing = 0.43f }
        val radek = LinearLayout(c).apply { addView(jmeno); addView(v.text(190, TYRKYS, true, ".")) }
        val dole = v.text(32, 0xFF9AA0B8.toInt(), co = "Aplikace pro rodinu i pro práci.")
        addView(LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            fun p(nad: Int, s: Int = WRAP_CONTENT, h: Int = WRAP_CONTENT) = LinearLayout.LayoutParams(s, h).apply { topMargin = v.px(nad) }
            addView(nahore, p(0)); addView(radek, p(18)); addView(dole, p(22)); addView(carka, p(40, v.px(420), v.px(2)))
        }, LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER))
        for ((i, w) in listOf(nahore, radek, dole).withIndex()) {
            w.alpha = 0f
            w.translationY = v.px(26).toFloat()
            w.animate().alpha(1f).translationY(0f).setStartDelay(200L + i * 240).setDuration(800).setInterpolator(DecelerateInterpolator()).start()
        }
        carka.scaleX = 0f
        carka.animate().scaleX(1f).setStartDelay(1_100).setDuration(900).start()
        postDelayed(::zavri, trva)
    }

    fun zavri() {
        if (konci) return
        konci = true
        animate().alpha(0f).setDuration(500).withEndAction { (parent as? ViewGroup)?.removeView(this) }.start()
    }

    companion object {
        private val TYRKYS = 0xFF64DEDA.toInt()
        private const val KLIC = "uvodStart"
        /** Pomalý emulátor by úvod nestihl vyfotit ani přeskočit, zkouška si ho prodlouží. */
        @Volatile internal var trva = 3_200L

        /** Zkoušky běží i tam, kde jsou animace vypnuté. */
        @Volatile internal var maAnimace: (Context) -> Boolean = { Settings.Global.getFloat(it.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f }

        /** Jednou za zapnutí projektoru. Kdo má v Androidu vypnuté animace, tomu nikdy. */
        fun maSeUkazat(c: Context): Boolean {
            if (!maAnimace(c)) return false
            val start = System.currentTimeMillis() - SystemClock.elapsedRealtime()
            val p = c.getSharedPreferences("uvod", Context.MODE_PRIVATE)
            // Hodiny se po zapnutí mohou o chvíli srovnat, to ještě není nové zapnutí.
            if (abs(start - p.getLong(KLIC, 0)) < 10 * 60_000) return false
            p.edit().putLong(KLIC, start).apply()
            return true
        }
    }
}
