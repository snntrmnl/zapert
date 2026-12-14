package app.zapert.core

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * Which root manager the phone has, only to name it in hints ("allow root in Magisk").
 * Guessing wrong is harmless: [Unknown] gives a generic hint.
 */
enum class RootManager(val title: String?, val packages: List<String>) {
    KernelSU("KernelSU", listOf("me.weishu.kernelsu")),
    KernelSUNext("KernelSU Next", listOf("com.rifsxd.ksunext")),
    SukiSU("SukiSU", listOf("com.sukisu.ultra")),
    APatch("APatch", listOf("me.bmax.apatch")),
    Magisk("Magisk", listOf("com.topjohnwu.magisk", "io.github.huskydg.magisk")),
    Unknown(null, emptyList());

    companion object {
        /** By installed manager app (needs <queries> in the manifest), then by `su -v` (Magisk may hide its app). */
        suspend fun detect(context: Context): RootManager = withContext(Dispatchers.IO) {
            val pm = context.packageManager
            fun installed(p: String) = runCatching { pm.getPackageInfo(p, 0); true }.getOrDefault(false)
            entries.firstOrNull { m -> m.packages.any(::installed) } ?: bySu()
        }

        private fun bySu(): RootManager {
            val out = runCatching {
                val p = ProcessBuilder("su", "-v").redirectErrorStream(true).start()
                if (!p.waitFor(3, TimeUnit.SECONDS)) { p.destroyForcibly(); return Unknown }
                p.inputStream.bufferedReader().readText()
            }.getOrNull().orEmpty().lowercase()
            return when {
                "magisk" in out -> Magisk
                "kernelsu" in out -> KernelSU
                "apatch" in out -> APatch
                else -> Unknown
            }
        }
    }
}
