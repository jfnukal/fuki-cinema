package cz.fuki.kino
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
@RunWith(AndroidJUnit4::class)
class SmyckaTest {
    private val i = InstrumentationRegistry.getInstrumentation(); private val c = i.targetContext
    @Test fun a() { PlochaTest.bezKontrol(c); for (zvuk in listOf(0, 100, 0, 100)) {
        c.getSharedPreferences("pojistka", Context.MODE_PRIVATE).edit().clear().commit()
        val s = Kino.slozka(c).apply { mkdirs() }; File(s, "Klip.000000000000.mp4").let { if (!it.exists()) Klip.vyrob(it, 2) }; Seznam(s).uloz(listOf("Klip.000000000000.mp4")); Volby(c).zvuk = zvuk; Volby(c).vanoce = false
        android.util.Log.w("FukiKino", "== zvuk $zvuk")
        val p = i.startActivitySync(Intent(c, Plocha::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as Plocha
        SystemClock.sleep(7000)
        var h: PlynulyPrehravac? = null; val k = java.util.Collections.synchronizedList(ArrayList<Pair<Long, Long>>())
        i.runOnMainSync { h = p.video.prehravac as? PlynulyPrehravac; h?.naSnimek = { k += it to SystemClock.uptimeMillis() % 100000 } }
        SystemClock.sleep(8000)
        val t = synchronized(k) { k.toList() }
        var o = 0L; var m = false; i.runOnMainSync { o = h!!.rozdil(); m = h!!.maZvuk }; android.util.Log.w("FukiKino", "zvuk $zvuk (rozdil $o ms, hraje zvuk $m): ${t.size} snimku, mezery " + t.zipWithNext { a, b -> (b.first - a.first) / 1_000_000 to a.second }.filter { it.first > 80 }.joinToString { "${it.first} ms @${it.second}" })
        i.runOnMainSync { p.finish() }; SystemClock.sleep(1500)
    } }
}
