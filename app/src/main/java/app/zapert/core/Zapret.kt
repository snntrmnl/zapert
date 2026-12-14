package app.zapert.core

import android.content.Context
import android.os.Build
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.IDN

/**
 * Low-level zapert operations, one root command each. No decisions and no state here: the
 * [Controller] serializes them and owns what the user asked for.
 * Files live in /data/adb/zapert (root only); the app copies them there from assets.
 */
object Zapret {
    const val DIR = "/data/adb/zapert"
    private const val SCRIPT = "$DIR/zapert.sh"
    private const val USER_LIST = "$DIR/lists/list-general-user.txt"
    private const val MODULE_DIR = "/data/adb/modules/zapret-opus"
    /** Flowseal's lists must never be empty: nfqws2 treats an empty hostlist as "match everything". */
    const val LIST_PLACEHOLDER = "domain.example.abc"

    sealed interface Status {
        data class Running(val pid: Int, val strategyId: String, val youtubeWs: Boolean, val since: Long?) : Status
        data object Stopped : Status
        /** The answer could not be read (root revoked, timeout, broken script). Do not act on it. */
        data class Unknown(val why: String) : Status
    }

    enum class Failure { Deploy, Strategy, Nfqws, Rules, Busy, OldProcess, Root, Unknown }

    data class Outcome(val ok: Boolean, val failure: Failure? = null, val log: String = "")

    // ---------- deploy ----------

    private fun stamp(context: Context): String {
        val pi = context.packageManager.getPackageInfo(context.packageName, 0)
        return "${pi.longVersionCode}-${pi.lastUpdateTime}-${Pack.stamp(context)}"
    }

    /** arm64 build where the CPU has it (faster, and new chips have no 32-bit mode), else the 32-bit ARM one. */
    private fun nfqwsAsset(): String =
        if ("arm64-v8a" in Build.SUPPORTED_64_BIT_ABIS) "nfqws2" else "nfqws2-arm"

    suspend fun isDeployed(context: Context): Boolean =
        Root.run("cat $DIR/.deployed 2>/dev/null").out.trim() == stamp(context)

