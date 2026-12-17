package cz.fuki.kino

import android.content.Context
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.Surface
import android.view.SurfaceHolder
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import kotlin.math.abs

/** Jedno video na pozadí. Všechno se volá z hlavního vlákna. */
internal interface Prehravac {
    val hraje: Boolean
    /** V milisekundách, 0 = zatím se neví. */
    val delka: Long
    var opakuj: Boolean
    /** 0 až 1. */
    var hlasitost: Float
    fun konec()

    interface Udalosti {
        fun pripraveno()
        /** Na plátně je první snímek. */
        fun videt()
        fun dohralo()
        /** [spadlAndroid] = nemůže za to video, jen se chvíli počká. */
        fun chyba(spadlAndroid: Boolean)
    }
}

/**
 * Opakuje bez zaseknutí: začátek dalšího kola má načtený dřív, než to předchozí skončí, a dekodér se mezi nimi nezastaví.
 * Běžný přehrávač Androidu se na konci vrací na začátek a obraz přitom na chvíli stojí.
 *
 * Zvuk má vlastní přehrávač. Kdyby se obraz řídil hodinami zvuku, jak je zvykem, Android 6 by ho při každém opakování
 * zastavil na čtvrt vteřiny: zvuk bývá o kousek kratší než obraz a jeho hodiny tam uskočí.
 */
@OptIn(UnstableApi::class)
internal class PlynulyPrehravac(private val c: Context, private val v: Uri, platno: Surface, private val seZvukem: Boolean, private val u: Prehravac.Udalosti) : Prehravac {
    private val p = exo(C.TRACK_TYPE_AUDIO, 24)
    private var zvuk: ExoPlayer? = null
    private val hodiny = Handler(Looper.getMainLooper())
    private val rovnani = object : Runnable { override fun run() { srovnej(); hodiny.postDelayed(this, SROVNAT) } }

    /** Pro zkoušky: kdy šel který snímek na plátno, v nanosekundách. */
    internal var naSnimek: ((Long) -> Unit)? = null
    internal val maZvuk get() = zvuk?.run { isPlaying && audioFormat != null } == true

