package cz.fuki.kino

import org.json.JSONObject
import java.net.URLEncoder
import kotlin.math.roundToInt

/** Počasí z Open-Meteo.com. Bez přihlášení, odesílá se jen poloha zvoleného města. */
class Pocasi(private val sit: Sit, private val api: String = "https://api.open-meteo.com", private val hledani: String = "https://geocoding-api.open-meteo.com") {
    data class Mesto(val jmeno: String, val poloha: String)
    data class Stav(val ted: Int, val min: Int, val max: Int, val slovy: String) {
        override fun toString() = "${stupne(ted)}  $slovy  •  dnes ${min.toString().replace('-', '−')} až ${stupne(max)}"
        private fun stupne(t: Int) = "${t.toString().replace('-', '−')} °C"
    }

    fun najdi(jmeno: String): List<Mesto> {
        val o = JSONObject(String(sit.data("$hledani/v1/search?count=6&language=cs&format=json&name=${URLEncoder.encode(jmeno, "UTF-8")}")))
        val p = o.optJSONArray("results") ?: return emptyList()
        return (0 until p.length()).map { p.getJSONObject(it) }.map { m ->
            val kde = listOf(m.optString("admin2").ifEmpty { m.optString("admin1") }, m.optString("country")).filter { it.isNotEmpty() && it != m.getString("name") }
            Mesto((listOf(m.getString("name")) + kde).joinToString(", "), "${m.getDouble("latitude")},${m.getDouble("longitude")}")
        }
    }

    fun ted(poloha: String): Stav {
        val (s, d) = poloha.split(",").map { it.toDouble() }
        return precti(JSONObject(String(sit.data("$api/v1/forecast?latitude=$s&longitude=$d&current=temperature_2m,weather_code&daily=temperature_2m_max,temperature_2m_min&forecast_days=1&timezone=auto"))))
    }

    companion object {
        internal fun precti(o: JSONObject): Stav {
            val t = o.getJSONObject("current")
            val d = o.getJSONObject("daily")
            fun prvni(k: String) = d.getJSONArray(k).getDouble(0).roundToInt()
            return Stav(t.getDouble("temperature_2m").roundToInt(), prvni("temperature_2m_min"), prvni("temperature_2m_max"), slovy(t.getInt("weather_code")))
        }

        /** Mezinárodní kódy počasí WMO. */
        internal fun slovy(kod: Int) = when (kod) {
            0 -> "jasno"; 1 -> "skoro jasno"; 2 -> "polojasno"; 3 -> "zataženo"
            45, 48 -> "mlha"; in 51..57 -> "mrholení"; 61, 63, 65, in 80..82 -> "déšť"; 66, 67 -> "mrznoucí déšť"
            in 71..77, 85, 86 -> "sněžení"; in 95..99 -> "bouřka"; else -> ""
        }
    }
}
