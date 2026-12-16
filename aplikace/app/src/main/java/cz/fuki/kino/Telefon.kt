package cz.fuki.kino

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.security.SecureRandom
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

/**
 * Nastavení z telefonu. Běží, jen když je na plátně otevřená obrazovka s QR kódem, a jen pro toho, kdo ho vidí:
 * adresa obsahuje náhodné heslo, pokaždé jiné. Uložený odkaz na kalendář ani klíč k Plexu stránka nikdy nevrací.
 */
class Telefon(private val c: Context, private val pocasi: Pocasi, private val ulozeno: () -> Unit) {
    private val volby = Volby(c)
    private val heslo = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
    private val server = ServerSocket(0, 8)
    private val vlakna = Executors.newFixedThreadPool(4)

    /** Null = projektor není v domácí síti. */
    val adresa: String? = adresaVSiti()?.let { "http://$it:${server.localPort}/$heslo/" }
    internal val mistni = "http://127.0.0.1:${server.localPort}/$heslo/"

    init {
        Thread({
            while (!server.isClosed) try {
                val s = server.accept()
                // Prohlížeč si otevírá spojení do zásoby, jedno vlákno by na nich uvázlo.
                vlakna.execute { try { s.use(::obsluz) } catch (e: IOException) { /* telefon spojení přerušil */ } }
            } catch (e: IOException) { /* zavřeno */ } catch (e: RejectedExecutionException) { /* zavřeno */ }
        }, "telefon").start()
    }

    fun konec() { server.close(); vlakna.shutdownNow() }

    private fun obsluz(s: Socket) {
        s.soTimeout = 5_000
        val dovnitr = s.getInputStream().buffered()
        val prvni = radek(dovnitr).split(" ")
        var delka = 0
        while (true) {
            val r = radek(dovnitr)
            if (r.isEmpty()) break
            if (r.startsWith("content-length:", true)) delka = r.substringAfter(':').trim().toIntOrNull() ?: 0
        }
        if (prvni.size < 2) return
        val cesta = prvni[1].substringBefore('?')
        if (!cesta.startsWith("/$heslo/")) return odpovez(s, 404, "text/plain", "Nenalezeno")
        if (delka !in 0..NEJVYS) {
            odpovez(s, 413, "text/plain", "Moc dlouhé")
            // Bez dočtení by telefon místo odpovědi viděl přerušené spojení.
            s.shutdownOutput()
            var zbyva = minOf(delka, 1_000_000)
            val b = ByteArray(8_192)
            while (zbyva > 0) { val n = dovnitr.read(b); if (n < 0) break; zbyva -= n }
            return
        }
        val telo = ByteArray(delka).also { b -> var n = 0; while (n < delka) { val k = dovnitr.read(b, n, delka - n); if (k < 0) return; n += k } }.toString(Charsets.UTF_8)
        try {
            when ("${prvni[0]} ${cesta.substringAfter("/$heslo/")}") {
                "GET " -> odpovez(s, 200, "text/html", c.assets.open("telefon.html").use { it.readBytes().toString(Charsets.UTF_8) })
                "GET stav" -> odpovez(s, 200, "application/json", stav().toString())
                "GET mesto" -> {
                    val q = URLDecoder.decode(prvni[1].substringAfter("q=", ""), "UTF-8").trim().take(60)
                    val m = if (q.length < 2) emptyList() else pocasi.najdi(q)
                    odpovez(s, 200, "application/json", JSONArray(m.map { JSONObject().put("jmeno", it.jmeno).put("poloha", it.poloha) }).toString())
                }
                "POST uloz" -> { uloz(JSONObject(telo)); ulozeno(); odpovez(s, 200, "application/json", stav().toString()) }
                else -> odpovez(s, 404, "text/plain", "Nenalezeno")
            }
        } catch (e: IOException) { throw e } catch (e: Exception) { odpovez(s, 400, "text/plain", e.message ?: "Nejde uložit") }
    }

    private fun stav(): JSONObject = JSONObject()
        .put("listky", JSONArray(Spousteni.listky(c).map { it.json() }))
        .put("aplikace", JSONArray(Spousteni.aplikace(c).map { JSONObject().put("balicek", it.balicek).put("jmeno", it.jmeno) }))
        .put("kalendar", volby.kalendar.isNotEmpty())
        .put("mesto", volby.mesto).put("stridani", volby.stridani).put("klid", volby.klid).put("podleKarty", volby.podleKarty)

    /** Uloží jen to, co stránka poslala. */
    private fun uloz(o: JSONObject) {
        if (o.has("kalendar")) {
            val k = o.getString("kalendar").trim().replace(Regex("^webcal://", RegexOption.IGNORE_CASE), "https://")
            require(k.isEmpty() || Regex("^https://\\S+$").matches(k)) { "Odkaz na kalendář musí začínat https://" }
            volby.kalendar = k
        }
        if (o.has("mesto")) {
            val p = o.optString("poloha")
            require(p.isEmpty() || Regex("^-?\\d{1,2}(\\.\\d+)?,-?\\d{1,3}(\\.\\d+)?$").matches(p)) { "Neznámé město" }
            volby.mesto = if (p.isEmpty()) "" else o.getString("mesto").take(80)
            volby.poloha = p
        }
        if (o.has("listky")) volby.listky = Listek.seznam(o.getJSONArray("listky")).also { require(it.isNotEmpty()) { "Aspoň jeden lístek musí zůstat" } }
        if (o.has("stridani")) volby.stridani = o.getInt("stridani")
        if (o.has("klid")) volby.klid = o.getInt("klid")
        if (o.has("podleKarty")) volby.podleKarty = o.getBoolean("podleKarty")
    }

    private fun radek(s: InputStream): String {
        val b = StringBuilder()
        while (true) {
            val z = s.read()
            if (z < 0 || z == '\n'.code) break
            if (z != '\r'.code) b.append(z.toChar())
            if (b.length > 4_000) throw IOException("Moc dlouhá hlavička")
        }
        return b.toString()
    }

    private fun odpovez(s: Socket, kod: Int, typ: String, text: String) {
        val t = text.toByteArray()
        s.getOutputStream().apply {
            write(("HTTP/1.1 $kod ${if (kod == 200) "OK" else "Chyba"}\r\nContent-Type: $typ; charset=utf-8\r\nContent-Length: ${t.size}\r\n" +
                "Cache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nConnection: close\r\n\r\n").toByteArray())
            write(t)
            flush()
        }
    }

    companion object {
        private const val NEJVYS = 64 * 1024

        internal fun adresaVSiti(): String? = try {
            NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
                .flatMap { it.inetAddresses.toList() }.firstOrNull { it is Inet4Address && it.isSiteLocalAddress }?.hostAddress
        } catch (e: IOException) { null }

        fun qr(text: String, velikost: Int): Bitmap {
            val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, velikost, velikost, mapOf(EncodeHintType.MARGIN to 2))
            val body = IntArray(velikost * velikost) { if (m.get(it % velikost, it / velikost)) Color.BLACK else Color.WHITE }
            return Bitmap.createBitmap(body, velikost, velikost, Bitmap.Config.RGB_565)
        }
    }
}
