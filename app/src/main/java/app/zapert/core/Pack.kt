package app.zapert.core

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

/**
 * The strategy pack zapert runs: the one bundled in the APK (assets/zapret) or one the user imported
 * (a newer Flowseal release). An imported pack lives in the app's files/pack and is laid over the
 * bundled files on deploy; nfqws2 and zapert.sh always come from the APK.
 */
object Pack {
    const val BUNDLED_VERSION = "2.0.0"
    private const val REPO = "Flowseal/zapret-discord-youtube"

    data class Info(val version: String, val imported: Boolean, val strategyCount: Int)

    data class Release(val version: String, val zipUrl: String, val size: Long)

    private fun dir(context: Context) = File(context.filesDir, "pack")
    private fun meta(context: Context) = File(dir(context), "pack.json")

    fun imported(context: Context): Boolean = meta(context).isFile

    fun info(context: Context): Info {
        val m = runCatching { JSONObject(meta(context).readText()) }.getOrNull()
        val count = Strategies.load(context).size
        return if (m != null) Info(m.optString("version", "?"), true, count) else Info(BUNDLED_VERSION, false, count)
    }

    /** Part of the deploy stamp: a new import or a reset redeploys. */
    fun stamp(context: Context): String =
        runCatching { JSONObject(meta(context).readText()).optLong("installed").toString() }.getOrDefault("bundled")

    /** index.json of the imported pack, null when the bundled one is used. */
    fun indexJson(context: Context): String? =
        File(dir(context), "strategies/index.json").takeIf { imported(context) && it.isFile }?.readText()

    /** Writes a converted pack next to the old one, then swaps: a failed write keeps the old pack. */
    suspend fun install(context: Context, c: PackConverter.Converted) = withContext(Dispatchers.IO) {
        val tmp = File(context.filesDir, "pack.new").apply { deleteRecursively() }
        fun put(sub: String, files: Map<String, ByteArray>) {
            val d = File(tmp, sub).apply { mkdirs() }
            files.forEach { (n, b) -> File(d, n).writeBytes(b) }
        }
        put("lua", c.lua)
        put("lists", c.lists)
        put("bin", c.bins)
        put("strategies", c.strategies.associate { "${it.id}.txt" to it.text().toByteArray() })
        val index = JSONArray()
        c.strategies.forEach { index.put(JSONObject().put("id", it.id).put("name", it.name).put("args", it.argCount)) }
        File(tmp, "strategies/index.json").writeText(index.toString(1))
        File(tmp, "pack.json").writeText(
            JSONObject().put("version", c.version).put("installed", System.currentTimeMillis()).toString()
        )
        val old = dir(context)
        val trash = File(context.filesDir, "pack.old").apply { deleteRecursively() }
        if (old.exists() && !old.renameTo(trash)) error("cannot move the old pack")
        if (!tmp.renameTo(old)) { trash.renameTo(old); error("cannot install the pack") }
        trash.deleteRecursively()
        Strategies.reset()
    }

    suspend fun clear(context: Context) = withContext(Dispatchers.IO) {
        dir(context).deleteRecursively()
        Strategies.reset()
    }

    /**
     * Deploy: lays the imported pack over the bundled files in [stage] (a copy of assets/zapret).
     * Lua, strategies and blobs are replaced as a whole; Flowseal lists are replaced, the user's kept.
     */
    fun overlay(context: Context, stage: File) {
        if (!imported(context)) return
        val p = dir(context)
        for (sub in listOf("lua", "strategies")) {
            File(stage, sub).deleteRecursively()
            File(p, sub).copyRecursively(File(stage, sub))
        }
        File(stage, "bin").listFiles { f -> f.name.endsWith(".bin") }?.forEach { it.delete() }
        File(p, "bin").listFiles()?.forEach { it.copyTo(File(stage, "bin/${it.name}"), overwrite = true) }
        File(p, "lists").listFiles()?.forEach { it.copyTo(File(stage, "lists/${it.name}"), overwrite = true) }
    }

    // ---------- reading a pack ----------

