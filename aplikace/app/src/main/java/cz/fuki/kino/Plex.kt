package cz.fuki.kino

import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.Calendar

/** Film nebo díl z domácího Plexu. */
data class Titul(val klic: String, val nazev: String, val radek: String, val popis: String, val plakat: String, val pozadi: String, val zhlednuto: Float,
    /** Stejné u všech dílů a sérií jednoho seriálu. */
    val celek: String = klic,
    /** Stejný film bývá v Plexu dvakrát, ve 4K a v běžné kvalitě. */
    val ve4k: Boolean = false,
    /** Kolik milisekund zbývá do konce, 0 = neví se. */
    val doKonce: Long = 0)

/**
 * Rozkoukané a nové věci z Plexu. Přihlašuje se kódem na plex.tv/link, heslo aplikace nikdy nevidí.
 * Klíč zůstává v projektoru a posílá se jen Plexu a domácímu serveru, vždy šifrovaně a v hlavičce, ne v adrese.
 */
class Plex(private val sit: Sit, private val volby: Volby, private val web: String = "https://plex.tv") {
    data class Kod(val id: Long, val kod: String)
    data class Server(val id: String, val jmeno: String, val adresa: String, val jmenoCertifikatu: String?, val klic: String) {
        fun json() = JSONObject().put("id", id).put("jmeno", jmeno).put("adresa", adresa).put("cert", jmenoCertifikatu ?: "").put("klic", klic).toString()
    }

    val prihlasen get() = volby.plexKlic.isNotEmpty()
    val server: Server? get() = try {
        JSONObject(volby.plexServer).let { Server(it.getString("id"), it.getString("jmeno"), it.getString("adresa"), it.getString("cert").ifEmpty { null }, it.getString("klic")) }
    } catch (e: org.json.JSONException) { null }

    private fun hlavicky(klic: String = "") = mapOf("X-Plex-Client-Identifier" to volby.zarizeni, "X-Plex-Product" to "Fuki Kino",
        "X-Plex-Version" to BuildConfig.VERSION_NAME, "X-Plex-Platform" to "Android", "X-Plex-Device-Name" to "Projektor") +
        if (klic.isEmpty()) emptyMap() else mapOf("X-Plex-Token" to klic)

    fun novyKod(): Kod = JSONObject(String(sit.data("$web/api/v2/pins", hlavicky = hlavicky(), post = true))).let { Kod(it.getLong("id"), it.getString("code")) }

    /** Zadal už kód na telefonu? Když ano, klíč se uloží. */
    fun potvrzeno(k: Kod): Boolean {
        val o = JSONObject(String(sit.data("$web/api/v2/pins/${k.id}", hlavicky = hlavicky())))
        val klic = if (o.isNull("authToken")) "" else o.optString("authToken")
        if (klic.isEmpty()) return false
        volby.plexServer = ""
        volby.plexKlic = klic
        return true
    }

    fun odhlas() { volby.plexKlic = ""; volby.plexServer = "" }

    /** Najde server, který odpovídá: nejdřív doma, pak zvenku, nakonec přes Plex. */
    fun najdiServer(): Server {
        val zdroje = JSONArray(String(sit.data("$web/api/v2/resources?includeHttps=1&includeRelay=1", hlavicky = hlavicky(volby.plexKlic))))
        for (s in moznosti(zdroje)) {
            try {
                sit.data("${s.adresa}/library/sections", hlavicky = hlavicky(s.klic), jakoServer = s.jmenoCertifikatu, cekej = 4_000)
                volby.plexServer = s.json()
                return s
            } catch (e: NeprihlasenException) { throw e } catch (e: IOException) { /* další adresa */ }
        }
        throw IOException("Server Plex neodpovídá")
    }

    data class Knihovna(val klic: String, val jmeno: String, val filmy: Boolean)

    /** Knihovny s filmy a seriály. Hudba a fotky na plochu nepatří. */
    fun knihovny(): List<Knihovna> {
        val s = server ?: najdiServer()
        return prectiKnihovny(JSONObject(String(sit.data("${s.adresa}/library/sections", hlavicky = hlavicky(s.klic), jakoServer = s.jmenoCertifikatu, cekej = 6_000))))
    }

