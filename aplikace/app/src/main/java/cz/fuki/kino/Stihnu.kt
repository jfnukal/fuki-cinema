package cz.fuki.kino

import android.content.Context
import android.view.Gravity
import android.view.KeyEvent
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** „Stihnu do…“: Fuki řekne, kdy chce končit, a řada ukáže filmy, které do té doby stihne dokoukat. Čas platí, než uplyne. */
object Stihnu {
    const val CTVRTHODINA = 15 * 60_000L
    private const val HODINA = 4 * CTVRTHODINA

    /** Hodiny, zkoušky si je posouvají. */
    internal var ted: () -> Long = { System.currentTimeMillis() }

    /** Co se ví o nabídce. Bez úplné odpovědi se nesmí tvrdit, že se nic nevejde. */
    enum class Stav { CELE, HLEDA, CAST, CHYBA }

    private fun nahoru(ms: Long) = (ms + CTVRTHODINA - 1) / CTVRTHODINA * CTVRTHODINA

    /** Za dvě hodiny, na celou čtvrthodinu. */
    fun navrh(ted: Long) = nahoru(ted + 2 * HODINA)

    /** Nejdřív za půl hodiny, nejpozději za dvanáct. */
    fun posun(cas: Long, o: Long, ted: Long) = (cas + o).coerceIn(nahoru(ted + HODINA / 2), nahoru(ted + 12 * HODINA) - CTVRTHODINA)

    fun slovy(cas: Long): String = SimpleDateFormat("H:mm", Locale.US).format(Date(cas))

    /** Nastavený čas, null = není, nebo už uplynul. */
    fun cas(v: Volby, ted: Long = Stihnu.ted()): Long? = v.stihnuDo.takeIf { it > ted }

    fun vejdeSe(t: Titul, cas: Long, ted: Long) = t.doKonce > 0 && ted + t.doKonce <= cas

    fun kolik(n: Int) = when { n == 0 -> "Do té doby se žádný neviděný film nevejde"; n == 1 -> "Vejde se 1 film"; n < 5 -> "Vejdou se $n filmy"; else -> "Vejde se $n filmů" }
}

/** Nastavení času ovladačem přes celou plochu. Klávesy mu předává [Plocha]. */
internal class VyberCasu(c: Context, private val v: Vzhled, zacatek: Long, private val hotovo: (Long?) -> Unit) : FrameLayout(c) {
    var cas = zacatek
        private set
    private val velky = v.text(230, Vzhled.BILA, true)
    private val zbyva = v.text(34, Vzhled.DATUM)

    init {
        setBackgroundColor(0xEB07090D.toInt())
        isClickable = true
        addView(LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            fun p(nad: Int) = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = v.px(nad) }
            addView(v.text(48, co = "Kdy chceš končit?"), p(0)); addView(velky, p(30)); addView(zbyva, p(20))
            addView(v.text(28, Vzhled.TLUMENA, co = "nahoru a dolů o čtvrt hodiny   •   vlevo a vpravo o hodinu   •   OK potvrdí   •   Zpět zruší"), p(70))
        }, LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER))
        ukaz()
    }

    private fun ukaz() {
        velky.text = Stihnu.slovy(cas)
        obnov()
    }

    /** Čas běží, i když se nic nemačká. */
    fun obnov() { (cas - Stihnu.ted()).let { zbyva.text = if (it > 0) "za ${Plex.cas(it)}" else "to už bylo" } }

    fun klavesa(k: Int) {
        val o = when (k) {
            KeyEvent.KEYCODE_DPAD_UP -> Stihnu.CTVRTHODINA
            KeyEvent.KEYCODE_DPAD_DOWN -> -Stihnu.CTVRTHODINA
            KeyEvent.KEYCODE_DPAD_RIGHT -> 4 * Stihnu.CTVRTHODINA
            KeyEvent.KEYCODE_DPAD_LEFT -> -4 * Stihnu.CTVRTHODINA
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> return potvrd()
            KeyEvent.KEYCODE_BACK -> return hotovo(null)
            else -> return
        }
        cas = Stihnu.posun(cas, o, Stihnu.ted())
        ukaz()
    }

    /** Výběr mohl zůstat otevřený dlouho. Čas, který už je pryč nebo skoro tady, se neuloží, nabídne se nový. */
    private fun potvrd() {
        val ted = Stihnu.ted()
        if (cas - ted >= Stihnu.CTVRTHODINA) return hotovo(cas)
        cas = Stihnu.posun(cas, 0, ted)
        ukaz()
        zbyva.text = "${zbyva.text}   •   ten předchozí čas už utekl, potvrď nový"
    }
}
