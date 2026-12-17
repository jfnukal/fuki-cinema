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
    val doKonce: Long = 0,
    /** Kdy se na to naposledy koukalo, ve vteřinách. */
    val naposledy: Long = 0,
    /** Server, kterému titul patří. Stejné číslo má na jiném serveru jiný film. */
    val server: String = "")

/** Co plakát prozradí o souboru: český zvuk a HDR. */
data class Znacky(val cz: Boolean, val hdr: Boolean)

/**
 * Rozkoukané a nové věci z Plexu. Přihlašuje se kódem na plex.tv/link, heslo aplikace nikdy nevidí.
 * Klíč zůstává v projektoru a posílá se jen Plexu a domácímu serveru, vždy šifrovaně a v hlavičce, ne v adrese.
 */
class Plex(private val sit: Sit, private val volby: Volby, private val web: String = "https://plex.tv") {
    data class Kod(val id: Long, val kod: String)
    data class Server(val id: String, val jmeno: String, val adresa: String, val jmenoCertifikatu: String?, val klic: String) {
        /** Server a účet dohromady. Na jednom serveru má každý svoje rozkoukané i zhlédnuté. */
        val kdo get() = "$id/$klic"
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
        synchronized(PRIHLASENI) { volby.plexServer = ""; volby.plexKlic = klic; volby.vanocniFilmy = "" }
        return true
    }

    fun odhlas() = synchronized(PRIHLASENI) { volby.plexKlic = ""; volby.plexServer = ""; volby.vanocniFilmy = "" }

    /** Najde server, který odpovídá: nejdřív doma, pak zvenku, nakonec přes Plex. */
    fun najdiServer(): Server {
        val prihlaseni = volby.plexKlic
        val zdroje = JSONArray(String(sit.data("$web/api/v2/resources?includeHttps=1&includeRelay=1", hlavicky = hlavicky(prihlaseni))))
        for (s in moznosti(zdroje)) {
            try {
                sit.data("${s.adresa}/library/sections", hlavicky = hlavicky(s.klic), jakoServer = s.jmenoCertifikatu, cekej = 4_000)
            } catch (e: NeprihlasenException) { throw e } catch (e: IOException) { continue /* další adresa */ }
            ulozServer(s, prihlaseni)
            return s
        }
        throw IOException("Server Plex neodpovídá")
    }

    /** Mezitím se mohl Plex odpojit nebo přihlásit jiný účet. Pozdní odpověď nesmí vrátit ten starý. */
    internal fun ulozServer(s: Server, prihlaseni: String) = synchronized(PRIHLASENI) {
        if (volby.plexKlic != prihlaseni) throw IOException("Přihlášení k Plexu se změnilo")
        volby.plexServer = s.json()
    }

    data class Knihovna(val klic: String, val jmeno: String, val filmy: Boolean)

    /** Knihovny s filmy a seriály. Hudba a fotky na plochu nepatří. */
    fun knihovny(): List<Knihovna> {
        val s = server ?: najdiServer()
        return prectiKnihovny(JSONObject(String(sit.data("${s.adresa}/library/sections", hlavicky = hlavicky(s.klic), jakoServer = s.jmenoCertifikatu, cekej = 6_000))))
    }

    fun rada(r: Rada): List<Titul> = when (r.druh) {
        "rozkoukane" -> vlozDalsi(tituly("/library/onDeck"), dalsi?.takeIf { it.kdo == server?.kdo }?.filmy.orEmpty())
        "stihnu" -> Stihnu.cas(volby)?.let { stihnu(it).filmy }.orEmpty()
        "vanoce" -> vanocni()
        // U seriálů přijde každý díl nebo série zvlášť, na ploše stačí seriál jednou.
        "nove" -> tituly("/library/recentlyAdded").distinctBy { it.celek }
        else -> tituly("/library/sections/${r.klic}/recentlyAdded").distinctBy { it.celek }
    }

    /** Všechny řady plochy a čí jsou ([Server.kdo]). Null u řady = teď se nenačetla. [stihnuCele] viz [Stihnute]. */
    class Nactene(val kdo: String, val rady: List<Pair<Rada, List<Titul>?>>, val stihnuCele: Boolean)

