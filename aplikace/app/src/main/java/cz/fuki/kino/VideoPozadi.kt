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
    internal val platno = SurfaceView(c)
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
    /**
     * Video, které si Fuki pustil z nastavení (Přehrát na ploše). Zahraje jednou celé, i když je vypnuté a ve střídání
     * není, a pak se plocha vrátí k povoleným videím. Není to video lístku: to se opakuje, dokud lístek platí.
     */
    internal var ukazka: Uri? = null
        private set
    /** Nové video je právě vidět. Podle něj má plocha barvu, viz [Promitani]. */
    internal var videtVideo: (Uri) -> Unit = {}
    private var vadnych = 0
    private var hrajeUri: Uri? = null
    private val dalsi = Runnable { vystridej() }
    private var restartu = 0

    /** Vteřiny na jedno video, 0 = až dohraje. */
    var stridani = 300
        set(v) { if (field != v) { field = v; if (prehravac != null) naplanuj() } }

    /** Další video se vybírá náhodně místo popořadě. Platí od příštího střídání. */
    var nahodne = false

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
            if (v) { hodiny.removeCallbacksAndMessages(null); tma.animate().cancel(); tma.alpha = 1f; zavri() } else otevri(coHrat())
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
        // Video k lístku patřilo ke starému seznamu. Jestli ještě existuje, plocha ho při výběru lístku nahlásí znovu.
        scena = null
        // Rozehraná ukázka z nastavení dohraje, i když ve střídání není. Nový seznam si pak vezme [poUkazce].
        if (ukazka != null) return
        pust(v.firstOrNull { it == hrajeUri } ?: v.firstOrNull { jmeno(it) == jmeno(hrajeUri) } ?: v.firstOrNull())
    }

    /** Video k vybranému lístku. Null = lístek žádné nemá, nic se nemění. */
    fun scena(v: Uri?) {
        if (v == scena) return
        scena = v
        if (v != null) pust(v)
    }

    /** Jednou přehraje [v], ať je ve střídání, nebo ne. Viz [ukazka]. */
    fun ukazka(v: Uri) {
        ukazka = v
        // Stejné video už může hrát jako běžné a opakovat se. Ukázka začíná znovu od začátku a hraje jednou.
        if (v == hrajeUri) { zavri(); hrajeUri = null }
        pust(v)
    }

    /** Ukázka dohrála nebo nešla přehrát. Hraje se dál, co je povolené; když není nic, zůstane klidné pozadí. */
    private fun poUkazce() {
        val dal = dalsi(videa, hrajeUri, nahodne, kostka)
        ukazka = null
        zavri(); hrajeUri = null
        if (dal == null) { tma.animate().cancel(); tma.animate().alpha(1f).setDuration(350).start() } else pust(dal)
    }

    /** Co pustit po probuzení nebo s novým plátnem. Jen to, co se ještě hrát smí: video ze seznamu, platné video lístku nebo rozehraná ukázka. */
    private fun coHrat(): Uri? = listOfNotNull(hrajeUri, scena).firstOrNull { it in videa || it == scena || it == ukazka } ?: videa.firstOrNull()

    private fun jmeno(u: Uri?) = u?.lastPathSegment?.let(Video::popis)
    private fun nasledujici(): Uri? = dalsi(videa, hrajeUri, nahodne, kostka)
    private fun posun() { if (videa.size > 1) pust(nasledujici()) }

    private fun pust(v: Uri?) {
        hodiny.removeCallbacks(dalsi)
        if (v == hrajeUri && prehravac != null) return naplanuj()
        // Odložený pokus o staré video už neplatí.
        hodiny.removeCallbacksAndMessages(CEKA)
        tma.animate().cancel()
        tma.animate().alpha(1f).setDuration(if (prehravac == null) 0 else 350).withEndAction { otevri(v) }.start()
    }

    private fun za(ms: Long, znacka: Any, co: () -> Unit) = hodiny.postAtTime({ co() }, znacka, android.os.SystemClock.uptimeMillis() + ms)

    private fun otevri(v: Uri?) {
        zavri()
        if (v != hrajeUri) restartu = 0
        // Cokoli jiného ukázku končí: lístek, nový seznam i další video.
        if (v != ukazka) ukazka = null
        hrajeUri = v
        if (v == null || !hotovePlatno || stoji) return
        val plynuly = plynule && v !in neplynula
        // Pozdní hlášení zavřeného přehrávače se k novému videu nesmí dostat.
        val u = object : Prehravac.Udalosti {
            var platne = true
            override fun pripraveno() { if (platne) naplanuj() }
            override fun videt() {
                if (!platne) return
                hodiny.removeCallbacksAndMessages(SNIMEK)
                tma.animate().alpha(0f).setDuration(700).start()
                videtVideo(v)
                // První snímek nestačí. V pořádku je video, až když chvíli vydrží hrát.
                za(stabilniMs, STABILNI) { vadnych = 0; restartu = 0 }
            }
            override fun dohralo() { if (platne) { vadnych = 0; restartu = 0; if (v == ukazka) poUkazce() else posun() } }
            override fun chyba(spadlAndroid: Boolean) {
                if (!platne) return
                // Spadl přehrávač Androidu, ne video. Za chvíli se sám zvedne, ale donekonečna se to nezkouší.
                if (spadlAndroid && restartu++ < RESTARTU) { zavri(); tma.animate().alpha(1f).setDuration(350).start(); za(restartMs, CEKA) { otevri(v) } }
                else if (plynuly && !spadlAndroid) naZakladni(v)
                else vadne()
            }
        }
        zneplatni = { u.platne = false }
        prehravac = try { tovarna?.invoke(v, plynuly, u) ?: if (plynuly) PlynulyPrehravac(context, v, platno.holder.surface, zvuk > 0, u) else ZakladniPrehravac(context, v, platno.holder, u) }
            catch (e: RuntimeException) { android.util.Log.w("FukiKino", "přehrávač: ${e.javaClass.simpleName}"); null }
        if (prehravac == null) return if (plynuly) naZakladni(v) else vadne()
        prehravac?.hlasitost = cil()
        // Přehrávač, který mlčí a nic neukáže, nesmí nechat plochu černou.
        za(snimekMs, SNIMEK) { if (plynuly) naZakladni(v) else vadne() }
    }

    /** Plynulý přehrávač videu nerozumí, nebo hraje, ale na plátně nic není. Zkusí to ten v Androidu, už napořád. */
    private fun naZakladni(v: Uri) { android.util.Log.w("FukiKino", "základní přehrávač pro ${v.lastPathSegment}"); neplynula += v; otevri(v) }

    /** Krátké video se opakuje, dokud neuplyne doba střídání, a to poslední kolo dohraje. Při střídání „až dohraje“ se opakuje, jen když není další. */
    private fun naplanuj() {
        hodiny.removeCallbacks(dalsi)
        // Ukázka hraje jednou a celá, bez opakování i bez časovače. Co bude po ní, řeší [poUkazce].
        if (hrajeUri != null && hrajeUri == ukazka) { prehravac?.opakuj = false; return }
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
        // Ukázka, která nejde přehrát, se nezkouší znovu.
        if (hrajeUri != null && hrajeUri == ukazka) return poUkazce()
        zavri()
        // Když nejde žádné, zůstane klidné tmavé pozadí a zkusí se to znovu za minutu. Po chybě se jde popořadě, i když
        // se jinak losuje: los by mohl přeskakovat mezi dvěma vadnými a na jediné dobré nikdy nedošel.
        if (++vadnych <= videa.size) otevri(poNem(videa, hrajeUri))
        else { hrajeUri = null; za(60_000, CEKA) { vadnych = 0; otevri(videa.firstOrNull()) } }
    }

    /** Zavře přehrávač a zruší všechno, co na něj čekalo: hlídání prvního snímku i odložený nový pokus. */
    private fun zavri() {
        for (z in listOf(SNIMEK, STABILNI, CEKA)) hodiny.removeCallbacksAndMessages(z)
        ladeni?.cancel(); zneplatni(); prehravac?.konec(); prehravac = null
    }

    override fun surfaceCreated(h: SurfaceHolder) { hotovePlatno = true; tma.alpha = 1f; otevri(coHrat()) }
    override fun surfaceChanged(h: SurfaceHolder, f: Int, s: Int, v: Int) = Unit
    override fun surfaceDestroyed(h: SurfaceHolder) { hotovePlatno = false; hodiny.removeCallbacksAndMessages(null); zavri() }

    companion object {
        private val SNIMEK = Any()
        private val STABILNI = Any()
        private val CEKA = Any()
        /** Kolikrát se po pádu přehrávače Androidu zkusí stejné video. */
        private const val RESTARTU = 3
        // Zkoušky si časy zkracují a místo skutečného přehrávače dosazují vlastní.
        internal var snimekMs = 10_000L
        internal var restartMs = 3_000L
        internal var stabilniMs = 3_000L
        internal var tovarna: ((Uri, Boolean, Prehravac.Udalosti) -> Prehravac)? = null
        /** Los pro náhodné pořadí: dostane počet možností, vrátí jednu. Zkoušky si dosadí pevný. */
        internal var kostka: (Int) -> Int = { kotlin.random.Random.nextInt(it) }
        /** Další v pořadí, po posledním zase první. */
        internal fun <T> poNem(vse: List<T>, hraje: T?): T? = if (vse.isEmpty()) null else vse[(vse.indexOf(hraje) + 1) % vse.size]

        /**
         * Co hraje po [hraje]. Popořadě, nebo [nahodne]: kterékoli jiné, nikdy totéž dvakrát za sebou. Se dvěma videi
         * je to totéž jako popořadě. [kostka] dostane počet možností a vrátí jednu z nich.
         */
        internal fun <T> dalsi(vse: List<T>, hraje: T?, nahodne: Boolean, kostka: (Int) -> Int = { kotlin.random.Random.nextInt(it) }): T? {
            val jine = vse.filter { it != hraje }
            return if (!nahodne || jine.size < 2 || hraje !in vse) poNem(vse, hraje) else jine[kostka(jine.size).coerceIn(0, jine.size - 1)]
        }
    }
}
