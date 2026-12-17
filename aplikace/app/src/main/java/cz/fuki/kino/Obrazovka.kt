package cz.fuki.kino

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Nastavení: vlevo co hraje a kdy se kontrolovalo, vpravo tlačítka. Otevře se, i kdyby plocha nefungovala. */
class Obrazovka : Activity() {
    private lateinit var v: Vzhled
    private lateinit var volby: Volby
    private lateinit var stav: TextView
    private lateinit var hned: Button
    private lateinit var nova: Button
    private lateinit var plex: Button
    private lateinit var karty: Button
    private lateinit var domu: Button
    private lateinit var vlastni: Button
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
        v = Vzhled(this)
        volby = Volby(this)
        stav = v.text(32, Vzhled.TLUMENA).apply { setLineSpacing(0f, 1.45f) }
        nova = v.tlacitko("") { nabidka?.let { n -> prace("Stahuji novou verzi…") {
            val okno = Aktualizace.priprav(applicationContext, n)
            runOnUiThread { startActivity(okno) }
        } } }
        hned = v.tlacitko("Zkontrolovat teď") { prace("Kontroluji GitHub…") { Kino.zkontroluj(applicationContext); hledejNovou() } }
        plex = v.tlacitko("") {
            if (volby.plexKlic.isEmpty()) startActivity(Intent(this, PresPlex::class.java))
            else { Plex(Kino.sit(this), volby).odhlas(); ukaz("Plex je odpojený") }
        }
        karty = v.tlacitko("") { volby.podleKarty = !volby.podleKarty; ukaz(dole) }
        domu = v.tlacitko("") {
            if (Domu.povolena(this)) { volby.domu = !volby.domu; ukaz(dole) }
            else { volby.domu = true; ukaz(Domu.otevriNastaveni(this) ?: "V Usnadnění zapni „${getString(R.string.domu)}“") }
        }
        vlastni = v.tlacitko("") {
            if (Vlastni.povoleno(this)) startActivity(Intent(this, PresTelefon::class.java))
            else requestPermissions(arrayOf(android.Manifest.permission.READ_EXTERNAL_STORAGE), 1)
        }
        val tlacitka = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            for (t in listOf(nova, hned, v.tlacitko("Otevřít plochu Kino") { startActivity(Intent(context, Plocha::class.java)) },
                v.tlacitko("Nastavit z telefonu") { startActivity(Intent(context, PresTelefon::class.java)) }, plex, karty, vlastni, domu)) {
                addView(t, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = v.px(20) })
            }
        }
        setContentView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(v.px(120), v.px(60), v.px(120), v.px(60))
            setBackgroundResource(R.drawable.nahradni)
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(v.text(88, tucne = true, co = "Fuki Kino"))
                addView(stav, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = v.px(36) })
                addView(v.text(24, Vzhled.TLUMENA, co = "Počasí: Open-Meteo.com"), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = v.px(50) })
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { rightMargin = v.px(80) })
            addView(ScrollView(context).apply { isVerticalScrollBarEnabled = false; addView(tlacitka) }, LinearLayout.LayoutParams(v.px(660), WRAP_CONTENT))
        })
        Kino.naplanuj(applicationContext)
        hned.requestFocusFromTouch()
        prace("Hledám novou verzi…") { hledejNovou() }
    }

    override fun onRequestPermissionsResult(kod: Int, prava: Array<String>, vysledky: IntArray) =
        ukaz(if (Vlastni.povoleno(this)) "Povoleno. Složku s videi vyber přes Nastavit z telefonu." else "Bez povolení vlastní videa ukázat nejdou")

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
        stav.text = listOfNotNull("Videa: $hraje", "Poslední kontrola: ${Kino.posledni(this)}",
            "Verze aplikace: ${BuildConfig.VERSION_NAME}", dole).joinToString("\n")
        nova.text = nabidka?.let { "Nainstalovat novou verzi 0.${it.cislo}" } ?: ""
        nova.visibility = if (nabidka == null) View.GONE else View.VISIBLE
        plex.text = if (volby.plexKlic.isEmpty()) "Připojit Plex" else "Odpojit Plex"
        domu.text = "Tlačítko Domů: ${if (!Domu.povolena(this)) "nastavit na Kino" else if (volby.domu) "otevře Kino" else "otevře Projectivy"}"
        vlastni.text = "Vlastní videa: " + when {
            !Vlastni.povoleno(this) -> "povolit"
            volby.vlastni.isEmpty() -> "vybrat složku v telefonu"
            else -> Vlastni.videa(volby.vlastni).size.let { if (it == 0) "ve složce nic není" else "$it" }
        }
        karty.text = "Video podle lístku: ${if (volby.podleKarty) "zapnuto" else "vypnuto"}"
    }
}
