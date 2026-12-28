package cz.fuki.kino

import org.junit.Assert.*
import org.junit.Test

class HlavniPlochaTest {
    private val kino = HlavniPlocha.Kandidat("cz.fuki.kino", "cz.fuki.kino.Hlavni", "cz.fuki.kino.Plocha", 0)
    private val xiaomi = HlavniPlocha.Kandidat(HlavniPlocha.XIAOMI, "com.mitv.tvhome.MainActivityUserMode", "com.mitv.tvhome.MainActivity", 0)
    private val projectivy = HlavniPlocha.Kandidat("com.spocky.projengmenu", "com.spocky.projengmenu.ui.home.MainActivity", "com.spocky.projengmenu.ui.home.MainActivity", 0)
    private val vse = listOf(kino, xiaomi, projectivy)

    @Test fun kdoJeHlavniPlocha() {
        fun kdo(b: String?, t: String?) = HlavniPlocha.rozhodni(b, t, vse, "cz.fuki.kino")
        assertEquals(HlavniPlocha.Kdo.KINO, kdo(kino.balicek, kino.trida))
        assertEquals(HlavniPlocha.Kdo.JINA, kdo(xiaomi.balicek, xiaomi.trida))
        assertEquals("okno s výběrem není kandidát", HlavniPlocha.Kdo.ZEPTA_SE, kdo("android", "com.android.internal.app.ResolverActivity"))
        assertEquals(HlavniPlocha.Kdo.NIKDO, kdo(null, null))
    }

    /** Přes HDMI kreslí výrobce svoje okénka (přepínač vstupů). Ta Kino do hry vrátit nesmějí. */
    @Test fun ciziPlochaJeJenJejiObrazovka() {
        fun cizi(b: String?, t: String?) = HlavniPlocha.jeCizi(b, t, vse, "cz.fuki.kino")
        assertTrue(cizi(xiaomi.balicek, xiaomi.cil)); assertTrue(cizi(xiaomi.balicek, xiaomi.trida))
        assertFalse("jiné okno téže aplikace", cizi(xiaomi.balicek, "com.mitv.tvhome.SourceDialog")); assertFalse(cizi(null, null))
        assertFalse("vlastní plocha", cizi(kino.balicek, kino.cil)); assertFalse(cizi("com.plexapp.android", "com.plexapp.MainActivity"))
    }

    @Test fun kdyKinoCiziPlochuPrekryje() {
        fun v(ted: Long, stisk: Long = 0, spusteno: Long = 0, nechat: Boolean = false) = Domu.vytlacit(ted, stisk, spusteno, nechat)
        assertTrue("po startu projektoru", v(100_000))
        assertFalse("cestou na HDMI jen problikla", v(100_000, spusteno = 98_000)); assertTrue("z hry se odešlo", v(100_000, spusteno = 60_000))
        assertFalse("Fuki si ji otevřel sám", v(100_000, nechat = true)); assertTrue("ale Domů platí", v(100_000, stisk = 99_000, nechat = true))
        assertFalse("starý stisk už ne", v(100_000, stisk = 90_000, nechat = true))
    }

    /** Úvodní obrazovka Xiaomi vyskočí chvíli po startu. Vrací se, jen když si člověk nic nepustil. */
    @Test fun kdySeKinoPoStartuVrati() {
        fun v(vpredu: Boolean = false, spusteno: Long = 0, nechat: Boolean = false, sviti: Boolean = true) = HlavniPlocha.vratitPoStartu(vpredu, spusteno, nechat, sviti)
        assertTrue(v())
        assertFalse("nastavení Kina", v(vpredu = true)); assertFalse("pustil si Xbox", v(spusteno = 5_000))
        assertFalse("otevřel si Projectivy", v(nechat = true)); assertFalse("projektor zhasl", v(sviti = false))
    }

    /** Kdyby výrobce svou plochu pořád vracel, obraz by blikal donekonečna. */
    @Test fun pretahovaniMaKonec() {
        val n = HlavniPlocha.Navraty()
        assertTrue(n.smi(1_000)); assertTrue(n.smi(2_000)); assertTrue(n.smi(3_000)); assertFalse(n.smi(4_000)); assertFalse(n.smi(30_000))
        assertTrue("po půl minutě zase", n.smi(31_500))
    }
}