    fun rada(r: Rada): List<Titul> = when (r.druh) {
        "rozkoukane" -> tituly("/library/onDeck")
        "vanoce" -> vanocni()
        // U seriálů přijde každý díl nebo série zvlášť, na ploše stačí seriál jednou.
        "nove" -> tituly("/library/recentlyAdded").distinctBy { it.celek }
        else -> tituly("/library/sections/${r.klic}/recentlyAdded").distinctBy { it.celek }
    }

    /** Všechny řady plochy a server, ze kterého jsou. Null u řady = teď se nenačetla. */
    fun rady(r: List<Rada>): Pair<String, List<Pair<Rada, List<Titul>?>>> = sNahradnim(r, { zkus { rada(it) } }, { zkus { najdiServer() } != null }).let { (server?.id ?: "") to it }

    private fun <T> zkus(co: () -> T): T? = try { co() } catch (e: Exception) { android.util.Log.w("FukiKino", e.javaClass.simpleName); null }

    /** Vánoční filmy, které [obnovVanocni] našel naposledy. Na síť se neptá. */
    private fun vanocni(): List<Titul> = ulozeneVanocni()?.let { (o, _) -> precti(o) }.orEmpty()

    private fun ulozeneVanocni(): Pair<JSONObject, Long>? = try {
        JSONObject(volby.vanocniFilmy).takeIf { it.getString("server") == server?.id }?.let { it to it.getLong("kdy") }
    } catch (e: org.json.JSONException) { null }

    /** Projde celé filmové knihovny, proto jen jednou za půl dne. Když se to nepovede celé, zůstane, co bylo. Vrátí, jestli se něco změnilo. */
    fun obnovVanocni(ted: Long = System.currentTimeMillis()): Boolean {
        val s = server ?: return false
        val stare = ulozeneVanocni()
        if (stare != null && ted - stare.second in 0 until 12 * 3_600_000) return false
        val nalez = ArrayList<JSONObject>()
        for (k in knihovny().filter { it.filmy }) nalez += projdi { od ->
            val h = hlavicky(s.klic) + mapOf("X-Plex-Container-Start" to "$od", "X-Plex-Container-Size" to "$STRANA")
            JSONObject(String(sit.data("${s.adresa}/library/sections/${k.klic}/all?type=1&excludeElements=Genre,Country,Director,Writer,Role,Collection", hlavicky = h, jakoServer = s.jmenoCertifikatu, cekej = 6_000)))
        }
        // Mezitím se mohl změnit server, pak nález patří jinam.
        if (server?.id != s.id) return false
        val nove = JSONArray(nalez.distinctBy { it.optString("ratingKey") }.sortedBy { it.optString("title") }.take(40))
        val stejne = stare?.first?.getJSONObject("MediaContainer")?.getJSONArray("Metadata")?.toString() == nove.toString()
        volby.vanocniFilmy = JSONObject().put("server", s.id).put("kdy", ted).put("MediaContainer", JSONObject().put("Metadata", nove)).toString()
        return !stejne
    }

    private fun tituly(cesta: String): List<Titul> {
        val s = server ?: najdiServer()
        val h = hlavicky(s.klic) + mapOf("X-Plex-Container-Start" to "0", "X-Plex-Container-Size" to "24")
        return precti(JSONObject(String(sit.data(s.adresa + cesta, hlavicky = h, jakoServer = s.jmenoCertifikatu, cekej = 6_000))))
    }

    /** Obrázek zmenšený už na serveru. */
    fun obrazek(cesta: String, sirka: Int, vyska: Int): ByteArray {
        val s = server ?: throw IOException("Plex není připojený")
        val url = "${s.adresa}/photo/:/transcode?width=$sirka&height=$vyska&minSize=1&upscale=1&url=${URLEncoder.encode(cesta, "UTF-8")}"
        return sit.data(url, "image/*", hlavicky(s.klic), jakoServer = s.jmenoCertifikatu, cekej = 6_000)
    }

