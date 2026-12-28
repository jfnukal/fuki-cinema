package cz.fuki.kino

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * QR kód pro nastavení z telefonu. Adresa platí, jen dokud je obrazovka vidět. Po návratu se ukáže nový kód.
 * Končí už v [onPause]: ten proběhne vždycky dřív, než se ukáže další obrazovka, [onStop] až po ní.
 */
class PresTelefon : Activity() {
    internal var telefon: Telefon? = null
        private set

    override fun onResume() {
        super.onResume()
        val v = Vzhled(this)
        val stav = v.text(34, Vzhled.DATUM)
        val pruzkum = intent.getBooleanExtra(PRUZKUM, false)
        val t = Telefon(applicationContext, Pocasi(Kino.sit(this)), pruzkum) { runOnUiThread { stav.text = "Uloženo. Můžeš upravovat dál, nebo dát Zpět." } }
        telefon = t
        val text = sloupec(v, if (pruzkum) "Průzkum projektoru" else "Nastavení z telefonu", if (t.adresa != null) "Namiř foťák telefonu na kód. Telefon musí být na stejné wifi jako projektor." + if (pruzkum) " V telefonu dej Zkopírovat a vlož to do chatu s Claudem." else ""
            else "Projektor není v domácí síti. Připoj ho k wifi a otevři tuhle obrazovku znovu.")
        text.addView(stav, pod(v, 40))
        setContentView(radek(v, text, t.adresa?.let { a -> ImageView(this).apply { setImageBitmap(Telefon.qr(a, v.px(520))); contentDescription = "QR kód" } }))
    }

    /** I tlačítko Domů a spuštění jiné aplikace. Na [onDestroy] se Android vůbec nemusí dostat. */
    override fun onPause() { telefon?.konec(); telefon = null; super.onPause() }

    /** [PRUZKUM] = místo nastavení ukáže telefon jen výsledek [Pruzkum], nic měnit nejde. */
    companion object { const val PRUZKUM = "pruzkum" }
}

/** Přihlášení k Plexu kódem. Heslo se zadává jen na telefonu na stránce Plexu. */
class PresPlex : Activity() {
    @Volatile private var bezi = true

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val v = Vzhled(this)
        val plex = Plex(Kino.sit(this), Volby(this))
        val kod = v.text(150, Vzhled.JANTAR, true, "…")
        val stav = v.text(34, Vzhled.DATUM, co = "Žádám o kód…")
        val text = sloupec(v, "Připojit Plex", "Na telefonu otevři plex.tv/link, přihlas se a opiš tam tenhle kód.")
        text.addView(kod, pod(v, 50))
        text.addView(stav, pod(v, 50))
        setContentView(radek(v, text, null))
        Thread { prihlas(plex, kod, stav) }.start()
    }

    private fun prihlas(plex: Plex, kod: TextView, stav: TextView) {
        fun rekni(t: String) = runOnUiThread { stav.text = t }
        try {
            val k = plex.novyKod()
            runOnUiThread { kod.text = k.kod }
            rekni("Čekám na potvrzení")
            val konec = android.os.SystemClock.elapsedRealtime() + 14 * 60_000
            var chyb = 0
            while (bezi) {
                Thread.sleep(3_000)
                if (android.os.SystemClock.elapsedRealtime() > konec) return rekni("Kód už neplatí. Dej Zpět a zkus to znovu.")
                val ok = try { plex.potvrzeno(k).also { chyb = 0 } } catch (e: java.io.IOException) { if (++chyb > 10) throw e; false }
                if (ok) {
                    rekni("Přihlášeno, hledám tvůj server…")
                    return rekni("Hotovo: ${plex.najdiServer().jmeno}. Filmy najdeš na ploše pod lístky.")
                }
            }
        } catch (e: InterruptedException) { /* zavřeno */ } catch (e: Exception) { rekni("Nepovedlo se: ${e.message ?: e.javaClass.simpleName}") }
    }

    override fun onDestroy() { bezi = false; super.onDestroy() }
}

private fun Activity.sloupec(v: Vzhled, nadpis: String, co: String) = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    addView(v.text(72, tucne = true, co = nadpis))
    addView(v.text(36, Vzhled.TLUMENA, co = co).apply { setLineSpacing(0f, 1.3f) }, pod(v, 30))
}

private fun pod(v: Vzhled, mezera: Int) = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = v.px(mezera) }

private fun Activity.radek(v: Vzhled, text: View, vpravo: View?) = LinearLayout(this).apply {
    gravity = Gravity.CENTER_VERTICAL
    setPadding(v.px(140), 0, v.px(140), 0)
    setBackgroundResource(R.drawable.nahradni)
    addView(text, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
    if (vpravo != null) addView(vpravo, LinearLayout.LayoutParams(v.px(520), v.px(520)).apply { leftMargin = v.px(100) })
}