    fun rady(r: List<Rada>): Nactene {
        var cele = true
        fun nacti(x: Rada) = if (x.druh != "stihnu") rada(x) else Stihnu.cas(volby)?.let { cas -> stihnu(cas).also { cele = it.cele }.filmy }.orEmpty()
        val t = sNahradnim(r, { zkus { nacti(it) } }, { zkus { najdiServer() } != null })
        return Nactene(server?.kdo ?: "", t, cele)
    }

    private fun <T> zkus(co: () -> T): T? = try { co() } catch (e: Exception) { android.util.Log.w("FukiKino", e.javaClass.simpleName); null }

    /** Vánoční filmy, které [obnovVanocni] našel naposledy. Na síť se neptá. */
    private fun vanocni(): List<Titul> = ulozeneVanocni()?.let { (o, _) -> precti(o, o.getString("server")) }.orEmpty()

    private fun ulozeneVanocni(): Pair<JSONObject, Long>? = try {
        JSONObject(volby.vanocniFilmy).takeIf { it.getString("server") == server?.id }?.let { it to it.getLong("kdy") }
    } catch (e: org.json.JSONException) { null }

    /** Projde celé filmové knihovny, proto jen jednou za půl dne. Když se to nepovede celé, zůstane, co bylo. Vrátí, jestli se něco změnilo. */
    fun obnovVanocni(ted: Long = System.currentTimeMillis()): Boolean {
        val s = server ?: return false
        val stare = ulozeneVanocni()
        if (stare != null && ted - stare.second in 0 until 12 * 3_600_000) return false
        val nalez = ArrayList<JSONObject>()
        for (k in knihovny().filter { it.filmy }) nalez += projdi { od -> stranka(s, "/library/sections/${k.klic}/all?type=1&$BEZ_LIDI,Collection", od, STRANA) }
        // Mezitím se mohl změnit server nebo účet, pak nález patří jinam.
        if (server?.kdo != s.kdo) return false
        val nove = JSONArray(nalez.distinctBy { it.optString("ratingKey") }.sortedBy { it.optString("title") }.take(40))
        val stejne = stare?.first?.getJSONObject("MediaContainer")?.getJSONArray("Metadata")?.toString() == nove.toString()
        volby.vanocniFilmy = JSONObject().put("server", s.id).put("kdy", ted).put("MediaContainer", JSONObject().put("Metadata", nove)).toString()
        return !stejne
    }

    /** Filmy, které se do času stihnou. [cele] = false: část Plexu neodpověděla, ale co je tu, to platí. */
    class Stihnute(val filmy: List<Titul>, val cele: Boolean)

    /**
     * Neviděné filmy, které skončí do [cas]. Nejdřív rozkoukané, pak nejnovější, z každé knihovny střídavě.
     * „Nic se nevejde“ se smí říct, jen když se prošlo všechno. Jinak je prázdný výsledek chyba.
     */
    fun stihnu(cas: Long, ted: Long = Stihnu.ted()): Stihnute {
        var cele = true
        fun <T> zkusCast(co: () -> T): T? = try { co() } catch (e: NeprihlasenException) { throw e } catch (e: IOException) { cele = false; null } catch (e: org.json.JSONException) { cele = false; null }
        val s = server ?: najdiServer()
        val rozkoukane = zkusCast { tituly("/library/onDeck") }.orEmpty().filter { it.zhlednuto > 0 && Stihnu.vejdeSe(it, cas, ted) }
        val zKnihoven = knihovny().filter { it.filmy }.map { k ->
            val v = ArrayList<Titul>()
            // Po stránkách, dokud jich není dost. Na krátký večer se prohledá víc, na dlouhý stačí první stránka.
            zkusCast { stranky({ od -> stranka(s, "/library/sections/${k.klic}/all?type=1&unwatched=1&sort=addedAt:desc&$BEZ_LIDI,Collection", od, STRANA) }) { o ->
                v += precti(o, s.id).filter { Stihnu.vejdeSe(it, cas, ted) }
                v.size < NEJVYS_STIHNU
            } }
            v
        }
        val stridave = (0 until (zKnihoven.maxOfOrNull { it.size } ?: 0)).flatMap { i -> zKnihoven.mapNotNull { it.getOrNull(i) } }
        val filmy = (rozkoukane + stridave).distinctBy { it.klic }.take(NEJVYS_STIHNU)
        if (filmy.isEmpty() && !cele) throw IOException("Plex neodpověděl celý")
        return Stihnute(filmy, cele)
    }

