package cz.fuki.kino

import org.json.JSONArray
import org.json.JSONObject

data class Video(val jmeno: String, val url: String, val velikost: Long, val sha256: String?, val verze: String) {
    /** Jiný obsah = jiné jméno souboru. Projectivy by jinak přehrávalo starou verzi z paměti. */
    val soubor get() = "$jmeno.$verze.mp4"
}

/** Která videa mají hrát. Stejná pravidla jako katalog.mjs: `jen`, `vypnute`, varianta -1080p. */
object Vyber {
    private val JMENO = Regex("^([A-Za-z0-9][A-Za-z0-9_-]*?)(-1080p)?\\.mp4$")
    private val OTISK = Regex("^sha256:([0-9a-f]{64})$")

    fun otisk(soubor: JSONObject): String? = OTISK.find(soubor.optString("digest"))?.groupValues?.get(1)

    fun vyber(soubory: JSONArray, nastaveni: JSONObject, hraje: Set<String> = emptySet()): List<Video> {
        val jen = if (nastaveni.isNull("jen")) null else nastaveni.get("jen") as? String
            ?: throw IllegalArgumentException("nastaveni.json: jen musí být název nebo null")
        val vypnute = nastaveni.optJSONArray("vypnute").let { p ->
            if (p == null && !nastaveni.isNull("vypnute")) throw IllegalArgumentException("nastaveni.json: vypnute musí být seznam")
            (0 until (p?.length() ?: 0)).map { p!!.getString(it) }.toSet()
        }
        val velka = sortedMapOf<String, Video>()
        val mala = sortedMapOf<String, Video>()
        for (i in 0 until soubory.length()) {
            val s = soubory.getJSONObject(i)
            val m = JMENO.find(s.getString("name")) ?: continue
            val jmeno = m.groupValues[1]
            if (if (jen != null) jmeno != jen else jmeno in vypnute) continue
            if (s.optString("state", "uploaded") != "uploaded") {
                // Právě se vyměňuje video, které hraje: počkat, ne ho na hodinu zahodit.
                if (jmeno in hraje) throw IllegalStateException("Video $jmeno se na GitHubu právě nahrává")
                continue
            }
            val sha = otisk(s)
            val v = Video(jmeno, s.getString("browser_download_url"), s.getLong("size"), sha,
                sha?.take(12) ?: "id${s.getLong("id")}")
            (if (m.groupValues[2].isEmpty()) velka else mala)[jmeno] = v
        }
        val vysledek = (mala + velka).toSortedMap().values.toList()
        if (jen != null && vysledek.isEmpty()) throw IllegalStateException("Video $jen na GitHubu není")
        return vysledek
    }
}
