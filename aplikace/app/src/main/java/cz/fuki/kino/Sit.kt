package cz.fuki.kino

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

class NeprihlasenException : IOException("Přihlášení už neplatí")
class NenalezenoException(url: String) : IOException("Nenalezeno: $url")

/** Bez přihlášení dovolí GitHub z jedné domácnosti 60 dotazů za hodinu. */
class LimitException(minut: Long?) : IOException("GitHub teď nepřijímá další dotazy, " +
    (minut?.let { "uvolní se asi za $it min" } ?: "zkusí se to znovu později"))

/**
 * Stahování. Android 6 nezná novější kořenové certifikáty (hlavně ISRG Root X1),
 * proto si je aplikace nese s sebou (res/raw/koreny.pem). Kontrola certifikátu se nevypíná nikdy.
 */
class Sit(korenyPem: String, iSystemove: Boolean = true) {

    private val tovarna = SSLContext.getInstance("TLS").run {
        val vlastni = spravce(uloziste(korenyPem))
        init(null, arrayOf(if (iSystemove) Spojeny(vlastni, spravce(null)) else vlastni), null)
        socketFactory
    }

    /**
     * Přehrávač vysílání si stahuje sám a jinou cestou mu certifikáty podat nejde. Od téhle chvíle je proto zná každé
     * zabezpečené spojení aplikace. Důvěra se tím jen rozšiřuje o kořeny, které aplikace nese, kontrola zůstává.
     */
    fun iProPrehravac() = HttpsURLConnection.setDefaultSSLSocketFactory(tovarna)

    fun text(url: String, prijmi: String = "application/vnd.github+json"): String = data(url, prijmi).toString(Charsets.UTF_8)

    /**
     * Malá odpověď do paměti. [post] = odeslat místo číst. [jakoServer] = připojit se na IP adresu v [url],
     * ale certifikát musí patřit tomuhle jménu. Kontrola se tím neoslabuje, jen se obejde DNS v domácím routeru.
     */
    fun data(url: String, prijmi: String = "application/json", hlavicky: Map<String, String> = emptyMap(), post: Boolean = false,
             jakoServer: String? = null, cekej: Int = 20_000, nejvys: Int = 8_000_000, drz: (HttpURLConnection) -> Unit = {}): ByteArray {
        val s = otevri(url, prijmi)
        try {
            // Kdo si spojení podrží, může ho z jiného vlákna zrušit.
            drz(s)
            s.connectTimeout = cekej
            hlavicky.forEach { (k, v) -> s.setRequestProperty(k, v) }
            if (jakoServer != null) {
                val h = s as? HttpsURLConnection ?: throw IOException("Nezabezpečené spojení")
                h.hostnameVerifier = HostnameVerifier { _, spojeni -> HttpsURLConnection.getDefaultHostnameVerifier().verify(jakoServer, spojeni) }
            }
            // Přihlašovací údaje v hlavičkách nesmějí odejít na jiný server.
            if (hlavicky.isNotEmpty()) s.instanceFollowRedirects = false
            if (post) { s.requestMethod = "POST"; s.doOutput = true; s.setFixedLengthStreamingMode(0); s.outputStream.close() }
            over(s, url)
            return s.inputStream.use { dovnitr ->
                val ven = ByteArrayOutputStream()
                val b = ByteArray(16 * 1024)
                while (true) {
                    val n = dovnitr.read(b)
                    if (n < 0) break
                    ven.write(b, 0, n)
                    if (ven.size() > nejvys) throw IOException("Odpověď je moc velká")
                }
                ven.toByteArray()
            }
        } finally { s.disconnect() }
    }

    /** Kam server posílá dál. Sám tam nejde a nic nestahuje. Null = neposílá nikam. */
    fun kam(url: String): String? {
        val s = otevri(url, "text/html")
        try {
            s.instanceFollowRedirects = false
            s.requestMethod = "HEAD"
            val kod = s.responseCode
            if (kod in 300..399) return s.getHeaderField("Location")
            over(s, url)
            return null
        } finally { s.disconnect() }
    }

    /** Všechny soubory vydání. Když vydání není, vrátí null. Běžně stačí jediný dotaz. */
    fun vydani(zdroj: Zdroj, znacka: String): JSONArray? {
        val v = try { JSONObject(text(zdroj.vydani(znacka))) } catch (e: NenalezenoException) { return null }
        val vse = v.getJSONArray("assets")
        if (vse.length() < Zdroj.NA_STRANU) return vse
        // Dlouhý seznam by mohl být useknutý, proto se přečte po stránkách.
        val cely = JSONArray()
        var strana = 1
        while (true) {
            val cast = JSONArray(text(zdroj.soubory(v.getLong("id"), strana++)))
            for (k in 0 until cast.length()) cely.put(cast.get(k))
            if (cast.length() < Zdroj.NA_STRANU) return cely
        }
    }

