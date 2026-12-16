package cz.fuki.kino

/**
 * Odkud se bere obsah. Adresy jsou na jednom místě, zkoušky si sem dají vlastní server.
 * Dotazů na [api] dovolí GitHub bez přihlášení jen 60 za hodinu pro celou domácnost, proto jde všechno ostatní mimo něj.
 */
class Zdroj(api: String = API, soubory: String = if (api == API) SOUBORY else api, repo: String = "jfnukal/fuki-cinema") {
    private val zaklad = "$api/repos/$repo"
    val nastaveni = "$soubory/$repo/main/nastaveni.json"
    fun vydani(znacka: String) = "$zaklad/releases/tags/$znacka"
    fun soubory(id: Long, strana: Int) = "$zaklad/releases/$id/assets?per_page=$NA_STRANU&page=$strana"

    companion object {
        private const val API = "https://api.github.com"
        private const val SOUBORY = "https://raw.githubusercontent.com"
        const val NA_STRANU = 100
        const val VIDEA = "videa"
        const val APLIKACE = "aplikace"
    }
}
