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
        assertEquals(listOf("Laser 1 77 °C", "Laser 2 78 °C", "Barevné kolo 67 °C", "Uvnitř projektoru 48 °C", "Procesor 51 °C"), Teploty.nacti().map { "${it.jmeno} ${it.hodnota}" })
        assertEquals("laser 78 °C", Teploty.shrnuti(Teploty.nacti()).slovy); assertEquals(5, Teploty.ventilator())
        soubor("class/thermal/thermal_zone1/temp", "55"); assertFalse("ani s rozumným číslem řádek „projector_thermal“ nepřibude", Teploty.nacti().any { it.klic == "thermal_zone1" })
        File(slozka.root, o).deleteRecursively()
        assertEquals("bez čidel laseru procesor, a je to napsané", "procesor 51 °C", Teploty.shrnuti(Teploty.nacti()).slovy); assertNull(Teploty.ventilator()); assertEquals("", Teploty.shrnuti(emptyList()).slovy)
    }

    /** Čidlo, které jednou neodpoví, o řádek nepřijde. Jinak by stránka s teplotami poskakovala. */
    @Test fun cidloKtereZrovnaNeodpovida() {
        Teploty.sys = slozka.root
        val o = "class/projector/laser-projector"
        soubor("$o/projector-0-temp/temp", "48"); soubor("$o/projector-1-temp/temp", "0"); soubor("$o/projector-2-temp/temp", ""); File(slozka.root, "$o/projector-3-temp").mkdirs()
        assertEquals(listOf("Laser 1 neměří", "Laser 2 neměří", "Barevné kolo neměří", "Uvnitř projektoru 48 °C"), Teploty.nacti().map { "${it.jmeno} ${it.hodnota}" })
        // Kontrola GPT 28. 12.: místo mlčícího laseru nesmí nastoupit barevné kolo, vypadalo by to, že projektor vychladl.
        soubor("$o/projector-1-temp/temp", "66")
        Teploty.shrnuti(Teploty.nacti()).let { assertEquals("laser —", it.slovy); assertNull("a barvu nemá", it.stupne) }
        soubor("$o/projector-3-temp/temp", "79"); assertEquals("jeden laser se pojmenuje", "laser 2: 79 °C", Teploty.shrnuti(Teploty.nacti()).slovy)
        soubor("$o/projector-2-temp/temp", "77"); Teploty.shrnuti(Teploty.nacti()).let { assertEquals("laser 79 °C", it.slovy); assertEquals(79.0, it.stupne!!, 0.0) }
    }

    /** Staré měření se neukazuje: vypadalo by jako dnešní teplota. */
    @Test fun stareMereniSeNeukazuje() {
        assertFalse("ještě se neměřilo", Teploty.cerstve(5_000, 0))
        assertTrue(Teploty.cerstve(5_000, 5_000)); assertTrue(Teploty.cerstve(14_999, 5_000))
        assertFalse(Teploty.cerstve(15_000, 5_000)); assertFalse("hodiny šly zpátky", Teploty.cerstve(4_000, 5_000))
    }

    /** Barva je jen měřítko pro oko: studená do modra, horká do červena, mezi tím plynule. */
    @Test fun barvaPodleTepla() {
        assertEquals(Teploty.NEVIM, Teploty.barva(null)); assertEquals(Teploty.NEVIM, Teploty.barva(Double.NaN))
        assertEquals(0xFF7FB4E6.toInt(), Teploty.barva(-5.0)); assertEquals(0xFF7FB4E6.toInt(), Teploty.barva(30.0))
        assertEquals(0xFFFFB057.toInt(), Teploty.barva(68.0)); assertEquals(0xFFFF4D3A.toInt(), Teploty.barva(100.0)); assertEquals(0xFFFF4D3A.toInt(), Teploty.barva(140.0))
        assertEquals("napůl mezi 68 a 84", 0xFFFF954A.toInt(), Teploty.barva(76.0))
        val cervena = { t: Double -> (Teploty.barva(t) shr 16) and 0xFF }; val modra = { t: Double -> Teploty.barva(t) and 0xFF }
        for (t in 30..99) assertTrue("$t °C: teplejší není modřejší", modra(t + 1.0) <= modra(t.toDouble()) && cervena(t + 1.0) >= cervena(t.toDouble()))
        assertEquals(0f, Teploty.podil(5.0), 0f); assertEquals(0.5f, Teploty.podil(60.0), 0.001f); assertEquals(1f, Teploty.podil(120.0), 0f)
    }
}