    /**
     * Stáhne soubor do [cil]. Přerušené stahování naváže. Na místo ho dá, až když sedí velikost i otisk,
     * takže poškozené video se k Projectivy nikdy nedostane.
     */
    fun stahni(url: String, cil: File, velikost: Long, sha256: String, stop: () -> Boolean = { false }) {
        val cast = File(cil.path + ".part")
        if (cast.length() > velikost) cast.delete()
        if (cast.length() < velikost) {
            val od = cast.length()
            val s = otevri(url, "application/octet-stream", od)
            try {
                // 416: server takový rozsah nemá, příště začneme znovu.
                if (s.responseCode == 416) { cast.delete(); throw IOException("Server odmítl navázat stahování") }
                over(s, url)
                val navazuje = od > 0 && s.responseCode == 206
                FileOutputStream(cast, navazuje).use { ven ->
                    s.inputStream.use { dovnitr ->
                        val b = ByteArray(128 * 1024)
                        var celkem = if (navazuje) od else 0L
                        while (true) {
                            if (stop()) throw IOException("Stahování přerušeno, příště naváže")
                            val n = dovnitr.read(b)
                            if (n < 0) break
                            celkem += n
                            if (celkem > velikost) break
                            ven.write(b, 0, n)
                        }
                    }
                    ven.fd.sync()
                }
            } finally { s.disconnect() }
        }
        if (cast.length() < velikost) throw IOException("Stahování není celé, příště naváže")
        if (cast.length() != velikost || otisk(cast) != sha256) {
            cast.delete()
            throw IOException("Stažený soubor nesouhlasí s otiskem, zahozen")
        }
        // Otevírá ho jiná aplikace: video Projectivy, novou verzi instalátor Androidu.
        if (!cast.setReadable(true, false)) throw IOException("Soubor nejde zpřístupnit: ${cil.name}")
        if (!cast.renameTo(cil)) throw IOException("Soubor nejde uložit: ${cil.name}")
    }

    private fun otevri(url: String, prijmi: String, od: Long = 0): HttpURLConnection {
        val s = URL(url).openConnection() as HttpURLConnection
        if (s is HttpsURLConnection) s.sslSocketFactory = tovarna
        s.connectTimeout = 20_000
        s.readTimeout = 30_000
        s.useCaches = false
        s.setRequestProperty("Accept", prijmi)
        s.setRequestProperty("User-Agent", "fuki-kino")
        // Bez tohohle by Android odpověď potichu rozbaloval a velikost by neseděla.
        s.setRequestProperty("Accept-Encoding", "identity")
        if (od > 0) s.setRequestProperty("Range", "bytes=$od-")
        return s
    }

    private fun over(s: HttpURLConnection, url: String) {
        val kod = s.responseCode
        if (kod == 404) throw NenalezenoException(url)
        if (kod == 401) throw NeprihlasenException()
        if (kod == 429 || kod == 403 && s.getHeaderField("X-RateLimit-Remaining") == "0") throw LimitException(zaKolikMinut(s))
        if (kod !in 200..299) throw IOException("Server odpověděl $kod")
    }

    /** Počítá se z hodin GitHubu, ne projektoru. */
    private fun zaKolikMinut(s: HttpURLConnection): Long? {
        val konec = s.getHeaderField("X-RateLimit-Reset")?.toLongOrNull() ?: return null
        return if (s.date == 0L) null else ((konec - s.date / 1000) / 60 + 1).coerceIn(1, 60)
    }

    private class Spojeny(val a: X509TrustManager, val b: X509TrustManager) : X509TrustManager {
        override fun checkClientTrusted(c: Array<X509Certificate>, t: String) = throw CertificateException("Nepoužívá se")
        override fun checkServerTrusted(c: Array<X509Certificate>, t: String) =
            try { a.checkServerTrusted(c, t) } catch (e: CertificateException) { b.checkServerTrusted(c, t) }
        override fun getAcceptedIssuers(): Array<X509Certificate> = a.acceptedIssuers + b.acceptedIssuers
    }

    companion object {
        private val CERTIFIKAT = Regex("-----BEGIN CERTIFICATE-----.*?-----END CERTIFICATE-----", RegexOption.DOT_MATCHES_ALL)

        private fun uloziste(pem: String) = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            val f = CertificateFactory.getInstance("X.509")
            CERTIFIKAT.findAll(pem).forEachIndexed { i, m ->
                setCertificateEntry("koren$i", f.generateCertificate(m.value.byteInputStream()))
            }
        }

        private fun spravce(u: KeyStore?): X509TrustManager =
            TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).run {
                init(u)
                trustManagers.filterIsInstance<X509TrustManager>().first()
            }

        fun otisk(f: File): String {
            val d = MessageDigest.getInstance("SHA-256")
            f.inputStream().use { s ->
                val b = ByteArray(128 * 1024)
                while (true) { val n = s.read(b); if (n < 0) break; d.update(b, 0, n) }
            }
            return d.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
