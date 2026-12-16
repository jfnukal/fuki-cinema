package cz.fuki.kino
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
@RunWith(AndroidJUnit4::class)
class NaostroTest {
    private val c = InstrumentationRegistry.getInstrumentation().targetContext
    private val sit = Sit(c.resources.openRawResource(R.raw.koreny).use { it.readBytes().toString(Charsets.UTF_8) }, iSystemove = false)
    @Test fun plex() { val p = Plex(sit, Volby(c)); val k = p.novyKod(); println("KOD delka ${k.kod.length}"); assertEquals(4, k.kod.length); assertFalse(p.potvrzeno(k)) }
    @Test fun pocasi() { val p = Pocasi(sit); val m = p.najdi("Brno"); android.util.Log.w("FukiKino", "mesta $m"); android.util.Log.w("FukiKino", "stav ${p.ted(m.first().poloha)}") }
    @Test fun spatnyKlic() { val v = Volby(c); v.plexKlic = "neplatny"; try { Plex(sit, v).najdiServer(); fail() } catch (e: NeprihlasenException) { } finally { v.plexKlic = "" } }
}