    /**
     * Další díl filmové série: co jde v kolekci po nedávno dokoukaném filmu a ještě se nevidělo.
     * Plex to umí jen u seriálů. Vrátí, jestli se něco změnilo.
     */
    fun obnovDalsi(ted: Long = System.currentTimeMillis()): Boolean {
        val s = server ?: return false
        class Dokoukany(val klic: String, val sekce: String, val kdy: Long)
        val d = knihovny().filter { it.filmy }.flatMap { k ->
            val p = stranka(s, "/library/sections/${k.klic}/all?type=1&sort=lastViewedAt:desc&$BEZ_LIDI,Collection", 0, 10).getJSONObject("MediaContainer").optJSONArray("Metadata") ?: JSONArray()
            (0 until p.length()).map { p.getJSONObject(it) }.filter { it.optInt("viewCount") > 0 && it.optLong("viewOffset") == 0L }
                .map { Dokoukany(it.optString("ratingKey"), k.klic, it.optLong("lastViewedAt")) }
        }.filter { Regex("\\d+").matches(it.klic) && ted / 1000 - it.kdy < 60 * 86_400 }.sortedByDescending { it.kdy }.take(4)
        val podle = d.joinToString { "${it.klic}@${it.kdy}" }
        val stare = dalsi?.takeIf { it.kdo == s.kdo }
        // Po čase znovu i beze změny: další díl mohl do knihovny teprve přibýt.
        if (stare != null && stare.podle == podle && ted - stare.kdy in 0 until DALSI_PLATI) return false
        val nalez = d.mapNotNull { x ->
            val m = stranka(s, "/library/metadata/${x.klic}?$BEZ_LIDI", 0, 1).getJSONObject("MediaContainer").optJSONArray("Metadata")?.optJSONObject(0) ?: return@mapNotNull null
            kolekce(m).take(5).mapNotNull { (id, jmeno) ->
                // Řadí se podle premiéry, tak jdou díly za sebou i v kolekci, kterou nikdo neseřadil.
                val p = serie { od -> stranka(s, "/library/sections/${x.sekce}/all?type=1&collection=$id&sort=originallyAvailableAt:asc&$BEZ_LIDI,Collection", od, 50) } ?: return@mapNotNull null
                dalsiDil(p, x.klic)?.let { titul(it, s.id) }?.let { t -> p.length() to t.copy(radek = "Další díl: $jmeno  •  ${t.radek}", naposledy = x.kdy) }
            }.minByOrNull { it.first }?.second
        }.distinctBy { it.klic }
        if (server?.kdo != s.kdo) return false
        dalsi = Dalsi(s.kdo, podle, ted, nalez)
        return nalez != stare?.filmy.orEmpty()
    }

    /** Doplní značky k titulům, u kterých je ještě neznáme. Ukládá jen to, co Plex opravdu řekl. */
    fun zjistiZnacky(t: List<Titul>, ted: Long = System.currentTimeMillis()) {
        val s = server ?: return
        fun zeptej(klice: List<String>): Map<String, Znacky> {
            val p = try { stranka(s, "/library/metadata/${klice.joinToString(",")}?$BEZ_LIDI,Collection", 0, klice.size).getJSONObject("MediaContainer").optJSONArray("Metadata") } catch (e: NenalezenoException) { null } ?: return emptyMap()
            return (0 until p.length()).map { p.getJSONObject(it) }.mapNotNull { f -> prectiZnacky(f)?.let { f.optString("ratingKey") to it } }.toMap()
        }
        fun uloz(n: Map<String, Znacky>) = n.forEach { (k, z) -> znacky["${s.id}/$k"] = z }
        val nevi = t.filter { it.server == s.id && Regex("\\d+").matches(it.klic) }.map { it.klic }.distinct()
            .filter { k -> !znacky.containsKey("${s.id}/$k") && znackyZkusene["${s.id}/$k"].let { it == null || ted - it !in 0 until ZNACKY_ZNOVU } }
        val chybi = nevi.chunked(20).flatMap { kus -> zeptej(kus).let { n -> uloz(n.filterKeys { it in kus }); kus - n.keys } }
        // Co v hromadné odpovědi chybělo nebo bylo bez stop, zkusí se samotné.
        for (k in chybi.take(NEJVYS_PO_JEDNOM)) { znackyZkusene["${s.id}/$k"] = ted; uloz(zeptej(listOf(k)).filterKeys { it == k }) }
    }

