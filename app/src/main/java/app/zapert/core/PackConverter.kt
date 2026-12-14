package app.zapert.core

/**
 * Converts a Flowseal zapret-discord-youtube pack (the Windows release: general*.bat, service.bat,
 * lua/, lists/, bin/) into what zapert runs: nfqws2 argument files plus the Lua scripts, domain lists
 * and fake-packet blobs. Pure Kotlin, no Android: the same rules as tools/convert_strategies.py.
 *
 * - WinDivert options (--wf-*) are dropped, Game Filter profiles are dropped.
 * - YouTube WS: the options, profile and ws-disorder actions are read from the pack's service.bat
 *   (2.0.0 values as fallback) and wrapped in #ws-begin / #ws-end, used only when WS is on.
 * - The whole pack is checked before anything is installed: Lua compatibility with our nfqws2, every
 *   referenced Lua script, list and blob must exist.
 */
object PackConverter {
    /** NFQWS2_COMPAT_VER of the bundled nfqws2 (v1.0.7). The pack's Lua must require exactly this. */
    const val ENGINE_COMPAT = 6

    class PackError(val kind: Kind, val detail: String = "") : Exception("$kind $detail") {
        enum class Kind { NotAPack, NoBase, Compat, Invalid, TooBig }
    }

    data class StrategyFile(val id: String, val name: String, val fileName: String, val lines: List<String>) {
        val argCount get() = lines.count { it.startsWith("--") }
        /** File content exactly as the Python converter writes it. */
        fun text() = "# $fileName (Flowseal zapret-discord-youtube)\n" + lines.joinToString("\n") + "\n"
    }

    data class Converted(
        val version: String,
        val strategies: List<StrategyFile>,
        val lua: Map<String, ByteArray>,
        val lists: Map<String, ByteArray>,
        val bins: Map<String, ByteArray>,
    )

    private val WS_OPTIONS_DEFAULT = listOf(
        "--ipcache-hostname=1",
        "--lua-init=@@LUA@wssize-compensate.lua",
        "--lua-init=@@LUA@wssize-retry.lua",
    )
    private val WS_PROFILE_DEFAULT = listOf(
        "--name=GooglevideoWS", "--filter-tcp=443", "--hostlist-domains=googlevideo.com",
        "--payload=all", "--in-range=-s1", "--lua-desync=wssize_first_retry",
        "--lua-desync=wssize_compensate", "--in-range=x", "--lua-desync=wssize:wsize=1:scale=1",
        "--payload=tls_client_hello", "--lua-desync=multidisorder:pos=1,midsld-1:ip_id=zero", "--new",
    )
    private val KNOWN_VARS = mapOf("%LUA%" to "@LUA@", "%LISTS%" to "@LISTS@", "%BIN%" to "@BIN@")
    private val SAFE_NAME = Regex("[A-Za-z0-9._-]+")
    private const val MAX_FILE = 8L shl 20
    private const val MAX_TOTAL = 48L shl 20

    /** Paths a pack may contribute, relative to the pack root (the folder with general.bat). */
    fun wanted(rel: String): Boolean {
        val p = rel.split('/')
        return when (p.size) {
            1 -> p[0].endsWith(".bat", ignoreCase = true)
            2 -> SAFE_NAME.matches(p[1]) && when (p[0]) {
                "lua" -> p[1].endsWith(".lua")
                "lists" -> p[1].endsWith(".txt")
                "bin" -> p[1].endsWith(".bin")
                else -> false
            }
            else -> false
        }
    }

    fun checkSize(size: Long, total: Long) {
        if (size > MAX_FILE || total > MAX_TOTAL) throw PackError(PackError.Kind.TooBig)
    }

