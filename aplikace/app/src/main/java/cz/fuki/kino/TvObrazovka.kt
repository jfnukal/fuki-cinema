package cz.fuki.kino

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Lístek TV. Rovnou pustí stanici, která hrála naposledy, přes celé plátno. Žádná obrazovka výběru mezi tím není.
 *
 * - Šipky nahoru a dolů přepínají stanice.
 * - OK vysune vlevo seznam stanic přes obraz, vysílání pod ním běží dál. OK v seznamu přepne, Zpět ho schová.
 * - Zpět při sledování vrátí na plochu.
 * - Jméno stanice se dole ukáže jen na chvíli po naladění. Při zápase na plátně nic nezůstává.
 *
 * Hraje vždycky jen jeden přehrávač a běží nejvýš jeden dotaz na ČT. Při přepnutí platí jen poslední volba.
 * Co stanice právě vysílá, aplikace zatím neví (program přijde později).
 */
@OptIn(UnstableApi::class)
class TvObrazovka : Activity() {
    companion object {
        /** Jak dlouho po naladění zůstane dole jméno stanice. Zkoušky to zkracují. */
        internal var panelMs = 3_500L
        /** Při držení šipky se neptá na každou stanici, kolem které se jen projde. */
        internal var odkladMs = 300L
        /** Po chybě přehrávače se zkusí znovu samo, ale nejvýš jednou za tuhle dobu. Pak už rozhodne člověk. */
        internal var opravaMs = 60_000L
        /** Zkoušky tudy sledují, kdy přehrávač vznikl a kdy se uvolnil. */
        @Volatile internal var hlas: ((String) -> Unit)? = null

        private const val SVETLA = 0xFFE8E2D5.toInt()
        private const val VEDLEJSI = 0xFFC7BDA8.toInt()
        private const val POPISEK = 0xFF7D8794.toInt()
        private val MOZNOSTI = listOf("Zkusit znovu", "Jiná stanice")
    }

    private val hodiny = Handler(Looper.getMainLooper())
    private lateinit var vzhled: Vzhled
    private lateinit var platno: SurfaceView
    private lateinit var panel: View
    private lateinit var jmeno: TextView
    private lateinit var podJmenem: TextView
    private lateinit var cas: TextView
    private lateinit var seznam: View
    private lateinit var radky: List<View>
    private lateinit var podRadkem: List<TextView>
    private lateinit var karta: View
    private lateinit var kartaJmeno: TextView
    private lateinit var duvod: TextView
    private lateinit var moznosti: List<TextView>

    internal var p: ExoPlayer? = null
        private set
    /** Která stanice je naladěná (pořadí v [Tv.STANICE]). */
    internal var kolikata = 0
        private set
    /** Pro zkoušky: kolik přehrávačů vzniklo a kolik se jich zase uvolnilo. */
    internal var vzniklo = 0
        private set
    internal var uvolneno = 0
        private set

    private var videt = false
    private var cislo = 0
    private var dotaz: Tv.Dotaz? = null
    private var ceka = false
    /** Vysílání téhle volby už opravdu běží. */
    private var hraje = false
    /** Věta, proč to nejde. Null = jde to, nebo se to teprve zkouší. */
    private var nejde: String? = null
    private var panelDo = 0L
    private var opraveno = 0L
    private var seznamOtevreny = false
    private var vybrana = 0
    private var volba = 0

    private val nacteni = Runnable { nacti() }
    private val tik = object : Runnable { override fun run() { kresli(); hodiny.postDelayed(this, 10_000) } }
    private val schovej = Runnable { kresli() }

