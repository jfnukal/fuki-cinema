package cz.fuki.kino

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.sin

/** Krátké video se zvukem, vyrobené přímo v zařízení. Videa do gitu nepatří. */
object Klip {
    private const val SNIMKU = 24
    private const val HZ = 44_100
    private class Stopa(val format: MediaFormat, val kusy: List<Pair<ByteArray, MediaCodec.BufferInfo>>)

    fun vyrob(kam: File, vterin: Int) {
        val obraz = zakoduj(MediaFormat.createVideoFormat("video/avc", 320, 240).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_BIT_RATE, 500_000); setInteger(MediaFormat.KEY_FRAME_RATE, SNIMKU); setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }, vterin * SNIMKU, { it * 1_000_000L / SNIMKU }) { k, i, n ->
            k.getInputImage(i)!!.planes.forEachIndexed { r, p -> p.buffer.let { b -> while (b.hasRemaining()) b.put(if (r == 0) (40 + n * 4 % 180).toByte() else 128.toByte()) } }
            320 * 240 * 3 / 2
        }
        val zvuk = zvuk(vterin)
        MediaMuxer(kam.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4).apply {
            val s = listOf(obraz, zvuk).map { addTrack(it.format) to it }
            start()
            for ((t, x) in s) for ((d, info) in x.kusy) writeSampleData(t, ByteBuffer.wrap(d), info)
            stop(); release()
        }
    }

    private fun zvuk(vterin: Int): Stopa {
        val kus = 1_024
        return zakoduj(MediaFormat.createAudioFormat("audio/mp4a-latm", HZ, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC); setInteger(MediaFormat.KEY_BIT_RATE, 64_000)
        }, vterin * HZ / kus, { it * kus * 1_000_000L / HZ }) { k, i, n ->
            val b: ByteBuffer = k.getInputBuffer(i)!!.order(java.nio.ByteOrder.nativeOrder())
            b.clear(); for (x in 0 until kus) b.putShort((8_000 * sin(2 * PI * 440 * (n * kus + x) / HZ)).toInt().toShort())
            kus * 2
        }
    }

    /**
     * Krátké vysílání ve stejném tvaru, jaký posílá televize (HLS): seznam a jeden úsek zvuku. Vrací soubor se seznamem.
     * Obraz v něm není. Úsek s obrazem by potřeboval jiné balení, než jaké Android umí vyrobit.
     */
    fun vyrobHls(slozka: File, vterin: Int): File {
        slozka.mkdirs()
        File(slozka, "zvuk.aac").outputStream().use { ven ->
            for ((d, _) in zvuk(vterin).kusy) {
                val n = d.size + 7
                // Hlavička ADTS: AAC LC, 44,1 kHz, jeden kanál.
                ven.write(byteArrayOf(0xFF.toByte(), 0xF1.toByte(), 0x50, (0x40 or (n shr 11)).toByte(), (n shr 3).toByte(), (((n and 7) shl 5) or 0x1F).toByte(), 0xFC.toByte()))
                ven.write(d)
            }
        }
        return File(slozka, "zvuk.m3u8").apply { writeText("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:$vterin\n#EXT-X-MEDIA-SEQUENCE:0\n#EXTINF:$vterin.0,\nzvuk.aac\n#EXT-X-ENDLIST\n") }
    }

    private fun zakoduj(f: MediaFormat, kolik: Int, cas: (Int) -> Long, napln: (MediaCodec, Int, Int) -> Int): Stopa {
        val k = MediaCodec.createEncoderByType(f.getString(MediaFormat.KEY_MIME)!!)
        k.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE); k.start()
        val v = ArrayList<Pair<ByteArray, MediaCodec.BufferInfo>>()
        var format: MediaFormat? = null
        var n = 0
        while (true) {
            if (n <= kolik) k.dequeueInputBuffer(10_000).let { i -> if (i >= 0) {
                if (n == kolik) k.queueInputBuffer(i, 0, 0, cas(n), MediaCodec.BUFFER_FLAG_END_OF_STREAM) else k.queueInputBuffer(i, 0, napln(k, i, n), cas(n), 0)
                n++
            } }
            val info = MediaCodec.BufferInfo()
            val o = k.dequeueOutputBuffer(info, 10_000)
            if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) format = k.outputFormat
            if (o < 0) continue
            if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                val d = ByteArray(info.size); k.getOutputBuffer(o)!!.apply { position(info.offset); get(d) }
                v += d to MediaCodec.BufferInfo().apply { set(0, d.size, info.presentationTimeUs, info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME) }
            }
            k.releaseOutputBuffer(o, false)
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
        }
        k.stop(); k.release()
        return Stopa(format!!, v)
    }
}