    /** [files]: relative path (forward slashes, from the pack root) -> content. */
    fun convert(files: Map<String, ByteArray>): Converted {
        val bats = files.keys.filter { '/' !in it && it.endsWith(".bat", ignoreCase = true) }
        val found = bats.mapNotNull { f ->
            Regex("general(?: \\((.+)\\))?\\.bat").matchEntire(f)?.let { m ->
                val label = m.groupValues[1].ifEmpty { "GENERAL" }
                val sid = label.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_')
                if (sid.isEmpty()) throw PackError(PackError.Kind.Invalid, "$f: empty id")
                Triple(f, label, sid)
            }
        }.sortedBy { it.first }
        if (found.isEmpty()) throw PackError(PackError.Kind.NotAPack)
        val ids = found.map { it.third }
        ids.groupingBy { it }.eachCount().filterValues { it > 1 }.keys.firstOrNull()?.let {
            throw PackError(PackError.Kind.Invalid, "id collision: $it")
        }
        if ("general" !in ids) throw PackError(PackError.Kind.NoBase)

        val lua = files.filterKeys { it.startsWith("lua/") }.mapKeys { it.key.removePrefix("lua/") }
        val lists = files.filterKeys { it.startsWith("lists/") }.mapKeys { it.key.removePrefix("lists/") }
        val bins = files.filterKeys { it.startsWith("bin/") }.mapKeys { it.key.removePrefix("bin/") }

        // the pack's Lua must be made for our nfqws2
        val lib = lua["zapret-lib.lua"]?.decodeToString() ?: throw PackError(PackError.Kind.Invalid, "lua/zapret-lib.lua missing")
        val compat = Regex("NFQWS2_COMPAT_VER_REQUIRED\\s*=\\s*(\\d+)").find(lib)?.groupValues?.get(1)?.toInt()
            ?: throw PackError(PackError.Kind.Invalid, "NFQWS2_COMPAT_VER_REQUIRED not found")
        if (compat != ENGINE_COMPAT) throw PackError(PackError.Kind.Compat, compat.toString())

        val service = files["service.bat"]?.decodeToString().orEmpty().replace("\r", "")
        val version = Regex("(?m)^set \"LOCAL_VERSION=([^\"]+)\"").find(service)?.groupValues?.get(1)?.trim() ?: "?"
        val (wsOptions, wsProfile) = wsFromService(service)

        val strategies = found.map { (f, label, sid) ->
            StrategyFile(sid, label, f, convertBat(f, files.getValue(f).decodeToString(), wsOptions, wsProfile))
        }.sortedWith(compareBy<StrategyFile> { if (it.id == "general") 0 else 1 }.thenComparator { a, b -> natural(a.id, b.id) })

        // everything a strategy or blobs.lua refers to must be there
        val refs = strategies.flatMap { it.lines }
        for (l in refs) {
            Regex("@LUA@([^\\s:,]+)").findAll(l).forEach { req(lua, it.groupValues[1], "lua") }
            Regex("@LISTS@([^\\s:,]+)").findAll(l).forEach {
                val n = it.groupValues[1]
                if (!n.endsWith("-user.txt")) req(lists, n, "lists")  // user lists are zapert's own
            }
            Regex("@BIN@([^\\s:,]+)").findAll(l).forEach { req(bins, it.groupValues[1], "bin") }
        }
        lua["blobs.lua"]?.decodeToString()?.let { b ->
            Regex("\"([A-Za-z0-9._-]+\\.bin)\"").findAll(b).forEach { req(bins, it.groupValues[1], "bin") }
        }
        // nfqws2 treats an empty hostlist/ipset as "match everything": never ship an empty one
        val safeLists = lists.filterKeys { !it.endsWith("-user.txt") }.mapValues { (n, b) ->
            if (b.decodeToString().isNotBlank()) b
            else (if (n.startsWith("ipset")) "203.0.113.113/32\n" else "domain.example.abc\n").toByteArray()
        }
        return Converted(version, strategies, lua, safeLists, bins)
    }

    private fun req(map: Map<String, ByteArray>, name: String, dir: String) {
        if (name !in map) throw PackError(PackError.Kind.Invalid, "$dir/$name missing")
    }

    /** "alt2" < "alt10", like the Python converter's natural sort. */
    private fun natural(a: String, b: String): Int {
        val pa = Regex("\\d+|\\D+").findAll(a).map { it.value }.toList()
        val pb = Regex("\\d+|\\D+").findAll(b).map { it.value }.toList()
        for (i in 0 until minOf(pa.size, pb.size)) {
            val x = pa[i]; val y = pb[i]
            val c = if (x[0].isDigit() && y[0].isDigit()) x.toBigInteger().compareTo(y.toBigInteger())
                else if (x[0].isDigit() != y[0].isDigit()) (if (x[0].isDigit()) -1 else 1)
                else x.compareTo(y)
            if (c != 0) return c
        }
        return pa.size - pb.size
    }

