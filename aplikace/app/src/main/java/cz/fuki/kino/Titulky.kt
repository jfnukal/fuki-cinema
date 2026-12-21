package cz.fuki.kino

import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException

/**
 * Český překlad her z telefonu přes obraz z HDMI. Aplikace PlayCaption (TitulkyCZ) chce Android 8 a projektor má 6,
 * takže v projektoru neběží. Umí ale režim „telefon čte, televize ukazuje“: telefon se připojí ke konzoli, čte
 * a překládá a hotový český text posílá po domácí síti. Kino se telefonu ohlásí jako televize a text ukáže.
 * Zprávy jsou stejné jako v té aplikaci, tady jen to nejnutnější: titulek, kde má být a jak dlouho má svítit.
 */
object Titulky {
    const val PORT_HLEDANI = 41988
    const val PORT_TITULKY = 41989

    /** Telefon titulek každou vteřinu opakuje. Když se takhle dlouho neozve, je pryč a text nezůstane viset. */
    @Volatile internal var tichoMs = 5_000L

    /** [misto] = střed zleva, spodní hrana shora, šířka (díly obrazu 0 až 1) a násobek písma. Null = dole uprostřed. */
    class Titulek(val cislo: Long, val text: String, val dobaMs: Long, val misto: FloatArray? = null, val pozadi: Float? = null)

    fun ohlaseni(id: String, jmeno: String) = "PLAYCAPTION_TV\t$id\t${jmeno.replace('\t', ' ')}\t0"

    /** Telefon se ptá, jestli může od televize převzít přihlášení ke konzoli. Kino žádné nemá, telefon se přihlásí sám. */
    fun odpoved(zprava: String): String? = if (zprava.startsWith("PCS1\t")) "PCS1\tCHYBA\tnesparovano" else null

    /** Null = není to titulek (volby odpovědí, rámečky při nastavování, cizí provoz). */
    fun rozbor(zprava: String): Titulek? {
        val c = zprava.split("\t")
        if (c.size < 5 || c[0] != "PCT1") return null
        val cislo = c[1].toLongOrNull() ?: return null
        val doba = (c[2].toLongOrNull() ?: 0).let { if (it <= 0) 6_000 else minOf(it, 60_000) }
        val misto = if (c.size >= 9) (5..8).mapNotNull { c[it].toFloatOrNull()?.takeIf { f -> !f.isNaN() && !f.isInfinite() } }.takeIf { it.size == 4 }?.toFloatArray() else null
        val pozadi = c.drop(5).firstOrNull { it.startsWith("P:") }?.removePrefix("P:")?.trim()?.toFloatOrNull()?.takeIf { !it.isNaN() }?.coerceIn(0f, 1f)
        return Titulek(cislo, text(c[3]).take(600), doba, misto, pozadi)
    }

    /** Zpráva je na jednom řádku: konec řádku jde jako \n a zpětné lomítko zdvojené. */
    internal fun text(s: String): String {
        val b = StringBuilder()
        var i = 0
        while (i < s.length) {
            if (s[i] == '\\' && i + 1 < s.length) { b.append(if (s[i + 1] == 'n') '\n' else s[i + 1]); i += 2 } else b.append(s[i++])
        }
        return b.toString()
    }

    /** Jen pro zkoušky: kam se ohlašovat místo celé sítě, a jak často se ohlašovat a zkoušet příjem znovu. */
    @Volatile internal var kamOhlasit: InetAddress? = null
    @Volatile internal var ohlasMs = 2_000L
    @Volatile internal var znovuMs = 5_000L

    /**
     * Hlídá pořadí zpráv. Telefon čísluje od nuly, v jedné relaci čísla jen rostou a stejná zpráva se po vteřině
     * opakuje. Menší číslo, nebo stejné číslo s jiným obsahem, je buď opožděná kopie (zahodit), nebo nová relace
     * po restartu aplikace v telefonu. Opožděné kopie přijdou naráz a relace, která svítí, se mezi nimi dál
     * ozývá. Nové relaci se proto uvěří, až když takové zprávy chodí [RESTART_MS] a ta stará se mezitím neozvala.
     */
    class Rada {
        enum class Co { NOVA, OPAKOVANI, NIC }
        private var posledni = -1L
        private var otisk = 0
        /** Kdy přišla první zpráva, která do řady nepatří. Null = žádná taková teď není. */
        private var odkdy: Long? = null

