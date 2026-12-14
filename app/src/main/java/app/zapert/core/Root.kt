package app.zapert.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.BufferedWriter
import java.util.UUID
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Runs shell scripts as root through ONE long-lived `su` shell (KernelSU / Magisk / APatch).
 *
 * One shell instead of `su -c` per command: the app polls status every 2 s while open, and a new su per
 * call would cost a process spawn each time and, on Magisk, show a "granted superuser" toast each time.
 * Each script runs in a subshell, so `exit` inside it cannot kill the shell.
 *
 * [timeoutMs] covers everything: waiting for the previous command, sending the script and reading the
 * answer. On timeout the shell is destroyed and the next call opens a new one. A destroyed su client may
 * leave its children running (Magisk runs the shell in its daemon), so the script side must stay safe on
 * its own: zapert.sh takes its own lock and bounds every wait.
 */
object Root {

    data class Result(val code: Int, val out: String) {
        val ok get() = code == 0
        val lines get() = out.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val last get() = lines.lastOrNull()
        val timedOut get() = code == TIMEOUT
    }

    const val TIMEOUT = -2
    const val NO_SHELL = -1

    private class Shell(val process: Process) {
        val input: BufferedWriter = process.outputStream.bufferedWriter()
        val lines = LinkedBlockingQueue<String>()

        init {
            Thread {
                runCatching { process.inputStream.bufferedReader().forEachLine { lines.put(it) } }
                lines.put(EOF)
            }.apply { isDaemon = true; name = "root-shell-reader"; start() }
        }

        fun alive() = process.isAlive
        fun close() {
            runCatching { process.destroyForcibly() }
            lines.put(EOF)
        }
    }

    private const val EOF = "\u0000EOF"
    private val mutex = Mutex()
    @Volatile private var shell: Shell? = null

    suspend fun run(script: String, timeoutMs: Long = 20_000): Result {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        // `locked` is set right after lock() returns, with no suspension point in between: even if
        // withTimeoutOrNull reports a timeout at that very moment, the finally below still unlocks.
        var locked = false
        try {
            withTimeoutOrNull(timeoutMs) { mutex.lock(); locked = true }
            if (!locked || left(deadline) <= 0) return Result(TIMEOUT, "(busy)")
            return withContext(Dispatchers.IO) { runLocked(script, deadline) }
        } finally {
            if (locked) mutex.unlock()
        }
    }

    private fun open(): Shell? {
        shell?.let { if (it.alive()) return it else it.close() }
        return runCatching { Shell(ProcessBuilder("su").redirectErrorStream(true).start()) }
            .getOrNull().also { shell = it }
    }

    private fun drop(sh: Shell) {
        sh.close()
        if (shell === sh) shell = null
    }

    private fun left(deadline: Long) = deadline - System.nanoTime()

    private fun runLocked(script: String, deadline: Long): Result {
        val sh = open() ?: return Result(NO_SHELL, "su: not available")
        val marker = "__ZAPERT_${UUID.randomUUID()}__"
        // leftovers of an earlier command; an EOF among them means this shell is already dead
        while (true) {
            val old = sh.lines.poll() ?: break
            if (old == EOF) {
                drop(sh)
                return Result(NO_SHELL, "su: closed")
            }
        }

        // The write may block if su stopped reading: do it on a thread bounded by the deadline.
        // The marker gets its own line even if the script's output does not end with a newline.
        val payload = "(\n$script\n) </dev/null 2>&1\nprintf '\\n%s %s\\n' '$marker' \"\$?\"\n"
        val writer = Thread {
            runCatching { sh.input.write(payload); sh.input.flush() }.onFailure { sh.close() }
        }.apply { isDaemon = true; name = "root-shell-writer"; start() }
        writer.join(TimeUnit.NANOSECONDS.toMillis(left(deadline)).coerceAtLeast(1))
        if (writer.isAlive) {
            drop(sh)
            return Result(TIMEOUT, "(timeout while sending)")
        }

        val out = ArrayList<String>()
        while (true) {
            val wait = left(deadline)
            val line = if (wait > 0) sh.lines.poll(wait, TimeUnit.NANOSECONDS) else null
            when {
                line == null -> {
                    drop(sh)
                    return Result(TIMEOUT, (out + "(timeout)").joinToString("\n"))
                }
                line == EOF -> {
                    // su refused, root revoked, or the shell died: the next call opens a new one
                    drop(sh)
                    return Result(NO_SHELL, out.joinToString("\n").trimEnd())
                }
                line.startsWith(marker) -> {
                    // drop the empty line our separator added when the output ended with a newline
                    if (out.lastOrNull()?.isEmpty() == true) out.removeAt(out.size - 1)
                    val code = line.substringAfter(' ').trim().toIntOrNull() ?: NO_SHELL
                    return Result(code, out.joinToString("\n"))
                }
                else -> out.add(line)
            }
        }
    }

    /** true when su exists and the user granted root to the app. */
    suspend fun available(): Boolean {
        val r = run("id -u", timeoutMs = 30_000)
        return r.ok && r.last == "0"
    }
}
