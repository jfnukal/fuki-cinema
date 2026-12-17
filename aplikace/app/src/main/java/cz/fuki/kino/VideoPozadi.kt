package cz.fuki.kino

import android.animation.ValueAnimator
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.widget.FrameLayout
import java.util.concurrent.TimeUnit

/**
 * Videa za plochou. Střídají se všechna dokola. Lístek jen vybere, které se pustí hned, střídání pak pokračuje od něj.
 * Vadné video se přeskočí, výměna jde přes tmavé pozadí. Zvuk hraje, jen když ho video má a Fuki je u lístků, viz [ticho].
 */
class VideoPozadi(c: Context) : FrameLayout(c), SurfaceHolder.Callback {
    private val platno = SurfaceView(c)
    private val tma = View(c).apply { setBackgroundResource(R.drawable.nahradni) }
    private val hodiny = Handler(Looper.getMainLooper())
    internal var prehravac: Prehravac? = null
        private set
    private var zneplatni: () -> Unit = {}
    private val neplynula = HashSet<Uri>()
    private var ladeni: ValueAnimator? = null
    private var hotovePlatno = false
    private var videa: List<Uri> = emptyList()
    internal var scena: Uri? = null
        private set
    private var vadnych = 0
    private var hrajeUri: Uri? = null
    private val dalsi = Runnable { vystridej() }
    private val cerno = Runnable { hrajeUri?.let(::naZakladni) }

    /** Vteřiny na jedno video, 0 = až dohraje. */
    var stridani = 300
        set(v) { if (field != v) { field = v; if (prehravac != null) naplanuj() } }

    /** Opakování bez zaseknutí, viz [PlynulyPrehravac]. */
    var plynule = true
        set(v) { if (field != v) { field = v; neplynula.clear(); znovu() } }

    /** Hlasitost videí v procentech, 0 = vypnuto. */
    var zvuk = 0
        set(v) { if (field != v) { val stopa = (field > 0) != (v > 0); field = v; if (stopa) znovu() else doladZvuk() } }

    /** Klidová obrazovka a procházení filmů jsou bez zvuku. */
    var ticho = false
        set(v) { if (field != v) { field = v; doladZvuk() } }

    /** Obraz je zhasnutý: nic se nepřehrává ani nedekóduje. */
    var stoji = false
        set(v) {
            if (field == v) return
            field = v
            if (v) { hodiny.removeCallbacksAndMessages(null); tma.animate().cancel(); tma.alpha = 1f; zavri() } else otevri(hrajeUri ?: scena ?: videa.firstOrNull())
        }

    private fun znovu() { if (prehravac != null) { tma.alpha = 1f; otevri(hrajeUri) } }

    /** Pro zkoušky a pro ladění: co právě opravdu hraje. */
    val hraje: Uri? get() = hrajeUri?.takeIf { prehravac?.hraje == true }

    init {
        addView(platno); addView(tma)
        platno.holder.addCallback(this)
    }

    /** Stejný seznam nic nepřeruší. V novém hraje dál totéž video, když v něm je, třeba i v nové verzi. */
    fun nastav(v: List<Uri>) {
        if (v == videa) return
        videa = v; vadnych = 0
        pust(v.firstOrNull { it == hrajeUri } ?: v.firstOrNull { jmeno(it) == jmeno(hrajeUri) } ?: v.firstOrNull())
    }

    /** Video k vybranému lístku. Null = lístek žádné nemá, nic se nemění. */
    fun scena(v: Uri?) {
        if (v == scena) return
        scena = v
        if (v != null) pust(v)
    }

    private fun jmeno(u: Uri?) = u?.lastPathSegment?.let(Video::popis)
    private fun nasledujici(): Uri? = poNem(videa, hrajeUri)
    private fun posun() { if (videa.size > 1) pust(nasledujici()) }

    private fun pust(v: Uri?) {
        hodiny.removeCallbacks(dalsi)
        if (v == hrajeUri && prehravac != null) return naplanuj()
        tma.animate().cancel()
        tma.animate().alpha(1f).setDuration(if (prehravac == null) 0 else 350).withEndAction { otevri(v) }.start()
    }