    /** YouTube WS options and profile (ws-disorder) as service.bat defines them, else the 2.0.0 ones. */
    private fun wsFromService(service: String): Pair<List<String>, List<String>> {
        fun setValue(name: String) = Regex("(?m)^\\s*set \"$name=(.+)\"\\s*$").find(service)?.groupValues?.get(1)
        fun luaPaths(t: String) = t.replace(Regex("@\\.\\.[\\\\/]lua[\\\\/]"), "@@LUA@")
        val options = setValue("YoutubeWSOptions")?.let { v ->
            runCatching { tokenize(v, "service.bat") }.getOrNull()
                ?.filter { !it.startsWith("--wf-") }?.map(::luaPaths)
        }
        val actions = Regex("(?m)^\\s*call :youtube_ws_mode ws-disorder \"([^\"]*)\"").find(service)?.groupValues?.get(1)
        val profile = setValue("YoutubeWSProfile")?.takeIf { actions != null }?.let { v ->
            runCatching { tokenize(v.replace("%YoutubeWSActions%", actions!!), "service.bat") }.getOrNull()
        }
        val okOptions = options?.takeIf { o -> o.isNotEmpty() && o.all { it.startsWith("--") } } ?: WS_OPTIONS_DEFAULT
        val okProfile = profile?.takeIf { p -> p.lastOrNull() == "--new" && p.all { it.startsWith("--") } } ?: WS_PROFILE_DEFAULT
        return okOptions to okProfile
    }

    fun tokenize(text: String, where: String): List<String> {
        val out = ArrayList<String>()
        val cur = StringBuilder()
        var quoted = false
        var has = false
        for (ch in text) {
            when {
                ch == '"' -> { quoted = !quoted; has = true }
                ch.isWhitespace() && !quoted -> if (has || cur.isNotEmpty()) { out += cur.toString(); cur.clear(); has = false }
                else -> cur.append(ch)
            }
        }
        if (quoted) throw PackError(PackError.Kind.Invalid, "$where: unbalanced quotes")
        if (has || cur.isNotEmpty()) out += cur.toString()
        return out
    }

    /** The winws2 command only: from `winws2.exe"` up to the first line that does not end with ^. */
    private fun commandText(name: String, text: String): String {
        val lines = text.replace("\r", "").split("\n")
        val start = lines.indexOfFirst { "winws2.exe\"" in it }
        if (start < 0) throw PackError(PackError.Kind.Invalid, "$name: no winws2.exe command")
        val parts = mutableListOf(lines[start].substringAfter("winws2.exe\""))
        var i = start
        // cmd: a trailing ^ escapes the line break; an empty line right after it does not end the command
        while (lines[i].trimEnd().endsWith("^") || (i > start && lines[i].isBlank())) {
            if (lines[i].trimEnd().endsWith("^")) parts[parts.size - 1] = parts.last().trimEnd().dropLast(1)
            i++
            if (i >= lines.size) throw PackError(PackError.Kind.Invalid, "$name: command continues past the end")
            parts += lines[i]
        }
        return parts.joinToString(" ")
    }

    private fun convertBat(name: String, text: String, wsOptions: List<String>, wsProfile: List<String>): List<String> {
        val args = ArrayList<String>()
        for (t0 in tokenize(commandText(name, text), name)) {
            if (t0.startsWith("--wf-")) continue
            if (t0 == "%YoutubeWSOptions%") { args += wsOptions; continue }
            if (t0 == "%YoutubeWSProfile%") { args += "#ws-begin"; args += wsProfile; args += "#ws-end"; continue }
            var t = t0
            for ((v, ph) in KNOWN_VARS) t = t.replace(v, ph)
            if (!t.startsWith("--") && !t.startsWith("#ws-")) throw PackError(PackError.Kind.Invalid, "$name: unexpected token $t")
            args += t
        }
        // split into profiles on --new and drop the Game Filter ones
        val blocks = ArrayList<List<String>>()
        var cur = ArrayList<String>()
        for (a in args) {
            if (a == "--new") { blocks += cur; cur = ArrayList() } else cur += a
        }
        blocks += cur
        val kept = blocks.filter { b -> b.isNotEmpty() && b.none { "%GameFilter" in it } }
        val left = kept.flatten().flatMap { a -> Regex("%[^%\\s]+%").findAll(a).map { it.value } }.toSortedSet()
        if (left.isNotEmpty()) throw PackError(PackError.Kind.Invalid, "$name: unknown variables $left")
        if (kept.isEmpty()) throw PackError(PackError.Kind.Invalid, "$name: no profiles")
        val lines = ArrayList<String>()
        kept.forEachIndexed { i, b ->
            if (i > 0) { lines += "--new"; lines += "" }
            lines += b
        }
        return lines
    }
}