    /**
     * Copies assets/zapret to /data/adb/zapert. New files go to a staging directory first and are
     * checked; only then the engine directories are swapped and .deployed is written. User lists are
     * never overwritten. The caller must make sure zapert is stopped (Controller does).
     */
    suspend fun deploy(context: Context): Boolean {
        val stamp = stamp(context)
        val stage = File(context.cacheDir, "zapert-stage")
        try {
            withContext(Dispatchers.IO) {
                stage.deleteRecursively()
                copyAssetDir(context, "zapret", stage)
                Pack.overlay(context, stage)  // an imported Flowseal pack replaces the bundled one
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            withContext(Dispatchers.IO) { stage.deleteRecursively() }
            return false
        }
        val s = stage.absolutePath
        val d = '$'
        val r = Root.run(
            """
            umask 077
            D=$DIR; S=$s; N=${d}D/.new
            fail() { rm -rf "${d}N"; echo "DEPLOY_FAIL ${d}1"; exit 1; }
            mkdir -p "${d}D" "${d}D/lists" || fail mkdir
            chmod 700 "${d}D"
            rm -rf "${d}N"; mkdir -p "${d}N/bin" "${d}N/lua" "${d}N/strategies" || fail stage
            cp "${d}S/bin/${nfqwsAsset()}" "${d}N/bin/nfqws2" || fail nfqws
            for f in "${d}S"/bin/*.bin; do cp "${d}f" "${d}N/bin/" || fail blob; done
            for f in "${d}S"/lua/*; do cp "${d}f" "${d}N/lua/" || fail lua; done
            for f in "${d}S"/strategies/*; do cp "${d}f" "${d}N/strategies/" || fail strategy; done
            cp "${d}S/zapert.sh" "${d}N/zapert.sh" || fail script
            cmp -s "${d}S/bin/${nfqwsAsset()}" "${d}N/bin/nfqws2" || fail verify
            [ -s "${d}N/strategies/index.json" ] || fail verify
            chmod 755 "${d}N/bin/nfqws2" "${d}N/zapert.sh"
            # Flowseal lists: replaced; *-user.txt: the user's, kept
            for f in "${d}S"/lists/*; do
                n=${d}{f##*/}
                case "${d}n" in
                    *-user.txt) [ -f "${d}D/lists/${d}n" ] || cp "${d}f" "${d}D/lists/" || fail list ;;
                    *) cp "${d}f" "${d}D/lists/${d}n.new" && mv -f "${d}D/lists/${d}n.new" "${d}D/lists/${d}n" || fail list ;;
                esac
            done
            # swap engine directories (renames, nothing half-copied is ever visible)
            for x in bin lua strategies; do
                rm -rf "${d}D/${d}x.old"
                [ -e "${d}D/${d}x" ] && { mv "${d}D/${d}x" "${d}D/${d}x.old" || fail swap; }
                mv "${d}N/${d}x" "${d}D/${d}x" || fail swap
                rm -rf "${d}D/${d}x.old"
            done
            mv -f "${d}N/zapert.sh" "${d}D/zapert.sh" || fail swap
            rm -rf "${d}N"
            chown -R 0:0 "${d}D"
            echo "$stamp" > "${d}D/.deployed" || fail stamp
            echo DEPLOYED
            """.trimIndent(),
            timeoutMs = 60_000,
        )
        withContext(Dispatchers.IO) { stage.deleteRecursively() }
        return r.ok && r.last == "DEPLOYED"
    }

    private fun copyAssetDir(context: Context, path: String, to: File) {
        val children = context.assets.list(path).orEmpty()
        if (children.isEmpty()) {
            to.parentFile?.mkdirs()
            context.assets.open(path).use { input -> to.outputStream().use { input.copyTo(it) } }
            return
        }
        to.mkdirs()
        for (c in children) copyAssetDir(context, "$path/$c", File(to, c))
    }

    // ---------- control ----------

    private val idPattern = Regex("[a-z0-9_]+")

    suspend fun start(strategyId: String, youtubeWs: Boolean): Outcome {
        if (!idPattern.matches(strategyId)) return Outcome(false, Failure.Strategy)
        val r = Root.run("sh $SCRIPT start $strategyId ${if (youtubeWs) 1 else 0}", timeoutMs = 40_000)
        if (r.ok && r.last == "OK") return Outcome(true)
        val failure = when {
            r.code == Root.NO_SHELL -> Failure.Root
            r.last == "FAIL no_strategy" || r.last == "FAIL bad_strategy" -> Failure.Strategy
            r.last == "FAIL nfqws" || r.last == "FAIL no_nfqws" -> Failure.Nfqws
            r.last == "FAIL rules" -> Failure.Rules
            r.last == "FAIL busy" -> Failure.Busy
            r.last == "FAIL old_process" -> Failure.OldProcess
            else -> Failure.Unknown
        }
        return Outcome(false, failure, readLog().ifBlank { r.out })
    }

    suspend fun stop(): Outcome {
        val r = Root.run("if [ -f $SCRIPT ]; then sh $SCRIPT stop; else echo OK; fi", timeoutMs = 30_000)
        if (r.ok && r.last == "OK") return Outcome(true)
        return Outcome(false, if (r.code == Root.NO_SHELL) Failure.Root else Failure.Unknown, readLog().ifBlank { r.out })
    }

    suspend fun status(): Status {
        val r = Root.run("if [ -f $SCRIPT ]; then sh $SCRIPT status; else echo 'STATE stopped'; fi")
        val p = r.last?.split(' ').orEmpty()
        return when {
            !r.ok || p.firstOrNull() != "STATE" -> Status.Unknown(r.out.ifBlank { "code ${r.code}" })
            p.getOrNull(1) == "stopped" -> Status.Stopped
            p.getOrNull(1) == "running" && p.size >= 5 -> Status.Running(
                pid = p[2].toIntOrNull() ?: 0,
                strategyId = p[3],
                youtubeWs = p[4] == "1",
                since = p.getOrNull(5)?.toLongOrNull()?.times(1000),
            )
            else -> Status.Unknown(r.out)
        }
    }

    /** Packets handled since start (iptables counters), null if they could not be read. */
    suspend fun packets(): Long? {
        val r = Root.run("sh $SCRIPT stats")
        return if (r.ok) r.last?.toLongOrNull() else null
    }

    /** Re-reads the lists in the running nfqws2 (SIGHUP): open connections keep their state. */
    suspend fun reload(): Outcome {
        val r = Root.run("sh $SCRIPT reload", timeoutMs = 25_000)
        if (r.ok && r.last == "OK") return Outcome(true)
        return Outcome(false, if (r.last == "FAIL busy") Failure.Busy else Failure.Unknown, r.out)
    }

    suspend fun readLog(): String = Root.run("tail -n 300 $DIR/zapert.log 2>/dev/null").out

    // ---------- user domains ----------

    /**
     * Entries of list-general-user.txt (without comments and the placeholder), deduplicated, or null
     * if the file could not be read. Entries the app does not understand (nfqws2's `^` / `!` prefixes,
     * hand-written ones) are kept as they are.
     */
    suspend fun readUserDomains(): List<String>? {
        // no file yet = empty list; any read error = null (the marker is printed only after a good read,
        // and errors never mix into the entries)
        val r = Root.run("if [ -e $USER_LIST ]; then cat $USER_LIST 2>/dev/null || exit 1; fi; echo; echo LIST_END")
        if (!r.ok || r.last != "LIST_END") return null
        return r.lines.dropLast(1)
            .filter { !it.startsWith("#") && it != LIST_PLACEHOLDER }
            .distinct()
    }

    /** Domain in the form TLS SNI uses (ASCII, punycode for IDN), or null if it is not a domain. */
    fun normalizeDomain(input: String): String? {
        var d = input.trim().lowercase()
        d = d.substringAfter("://")              // scheme
        d = d.substringBefore('/').substringBefore('?').substringBefore('#')
        d = d.substringAfterLast('@')            // user:pass@
        if (':' in d) {                          // port must be a number
            val port = d.substringAfter(':')
            if (port.isEmpty() || !port.all { it.isDigit() }) return null
            d = d.substringBefore(':')
        }
        d = d.removePrefix("www.").trimEnd('.')
        val ascii = runCatching { IDN.toASCII(d, IDN.USE_STD3_ASCII_RULES) }.getOrNull()?.lowercase() ?: return null
        val labels = ascii.split('.')
        val ok = ascii.length in 3..253 && labels.size >= 2 &&
            labels.all { it.length in 1..63 && !it.startsWith('-') && !it.endsWith('-') &&
                it.all { c -> c in 'a'..'z' || c in '0'..'9' || c == '-' } } &&
            ascii != LIST_PLACEHOLDER
        return ascii.takeIf { ok }
    }

    /** Atomic: written to a temp file, checked, then renamed over the list. */
    suspend fun writeUserDomains(entries: List<String>): Boolean {
        val clean = entries.map { it.trim() }.filter { it.isNotEmpty() && '\n' !in it && "ZAPERT_EOF" !in it }.distinct()
        // only characters a hostlist entry can have: nothing that could break out of the heredoc
        if (clean.any { e -> e.any { !(it.isLetterOrDigit() || it in ".-_^!*") } }) return false
        val body = clean.ifEmpty { listOf(LIST_PLACEHOLDER) }.joinToString("\n")
        val r = Root.run(
            "umask 077\nmkdir -p $DIR/lists || exit 1\n" +
                "cat > $USER_LIST.tmp <<'ZAPERT_EOF' || exit 1\n$body\nZAPERT_EOF\n" +
                "[ -s $USER_LIST.tmp ] || exit 1\n" +
                "mv -f $USER_LIST.tmp $USER_LIST || exit 1\necho SAVED"
        )
        return r.ok && r.last == "SAVED"
    }

    // ---------- the old KernelSU module ----------

    /** The zapret-opus KernelSU module is installed and enabled: it would process the same traffic twice. */
    suspend fun moduleActive(): Boolean? {
        val r = Root.run("if [ -d $MODULE_DIR ] && [ ! -f $MODULE_DIR/disable ] && [ ! -f $MODULE_DIR/remove ]; then echo YES; else echo NO; fi")
        return when (r.last) { "YES" -> true; "NO" -> false; else -> null }
    }

    /** Stops the module's nfqws2 now and disables the module in KernelSU (re-enable it in the manager). */
    suspend fun disableModule(): Boolean {
        val r = Root.run(
            """
            sh $MODULE_DIR/zapret.sh stop >/dev/null 2>&1
            touch $MODULE_DIR/disable || exit 1
            for P in ${'$'}(pidof nfqws2 nfqws 2>/dev/null); do
                case "${'$'}(readlink /proc/${'$'}P/exe 2>/dev/null)" in $MODULE_DIR/*) echo STILL_RUNNING; exit 1 ;; esac
            done
            echo DONE
            """.trimIndent()
        )
        return r.ok && r.last == "DONE"
    }
}