    fun znacky(t: Titul): Znacky? = znacky["${t.server}/${t.klic}"]

    private fun stranka(s: Server, cesta: String, od: Int, kolik: Int) = JSONObject(String(sit.data(s.adresa + cesta,
        hlavicky = hlavicky(s.klic) + mapOf("X-Plex-Container-Start" to "$od", "X-Plex-Container-Size" to "$kolik"), jakoServer = s.jmenoCertifikatu, cekej = 6_000)))

    private fun tituly(cesta: String): List<Titul> {
        val s = server ?: najdiServer()
        val h = hlavicky(s.klic) + mapOf("X-Plex-Container-Start" to "0", "X-Plex-Container-Size" to "24")
        return precti(JSONObject(String(sit.data(s.adresa + cesta, hlavicky = h, jakoServer = s.jmenoCertifikatu, cekej = 6_000))), s.id)
    }

    /** Obrázek zmenšený už na serveru. [adresa] je z [obrazekZ]: na jiném serveru by na stejné cestě byl cizí plakát. */
    fun obrazek(adresa: String, sirka: Int, vyska: Int): ByteArray {
        val s = server ?: throw IOException("Plex není připojený")
        val (ci, cesta) = adresa.split(' ', limit = 2)
        if (ci != s.id) throw IOException("Obrázek je z jiného serveru")
        val url = "${s.adresa}/photo/:/transcode?width=$sirka&height=$vyska&minSize=1&upscale=1&url=${URLEncoder.encode(cesta, "UTF-8")}"
        return sit.data(url, "image/*", hlavicky(s.klic), jakoServer = s.jmenoCertifikatu, cekej = 6_000)
    }

