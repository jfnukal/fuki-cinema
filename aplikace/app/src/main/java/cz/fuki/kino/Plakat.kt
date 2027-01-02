package cz.fuki.kino

import android.content.Context
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout

/** Karta v řadě filmů. [rada] = kolikátá řada odshora. */
internal abstract class Karta(c: Context, protected val v: Vzhled, val rada: Int) : FrameLayout(c) {
    private val ramecek = View(c)
    private val kraj = GradientDrawable().apply { cornerRadius = v.px(14).toFloat(); setStroke(v.px(4), Vzhled.JANTAR) }
    private val zare by lazy { Zarici(v, 14) }

    /** Vzhled společný s plochou Promítání, viz [Styl]: vybraný plakát září jako lístek, ostatní jsou ztlumené. */
    var styl = false
        set(ano) { if (field != ano) { field = ano; clipChildren = !ano; ramecek.background = if (ano) zare else kraj; ztlum() } }
    /** Jen tmavá vrstva. Průhlednost celé karty by projektor počítal u každého plakátu zvlášť. */
    private fun ztlum() { vnitrek.foreground = if (styl && !isFocused) android.graphics.drawable.ColorDrawable(0x50000000) else null }
    protected val vnitrek = FrameLayout(c)

    init {
        isFocusable = true
        isClickable = true
        val r = v.px(14).toFloat()
        vnitrek.setBackgroundColor(Vzhled.KARTA)
        vnitrek.outlineProvider = object : ViewOutlineProvider() { override fun getOutline(w: View, o: Outline) = o.setRoundRect(0, 0, w.width, w.height, r) }
        vnitrek.clipToOutline = true
        addView(vnitrek, MATCH_PARENT, MATCH_PARENT)
        ramecek.background = kraj
        ramecek.alpha = 0f
        addView(ramecek, MATCH_PARENT, MATCH_PARENT)
    }

    override fun onFocusChanged(g: Boolean, d: Int, r: android.graphics.Rect?) {
        super.onFocusChanged(g, d, r)
        ramecek.alpha = if (g) 1f else 0f
        ztlum()
        animate().scaleX(if (g) 1.06f else 1f).scaleY(if (g) 1.06f else 1f).setDuration(140).start()
    }
}

/** Plakát filmu nebo seriálu se značkami 4K, HDR a CZ. */
internal class Plakat(c: Context, v: Vzhled, val titul: Titul, rada: Int) : Karta(c, v, rada) {
    val obrazek = ImageView(c).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
    private val vlevo = LinearLayout(c)
    private val vpravo = LinearLayout(c)

    init {
        // Jméno zůstane vidět, jen když plakát není nebo se nestáhl.
        vnitrek.addView(v.text(24, Vzhled.TLUMENA, co = titul.nazev).apply { gravity = Gravity.CENTER; setPadding(v.px(12), 0, v.px(12), 0); maxLines = 5 }, MATCH_PARENT, MATCH_PARENT)
        vnitrek.addView(obrazek, MATCH_PARENT, MATCH_PARENT)
        for ((kam, strana) in listOf(vlevo to Gravity.START, vpravo to Gravity.END))
            vnitrek.addView(kam, LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or strana).apply { v.px(9).let { setMargins(it, it, it, 0) } })
        if (titul.zhlednuto > 0) {
            vnitrek.addView(View(c).apply { setBackgroundColor(0xB0000000.toInt()) }, LayoutParams(MATCH_PARENT, v.px(8), Gravity.BOTTOM))
            vnitrek.addView(View(c).apply { setBackgroundColor(Vzhled.JANTAR) }, LayoutParams((v.px(168) * titul.zhlednuto).toInt(), v.px(8), Gravity.BOTTOM))
        }
        oznac(null)
    }

    /** Film, který se do nastaveného času už nestihne. Zůstane na místě, jen zešedne. */
    var nestihne = false
        set(ano) { field = ano; vnitrek.alpha = if (ano) .3f else 1f }

    /** Zvuk a HDR se zjišťují až po vykreslení, proto se značky umí doplnit. */
    fun oznac(z: Znacky?) {
        val v1 = listOfNotNull(if (z?.cz == true) "CZ" else null)
        val v2 = listOfNotNull(if (titul.ve4k) "4K" else null, if (z?.hdr == true) "HDR" else null)
        contentDescription = (listOf(titul.nazev, titul.radek) + v2 + v1.map { "český zvuk" }).filter { it.isNotEmpty() }.joinToString(", ")
        for ((kam, co) in listOf(vlevo to v1, vpravo to v2)) {
            kam.removeAllViews()
            for ((i, t) in co.withIndex()) kam.addView(v.text(20, Vzhled.BILA, true, t).apply {
                setPadding(v.px(8), v.px(3), v.px(8), v.px(3))
                background = GradientDrawable().apply { cornerRadius = v.px(8).toFloat(); setColor(0xD0101318.toInt()) }
            }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { if (i > 0) leftMargin = v.px(5) })
        }
    }
}

/** První karta řady „Stihnu do…“: ukazuje a mění čas. */
internal class KartaCasu(c: Context, v: Vzhled, rada: Int) : Karta(c, v, rada) {
    private val velky = v.text(60, Vzhled.JANTAR, true)
    private val maly = v.text(24, Vzhled.TLUMENA).apply { gravity = Gravity.CENTER_HORIZONTAL }

    init {
        vnitrek.addView(LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            addView(velky, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
            addView(maly, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = v.px(12); leftMargin = v.px(10); rightMargin = v.px(10) })
        }, MATCH_PARENT, MATCH_PARENT)
    }

    fun ukaz(cas: Long?, hleda: Boolean) {
        velky.text = cas?.let(Stihnu::slovy) ?: "Kdy?"
        maly.text = if (cas == null) "chceš končit" else if (hleda) "hledám filmy…" else "změnit čas"
        contentDescription = "Stihnu do ${cas?.let(Stihnu::slovy) ?: "… nastavit čas"}"
    }
}
