package cz.fuki.kino

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/** Jediná obrazovka: co hraje, kdy se kontrolovalo, dvě tlačítka. */
class Obrazovka : Activity() {
    private lateinit var stav: TextView
    private lateinit var hned: Button
    private lateinit var nova: Button
    private var nabidka: Aktualizace.Nova? = null
    private var pracuje = false
    private var dole: String? = null

    /** Kontrola na pozadí obrazovce nic neříká, proto se stav čte znovu každé dvě vteřiny. */
    private val obnova = object : Runnable { override fun run() { ukaz(dole); stav.postDelayed(this, 2_000) } }

    override fun onResume() { super.onResume(); obnova.run() }
    override fun onPause() { stav.removeCallbacks(obnova); super.onPause() }

    /** Návrat na plochu: Projectivy potřebuje chvilku, než začne upozornění poslouchat. */
    override fun onStop() {
        super.onStop()
        val c = applicationContext
        Handler(Looper.getMainLooper()).postDelayed({ Kino.pripomen(c) }, 3_000)
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val p = (resources.displayMetrics.widthPixels * 0.06f).toInt()
        stav = TextView(this).apply { textSize = 20f; setTextColor(Color.rgb(214, 220, 228)); setLineSpacing(0f, 1.35f) }
        hned = tlacitko("Zkontrolovat teď") { prace("Kontroluji GitHub…") { Kino.zkontroluj(applicationContext); hledejNovou() } }
        nova = tlacitko("") { nabidka?.let { n -> prace("Stahuji novou verzi…") {
            val okno = Aktualizace.priprav(applicationContext, n)
            runOnUiThread { startActivity(okno) }
        } } }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(p, p / 2, p, p / 2)
            setBackgroundResource(R.drawable.nahradni)
            addView(TextView(context).apply { text = "Fuki Kino"; textSize = 44f; setTextColor(Color.WHITE) })
            addView(stav, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = p / 4; bottomMargin = p / 3 })
            addView(hned)
            addView(nova)
        })
        Kino.naplanuj(applicationContext)
        hned.requestFocus()
        prace("Hledám novou verzi…") { hledejNovou() }
    }

    private fun hledejNovou() {
        nabidka = Aktualizace.najdi(Kino.sit(this).vydani(Zdroj(), Zdroj.APLIKACE), BuildConfig.VERSION_CODE)
    }

    private fun prace(popis: String, co: () -> Unit) {
        if (pracuje) return
        pracuje = true
        ukaz(popis)
        Thread {
            val chyba = try { co(); null } catch (e: Exception) { "Nepovedlo se: ${e.message ?: e.javaClass.simpleName}" }
            runOnUiThread { pracuje = false; if (!isDestroyed) ukaz(chyba) }
        }.start()
    }

    private fun ukaz(zprava: String?) {
        dole = zprava
        val hraje = Kino.videa(this).joinToString { Video.popis(it.lastPathSegment!!) }.ifEmpty { "zatím nic" }
        stav.text = listOfNotNull("Hraje: $hraje", "Poslední kontrola: ${Kino.posledni(this)}",
            "Verze aplikace: ${BuildConfig.VERSION_NAME}", dole).joinToString("\n")
        nova.text = nabidka?.let { "Nainstalovat novou verzi 0.${it.cislo}" } ?: ""
        nova.visibility = if (nabidka == null) android.view.View.GONE else android.view.View.VISIBLE
    }

    private fun tlacitko(popis: String, klik: () -> Unit) = Button(this).apply {
        text = popis
        isAllCaps = false
        textSize = 20f
        setTextColor(Color.WHITE)
        stateListAnimator = null
        fun plocha(vybrane: Boolean) = GradientDrawable().apply {
            cornerRadius = 24f
            setColor(Color.rgb(31, 38, 48))
            setStroke(5, if (vybrane) Color.rgb(255, 176, 87) else Color.TRANSPARENT)
        }
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), plocha(true))
            addState(intArrayOf(), plocha(false))
        }
        setPadding(48, 24, 48, 24)
        layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { bottomMargin = 20 }
        setOnClickListener { klik() }
    }
}