    companion object {
        private const val STRANA = 200
        private const val NEJVYS_STIHNU = 24
        private const val NEJVETSI_SERIE = 20
        private const val NEJVYS_STRAN = 1_000
        private const val DALSI_PLATI = 3_600_000L
        /** Film bez údajů o stopách se zkusí znovu nejdřív za hodinu a nejvýš tolik filmů najednou. */
        private const val ZNACKY_ZNOVU = 3_600_000L
        private const val NEJVYS_PO_JEDNOM = 60
        /** Drží pohromadě přihlášení a server, který k němu patří. */
        private val PRIHLASENI = Any()
        /** Herci a štáb dělají většinu odpovědi a plocha je nepotřebuje. */
        private const val BEZ_LIDI = "excludeElements=Genre,Country,Director,Writer,Role,Producer,Similar,Rating,Guid,UltraBlurColors,Image"

        private class Dalsi(val kdo: String, val podle: String, val kdy: Long, val filmy: List<Titul>)
        @Volatile private var dalsi: Dalsi? = null
        private val znacky = java.util.concurrent.ConcurrentHashMap<String, Znacky>()
        private val znackyZkusene = java.util.concurrent.ConcurrentHashMap<String, Long>()
        /** Pro zkoušky: aplikace si nic nepamatuje, jako po startu. */
        internal fun zapomen() { dalsi = null; znacky.clear(); znackyZkusene.clear() }

        fun obrazekZ(t: Titul, cesta: String) = if (cesta.isEmpty()) "" else "${t.server} $cesta"

        /** Kolekce filmu: číslo a jméno. */
        internal fun kolekce(film: JSONObject): List<Pair<String, String>> {
            val p = film.optJSONArray("Collection") ?: return emptyList()
            return (0 until p.length()).mapNotNull { p.optJSONObject(it) }.mapNotNull { k ->
                (Regex("collection=(\\d+)").find(k.optString("filter"))?.groupValues?.get(1) ?: k.optString("id").takeIf { Regex("\\d+").matches(it) })?.let { it to k.optString("tag") }
            }
        }

        /** První neviděný film za [klic] v kolekci seřazené podle roku. Rozkoukaný ne, ten už v řadě je. */
        internal fun dalsiDil(p: JSONArray, klic: String): JSONObject? {
            val f = (0 until p.length()).map { p.getJSONObject(it) }
            val i = f.indexOfFirst { it.optString("ratingKey") == klic }
            return if (i < 0) null else f.drop(i + 1).firstOrNull { it.optInt("viewCount") == 0 && it.optLong("viewOffset") == 0L }
        }

        /** Další díl patří mezi rozkoukané podle toho, kdy skončil ten předchozí. */
        internal fun vlozDalsi(rozkoukane: List<Titul>, dalsi: List<Titul>): List<Titul> {
            val v = rozkoukane.toMutableList()
            for (d in dalsi) if (v.none { it.klic == d.klic }) v.add(v.indexOfFirst { it.naposledy < d.naposledy }.let { if (it < 0) v.size else it }, d)
            return v
        }

        /** Null = odpověď o stopách nic neříká, takže se neví. Seriál a série soubor nemají, těm značky nepatří. */
        internal fun prectiZnacky(film: JSONObject): Znacky? {
            if (film.optString("type") in setOf("show", "season")) return Znacky(false, false)
            fun JSONArray?.vse() = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
            val stopy = film.optJSONArray("Media").vse().flatMap { it.optJSONArray("Part").vse() }.flatMap { it.optJSONArray("Stream").vse() }
            if (stopy.none { it.optInt("streamType") == 1 }) return null
            return Znacky(cz = stopy.any { it.optInt("streamType") == 2 && cesky(it) },
                hdr = stopy.any { it.optInt("streamType") == 1 && (it.optString("colorTrc") in setOf("smpte2084", "arib-std-b67") || it.optString("DOVIPresent") in setOf("1", "true")) })
        }

        private fun cesky(stopa: JSONObject): Boolean {
            val kod = stopa.optString("languageCode").lowercase()
            if (kod in setOf("cze", "ces", "cs") || stopa.optString("languageTag").lowercase().startsWith("cs")) return true
            // Některé soubory jazyk neuvádějí a mají ho jen v názvu stopy.
            return kod in setOf("", "und") && Regex("(^|[^\\p{L}])(cz|czech|česk\\p{L}*|čeština)($|[^\\p{L}])", RegexOption.IGNORE_CASE).containsMatchIn(stopa.optString("title"))
        }
        private val POLE = listOf("ratingKey", "type", "title", "year", "duration", "viewOffset", "thumb", "art", "summary")

        private val BEZ_SITE = setOf("vanoce", "stihnu")

        /**
         * Když mlčí všechny řady ze sítě, zkusí najít server na jiné adrese. Vánoční řada je uložená v projektoru a „Stihnu do…“ se bez času
         * na nic neptá, o síti nic neříkají. Jen když jiné řady nejsou, rozhodne „Stihnu do…“, které se zeptalo a nepovedlo se.
         */
        internal fun sNahradnim(r: List<Rada>, nacti: (Rada) -> List<Titul>?, najdi: () -> Boolean): List<Pair<Rada, List<Titul>?>> {
            val t = r.map { it to nacti(it) }
            val site = t.filter { it.first.druh !in BEZ_SITE }
            val mlci = if (site.isEmpty()) t.any { it.second == null } else site.all { it.second == null }
            return if (mlci && najdi()) r.map { it to nacti(it) } else t
        }

        /** Nenačtená řada zůstane, jaká byla, ale jen od stejného serveru a účtu. */
        internal fun sloucit(t: List<Pair<Rada, List<Titul>?>>, stare: List<Pair<Rada, List<Titul>>>, stejne: Boolean): List<Pair<Rada, List<Titul>>> {
            val v = t.map { (x, n) -> x to (n ?: if (stejne) stare.firstOrNull { it.first == x }?.second.orEmpty() else emptyList()) }
                .filter { it.second.isNotEmpty() || it.first.druh == "stihnu" }
            // Bez jediného filmu zbude jen karta s časem. Patří tam, když Plex odpověděl (třeba že nic rozkoukaného není), když už tam byla,
            // nebo když Fuki jinou řadu nechce. Nepatří tam, když Plex od začátku mlčí.
            val karta = t.all { it.first.druh in BEZ_SITE } || t.any { it.first.druh !in BEZ_SITE && it.second != null } || stejne && stare.any { it.first.druh == "stihnu" }
            return if (karta || v.any { it.second.isNotEmpty() }) v else emptyList()
        }

        /** Vánoční filmy z celé knihovny. */
        internal fun projdi(stranka: (Int) -> JSONObject): List<JSONObject> = ArrayList<JSONObject>().also { v -> stranky(stranka) { o -> v += vyberVanocni(o.getJSONObject("MediaContainer").getJSONArray("Metadata")); true } }

        /** Celá malá kolekce. Null = velká, ta bývá téma („Oscary“), ne série. */
        internal fun serie(stranka: (Int) -> JSONObject): JSONArray? {
            val prvni = stranka(0)
            if (prvni.getJSONObject("MediaContainer").optInt("totalSize") > NEJVETSI_SERIE) return null
            val v = JSONArray()
            stranky({ od -> if (od == 0) prvni else stranka(od) }) { o ->
                val p = o.getJSONObject("MediaContainer").getJSONArray("Metadata")
                for (i in 0 until p.length()) v.put(p.getJSONObject(i))
                v.length() <= NEJVETSI_SERIE
            }
            return v.takeIf { it.length() in 2..NEJVETSI_SERIE }
        }

        /**
         * Seznam po stránkách, dlouhých tak, jak je server opravdu pošle. [dal] dostane stránku a řekne, jestli pokračovat.
         * Nedokončené procházení je chyba, ne kratší seznam.
         */
        internal fun stranky(stranka: (Int) -> JSONObject, dal: (JSONObject) -> Boolean) {
            var od = 0
            var minula: String? = null
            // Jednou ohlášený počet platí dál, i když ho další stránka zamlčí.
            var celkem: Int? = null
            repeat(NEJVYS_STRAN) {
                val cela = stranka(od)
                val o = cela.getJSONObject("MediaContainer")
                val p = o.optJSONArray("Metadata") ?: JSONArray()
                if (o.has("totalSize")) celkem = o.getInt("totalSize")
                val ma = celkem
                if (o.has("offset") && o.getInt("offset") != od) throw IOException("Plex poslal jinou stránku")
                if (p.length() == 0) { if (ma != null && od < ma) throw IOException("Knihovna nepřišla celá"); return }
                val prvni = p.getJSONObject(0).optString("ratingKey")
                // Server, který na stránky nedbá, pošle pokaždé všechno.
                if (prvni == minula) { if (ma != null) throw IOException("Plex opakuje stránku"); return }
                minula = prvni
                if (!dal(cela)) return
                od += p.length()
                if (ma != null && od >= ma) return
            }
            throw IOException("Knihovna nemá konec")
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

        internal fun precti(o: JSONObject, server: String = ""): List<Titul> {
            val p = o.getJSONObject("MediaContainer").optJSONArray("Metadata") ?: return emptyList()
            return (0 until p.length()).mapNotNull { titul(p.getJSONObject(it), server) }
        }

        private fun titul(m: JSONObject, server: String): Titul? {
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
                if (t("type") in setOf("movie", "episode") && delka > od) delka - od else 0,
                m.optLong("lastViewedAt"), server)
        }

        internal fun cas(ms: Long): String {
            val m = ((ms + 30_000) / 60_000).coerceAtLeast(1)
            return if (m < 60) "$m min" else if (m % 60 == 0L) "${m / 60} h" else "${m / 60} h ${m % 60} min"
        }
    }
}
