package cz.fuki.kino

import org.json.JSONArray
import org.json.JSONObject

/** [nazev] je jméno souboru na GitHubu bez přípony, tedy včetně případného -1080p. */
data class Video(val nazev: String, val url: String, val velikost: Long, val sha256: String) {
    /** Jiný obsah = jiné jméno souboru. Projectivy by jinak přehrávalo starou verzi z paměti. */
    val soubor get() = "$nazev.${sha256.take(12)}.mp4"

    companion object {
        /** Ze jména v projektoru zpátky název na GitHubu. */
        fun nazev(soubor: String) = soubor.substringBefore('.')
        fun popis(soubor: String) = nazev(soubor).removeSuffix("-1080p")
    }
}

/** Která videa mají hrát. Stejná pravidla jako katalog.mjs: `jen`, `vypnute`, varianta -1080p. */
object Vyber {
    private val JMENO = Regex("^([A-Za-z0-9][A-Za-z0-9_-]*?)(-1080p)?\\.mp4$")
    private val OTISK = Regex("^sha256:([0-9a-f]{64})$")

    fun otisk(soubor: JSONObject): String? = OTISK.find(soubor.optString("digest"))?.groupValues?.get(1)

    /** [hraje] jsou názvy souborů, které právě hrají (viz [Video.nazev]). */
    fun vyber(soubory: JSONArray, nastaveni: JSONObject, hraje: Set<String> = emptySet()): List<Video> {
        val jen = if (nastaveni.isNull("jen")) null
            else text(nastaveni.get("jen")) ?: throw IllegalArgumentException("nastaveni.json: jen musí být název nebo null")
        val vypnute = if (nastaveni.has("vypnute")) nazvy(nastaveni.get("vypnute")) else emptySet()

        val velke = HashMap<String, JSONObject>()
        val male = HashMap<String, JSONObject>()
        for (i in 0 until soubory.length()) {
            val s = soubory.getJSONObject(i)
            val m = JMENO.find(s.getString("name")) ?: continue
            val jmeno = m.groupValues[1]
            if (if (jen != null) jmeno != jen else jmeno in vypnute) continue
            if (s.optString("state", "uploaded") != "uploaded") {
                // Vyměňuje se přesně ten soubor, který hraje: počkat. Jiná varianta nikoho nezdrží.
                if (Video.nazev(s.getString("name")) in hraje) throw IllegalStateException("${s.getString("name")} se na GitHubu právě nahrává")
                continue
            }
            (if (m.groupValues[2].isEmpty()) velke else male)[jmeno] = s
        }
        if (jen != null && velke.isEmpty() && male.isEmpty()) throw IllegalStateException("Video $jen na GitHubu není")
        // Otisk se vyžaduje až u vybrané varianty, aby vadná nepoužitá nikoho nezdržela.
        return (male + velke).toSortedMap().values.map { s ->
            val nazev = Video.nazev(s.getString("name"))
            Video(nazev, s.getString("browser_download_url"), s.getLong("size"),
                otisk(s) ?: throw IllegalStateException("Video $nazev nemá na GitHubu kontrolní otisk"))
        }
    }

    /** Videa jen na část roku, třeba {"Zima": "12-01/01-06"}. */
    fun obdobi(nastaveni: JSONObject): Map<String, String> {
        if (!nastaveni.has("obdobi") || nastaveni.isNull("obdobi")) return emptyMap()
        val o = nastaveni.get("obdobi") as? JSONObject ?: throw IllegalArgumentException("nastaveni.json: obdobi musí být dvojice video a část roku")
        return o.keys().asSequence().associateWith { k ->
            (o.get(k) as? String)?.takeIf { Obdobi.z(it) != null } ?: throw IllegalArgumentException("nastaveni.json: období $k má být jako 12-01/01-06")
        }
    }

    /** Které video patří ke které kartě. Klíč je balíček aplikace nebo název karty, hodnota název videa bez přípony. */
    fun karty(nastaveni: JSONObject): Map<String, String> {
        if (!nastaveni.has("karty") || nastaveni.isNull("karty")) return emptyMap()
        val o = nastaveni.get("karty") as? JSONObject ?: throw IllegalArgumentException("nastaveni.json: karty musí být dvojice karta a video")
        return o.keys().asSequence().associate { klic(it) to (text(o.get(it)) ?: throw IllegalArgumentException("nastaveni.json: $it nemá název videa")) }
    }

    /** „HDMI 3“, „hdmi3“ i „Hdmi-3“ je totéž. */
    fun klic(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

    private fun text(v: Any?): String? = (v as? String)?.takeIf { it.isNotBlank() }

    private fun nazvy(v: Any?): Set<String> {
        val p = v as? JSONArray
        val n = p?.let { (0 until it.length()).map { i -> text(it.opt(i)) } }
        if (n == null || null in n) throw IllegalArgumentException("nastaveni.json: vypnute musí být seznam názvů")
        return n.filterNotNull().toSet()
    }
}
