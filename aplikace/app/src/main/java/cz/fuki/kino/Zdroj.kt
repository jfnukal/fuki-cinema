package cz.fuki.kino

/** Odkud se bere obsah. Adresy jsou na jednom místě, zkoušky si sem dají vlastní server. */
class Zdroj(api: String = "https://api.github.com", repo: String = "jfnukal/fuki-cinema") {
    private val zaklad = "$api/repos/$repo"
    val nastaveni = "$zaklad/contents/nastaveni.json"
    fun vydani(znacka: String) = "$zaklad/releases/tags/$znacka"
    fun soubory(id: Long, strana: Int) = "$zaklad/releases/$id/assets?per_page=$NA_STRANU&page=$strana"

    companion object {
        const val NA_STRANU = 100
        const val VIDEA = "videa"
        const val APLIKACE = "aplikace"
    }
}