    /** A zip of the Flowseal release (any folder level). Windows binaries in it are never extracted. */
    fun readZip(input: InputStream): Map<String, ByteArray> {
        val all = HashMap<String, ByteArray>()
        var total = 0L
        ZipInputStream(input).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                val name = e.name.replace('\\', '/')
                if (e.isDirectory || ".." in name.split('/')) continue
                // candidates only: the pack root is not known until general.bat is seen
                val tail = name.split('/').takeLast(2).joinToString("/")
                val leaf = name.substringAfterLast('/')
                if (!PackConverter.wanted(tail) && !PackConverter.wanted(leaf)) continue
                val bytes = z.readBytes()
                total += bytes.size
                PackConverter.checkSize(bytes.size.toLong(), total)
                all[name] = bytes
            }
        }
        return fromRoot(all)
    }

    /** Keeps the files of the folder that holds general.bat, relative to it. */
    private fun fromRoot(all: Map<String, ByteArray>): Map<String, ByteArray> {
        val base = all.keys.filter { it == "general.bat" || it.endsWith("/general.bat") }.minByOrNull { it.length }
            ?: throw PackConverter.PackError(PackConverter.PackError.Kind.NotAPack)
        val prefix = base.removeSuffix("general.bat")
        return all.filterKeys { it.startsWith(prefix) }.mapKeys { it.key.removePrefix(prefix) }
            .filterKeys { PackConverter.wanted(it) }
    }

    /** An unpacked Flowseal folder picked in the system file picker (or the folder that contains it). */
    fun readTree(context: Context, tree: Uri): Map<String, ByteArray> {
        val cr = context.contentResolver
        data class Doc(val id: String, val name: String, val isDir: Boolean)
        fun children(parentId: String): List<Doc> {
            val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)
            val cols = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
            )
            return cr.query(uri, cols, null, null, null)?.use { c ->
                buildList {
                    while (c.moveToNext()) add(Doc(c.getString(0), c.getString(1), c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR))
                }
            }.orEmpty()
        }
        fun read(d: Doc) = cr.openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, d.id))!!.use { it.readBytes() }

        // the pack root: the picked folder, or one of its subfolders (e.g. the unzipped release folder)
        val top = children(DocumentsContract.getTreeDocumentId(tree))
        val rootKids = if (top.any { !it.isDir && it.name == "general.bat" }) top
            else top.filter { it.isDir }.map { children(it.id) }.firstOrNull { k -> k.any { !it.isDir && it.name == "general.bat" } }
            ?: throw PackConverter.PackError(PackConverter.PackError.Kind.NotAPack)
        val out = HashMap<String, ByteArray>()
        var total = 0L
        fun take(rel: String, d: Doc) {
            if (!PackConverter.wanted(rel)) return
            val b = read(d)
            total += b.size
            PackConverter.checkSize(b.size.toLong(), total)
            out[rel] = b
        }
        for (k in rootKids) {
            if (!k.isDir) take(k.name, k)
            else if (k.name in setOf("lua", "lists", "bin")) children(k.id).filter { !it.isDir }.forEach { take("${k.name}/${it.name}", it) }
        }
        return out
    }

    // ---------- updates from GitHub ----------

    /** The latest Flowseal release and its zip; failure carries the reason (shown to the user). */
    suspend fun latestRelease(): Result<Release> = withContext(Dispatchers.IO) {
        runCatching {
            val c = open("https://api.github.com/repos/$REPO/releases/latest", "application/vnd.github+json")
            val o = JSONObject(c.inputStream.use { it.readBytes().decodeToString() })
            val assets = o.getJSONArray("assets")
            val zip = (0 until assets.length()).map { assets.getJSONObject(it) }
                .firstOrNull { it.getString("name").endsWith(".zip", ignoreCase = true) }
                ?: error("no zip in the release")
            Release(
                version = o.getString("tag_name").removePrefix("v"),
                zipUrl = zip.getString("browser_download_url"),
                size = zip.optLong("size"),
            )
        }
    }

    /** Downloads and reads a release zip (only the pack files are kept in memory). */
    suspend fun download(release: Release): Map<String, ByteArray> = withContext(Dispatchers.IO) {
        // only Flowseal's own release downloads, never a URL from anywhere else
        require(release.zipUrl.startsWith("https://github.com/$REPO/releases/download/"))
        open(release.zipUrl).inputStream.use { readZip(it) }
    }

    /** Headers are set before the first access to the response: that is what opens the connection. */
    private fun open(url: String, accept: String? = null): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "zapert")
            if (accept != null) setRequestProperty("Accept", accept)
            if (responseCode !in 200..299) error("HTTP $responseCode")
        }
}
