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

    /** Otevře se jen soubor o měření. O ostatních stačí vědět, že tam jsou: čtení některých ovladačů něco dělá. */
    @Test fun pruzkumCteJenMereni() {
        Teploty.sys = slozka.root
        soubor("class/projector/laser/laser_temp", "58\n"); soubor("class/projector/laser/power_on", "tohle se nesmí objevit"); soubor("class/projector/laser/uevent", "")
        soubor("class/graphics/fb0/temp", "nesouvisí"); soubor("bus/i2c/devices/1-001b/name", "dlpc3439\n")
        assertEquals(listOf("projector/laser: laser_temp=58, power_on", "i2c: 1-001b dlpc3439"), Teploty.ovladace())
    }

    @Test fun zeSystemuJenTeploty() {
        val vse = listOf("persist.sys.laser.temp" to "57", "sys.fan.speed" to "3", "ro.serialno" to "TAJNE", "wifi.interface" to "wlan0", "global/device_name" to "TAJNE", "ro.product.template" to "x", "sys.fantasy" to "x", "ntc" to "9".repeat(90))
        assertEquals(listOf("persist.sys.laser.temp = 57", "sys.fan.speed = 3", "ntc = " + "9".repeat(40)), Teploty.jenTeplotni(vse))
    }
}
