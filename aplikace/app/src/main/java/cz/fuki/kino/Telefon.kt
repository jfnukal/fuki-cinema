package cz.fuki.kino

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.util.Base64
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.Collections
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * AES-GCM pro povídání s telefonem. [ucel] se ověřuje spolu s obsahem: odpověď nejde vydávat za dotaz
 * ani použít k jinému dotazu. Druhou stranu dělá assets/sifra.js.
 */
class Sifra(klic: ByteArray) {
    private val klic = SecretKeySpec(klic, "AES")

    fun zavri(ucel: String, text: String): String {
        val iv = nahoda(12)
        return Base64.encodeToString(iv + stroj(Cipher.ENCRYPT_MODE, iv, ucel).doFinal(text.toByteArray()), Base64.NO_WRAP)
    }

    /** Cizí nebo poškozený obsah skončí výjimkou. */
    fun otevri(ucel: String, zprava: String): String {
        val b = Base64.decode(zprava, Base64.DEFAULT)
        if (b.size < 28) throw GeneralSecurityException("Krátká zpráva")
        return stroj(Cipher.DECRYPT_MODE, b.copyOf(12), ucel).doFinal(b, 12, b.size - 12).toString(Charsets.UTF_8)
    }

    private fun stroj(smer: Int, iv: ByteArray, ucel: String) = Cipher.getInstance("AES/GCM/NoPadding").apply {
        init(smer, klic, GCMParameterSpec(128, iv))
        updateAAD(ucel.toByteArray())
    }

    companion object {
        fun nahoda(n: Int) = ByteArray(n).also { SecureRandom().nextBytes(it) }

        /** Jednoznačné označení zprávy: její náhodný začátek, vždy ve stejném zápisu. */
        fun znacka(zprava: String): String = Base64.encodeToString(Base64.decode(zprava, Base64.DEFAULT).copyOf(12), Base64.NO_WRAP)
    }
}

/**
 * Nastavení z telefonu. Běží, jen když je na plátně vidět obrazovka s QR kódem, a jen pro toho, kdo ho vidí.
 *
 * Domácí adresa nemůže mít certifikát, spojení je proto obyčejné http. Všechno podstatné je ale zašifrované klíčem,
 * který je jen v QR kódu za znakem #, a ten prohlížeč po síti nikdy neposílá. Kdo v síti jen poslouchá, neuvidí nic
 * a nic nepošle. Zbývá útočník, který by uvnitř domácí sítě uměl podvrhnout samotnou stránku.
 * Uložený odkaz na kalendář, teploměr ani klíč k Plexu stránka nikdy nevrací.
 */
class Telefon(private val c: Context, private val pocasi: Pocasi, private val ulozeno: () -> Unit) {
    private val volby = Volby(c)
    private val klic = Sifra.nahoda(16)
    private val sifra = Sifra(klic)
    private val misto = Sifra.nahoda(6).joinToString("") { "%02x".format(it) }
    private val videne = HashSet<String>()
    private val spojeni = Collections.synchronizedSet(HashSet<Socket>())
    @Volatile private var zavreno = false
    private val server = ServerSocket(0, 8).apply { soTimeout = 200 }
    private val vlakna = Executors.newFixedThreadPool(4)

    /** Null = projektor není v domácí síti. */
    val adresa: String? = adresaVSiti()?.let { adresa(it) }
    /** Stránka se záznamem teplot, viz [Mereni]. Stejný klíč, jiná stránka. */
    val adresaMereni: String? get() = adresa?.replace("/#", "/mereni#")
    internal val mistni = adresa("127.0.0.1")
    private fun adresa(ip: String) = "http://$ip:${server.localPort}/$misto/#${Base64.encodeToString(klic, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)}"

    init {
        Thread({
            // Server zavírá tohle vlákno samo. Zavření zvenku nechá na Androidu 6 občas viset telefon, který se zrovna připojil.
            server.use { while (!zavreno) try {
                val s = server.accept()
                spojeni += s
                if (zavreno) s.close()
                // Prohlížeč si otevírá spojení do zásoby, jedno vlákno by na nich uvázlo.
                else vlakna.execute { try { s.use(::obsluz) } catch (e: IOException) { /* telefon spojení přerušil */ } finally { spojeni -= s } }
            } catch (e: IOException) { /* nikdo se nepřipojil */ } catch (e: RejectedExecutionException) { /* zavřeno, spojení ukončí konec() */ } }
        }, "telefon").start()
    }

