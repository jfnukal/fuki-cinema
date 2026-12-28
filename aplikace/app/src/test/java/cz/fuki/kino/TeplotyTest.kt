package cz.fuki.kino

import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class TeplotyTest {
    @get:Rule val slozka = TemporaryFolder()
    private fun soubor(cesta: String, co: String) = File(slozka.root, cesta).apply { parentFile!!.mkdirs(); writeText(co) }
    @After fun zpatky() { Teploty.sys = File("/sys") }

    @Test fun tisicinyICeleStupne() {
        assertEquals(52.4, Teploty.stupne("52400\n")!!, 0.01); assertEquals(47.0, Teploty.stupne("47")!!, 0.01)
        for (t in listOf("", "0", "-1", "nic", "999", "NaN", "-40000", "4294967295")) assertNull("„$t“ není teplota", Teploty.stupne(t))
    }

    @Test fun cidlaKteraJdouCist() {
        Teploty.sys = slozka.root
        assertEquals("nic tam není", 0, Teploty.nacti().size)
        soubor("class/thermal/thermal_zone0/type", "soc_thermal\n"); soubor("class/thermal/thermal_zone0/temp", "61500\n")
        soubor("class/thermal/thermal_zone1/type", "vypnute"); soubor("class/thermal/thermal_zone1/temp", "0")
        soubor("class/thermal/cooling_device0/type", "fan"); File(slozka.root, "class/thermal/thermal_zone2").mkdirs()
        soubor("class/hwmon/hwmon0/name", "tmp75"); soubor("class/hwmon/hwmon0/temp1_input", "38000"); soubor("class/hwmon/hwmon0/temp2_input", "41000")
        assertEquals(listOf("Procesor 62 °C", "tmp75 1 38 °C", "tmp75 2 41 °C"), Teploty.nacti().map { "${it.jmeno} ${it.hodnota}" })
    }

    /** Hodnoty z Fukiho projektoru 28. 12. a jména podle servisního menu, které ukazovalo 47, 66, 76 a 76. */
    @Test fun laserKoloOkoliAVentilator() {
        Teploty.sys = slozka.root
        val o = "class/projector/laser-projector"
        listOf("48", "67", "77", "78").forEachIndexed { n, t -> soubor("$o/projector-$n-temp/temp", "$t\n") }
        soubor("$o/dmd_temp", "0\n"); soubor("$o/device_temp", "36864\n"); soubor("$o/fan_level", "5 0\n")
        soubor("class/thermal/thermal_zone0/type", "soc_thermal"); soubor("class/thermal/thermal_zone0/temp", "51000")
        soubor("class/thermal/thermal_zone1/type", "projector_thermal"); soubor("class/thermal/thermal_zone1/temp", "-274859379500")
        assertEquals(listOf("Laser 1 77 °C", "Laser 2 78 °C", "Barevné kolo 67 °C", "Okolí uvnitř projektoru 48 °C", "Procesor 51 °C"), Teploty.nacti().map { "${it.jmeno} ${it.hodnota}" })
        assertEquals("laser 78 °C", Teploty.shrnuti(Teploty.nacti())); assertEquals(5, Teploty.ventilator())
        File(slozka.root, o).deleteRecursively()
        assertEquals("51 °C", Teploty.shrnuti(Teploty.nacti())); assertNull(Teploty.ventilator()); assertEquals("", Teploty.shrnuti(emptyList()))
    }

    /** Čidlo, které jednou neodpoví, o řádek nepřijde. Jinak by stránka s teplotami poskakovala. */
    @Test fun cidloKtereZrovnaNeodpovida() {
        Teploty.sys = slozka.root
        val o = "class/projector/laser-projector"
        soubor("$o/projector-0-temp/temp", "48"); soubor("$o/projector-1-temp/temp", "0"); soubor("$o/projector-2-temp/temp", ""); File(slozka.root, "$o/projector-3-temp").mkdirs()
        assertEquals(listOf("Laser 1 neměří", "Laser 2 neměří", "Barevné kolo neměří", "Okolí uvnitř projektoru 48 °C"), Teploty.nacti().map { "${it.jmeno} ${it.hodnota}" })
        assertEquals("bez laseru první číslo, které je", "48 °C", Teploty.shrnuti(Teploty.nacti()))
        soubor("$o/projector-0-temp/temp", "nic"); assertEquals("", Teploty.shrnuti(Teploty.nacti()))
        soubor("$o/projector-3-temp/temp", "79"); assertEquals("laser 79 °C", Teploty.shrnuti(Teploty.nacti()))
    }

    /** Staré měření se neukazuje: vypadalo by jako dnešní teplota. */
    @Test fun stareMereniSeNeukazuje() {
        assertFalse("ještě se neměřilo", Teploty.cerstve(5_000, 0))
        assertTrue(Teploty.cerstve(5_000, 5_000)); assertTrue(Teploty.cerstve(14_999, 5_000))
        assertFalse(Teploty.cerstve(15_000, 5_000)); assertFalse("hodiny šly zpátky", Teploty.cerstve(4_000, 5_000))
    }
}
