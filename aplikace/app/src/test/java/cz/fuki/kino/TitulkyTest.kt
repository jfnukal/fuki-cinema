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

    /** Pořadí zpráv: co se ukáže (N), co je jen opakování (O) a co se zahodí (-). Trojice = číslo, obsah, čas v ms. */
    private fun rada(vararg z: Triple<Long, Int, Long>) = Titulky.Rada().let { r ->
        z.joinToString("") { when (r.prisla(it.first, it.second, it.third, false)) { Titulky.Rada.Co.NOVA -> "N"; Titulky.Rada.Co.OPAKOVANI -> "O"; else -> "-" } }
    }
    private fun z(cislo: Long, cas: Long, obsah: Int = cislo.toInt()) = Triple(cislo, obsah, cas)

    @Test fun poradiZprav() {
        // Opožděná kopie starší zprávy se nevrátí: 2 „Next“, 3 prázdný, znovu 2.
        assertEquals("NN-ON", rada(z(2, 0), z(3, 100), z(2, 200), z(3, 1_100), z(4, 2_000)))
        // Ani když jich přijde víc naráz, sestupně nebo vzestupně: 10 prázdný a po 100 ms 9, 8, 7, nebo 7, 8, 9.
        assertEquals("N---", rada(z(10, 0), z(9, 100), z(8, 200), z(7, 300)))
        assertEquals("N---", rada(z(10, 0), z(7, 100), z(8, 200), z(9, 300)))
        // Ani když se trousí dlouho: relace, která svítí, se mezi nimi každou vteřinu ozve.
        assertEquals("N-O--O--O", rada(z(10, 0), z(9, 100), z(10, 1_000), z(9, 1_100), z(8, 1_900), z(10, 2_000), z(9, 2_100), z(9, 2_900), z(10, 3_000)))
        // Aplikace v telefonu se pustila znovu bez odmlky a čísluje od začátku: stará relace mlčí, po chvíli se nové uvěří.
        assertEquals("N--NON", rada(z(40, 0), z(1, 1_000), z(1, 2_000), z(1, 3_000), z(1, 4_000), z(2, 5_000)))
        // I když se v ní text rychle mění.
        assertEquals("N--N", rada(z(40, 0), z(1, 1_000), z(2, 1_800), z(3, 2_600)))
        // Restart na stejném čísle: 1 „Before“ a pak pořád 1 „Restarted“.
        assertEquals("N--NOO", rada(z(1, 0, 10), z(1, 1_000, 11), z(1, 2_000, 11), z(1, 3_000, 11), z(1, 4_000, 11), z(1, 5_000, 11)))
        // Po odmlčení začíná nová řada hned, i kdyby měla stejné číslo i obsah jako ta stará.
        Titulky.Rada().let { r ->
            assertEquals(Titulky.Rada.Co.NOVA, r.prisla(1, 10, 0, true)); assertEquals(Titulky.Rada.Co.OPAKOVANI, r.prisla(1, 10, 1_000, false))
            assertEquals(Titulky.Rada.Co.NOVA, r.prisla(1, 10, 9_000, true))
        }
    }

    @Test fun radekVNastaveni() {
        assertEquals("nejdřív Usnadnění", Titulky.stav(false, true, null))
        assertEquals("‹  vypnuté  ›", Titulky.stav(true, false, null))
        assertEquals("‹  zapnuté  ›", Titulky.stav(true, true, true))
        // Obsazený port i služba, kterou Android zrovna nedrží: zapnuté je, ale nikdo nepřijímá.
        assertEquals("‹  zapnuté, příjem neběží  ›", Titulky.stav(true, true, false))
        assertEquals("‹  zapnuté, příjem neběží  ›", Titulky.stav(true, true, null))
    }

    // ---- skutečný příjem po síti v počítači ----

    private val buf = ByteArray(512)
    private fun precti(s: DatagramSocket) = try { DatagramPacket(buf, buf.size).also { s.receive(it) }.let { String(it.data, 0, it.length) } } catch (e: java.net.SocketTimeoutException) { null }

    /** Pustí příjem s ohlašováním jen do tohohle počítače a po zkoušce všechno vrátí. */
    private fun sPrijmem(tichoMs: Long = 1_500, pred: () -> Unit = {}, co: (p: Titulky.Prijem, videl: LinkedBlockingQueue<String>, hledani: DatagramSocket, posli: (String) -> Unit) -> Unit) {
        val videl = LinkedBlockingQueue<String>()
        val hledani = DatagramSocket(null).apply { reuseAddress = true; soTimeout = 1_500; bind(java.net.InetSocketAddress(Titulky.PORT_HLEDANI)) }
        val telefon = DatagramSocket().apply { soTimeout = 3_000 }
        Titulky.tichoMs = tichoMs; Titulky.kamOhlasit = InetAddress.getLoopbackAddress(); Titulky.ohlasMs = 200; Titulky.znovuMs = 300
        pred()
        val p = Titulky.Prijem("Fuki Kino") { videl.put(it?.text ?: "<schovat>") }
        val posli: (String) -> Unit = { z -> z.toByteArray().let { telefon.send(DatagramPacket(it, it.size, InetAddress.getLoopbackAddress(), Titulky.PORT_TITULKY)) } }
        try { co(p, videl, hledani, posli) }
        finally { p.zavri(); hledani.close(); telefon.close(); Titulky.tichoMs = 5_000; Titulky.kamOhlasit = null; Titulky.ohlasMs = 2_000; Titulky.znovuMs = 5_000; Thread.sleep(300) }
    }

    /** Ohlásí se, ukáže nový titulek, opakování přeskočí, odpoví na dotaz o přihlášení a po odmlčení schová. */
    @Test fun prijemPoSiti() = sPrijmem { p, videl, hledani, posli ->
        val ohlaseni = precti(hledani)
        assertTrue("$ohlaseni", ohlaseni != null && Regex("PLAYCAPTION_TV\t[0-9a-f-]{8}\tFuki Kino\t0").matches(ohlaseni))
        assertNull("příjem běží", p.chyba)
        posli("PCT1\t1\t5000\tPrvní\t\tP:0.6"); assertEquals("První", videl.poll(3, TimeUnit.SECONDS))
        posli("PCT1\t1\t5000\tPrvní\t\tP:0.6"); posli("PCV1\t1\t0\t0\t0\t1\t1\t-1\tAno")
        posli("PCT1\t2\t5000\tDruhý\t\tP:0.6")
        assertEquals("opakování ani volby se neukazují", "Druhý", videl.poll(3, TimeUnit.SECONDS))
        val dotaz = DatagramSocket().apply { soTimeout = 3_000 }
        "PCS1\tZADOST\tPixel".toByteArray().let { dotaz.send(DatagramPacket(it, it.size, InetAddress.getLoopbackAddress(), Titulky.PORT_TITULKY)) }
        assertEquals("PCS1\tCHYBA\tnesparovano", precti(dotaz)); dotaz.close()
        assertEquals("telefon se odmlčel", "<schovat>", videl.poll(6, TimeUnit.SECONDS))
    }

    /** Výhrada kontroly: po smazání se nesmí vrátit stará věta, a po odmlčení musí jít začít novou řadu od stejného čísla. */
    @Test fun staraVetaSeNevratiANovaRadaZacne() = sPrijmem { _, videl, hledani, posli ->
        assertNotNull("příjem se rozběhl", precti(hledani))
        posli("PCT1\t2\t30000\tNext\t"); assertEquals("Next", videl.poll(3, TimeUnit.SECONDS))
        posli("PCT1\t3\t0\t\t"); assertEquals("<schovat>", videl.poll(3, TimeUnit.SECONDS))
        posli("PCT1\t2\t30000\tNext\t")
        assertNull("opožděná kopie se neukáže", videl.poll(800, TimeUnit.MILLISECONDS))
        // Nová věta, pak se telefon odmlčí. Po schování začne znovu od stejného čísla.
        posli("PCT1\t4\t30000\tStará řada\t"); assertEquals("Stará řada", videl.poll(3, TimeUnit.SECONDS))
        assertEquals("<schovat>", videl.poll(6, TimeUnit.SECONDS))
        posli("PCT1\t4\t30000\tNová řada\t"); assertEquals("Nová řada", videl.poll(3, TimeUnit.SECONDS))
    }

    /** Druhá kontrola: víc opožděných zpráv po smazání nic neukáže, a restart telefonu na stejném čísle se pozná i bez odmlky. */
    @Test fun opozdeneKopieARestartNaStejnemCisle() = sPrijmem(tichoMs = 5_000) { _, videl, hledani, posli ->
        assertNotNull("příjem se rozběhl", precti(hledani))
        posli("PCT1\t9\t30000\tDevět\t"); assertEquals("Devět", videl.poll(3, TimeUnit.SECONDS))
        posli("PCT1\t10\t0\t\t"); assertEquals("<schovat>", videl.poll(3, TimeUnit.SECONDS))
        for (zprava in listOf("PCT1\t9\t30000\tDevět\t", "PCT1\t8\t30000\tOsm\t", "PCT1\t7\t30000\tSedm\t")) { posli(zprava); Thread.sleep(100) }
        assertNull("žádná stará věta", videl.poll(600, TimeUnit.MILLISECONDS))
        // Telefon se ozve dál, tím opožděné kopie skončily.
        posli("PCT1\t10\t0\t\t")
        posli("PCT1\t11\t30000\tBefore\t"); assertEquals("Before", videl.poll(3, TimeUnit.SECONDS))
        posli("PCT1\t11\t30000\tRestarted\t"); Thread.sleep(800); posli("PCT1\t11\t30000\tRestarted\t")
        assertNull("hned se nové relaci nevěří", videl.poll(300, TimeUnit.MILLISECONDS))
        Thread.sleep(600); posli("PCT1\t11\t30000\tRestarted\t"); assertEquals("Restarted", videl.poll(3, TimeUnit.SECONDS))
    }

    /** Výhrada kontroly: s obsazeným portem se Kino telefonu nehlásí, a když se port uvolní, rozběhne se samo. */
    @Test fun obsazenyPort() {
        var cizi: DatagramSocket? = null
        sPrijmem(pred = { cizi = DatagramSocket(Titulky.PORT_TITULKY) }) { p, videl, hledani, posli ->
            assertNull("dokud nepřijímá, nehlásí se", precti(hledani))
            assertNotNull("ví, že nepřijímá", p.chyba)
            cizi!!.close()
            var ohlaseni: String? = null
            for (n in 1..5) { ohlaseni = precti(hledani); if (ohlaseni != null) break }
            assertNotNull("po uvolnění portu se ohlásí", ohlaseni); assertNull(p.chyba)
            posli("PCT1\t1\t5000\tUž to jde\t"); assertEquals("Už to jde", videl.poll(3, TimeUnit.SECONDS))
        }
    }

    /** Výhrada kontroly: jiný provoz na stejném portu nesmí schování oddálit. */
    @Test fun ciziProvozSchovaniNeoddali() = sPrijmem { _, videl, hledani, posli ->
        assertNotNull("příjem se rozběhl", precti(hledani))
        posli("PCT1\t1\t30000\tDlouhý titulek\t"); assertEquals("Dlouhý titulek", videl.poll(3, TimeUnit.SECONDS))
        val od = System.nanoTime()
        var schovano: String? = null
        // Každých 250 ms něco, co titulek není. Odmlka telefonu je 1,5 s.
        for (n in 1..20) { posli("PCV1\t$n\t0\t0\t0\t1\t1\t-1\tAno"); posli("něco úplně jiného"); schovano = videl.poll(250, TimeUnit.MILLISECONDS); if (schovano != null) break }
        assertEquals("schová se, i když provoz neustal", "<schovat>", schovano)
        assertTrue("a včas", (System.nanoTime() - od) / 1_000_000 in 1_300..4_000)
    }
}
