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
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer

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
 */
@OptIn(UnstableApi::class)
internal class PlynulyPrehravac(c: Context, v: Uri, platno: Surface, seZvukem: Boolean, u: Prehravac.Udalosti) : Prehravac {
    private val p = ExoPlayer.Builder(c, DefaultRenderersFactory(c).setEnableDecoderFallback(true))
        // Výchozí zásoba je přes 100 MB a na to projektor nemá paměť. Video je na disku, stačí pár vteřin.
        .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(4_000, 10_000, 250, 500).setTargetBufferBytes(24 * 1024 * 1024).setPrioritizeTimeOverSizeThresholds(false).build())
        .build()

    /** Pro zkoušky: kdy šel který snímek na plátno, v nanosekundách. */
    internal var naSnimek: ((Long) -> Unit)? = null
    internal val maZvuk get() = p.audioFormat != null

    init {
        if (!seZvukem) p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true).build()
        p.videoScalingMode = C.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING
        p.setVideoFrameMetadataListener { _, kdy, _, _ -> naSnimek?.invoke(kdy) }
        p.addListener(object : Player.Listener {
            private var pripraveno = false
            override fun onPlaybackStateChanged(s: Int) {
                if (s == Player.STATE_READY && !pripraveno) { pripraveno = true; u.pripraveno() }
                if (s == Player.STATE_ENDED) u.dohralo()
            }
            override fun onRenderedFirstFrame() = u.videt()
            override fun onPlayerError(e: PlaybackException) = u.chyba(false)
        })
        p.addAnalyticsListener(object : androidx.media3.exoplayer.analytics.AnalyticsListener {
            fun l(t: String) { android.util.Log.w("FukiKino", "  @${android.os.SystemClock.uptimeMillis() % 100000} $t") }
            override fun onVideoDecoderInitialized(e: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, n: String, a: Long, b: Long) = l("video dekoder $n $b ms")
            override fun onAudioDecoderInitialized(e: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, n: String, a: Long, b: Long) = l("audio dekoder $n $b ms")
            override fun onAudioUnderrun(e: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, n: Int, a: Long, b: Long) = l("audio podteklo $b ms")
            override fun onPlaybackStateChanged(e: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, s: Int) = l("stav $s")
            override fun onPositionDiscontinuity(e: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, a: Player.PositionInfo, b: Player.PositionInfo, r: Int) = l("kolo ${a.positionMs}->${b.positionMs}")
            override fun onDroppedVideoFrames(e: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, n: Int, ms: Long) = l("zahozeno $n")
        })
        p.setVideoSurface(platno)
        p.setMediaItem(MediaItem.fromUri(v))
        p.playWhenReady = true
        p.prepare()
    }

    override val hraje get() = p.isPlaying
    override val delka get() = p.duration.let { if (it == C.TIME_UNSET) 0 else it }
    override var opakuj: Boolean
        get() = p.repeatMode == Player.REPEAT_MODE_ONE
        set(ano) { p.repeatMode = if (ano) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF }
    override var hlasitost: Float
        get() = p.volume
        set(h) { p.volume = h }
    override fun konec() = p.release()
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
            p.setOnErrorListener { _, co, _ -> u.chyba(co == MediaPlayer.MEDIA_ERROR_SERVER_DIED); true }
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
