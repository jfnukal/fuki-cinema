package cz.fuki.kino

import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class PruzkumTest {
    @get:Rule val slozka = TemporaryFolder()
    private fun soubor(cesta: String, co: ByteArray) = File(slozka.root, cesta).apply { parentFile!!.mkdirs(); writeBytes(co) }
    private fun soubor(cesta: String, co: String) = soubor(cesta, co.toByteArray())
    /** Texty jako v dex: délka, text, nula. Délka 47 vypadá jako lomítko. */
    private fun dex(vararg t: String) = t.fold(byteArrayOf(0, 1, 2)) { a, x -> a + x.length.toByte() + x.toByteArray() + 0 }
    @After fun zpatky() { Teploty.sys = File("/sys"); Pruzkum.system = File("/system") }

    @Test fun cestyATridyZProgramu() {
        val cesta = "/sys/class/projector/laser-projector/laser_temp"
        assertEquals("délka je právě lomítko", 47, cesta.length)
        val odex = soubor("a/testsuite.odex", dex(cesta, "Lcom/fengmi/testsuite/TemperatureMonitorActivity;", "Landroid/view/View;", "getWheelTemp", "activity_template", "/sys/class/projector/laser-projector/i/"))
        val apk = File(slozka.root, "a/testsuite.apk").also { f -> ZipOutputStream(f.outputStream()).use { z -> z.putNextEntry(ZipEntry("classes.dex")); z.write(dex("/sys/devices/ntc/temp1_input")); z.closeEntry(); z.putNextEntry(ZipEntry("res/x.txt")); z.write(dex("/sys/nic")); z.closeEntry() } }
        val n = Pruzkum.vProgramu(listOf(odex, apk, File("/neni.apk")))
        for (x in listOf(cesta, "/sys/class/projector/laser-projector/i/", "/sys/devices/ntc/temp1_input")) assertTrue("$x v ${n.cesty}", x in n.cesty)
        assertEquals(3, n.cesty.size)
        assertEquals(listOf("Lcom/fengmi/testsuite/TemperatureMonitorActivity;"), n.tridy)
        assertTrue(n.slova.toString(), n.slova.any { "getWheelTemp" in it }); assertFalse(n.slova.any { "template" in it })
    }

    @Test fun kdoDalsiOvladacPouziva() {
        Pruzkum.system = slozka.root
        soubor("lib/libfengmi.so", dex("/sys/class/projector/laser-projector/ntc")); soubor("bin/thermald", dex("/sys/class/projector/laser-projector/ntc", "/sys/class/net"))
        soubor("app/x/oat/arm64/x.odex", dex("/sys/class/projector/dvakrat")); soubor("fonts/x.ttf", dex("/sys/class/projector/pismo"))
        assertEquals(listOf("/sys/class/projector/laser-projector/ntc libfengmi.so, thermald"), Pruzkum.vSystemu(Long.MAX_VALUE))
        assertEquals(listOf("(nestihlo se 2 z 2 souborů)"), Pruzkum.vSystemu(Long.MIN_VALUE))
    }

    /** Hodnota je jen u souborů o měření. O ostatních stačí jméno a práva. */
    @Test fun ovladacSeJenVyjmenuje() {
        Teploty.sys = slozka.root
        soubor("class/projector/laser-projector/dmd_temp", "0\n"); soubor("class/projector/laser-projector/flash", "TAJNE"); soubor("class/projector/laser-projector/cidla/temp", "66\n")
        soubor("class/hwmon/hwmon0/device/name", "ads7830\n"); soubor("class/hwmon/hwmon0/device/in3_input", "1210\n"); soubor("class/hwmon/hwmon0/device/config", "TAJNE")
        assertEquals(listOf("projector/laser-projector/", "projector/laser-projector/cidla/", "projector/laser-projector/cidla/temp rw = 66", "projector/laser-projector/dmd_temp rw = 0", "projector/laser-projector/flash rw"), Pruzkum.ovladac())
        assertTrue(Pruzkum.cidla().toString(), Pruzkum.cidla().any { "in3_input=1210" in it && "name=ads7830" in it }); assertFalse(Pruzkum.cidla().any { "TAJNE" in it })
        assertEquals(listOf("/sys/class/projector/laser-projector/dmd_temp = 0", "/sys/class/projector/laser-projector/flash = je tam"),
            Pruzkum.hodnoty(listOf("/sys/class/projector/laser-projector/dmd_temp", "/sys/class/projector/laser-projector/flash", "/proc/x", "/sys/neni")))
    }
}
