package app.zapert.core

import android.content.Context
import androidx.annotation.StringRes
import app.zapert.R

/** Shown on the "about" screen. The DPI bypass itself is their work. */
object Credits {
    const val NFQWS_VERSION = "nfqws2 v1.0.7"
    const val STRATEGIES_VERSION = "zapret-discord-youtube 2.0.0"

    val items = listOf(
        Item("zapret2 / nfqws2", "bol-van", R.string.credit_role_engine, "https://github.com/bol-van/zapret2", "licenses/zapret2-LICENSE.txt"),
        Item("LuaJIT, libmnl, libnfnetlink, libnetfilter_queue", "Mike Pall, OpenResty, netfilter.org", R.string.credit_role_libs, "https://github.com/bol-van/zapret2/tree/v1.0.7", "licenses/nfqws2-libraries-LICENSES.txt"),
        Item("zapret-discord-youtube", "Flowseal", R.string.credit_role_strategies, "https://github.com/Flowseal/zapret-discord-youtube", "licenses/zapret-discord-youtube-LICENSE.txt"),
        Item("zapert", "snntrmnl", R.string.credit_role_owner, "https://github.com/snntrmnl", null),
        Item("zapert", "Claude", R.string.credit_role_app, null, null),
    )

    data class Item(
        val title: String,
        val author: String,
        @StringRes val role: Int,
        val url: String?,
        /** Asset path of the license text, null for the app itself. */
        val licenseAsset: String?,
    )

    fun readLicense(context: Context, item: Item): String? =
        item.licenseAsset?.let { path -> context.assets.open(path).bufferedReader().use { it.readText() } }
}
