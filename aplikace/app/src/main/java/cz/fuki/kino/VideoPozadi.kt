package cz.fuki.kino

import android.content.Context
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.widget.FrameLayout
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Videa za plochou. Střídají se všechna dokola. Lístek jen vybere, které se pustí hned, střídání pak pokračuje od něj.
 * Zvuk je vypnutý, vadné video se přeskočí, výměna jde přes tmavé pozadí.
 */
class VideoPozadi(c: Context) : FrameLayout(c), SurfaceHolder.Callback {
    private val platno = SurfaceView(c)
    private val tma = View(c).apply { setBackgroundResource(R.drawable.nahradni) }
    private val hodiny = Handler(Looper.getMainLooper())
    private var prehravac: MediaPlayer? = null
    private var hotovePlatno = false
    private var videa: List<Uri> = emptyList()
    internal var scena: Uri? = null
        private set
    private var vadnych = 0
    private var hrajeUri: Uri? = null
    private val dalsi = Runnable { posun() }

    /** Vteřiny na jedno video, 0 = až dohraje. */
    var stridani = 300
        set(v) { if (field != v) { field = v; if (prehravac != null) naplanuj() } }

    /** Pro zkoušky a pro ladění: co právě opravdu hraje. */
    val hraje: Uri? get() = hrajeUri?.takeIf { try { prehravac?.isPlaying == true } catch (e: IllegalStateException) { false } }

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
        if (v == null || !hotovePlatno) return
        val p = MediaPlayer()
        prehravac = p
        try {
            p.setDataSource(context, v)
            p.setDisplay(platno.holder)
            p.setVolume(0f, 0f)
            p.setOnPreparedListener {
                it.setVideoScalingMode(MediaPlayer.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING)
                naplanuj()
                it.start()
            }
            p.setOnInfoListener { _, co, _ ->
                if (co == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) { vadnych = 0; tma.animate().alpha(0f).setDuration(700).start() }
                false
            }
            p.setOnCompletionListener { posun() }
            p.setOnErrorListener { _, co, _ ->
                // Spadl přehrávač Androidu, ne video. Za chvíli se sám zvedne.
                if (co == MediaPlayer.MEDIA_ERROR_SERVER_DIED && vadnych++ < 5) { zavri(); tma.animate().alpha(1f).setDuration(350).start(); hodiny.postDelayed({ if (prehravac == null) otevri(v) }, 3_000) }
                else vadne()
                true
            }
            p.prepareAsync()
        } catch (e: IOException) { vadne() } catch (e: IllegalStateException) { vadne() } catch (e: IllegalArgumentException) { vadne() }
    }

    /** Video kratší než doba střídání se opakuje. Při střídání „až dohraje“ se opakuje, jen když není další. */
    private fun naplanuj() {
        hodiny.removeCallbacks(dalsi)
        val samo = videa.size < 2
        try { prehravac?.isLooping = samo || stridani > 0 } catch (e: IllegalStateException) { return }
        if (!samo && stridani > 0) hodiny.postDelayed(dalsi, TimeUnit.SECONDS.toMillis(stridani.toLong()))
    }

    private fun vadne() {
        zavri()
        // Když nejde žádné, zůstane klidné tmavé pozadí a zkusí se to znovu za minutu.
        if (++vadnych <= videa.size) otevri(nasledujici())
        else { hrajeUri = null; hodiny.postDelayed({ vadnych = 0; if (prehravac == null) otevri(videa.firstOrNull()) }, 60_000) }
    }

    private fun zavri() { prehravac?.let { it.setOnErrorListener(null); it.reset(); it.release() }; prehravac = null }

    override fun surfaceCreated(h: SurfaceHolder) { hotovePlatno = true; tma.alpha = 1f; otevri(hrajeUri ?: scena ?: videa.firstOrNull()) }
    override fun surfaceChanged(h: SurfaceHolder, f: Int, s: Int, v: Int) = Unit
    override fun surfaceDestroyed(h: SurfaceHolder) { hotovePlatno = false; hodiny.removeCallbacksAndMessages(null); zavri() }

    companion object {
        /** Další v pořadí, po posledním zase první. */
        internal fun <T> poNem(vse: List<T>, hraje: T?): T? = if (vse.isEmpty()) null else vse[(vse.indexOf(hraje) + 1) % vse.size]
    }
}