    // Co je na plátně, pro zkoušky.
    internal val naPanelu get() = if (panel.visibility == View.VISIBLE) "${jmeno.text}|${podJmenem.text}" else ""
    internal val vSeznamu get() = if (seznam.visibility == View.VISIBLE) radky.indices.joinToString("|") { i -> (if (i == vybrana) "▶ " else "") + Tv.STANICE[i].jmeno + podRadkem[i].text.let { if (it.isEmpty()) "" else " ($it)" } } else ""
    internal val naKarte get() = if (karta.visibility == View.VISIBLE) "${kartaJmeno.text}|${duvod.text}|▶ ${MOZNOSTI[volba]}" else ""

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // Přehrávač si vysílání stahuje sám. I on musí znát kořenové certifikáty, které Android 6 nemá.
        Kino.sit(this).iProPrehravac()
        Tv.bezpecnyZaznam()
        kolikata = Tv.kolikata(Volby(this).tvStanice)
        val v = Vzhled(this)
        vzhled = v
        platno = SurfaceView(this)

        // Pruh dole: jméno stanice a hodiny. Po naladění sám zmizí.
        jmeno = v.text(64, SVETLA, true)
        podJmenem = v.text(28, VEDLEJSI)
        cas = v.text(44, VEDLEJSI)
        panel = LinearLayout(this).apply {
            gravity = Gravity.BOTTOM
            background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(0xE6000000.toInt(), Color.TRANSPARENT))
            setPadding(v.px(110), v.px(90), v.px(110), v.px(56))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(jmeno)
                addView(podJmenem, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = v.px(8) })
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(cas)
        }

        // Seznam stanic vlevo přes obraz.
        podRadkem = Tv.STANICE.map { v.text(26, Vzhled.JANTAR) }
        radky = Tv.STANICE.mapIndexed { i, s ->
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(v.px(36), v.px(26), v.px(36), v.px(28))
                minimumHeight = v.px(132)
                addView(v.text(44, SVETLA, true, s.jmeno))
                addView(podRadkem[i], LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = v.px(6) })
            }
        }
        seznam = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xEB090C11.toInt())
            setPadding(v.px(60), v.px(80), v.px(60), v.px(56))
            addView(v.text(34, POPISEK, true, "Stanice"))
            for (r in radky) addView(r, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = v.px(24) })
            addView(View(context), LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            addView(v.text(24, POPISEK, co = "OK přepnout      Zpět schovat"))
            visibility = View.GONE
        }

        // Když to nejde: jedna věta proč a dvě možnosti.
        kartaJmeno = v.text(52, SVETLA, true)
        duvod = v.text(32, VEDLEJSI).apply { setLineSpacing(0f, 1.25f) }
        moznosti = MOZNOSTI.map { v.text(34, SVETLA, co = it).apply { setPadding(v.px(36), v.px(22), v.px(36), v.px(24)) } }
        karta = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = v.sklo(30)
            setPadding(v.px(60), v.px(50), v.px(60), v.px(50))
            addView(kartaJmeno)
            addView(duvod, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = v.px(14); bottomMargin = v.px(16) })
            for (m in moznosti) addView(m, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = v.px(18) })
            visibility = View.GONE
        }

        setContentView(FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(platno, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(panel, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM))
            addView(karta, FrameLayout.LayoutParams(v.px(900), WRAP_CONTENT, Gravity.CENTER))
            addView(seznam, FrameLayout.LayoutParams(v.px(620), MATCH_PARENT, Gravity.START))
        })
    }

    /**
     * Přehrávač žije, jen dokud je obrazovka navrchu. Plocha, na kterou se člověk vrací, si svoje video otevírá dřív,
     * než tahle obrazovka úplně zmizí. Kdyby se čekalo až na zmizení, potkaly by se na chvíli dva přehrávače.
     */
    override fun onResume() { super.onResume(); videt = true; seznamOtevreny = false; pust(kolikata, hned = true); tik.run() }

    /** I tlačítko Domů: po odchodu nesmí hrát zvuk, nic se stahovat ani zůstat viset dotaz na ČT. */
    override fun onPause() {
        videt = false; cislo++; ceka = false
        dotaz?.zrus()
        hodiny.removeCallbacksAndMessages(null)
        zavri()
        super.onPause()
    }

    override fun onKeyDown(k: Int, e: KeyEvent): Boolean {
        val n = Tv.STANICE.size
        val ok = k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER
        val krok = when (k) { KeyEvent.KEYCODE_DPAD_UP -> -1; KeyEvent.KEYCODE_DPAD_DOWN -> 1; else -> 0 }
        // Přidržené OK je pořád jeden stisk. Jinak by seznam otevřel a hned v něm něco potvrdil. Šipky se opakují dál.
        if (ok && e.repeatCount > 0) return true
        when {
            seznamOtevreny -> when {
                krok != 0 -> { vybrana = (vybrana + krok + n) % n; kresli() }
                // OK na stanici, která už hraje, seznam jen schová. Vysílání se kvůli tomu nepřerušuje.
                ok -> { seznamOtevreny = false; if (vybrana != kolikata || nejde != null) pust(vybrana, hned = true) else pripomen() }
                else -> return super.onKeyDown(k, e)
            }
            nejde != null -> when {
                krok != 0 -> { volba = (volba + krok + MOZNOSTI.size) % MOZNOSTI.size; kresli() }
                ok -> if (volba == 0) pust(kolikata, hned = true) else otevriSeznam()
                else -> return super.onKeyDown(k, e)
            }
            krok != 0 -> pust(kolikata + krok)
            ok -> otevriSeznam()
            // Doleva a doprava jen připomenou, co hraje a kolik je hodin.
            k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT -> pripomen()
            else -> return super.onKeyDown(k, e)
        }
        return true
    }

    /** Zpět schová nejdřív seznam, teprve potom se vrací na plochu. */
    override fun onBackPressed() {
        if (seznamOtevreny) { seznamOtevreny = false; kresli() } else @Suppress("DEPRECATION") super.onBackPressed()
    }

    private fun otevriSeznam() { vybrana = kolikata; seznamOtevreny = true; kresli() }

    private fun pripomen() {
        if (hraje) { panelDo = SystemClock.elapsedRealtime() + panelMs; hodiny.removeCallbacks(schovej); hodiny.postDelayed(schovej, panelMs + 50) }
        kresli()
    }

    private fun pust(i: Int, hned: Boolean = false) {
        kolikata = (i + Tv.STANICE.size) % Tv.STANICE.size
        cislo++
        // Novou volbu spouští jen její vlastní časovač. Čekání z předchozí volby už neplatí, jinak by se zeptala dvakrát.
        ceka = false
        zavri()
        nejde = null; hraje = false; volba = 0
        kresli()
        hodiny.removeCallbacks(nacteni)
        hodiny.postDelayed(nacteni, if (hned) 0 else odkladMs)
    }

    private fun nacti() {
        // Starý dotaz se zruší a na poslední volbu se zeptá, až opravdu skončí. Dva vedle sebe neběží nikdy.
        dotaz?.let { ceka = true; it.zrus(); return }
        val moje = cislo
        val s = Tv.STANICE[kolikata]
        val c = applicationContext
        val d = Tv.Dotaz()
        dotaz = d
        d.spust {
            val v: Any = try { Tv.vysilani(c, s, d) } catch (e: Exception) { e }
            runOnUiThread {
                if (dotaz === d) dotaz = null
                if (ceka) { ceka = false; hodiny.removeCallbacks(nacteni); if (videt) nacti() }
                else if (moje == cislo) { if (v is Tv.Vysilani) hraj(v, moje) else chyba(Tv.proc(v as Exception)) }
            }
        }
    }

    private fun hraj(v: Tv.Vysilani, moje: Int) {
        // Ochrana se neobchází.
        if (v.chranene) return chyba("ČT tenhle přenos pouští jen chráněně a to Kino neumí")
        // Hrát smí jen jeden. Kdyby tu nějaký zbyl, napřed se uvolní.
        zavri()
        vzniklo++
        hlas?.invoke("tv+")
        val exo = ExoPlayer.Builder(this, DefaultRenderersFactory(this).setEnableDecoderFallback(true))
            // Výchozí zásoba je na 2 GB paměti projektoru zbytečně velká.
            .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(10_000, 30_000, 1_500, 3_000).setTargetBufferBytes(48 * 1024 * 1024).setPrioritizeTimeOverSizeThresholds(false).build())
            .setBandwidthMeter(Tv.meric(this))
            .build()
        exo.addListener(object : Player.Listener {
            override fun onRenderedFirstFrame() { if (moje == cislo) naladeno() }
            override fun onIsPlayingChanged(ano: Boolean) { if (ano && moje == cislo) naladeno() }
            override fun onPlaybackStateChanged(s: Int) { if (s == Player.STATE_ENDED && moje == cislo) poChybe("přenos skončil") }
            override fun onPlayerError(e: PlaybackException) { if (moje == cislo) poChybe(Tv.proc(e)) }
        })
        exo.setMediaItem(MediaItem.Builder().setUri(v.adresa).apply { if (v.hls) setMimeType(MimeTypes.APPLICATION_M3U8) }.build())
        exo.setVideoSurfaceView(platno)
        exo.playWhenReady = true
        exo.prepare()
        p = exo
    }

    private fun naladeno() {
        if (hraje) return
        hraje = true
        // Naposledy sledovaná je ta, která opravdu hrála, ne ta, kolem které se jen prošlo.
        Volby(this).tvStanice = Tv.STANICE[kolikata].id
        pripomen()
    }

    /**
     * Přehrávač spadl. Adresa vysílání platí jen chvíli a živý přenos se umí zadrhnout, proto se jednou zeptá ČT znovu
     * sám. Podruhé krátce po sobě už ne: to by se točilo dokola a člověk by neviděl proč.
     */
    private fun poChybe(proc: String) {
        val ted = SystemClock.elapsedRealtime()
        if (opraveno != 0L && ted - opraveno < opravaMs) return chyba(proc)
        opraveno = ted
        cislo++
        zavri()
        hraje = false
        kresli()
        hodiny.removeCallbacks(nacteni)
        hodiny.post(nacteni)
    }

    private fun chyba(proc: String) { zavri(); hraje = false; nejde = proc.replaceFirstChar { it.uppercase() }; volba = 0; kresli() }

    private fun zavri() { p?.let { it.release(); uvolneno++; hlas?.invoke("tv-") }; p = null }

    private fun ramecek(vybrane: Boolean) = GradientDrawable().apply {
        cornerRadius = vzhled.px(20).toFloat()
        setColor(if (vybrane) 0xF22B3543.toInt() else 0xD91F2630.toInt())
        if (vybrane) setStroke(vzhled.px(4), Vzhled.JANTAR)
    }

    private fun kresli() {
        val s = Tv.STANICE[kolikata]
        val chyba = nejde
        jmeno.text = s.jmeno
        cas.text = SimpleDateFormat("H:mm", Locale.ROOT).format(Date())
        podJmenem.text = if (hraje) "OK stanice      ▲ ▼ přepnout" else "Ladím…"
        // Pruh je vidět, dokud se ladí, a pak ještě chvíli. Přes seznam ani přes chybu se nekreslí.
        panel.visibility = if (chyba == null && !seznamOtevreny && (!hraje || SystemClock.elapsedRealtime() < panelDo)) View.VISIBLE else View.GONE

        seznam.visibility = if (seznamOtevreny) View.VISIBLE else View.GONE
        for (i in radky.indices) {
            radky[i].background = ramecek(i == vybrana)
            podRadkem[i].text = when { i != kolikata -> ""; chyba != null -> "nejde naladit"; hraje -> "právě hraje"; else -> "ladí se" }
        }

        karta.visibility = if (chyba != null && !seznamOtevreny) View.VISIBLE else View.GONE
        kartaJmeno.text = s.jmeno
        duvod.text = chyba.orEmpty()
        for (i in moznosti.indices) moznosti[i].background = ramecek(i == volba)
    }
}