    private fun otevri(v: Uri?) {
        zavri()
        hrajeUri = v
        if (v == null || !hotovePlatno || stoji) return
        val plynuly = plynule && v !in neplynula
        // Pozdní hlášení zavřeného přehrávače se k novému videu nesmí dostat.
        val u = object : Prehravac.Udalosti {
            var platne = true
            override fun pripraveno() { if (platne) naplanuj() }
            override fun videt() { if (platne) { vadnych = 0; hodiny.removeCallbacks(cerno); tma.animate().alpha(0f).setDuration(700).start() } }
            override fun dohralo() { if (platne) posun() }
            override fun chyba(spadlAndroid: Boolean) {
                if (!platne) return
                // Spadl přehrávač Androidu, ne video. Za chvíli se sám zvedne.
                if (spadlAndroid && vadnych++ < 5) { zavri(); tma.animate().alpha(1f).setDuration(350).start(); hodiny.postDelayed({ if (prehravac == null) otevri(v) }, 3_000) }
                else if (plynuly) naZakladni(v)
                else vadne()
            }
        }
        zneplatni = { u.platne = false }
        prehravac = try { if (plynuly) PlynulyPrehravac(context, v, platno.holder.surface, zvuk > 0, u) else ZakladniPrehravac(context, v, platno.holder, u) } catch (e: RuntimeException) { android.util.Log.w("FukiKino", "přehrávač: ${e.javaClass.simpleName}"); null }
        if (prehravac == null) return if (plynuly) naZakladni(v) else vadne()
        prehravac?.hlasitost = cil()
        if (plynuly) hodiny.postDelayed(cerno, 10_000)
    }

    /** Plynulý přehrávač videu nerozumí, nebo hraje, ale na plátně nic není. Zkusí to ten v Androidu, už napořád. */
    private fun naZakladni(v: Uri) { android.util.Log.w("FukiKino", "základní přehrávač pro ${v.lastPathSegment}"); neplynula += v; otevri(v) }

    /** Krátké video se opakuje, dokud neuplyne doba střídání, a to poslední kolo dohraje. Při střídání „až dohraje“ se opakuje, jen když není další. */
    private fun naplanuj() {
        hodiny.removeCallbacks(dalsi)
        val samo = videa.size < 2
        prehravac?.opakuj = samo || stridani > 0
        if (!samo && stridani > 0) hodiny.postDelayed(dalsi, TimeUnit.SECONDS.toMillis(stridani.toLong()))
    }

    private fun vystridej() {
        val p = prehravac ?: return
        if (videa.size > 1 && p.hraje && p.delka in 1 until stridani * 1_000L) p.opakuj = false else posun()
    }

    private fun cil() = if (ticho) 0f else zvuk / 100f
    private fun doladZvuk() {
        val p = prehravac ?: return
        ladeni?.cancel()
        ladeni = ValueAnimator.ofFloat(p.hlasitost, cil()).apply { duration = 600; addUpdateListener { if (prehravac === p) p.hlasitost = it.animatedValue as Float }; start() }
    }

    private fun vadne() {
        zavri()
        // Když nejde žádné, zůstane klidné tmavé pozadí a zkusí se to znovu za minutu.
        if (++vadnych <= videa.size) otevri(nasledujici())
        else { hrajeUri = null; hodiny.postDelayed({ vadnych = 0; if (prehravac == null) otevri(videa.firstOrNull()) }, 60_000) }
    }

    private fun zavri() { hodiny.removeCallbacks(cerno); ladeni?.cancel(); zneplatni(); prehravac?.konec(); prehravac = null }

    override fun surfaceCreated(h: SurfaceHolder) { hotovePlatno = true; tma.alpha = 1f; otevri(hrajeUri ?: scena ?: videa.firstOrNull()) }
    override fun surfaceChanged(h: SurfaceHolder, f: Int, s: Int, v: Int) = Unit
    override fun surfaceDestroyed(h: SurfaceHolder) { hotovePlatno = false; hodiny.removeCallbacksAndMessages(null); zavri() }

    companion object {
        /** Další v pořadí, po posledním zase první. */
        internal fun <T> poNem(vse: List<T>, hraje: T?): T? = if (vse.isEmpty()) null else vse[(vse.indexOf(hraje) + 1) % vse.size]
    }
}