    /** Hned: rozdělané dotazy přeruší, na nové neodpoví a nic už neuloží. Port se uvolní do 200 ms. */
    fun konec() {
        synchronized(this) { zavreno = true }
        vlakna.shutdownNow()
        synchronized(spojeni) { spojeni.forEach { try { it.close() } catch (e: IOException) { /* už je */ } } }
    }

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
        if (!cesta.startsWith("/$misto/")) return odpovez(s, 404, "text/plain", "Nenalezeno")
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
        when ("${prvni[0]} ${cesta.substringAfter("/$misto/")}") {
            // Stránka sama nic tajného neobsahuje.
            "GET " -> odpovez(s, 200, "text/html", soubor("telefon.html"))
            "GET mereni" -> odpovez(s, 200, "text/html", soubor("mereni.html"))
            "GET sifra.js" -> odpovez(s, 200, "text/javascript", soubor("sifra.js"))
            "POST " -> {
                val dotaz = try { JSONObject(sifra.otevri("dotaz", telo)) } catch (e: GeneralSecurityException) { null } catch (e: IllegalArgumentException) { null } catch (e: JSONException) { null }
                // Zachycený dotaz nejde poslat podruhé, ani přepsaný s mezerami navíc.
                val znacka = if (dotaz == null) "" else Sifra.znacka(telo)
                if (dotaz == null || !synchronized(videne) { videne.add(znacka) }) return odpovez(s, 403, "text/plain", "Neplatné")
                val o = try { vyrid(dotaz) } catch (e: Exception) { JSONObject().put("chyba", if (e is IOException) "Projektor je teď bez internetu" else e.message ?: "Nejde uložit") }
                odpovez(s, 200, "text/plain", sifra.zavri("odpoved $znacka", o.toString()))
            }
            else -> odpovez(s, 404, "text/plain", "Nenalezeno")
        }
    }

    private fun soubor(jmeno: String) = c.assets.open(jmeno).use { it.readBytes().toString(Charsets.UTF_8) }

    private fun vyrid(d: JSONObject): JSONObject = when (d.optString("co")) {
        "stav" -> stav()
        "mesto" -> {
            val q = d.optString("q").trim().take(60)
            val m = if (q.length < 2) emptyList() else pocasi.najdi(q)
            JSONObject().put("mesta", JSONArray(m.map { JSONObject().put("jmeno", it.jmeno).put("poloha", it.poloha) }))
        }
        // Zvlášť: server Plexu může chvíli neodpovídat a zbytek stránky na něj nemá čekat.
        "plex" -> {
            val plex = Plex(Kino.sit(c), volby)
            val k = if (plex.prihlasen) try { plex.knihovny() } catch (e: IOException) { plex.najdiServer(); plex.knihovny() } else emptyList()
            JSONObject().put("prihlasen", plex.prihlasen).put("knihovny", JSONArray(k.map { JSONObject().put("klic", it.klic).put("jmeno", it.jmeno) }))
        }
        // Zvlášť: prohledání úložiště chvíli trvá.
        "videa" -> JSONObject().put("povoleno", Vlastni.povoleno(c)).put("vybrano", volby.vlastni)
            .put("slozky", JSONArray(Vlastni.slozky().map { JSONObject().put("cesta", it.cesta).put("pocet", it.pocet) }))
        // Záznam teplot. Prohlédnutí všech souborů chvíli trvá, proto taky zvlášť.
        "mereni" -> JSONObject().put("nazvy", JSONArray(Mereni.NAZVY.filter { it.isNotEmpty() }))
            .put("behy", JSONArray(Merak.prehled(c).map { JSONObject().put("cislo", it.cislo).put("nazev", it.nazev).put("kdy", it.kdy).put("doba", Mereni.doba(it.provozMs)).put("laser", it.laser) }))
        "mereniCsv" -> {
            val s = Merak.slozka(c); val jen = d.optInt("cislo", 0)
            // Od nejstaršího, jak šel čas.
            val b = (if (jen == 0) Mereni.seznam(s).sorted() else listOf(jen)).mapNotNull { Mereni.nacti(s, it) }
            check(b.isNotEmpty()) { "Tohle měření už v projektoru není" }
            JSONObject().put("jmeno", if (jen == 0) "teploty-projektoru.csv" else "teploty-projektoru-$jen.csv").put("csv", Merak.csv(b))
        }
        "mereniNazev" -> {
            val n = Mereni.nazev(d.optString("nazev")); val cislo = d.getInt("cislo")
            synchronized(this) { check(!zavreno) { "Obrazovka s kódem je zavřená" }; check(Mereni.pojmenuj(Merak.slozka(c), cislo, n)) { "Tohle měření už v projektoru není" } }
            JSONObject().put("nazev", n)
        }
        "uloz" -> {
            synchronized(this) { check(!zavreno) { "Nastavení je zavřené" }; uloz(d.getJSONObject("data")) }
            ulozeno()
            stav()
        }
        else -> throw IllegalArgumentException("Neznámý dotaz")
    }

    private fun stav(): JSONObject = JSONObject()
        .put("listky", JSONArray(Spousteni.listky(c).map { it.json() }))
        .put("aplikace", JSONArray(Spousteni.aplikace(c).map { JSONObject().put("balicek", it.balicek).put("jmeno", it.jmeno) }))
        .put("rady", JSONArray(volby.rady.map { it.json() }))
        .put("kalendar", volby.kalendar.isNotEmpty()).put("cidlo", volby.cidlo.isNotEmpty()).put("doma", Doma.pripojeno(c))
        .put("mesto", volby.mesto).put("stridani", volby.stridani).put("klid", volby.klid).put("podleKarty", volby.podleKarty).put("vanoce", volby.vanoce)

    /** Uloží jen to, co stránka poslala. */
    private fun uloz(o: JSONObject) {
        if (o.has("kalendar")) {
            val k = o.getString("kalendar").trim().replace(Regex("^webcal://", RegexOption.IGNORE_CASE), "https://")
            require(k.isEmpty() || Regex("^https://\\S+$").matches(k)) { "Odkaz na kalendář musí začínat https://" }
            volby.kalendar = k
        }
        if (o.has("cidlo")) {
            val k = o.getString("cidlo").trim()
            require(k.isEmpty() || Regex("^https://\\S+$").matches(k)) { "Odkaz na teploměr musí začínat https://" }
            volby.cidlo = k
        }
        if (o.has("vlastni")) {
            val s = o.getString("vlastni")
            // Jen složka, kterou jsme sami nabídli. Telefon nesmí ukázat jinam.
            require(s.isEmpty() || Vlastni.slozky().any { it.cesta == s }) { "Tahle složka v projektoru už není" }
            volby.vlastni = s
        }
        if (o.has("rady")) volby.rady = Rada.seznam(o.getJSONArray("rady")).also { require(it.isNotEmpty()) { "Aspoň jedna řada filmů musí zůstat" } }
        if (o.has("mesto")) {
            val p = o.optString("poloha")
            require(p.isEmpty() || Regex("^-?\\d{1,2}(\\.\\d+)?,-?\\d{1,3}(\\.\\d+)?$").matches(p)) { "Neznámé město" }
            volby.mesto = if (p.isEmpty()) "" else o.getString("mesto").take(80)
            volby.poloha = p
        }
        if (o.has("listky")) {
            // Delší seznam by se potichu ořízl a o lístek by člověk přišel se zprávou „Uloženo“.
            require(o.getJSONArray("listky").length() <= Listek.NEJVYS) { "Na plochu se vejde nejvýš ${Listek.NEJVYS} lístků" }
            val l = Listek.seznam(o.getJSONArray("listky")).also { require(it.isNotEmpty()) { "Aspoň jeden lístek musí zůstat" } }
            // Kdo si Doma přidal sám, tomu už se lístek sám nenabízí.
            synchronized(Volby.LISTKY) {
                // Ovladač obsazený vstup přeskočí a čtvrtý nenabídne, telefon je nesmí propašovat. Při odmítnutí zůstane
                // seznam lístků, jak byl, žádný se potichu neodebere. Pozor: pole zpracovaná výš (kalendář, teploměr,
                // složka videí, řady, město) už v tu chvíli zapsaná jsou, odmítnutí lístků je nevrací.
                val bylo = Spousteni.listky(c)
                Listek.novyNeznamyVstup(bylo, l)?.let { throw IllegalArgumentException("Projektor má jen HDMI 1 až ${Listek.VSTUPU}. Vstup HDMI $it u lístku změň.") }
                Listek.novaDvojice(bylo, l)?.let { throw IllegalArgumentException("Vstup HDMI $it už má jiný lístek. Vyber jiný vstup, nebo jeden z lístků odeber.") }
                if (l.any { it.druh == "doma" }) volby.domaZna = true; if (l.any { it.druh == "tv" }) volby.tvZna = true; volby.listky = l }
        }
        if (o.has("stridani")) volby.stridani = o.getInt("stridani")
        if (o.has("klid")) volby.klid = o.getInt("klid")
        if (o.has("vanoce")) volby.vanoce = o.getBoolean("vanoce")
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