    companion object {
        private const val STRANA = 200
        private val POLE = listOf("ratingKey", "type", "title", "year", "duration", "viewOffset", "thumb", "art", "summary")

        /** Když mlčí všechny řady ze sítě, zkusí najít server na jiné adrese. Vánoční řada je uložená v projektoru, o síti nic neříká. */
        internal fun sNahradnim(r: List<Rada>, nacti: (Rada) -> List<Titul>?, najdi: () -> Boolean): List<Pair<Rada, List<Titul>?>> {
            val t = r.map { it to nacti(it) }
            return if (t.filter { it.first.druh != "vanoce" }.all { it.second == null } && najdi()) r.map { it to nacti(it) } else t
        }

        /** Nenačtená řada zůstane, jaká byla, ale jen ze stejného serveru. Z jiného by plakáty otevíraly cizí filmy. */
        internal fun sloucit(t: List<Pair<Rada, List<Titul>?>>, stare: List<Pair<Rada, List<Titul>>>, stejnyServer: Boolean): List<Pair<Rada, List<Titul>>> =
            t.map { (x, n) -> x to (n ?: if (stejnyServer) stare.firstOrNull { it.first == x }?.second.orEmpty() else emptyList()) }.filter { it.second.isNotEmpty() }

        /** Celá knihovna po stránkách, dlouhých tak, jak je server opravdu pošle. Nedokončené procházení je chyba, ne kratší seznam. */
        internal fun projdi(stranka: (Int) -> JSONObject): List<JSONObject> {
            val v = ArrayList<JSONObject>()
            var od = 0
            var minula: String? = null
            // Jednou ohlášený počet platí dál, i když ho další stránka zamlčí.
            var celkem: Int? = null
            while (true) {
                val o = stranka(od).getJSONObject("MediaContainer")
                val p = o.optJSONArray("Metadata") ?: JSONArray()
                if (o.has("totalSize")) celkem = o.getInt("totalSize")
                if (o.has("offset") && o.getInt("offset") != od) throw IOException("Plex poslal jinou stránku")
                if (p.length() == 0) { if (celkem != null && od < celkem) throw IOException("Knihovna nepřišla celá"); return v }
                val prvni = p.getJSONObject(0).optString("ratingKey")
                // Server, který na stránky nedbá, pošle pokaždé všechno.
                if (prvni == minula) { if (celkem != null) throw IOException("Plex opakuje stránku"); return v }
                minula = prvni
                v += vyberVanocni(p)
                od += p.length()
                if (celkem != null && od >= celkem) return v
            }
        }

        /** Vánoční z jedné stránky knihovny, jen s tím, co plocha potřebuje. */
        internal fun vyberVanocni(p: JSONArray): List<JSONObject> = (0 until p.length()).map { p.getJSONObject(it) }
            .filter { Vanoce.film(it.optString("title"), it.optString("originalTitle")) }
            .map { x -> JSONObject().apply {
                for (k in POLE) if (x.has(k)) put(k, x.get(k))
                x.optJSONArray("Media")?.let { m -> put("Media", JSONArray((0 until m.length()).map { JSONObject().put("videoResolution", m.getJSONObject(it).optString("videoResolution")) })) }
            } }

        /** „skončí ve 22:45“, když se film pustí v čase [ted]. */
        internal fun skonci(doKonce: Long, ted: Calendar): String {
            val k = (ted.clone() as Calendar).apply { timeInMillis += doKonce }
            val h = k.get(Calendar.HOUR_OF_DAY)
            return "skončí ${if (h in setOf(2, 3, 4, 12, 13, 14) || h >= 20) "ve" else "v"} $h:${"%02d".format(k.get(Calendar.MINUTE))}"
        }

        fun odkaz(server: String, klic: String): Uri = Uri.parse("plex://server://$server/com.plexapp.plugins.library/library/metadata/$klic")

        /** Jen šifrovaná spojení. Vlastní servery dřív než sdílené, domácí síť dřív než internet. */
        internal fun moznosti(zdroje: JSONArray): List<Server> {
            class M(val poradi: Int, val s: Server)
            val v = ArrayList<M>()
            for (i in 0 until zdroje.length()) {
                val z = zdroje.getJSONObject(i)
                if ("server" !in z.optString("provides").split(",")) continue
                val klic = z.optString("accessToken")
                if (klic.isEmpty() || z.isNull("accessToken")) continue
                val cizi = if (z.optBoolean("owned")) 0 else 100
                val sp = z.optJSONArray("connections") ?: continue
                for (j in 0 until sp.length()) {
                    val c = sp.getJSONObject(j)
                    val uri = c.optString("uri").trimEnd('/')
                    if (!uri.startsWith("https://")) continue
                    val misto = if (c.optBoolean("relay")) 40 else if (c.optBoolean("local")) 0 else 20
                    val id = z.getString("clientIdentifier")
                    v += M(cizi + misto, Server(id, z.optString("name"), uri, null, klic))
                    // Router může jméno domácí adresy odmítnout přeložit. Pak stejný certifikát přes IP adresu.
                    val ip = c.optString("address")
                    val jmeno = uri.removePrefix("https://").substringBefore(':').substringBefore('/')
                    if (c.optBoolean("local") && Regex("\\d{1,3}(\\.\\d{1,3}){3}").matches(ip) && jmeno != ip) {
                        v += M(cizi + misto + 1, Server(id, z.optString("name"), "https://$ip:${c.optInt("port", 32400)}", jmeno, klic))
                    }
                }
            }
            return v.sortedBy { it.poradi }.map { it.s }
        }

        internal fun prectiKnihovny(o: JSONObject): List<Knihovna> {
            val p = o.getJSONObject("MediaContainer").optJSONArray("Directory") ?: return emptyList()
            return (0 until p.length()).map { p.getJSONObject(it) }.filter { it.optString("type") in setOf("movie", "show") }
                .map { Knihovna(it.getString("key"), it.optString("title"), it.optString("type") == "movie") }.filter { it.jmeno.isNotEmpty() }
        }

        internal fun precti(o: JSONObject): List<Titul> {
            val p = o.getJSONObject("MediaContainer").optJSONArray("Metadata") ?: return emptyList()
            return (0 until p.length()).mapNotNull { titul(p.getJSONObject(it)) }
        }

        private fun titul(m: JSONObject): Titul? {
            fun t(k: String) = if (m.isNull(k)) "" else m.optString(k)
            val klic = t("ratingKey").ifEmpty { return null }
            val rada = if (m.has("parentIndex")) m.optInt("parentIndex") else 0
            val dil = if (m.has("index")) m.optInt("index") else 0
            val delka = m.optLong("duration")
            val od = m.optLong("viewOffset")
            val zbyva = if (od in 1 until delka) "zbývá ${cas(delka - od)}" else if (delka > 0) cas(delka) else ""
            val casti = when (t("type")) {
                "episode" -> listOf(if (rada > 0 && dil > 0) "$rada. série, $dil. díl" else "", t("title"), zbyva)
                "season" -> listOf(if (dil > 0) "$dil. série" else t("title"))
                "movie" -> listOf(t("year"), zbyva)
                "show" -> listOf(t("year"))
                else -> return null // hudba a fotky na plochu nepatří
            }
            val nazev = when (t("type")) { "episode" -> t("grandparentTitle"); "season" -> t("parentTitle"); else -> "" }.ifEmpty { t("title") }
            return Titul(klic, nazev, casti.filter { it.isNotEmpty() }.joinToString("  •  "), t("summary").ifEmpty { t("parentSummary") },
                t("grandparentThumb").ifEmpty { t("thumb") }.ifEmpty { t("parentThumb") }, t("art").ifEmpty { t("grandparentArt") },
                if (delka > 0) (od.toFloat() / delka).coerceIn(0f, 1f) else 0f,
                when (t("type")) { "episode" -> t("grandparentRatingKey"); "season" -> t("parentRatingKey"); else -> "" }.ifEmpty { klic },
                m.optJSONArray("Media")?.let { p -> (0 until p.length()).any { p.optJSONObject(it)?.optString("videoResolution").equals("4k", true) } } ?: false,
                if (t("type") in setOf("movie", "episode") && delka > od) delka - od else 0)
        }

        internal fun cas(ms: Long): String {
            val m = ((ms + 30_000) / 60_000).coerceAtLeast(1)
            return if (m < 60) "$m min" else if (m % 60 == 0L) "${m / 60} h" else "${m / 60} h ${m % 60} min"
        }
    }
}
