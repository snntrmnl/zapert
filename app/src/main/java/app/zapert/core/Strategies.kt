package app.zapert.core

import android.content.Context
import org.json.JSONArray

/** A Flowseal strategy converted to nfqws2 arguments (assets/zapret/strategies/<id>.txt). */
data class Strategy(
    val id: String,
    /** As in Flowseal's pack: "GENERAL", "ALT7", "FAKE TLS AUTO ALT2"... */
    val name: String,
    /** Number of nfqws2 arguments, a rough measure of how complex it is. */
    val argCount: Int,
)

object Strategies {
    @Volatile private var cache: List<Strategy>? = null

    fun load(context: Context): List<Strategy> = cache ?: synchronized(this) {
        cache ?: run {
            val json = context.assets.open("zapret/strategies/index.json").bufferedReader().use { it.readText() }
            val arr = JSONArray(json)
            List(arr.length()) { i ->
                val o = arr.getJSONObject(i)
                Strategy(o.getString("id"), o.getString("name"), o.optInt("args"))
            }.also { cache = it }
        }
    }
}
