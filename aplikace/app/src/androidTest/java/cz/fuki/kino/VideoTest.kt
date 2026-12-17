package cz.fuki.kino
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
@RunWith(AndroidJUnit4::class)
class VideoTest {
    private val i = InstrumentationRegistry.getInstrumentation(); private val c = i.targetContext
    @Test fun stridaAMeniPodleListku() {
        i.setInTouchMode(false)
        for (p in listOf("volby", "pojistka", "kino")) c.getSharedPreferences(p, Context.MODE_PRIVATE).edit().clear().commit()
        val s = Kino.slozka(c)
        Seznam(s).uloz(listOf("More", "Dest", "Kinosal", "Tunel").map { j -> "$j.000000000000.mp4".also { File(s, it).writeBytes(File("/data/local/tmp/fuki-videa/$j.mp4").readBytes()) } } + File(s, "Vadne.000000000000.mp4").apply { writeText("nic") }.name)
        c.getSharedPreferences("kino", Context.MODE_PRIVATE).edit().putString("karty", JSONObject(mapOf("complexappandroid" to "Kinosal", "hdmi3" to "Tunel")).toString()).commit()
        Volby(c).stridani = 0; PlochaTest.bezKontrol(c)
        val p = i.startActivitySync(Intent(c, Plocha::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as Plocha
        fun hraje(): String? { var v: String? = null; i.runOnMainSync { v = p.video.hraje?.let { Video.popis(it.lastPathSegment!!) } }; return v }
        fun cekej(co: String, s: Int = 12) { val k = SystemClock.uptimeMillis() + s * 1000; while (hraje() != co) { assertTrue("ceka $co, hraje ${hraje()}", SystemClock.uptimeMillis() < k); SystemClock.sleep(100) }; android.util.Log.w("FukiKino", "hraje $co") }
        // Poradi: More, Dest, Kinosal, Tunel, (Vadne). Listky: Plex=Kinosal, Xbox=Tunel, Aplikace a Nastaveni nic.
        cekej("Kinosal"); cekej("Tunel"); cekej("More"); cekej("Dest"); cekej("Kinosal")
        i.sendKeyDownUpSync(22); cekej("Tunel"); cekej("More")
        val pred = hraje(); i.sendKeyDownUpSync(22); SystemClock.sleep(900); assertTrue("listek bez videa nic neprerusi", hraje() == pred || hraje() == "Dest" || hraje() == null)
        cekej("Dest"); cekej("Kinosal")
        i.runOnMainSync { p.video.stridani = 10 }; cekej("Kinosal"); val od = SystemClock.uptimeMillis()
        SystemClock.sleep(7000); assertEquals("kratke video se 10 s opakuje", "Kinosal", hraje()); cekej("Tunel", 8)
        val po = SystemClock.uptimeMillis() - od; android.util.Log.w("FukiKino", "zmena po $po ms"); assertTrue("$po", po in 8000..14000)
        i.startActivitySync(Intent(c, Obrazovka::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); SystemClock.sleep(2500); assertNull("na pozadi nehraje", hraje())
        i.runOnMainSync { p.finish() }
    }
}
