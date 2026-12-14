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

    /** The imported pack's strategies if there is one, else the bundled ones. */
    fun load(context: Context): List<Strategy> = cache ?: synchronized(this) {
        cache ?: run {
            val json = runCatching { Pack.indexJson(context) }.getOrNull()
                ?: context.assets.open("zapret/strategies/index.json").bufferedReader().use { it.readText() }
            val arr = JSONArray(json)
            List(arr.length()) { i ->
                val o = arr.getJSONObject(i)
                Strategy(o.getString("id"), o.getString("name"), o.optInt("args"))
            }.also { cache = it }
        }
    }

    /** After a pack was imported or reset. */
    fun reset() { cache = null }

    /** [id] if the current pack has it, else the base strategy. */
    fun orBase(context: Context, id: String): String =
        if (load(context).any { it.id == id }) id else Prefs.DEFAULT_STRATEGY
}
