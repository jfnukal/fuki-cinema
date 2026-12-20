package cz.fuki.kino

import org.junit.Assert.*
import org.junit.Test
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** Titulky ke hrám z telefonu. Zprávy mají tvar, jaký posílá aplikace PlayCaption (její Propojeni.kt, Vysilac.zprava). */
class TitulkyTest {
    @Test fun titulekZTelefonu() {
        // Bez vlastního místa: za nápovědou jde rovnou pozadí a tip.
        val t = Titulky.rozbor("PCT1\t17\t4200\tAhoj, cizinče.\\nCo tě sem přivádí?\t\tP:0.6\tT:0:")!!
        assertEquals(17, t.cislo); assertEquals("Ahoj, cizinče.\nCo tě sem přivádí?", t.text); assertEquals(4_200, t.dobaMs)
        assertNull(t.misto); assertEquals(0.6f, t.pozadi!!, 0.001f)
        // S místem z telefonu, barvami jmen a čtením nahlas.
        val m = Titulky.rozbor("PCT1\t18\t6000\tText\tNápověda\t0.5\t0.9\t0.8\t1.25\t0\tB:-16711936,0\tP:1.0\tM:5:1.0/1.0:Text\tT:0:")!!
        assertArrayEquals(floatArrayOf(0.5f, 0.9f, 0.8f, 1.25f), m.misto, 0.001f); assertEquals(1f, m.pozadi!!, 0.001f)
        // Barvy hned za nápovědou nejsou místo.
        assertNull(Titulky.rozbor("PCT1\t19\t6000\tText\t\tB:1,2\tP:0.5\tT:0:\tN:0,0,1,1")!!.misto)
    }

    @Test fun podivneZpravy() {
        // Prázdný text s nulovou dobou = schovat. Doba má rozumné meze, ať titulek nevisí věčně.
        Titulky.rozbor("PCT1\t20\t0\t\t")!!.let { assertEquals("", it.text); assertEquals(6_000, it.dobaMs) }
        assertEquals(60_000, Titulky.rozbor("PCT1\t21\t999999999\tx\t")!!.dobaMs)
        assertEquals(600, Titulky.rozbor("PCT1\t22\t100\t${"á".repeat(5_000)}\t")!!.text.length)
        assertEquals("zpětné \\ lomítko a tabulátor pryč", Titulky.text("zpětné \\\\ lomítko a tabulátor pryč"))
        // Volby odpovědí, rámečky, nesmysly a cizí provoz titulek nejsou.
        for (z in listOf("", "PCT1", "PCT1\tx\t1\ta\t", "PCT1\t1\t1\tchybí nápověda", "PCV1\t1\t0\t0\t0\t1\t1\t-1\tAno\\nNe", "PCO1\t1\t0\t0\t1\t1", "GET / HTTP/1.1"))
            assertNull(z, Titulky.rozbor(z))
        assertNull(Titulky.rozbor("PCT1\t23\t100\tx\t\tNaN\t0.9\t0.8\t1\t0")!!.misto)
    }

    @Test fun ohlaseniAPrevzetiPrihlaseni() {
        // Čtvrté pole 0 = televize není spárovaná s konzolí, telefon si nechá vlastní přihlášení.
        assertEquals("PLAYCAPTION_TV\tab12cd34\tFuki Kino\t0", Titulky.ohlaseni("ab12cd34", "Fuki\tKino"))
        assertEquals("PCS1\tCHYBA\tnesparovano", Titulky.odpoved("PCS1\tZADOST\tPixel"))
        assertNull(Titulky.odpoved("PCT1\t1\t1\ta\t"))
    }

    /** Skutečný příjem po síti v počítači: ohlásí se, ukáže nový titulek, opakování přeskočí a po odmlčení schová. */
    @Test fun prijemPoSiti() {
        val videl = LinkedBlockingQueue<String>()
        val hledani = DatagramSocket(null).apply { reuseAddress = true; soTimeout = 6_000; bind(java.net.InetSocketAddress(Titulky.PORT_HLEDANI)) }
        Titulky.tichoMs = 1_500
        val p = Titulky.Prijem("Fuki Kino") { videl.put(it?.text ?: "<schovat>") }
        try {
            val buf = ByteArray(512)
            val ohlaseni = try { DatagramPacket(buf, buf.size).also { hledani.receive(it) }.let { String(it.data, 0, it.length) } } catch (e: java.net.SocketTimeoutException) { null }
            // Počítač, na kterém zkouška běží, nemusí vysílání všem pouštět. Když ho pustí, má správný tvar.
            if (ohlaseni != null) assertTrue(ohlaseni, Regex("PLAYCAPTION_TV\t[0-9a-f-]{8}\tFuki Kino\t0").matches(ohlaseni))
            val telefon = DatagramSocket().apply { soTimeout = 3_000 }
            fun posli(z: String) = z.toByteArray().let { telefon.send(DatagramPacket(it, it.size, InetAddress.getLoopbackAddress(), Titulky.PORT_TITULKY)) }
            // Než se příjem rozběhne, zpráva se může ztratit, proto se první opakuje jako v telefonu.
            var prvni: String? = null
            for (n in 1..20) { posli("PCT1\t1\t5000\tPrvní\t\tP:0.6"); prvni = videl.poll(300, TimeUnit.MILLISECONDS); if (prvni != null) break }
            assertNull("příjem běží: ${p.chyba}", p.chyba); assertEquals("První", prvni)
            posli("PCT1\t1\t5000\tPrvní\t\tP:0.6"); posli("PCV1\t1\t0\t0\t0\t1\t1\t-1\tAno")
            posli("PCT1\t2\t5000\tDruhý\t\tP:0.6")
            assertEquals("opakování ani volby se neukazují", "Druhý", videl.poll(3, TimeUnit.SECONDS))
            posli("PCS1\tZADOST\tPixel")
            assertEquals("PCS1\tCHYBA\tnesparovano", DatagramPacket(buf, buf.size).also { telefon.receive(it) }.let { String(it.data, 0, it.length) })
            assertEquals("telefon se odmlčel", "<schovat>", videl.poll(6, TimeUnit.SECONDS))
            posli("PCT1\t3\t0\t\t")
            assertNull("prázdný titulek po schování nic nového neudělá, jen schová znovu", videl.poll(500, TimeUnit.MILLISECONDS)?.takeIf { it != "<schovat>" })
        } finally { p.zavri(); hledani.close(); Titulky.tichoMs = 5_000 }
    }
}