    /** [bez] = stopa, kterou přehrávač nečte. Výchozí zásoba je přes 100 MB a na to projektor nemá paměť. Video je na disku, stačí pár vteřin. */
    private fun exo(bez: Int, mega: Int) = ExoPlayer.Builder(c, DefaultRenderersFactory(c).setEnableDecoderFallback(true))
        .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(4_000, 10_000, 250, 500).setTargetBufferBytes(mega * 1024 * 1024).setPrioritizeTimeOverSizeThresholds(false).build())
        .build().apply {
            trackSelectionParameters = trackSelectionParameters.buildUpon().setTrackTypeDisabled(bez, true).build()
            setMediaItem(MediaItem.fromUri(v))
        }

    init {
        p.videoScalingMode = C.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING
        p.setVideoFrameMetadataListener { _, kdy, _, _ -> naSnimek?.invoke(kdy) }
        p.addListener(object : Player.Listener {
            private var pripraveno = false
            override fun onPlaybackStateChanged(s: Int) {
                if (s == Player.STATE_READY && !pripraveno) { pripraveno = true; pridejZvuk(); u.pripraveno() }
                if (s == Player.STATE_ENDED) { konecZvuku(); u.dohralo() }
            }
            override fun onRenderedFirstFrame() = u.videt()
            override fun onPlayerError(e: PlaybackException) { android.util.Log.w("FukiKino", "plynulý přehrávač: ${e.errorCodeName}"); u.chyba(false) }
        })
        p.setVideoSurface(platno)
        p.playWhenReady = true
        p.prepare()
    }

    private fun pridejZvuk() {
        if (!seZvukem || p.currentTracks.groups.none { it.type == C.TRACK_TYPE_AUDIO }) return
        zvuk = exo(C.TRACK_TYPE_VIDEO, 2).apply {
            volume = hlasitost
            repeatMode = p.repeatMode
            // Vadný zvuk video nezastaví.
            addListener(object : Player.Listener { override fun onPlayerError(e: PlaybackException) = konecZvuku() })
            playWhenReady = true
            prepare()
        }
        hodiny.postDelayed(rovnani, 1_000)
    }

    private fun konecZvuku() { hodiny.removeCallbacks(rovnani); zvuk?.release(); zvuk = null }

    /** O kolik je zvuk napřed, v milisekundách. */
    internal fun rozdil(): Long { val z = zvuk ?: return 0; return rozdil(z.currentPosition, p.currentPosition, delka) }

    /** Malý rozdíl dožene neznatelnou změnou rychlosti zvuku, velký skokem. */
    private fun srovnej() {
        val z = zvuk?.takeIf { it.isPlaying } ?: return
        val o = rozdil()
        if (abs(o) > 400) { z.seekTo(p.currentPosition); z.playbackParameters = PlaybackParameters.DEFAULT }
        else (1 - o / 10_000f).coerceIn(.97f, 1.03f).let { z.playbackParameters = PlaybackParameters(it, it) }
    }

    override val hraje get() = p.isPlaying
    override val delka get() = p.duration.let { if (it == C.TIME_UNSET) 0 else it }
    override var opakuj: Boolean
        get() = p.repeatMode == Player.REPEAT_MODE_ONE
        set(ano) { p.repeatMode = if (ano) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF; zvuk?.repeatMode = p.repeatMode }
    override var hlasitost = 0f
        set(h) { field = h; zvuk?.volume = h }
    override fun konec() { konecZvuku(); p.release() }

    companion object {
        private const val SROVNAT = 5_000L

        /** Kratší cestou dokola: konec jednoho kola a začátek dalšího jsou vedle sebe. */
        internal fun rozdil(zvuk: Long, obraz: Long, delka: Long): Long {
            val o = zvuk - obraz
            return if (delka <= 0) o else if (o > delka / 2) o - delka else if (o < -delka / 2) o + delka else o
        }
    }
}

/** Přehrávač, který je v Androidu. Záloha, kdyby si plynulý s videem nebo projektorem nerozuměl. */
internal class ZakladniPrehravac(c: Context, v: Uri, platno: SurfaceHolder, u: Prehravac.Udalosti) : Prehravac {
    private val p = MediaPlayer()

    init {
        try {
            p.setDataSource(c, v)
            p.setDisplay(platno)
            p.setVolume(0f, 0f)
            p.setOnPreparedListener { it.setVideoScalingMode(MediaPlayer.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING); u.pripraveno(); it.start() }
            p.setOnInfoListener { _, co, _ -> if (co == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) u.videt(); false }
            p.setOnCompletionListener { u.dohralo() }
            p.setOnErrorListener { _, co, proc -> android.util.Log.w("FukiKino", "přehrávač Androidu: $co, $proc"); u.chyba(co == MediaPlayer.MEDIA_ERROR_SERVER_DIED); true }
            p.prepareAsync()
        } catch (e: Exception) {
            // Až bude hotový i ten, kdo přehrávač vyrábí.
            Handler(Looper.getMainLooper()).post { u.chyba(false) }
        }
    }

    private fun <T> zkus(jinak: T, co: () -> T) = try { co() } catch (e: IllegalStateException) { jinak }
    override val hraje get() = zkus(false) { p.isPlaying }
    override val delka get() = zkus(0L) { p.duration.toLong().coerceAtLeast(0) }
    override var opakuj = false
        set(ano) { field = ano; zkus(Unit) { p.isLooping = ano } }
    override var hlasitost = 0f
        set(h) { field = h; zkus(Unit) { p.setVolume(h, h) } }
    override fun konec() { p.setOnErrorListener(null); p.setOnCompletionListener(null); p.reset(); p.release() }
}