        /** [obsah] = otisk celé zprávy, [ted] v ms. [poOdmlce] = telefon se předtím odmlčel, takže začíná nová řada. */
        fun prisla(cislo: Long, obsah: Int, ted: Long, poOdmlce: Boolean): Co {
            if (poOdmlce) { posledni = -1; odkdy = null }
            // Skutečné opakování: relace, kterou ukazujeme, žije dál.
            if (cislo == posledni && obsah == otisk) { odkdy = null; return Co.OPAKOVANI }
            if (cislo <= posledni) {
                val od = odkdy ?: ted.also { odkdy = it }
                if (ted - od < RESTART_MS) return Co.NIC
            }
            posledni = cislo; otisk = obsah; odkdy = null
            return Co.NOVA
        }

        companion object { const val RESTART_MS = 1_500L }
    }

    /** Co říká řádek v nastavení. [prijima] null = služba usnadnění neběží, takže není, kdo by přijímal. */
    fun stav(povolena: Boolean, zapnute: Boolean, prijima: Boolean?) = when {
        !povolena -> "nejdřív Usnadnění"
        !zapnute -> "‹  vypnuté  ›"
        prijima != true -> "‹  zapnuté, příjem neběží  ›"
        else -> "‹  zapnuté  ›"
    }

    /** Ohlašuje se do sítě a přijímá titulky. [ukaz] se volá z vlákna sítě, null = schovat. */
    class Prijem(private val jmeno: String, private val ukaz: (Titulek?) -> Unit) {
        @Volatile private var bezi = true
        @Volatile private var zasuvka: DatagramSocket? = null
        @Volatile private var prijima = false
        private var sviti = false
        private val id = java.util.UUID.randomUUID().toString().take(8)
        /** Proč příjem neběží (třeba obsazený port). Null = běží. Zkouší se to pořád znovu. */
        @Volatile var chyba: String? = null
            private set
        private fun ted() = System.nanoTime() / 1_000_000

        init {
            vlakno("titulky-prijem") {
                while (bezi) {
                    try { prijimej() } catch (e: IOException) { if (bezi) chyba = e.javaClass.simpleName }
                    prijima = false
                    zasuvka?.close()
                    if (sviti) { sviti = false; ukaz(null) }
                    if (bezi) Thread.sleep(znovuMs)
                }
            }
            vlakno("titulky-ohlaseni") {
                DatagramSocket().use { s ->
                    s.broadcast = true
                    val d = ohlaseni(id, jmeno).toByteArray()
                    while (bezi) {
                        // Telefonu se hlásí jen televize, která titulky opravdu přijímá.
                        if (prijima) try { s.send(DatagramPacket(d, d.size, kamOhlasit ?: InetAddress.getByName("255.255.255.255"), PORT_HLEDANI)) } catch (e: IOException) { /* síť zrovna není */ }
                        Thread.sleep(ohlasMs)
                    }
                }
            }
        }

        private fun prijimej() {
            val s = DatagramSocket(null)
            zasuvka = s
            s.reuseAddress = true; s.soTimeout = 1_000; s.bind(InetSocketAddress(PORT_TITULKY))
            chyba = null; prijima = true
            val buf = ByteArray(8192)
            val rada = Rada()
            var naposledy = ted() - tichoMs - 1
            while (bezi) {
                val p = DatagramPacket(buf, buf.size)
                val prislo = try { s.receive(p); true } catch (e: SocketTimeoutException) { false }
                val ted = ted()
                // Odmlka se měří od posledního titulku z telefonu, ať mezitím po síti chodí cokoli jiného.
                if (sviti && ted - naposledy > tichoMs) { sviti = false; ukaz(null) }
                if (!prislo) continue
                // Jen z domácí sítě.
                if (!p.address.isSiteLocalAddress && !p.address.isLoopbackAddress) continue
                val z = String(p.data, 0, p.length, Charsets.UTF_8)
                val o = odpoved(z)
                if (o != null) { val d = o.toByteArray(); try { s.send(DatagramPacket(d, d.size, p.address, p.port)) } catch (e: IOException) { /* zeptá se znovu */ }; continue }
                val t = rozbor(z) ?: continue
                val co = rada.prisla(t.cislo, z.hashCode(), ted, ted - naposledy > tichoMs)
                // Zahozená zpráva nic nedokazuje o tom, že telefon, jehož titulek svítí, ještě běží.
                if (co == Rada.Co.NIC) continue
                naposledy = ted
                if (co == Rada.Co.OPAKOVANI) continue
                sviti = t.text.isNotBlank()
                ukaz(if (sviti) t else null)
            }
        }

        private fun vlakno(jmeno: String, co: () -> Unit) = Thread({
            try { co() } catch (e: Exception) { if (bezi) chyba = e.javaClass.simpleName }
        }, jmeno).apply { isDaemon = true }.start()

        fun zavri() { bezi = false; zasuvka?.close() }
    }
}
