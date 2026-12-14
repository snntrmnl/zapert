package app.zapert.core

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * The Kotlin converter must give exactly the strategies the Python one produced (assets), from the
 * same Flowseal pack. Set FLOWSEAL_DIR to an unpacked zapret-discord-youtube 2.0.0 to run it.
 */
class PackConverterTest {
    private val packDir: File? = System.getenv("FLOWSEAL_DIR")?.takeIf { it.isNotBlank() }?.let(::File)
    private val assets = File("src/main/assets/zapret/strategies")

    @Test
    fun sameAsPythonConverter() {
        val packDir = packDir
        assumeTrue("FLOWSEAL_DIR is not set", packDir != null && packDir.isDirectory)
        packDir!!
        val files = packDir.walkTopDown().filter { it.isFile }
            .map { it.relativeTo(packDir).invariantSeparatorsPath to it }
            .filter { PackConverter.wanted(it.first) }
            .associate { it.first to it.second.readBytes() }
        val c = PackConverter.convert(files)
        assertEquals("2.0.0", c.version)
        val index = JSONArray(File(assets, "index.json").readText())
        assertEquals(List(index.length()) { index.getJSONObject(it).getString("id") }, c.strategies.map { it.id })
        for (s in c.strategies) {
            assertEquals(s.id, File(assets, "${s.id}.txt").readText(), s.text())
        }
    }

    /** A release-like zip (everything under a top folder, Windows binaries included) reads to the same pack. */
    @Test
    fun zipWithTopFolder() {
        val packDir = packDir
        assumeTrue("FLOWSEAL_DIR is not set", packDir != null && packDir.isDirectory)
        packDir!!
        val buf = ByteArrayOutputStream()
        ZipOutputStream(buf).use { z ->
            packDir.walkTopDown().filter { it.isFile }.forEach { f ->
                z.putNextEntry(ZipEntry("zapret-discord-youtube-2.0.0/" + f.relativeTo(packDir).invariantSeparatorsPath))
                z.write(f.readBytes()); z.closeEntry()
            }
        }
        val files = Pack.readZip(ByteArrayInputStream(buf.toByteArray()))
        assertEquals(false, files.keys.any { it.endsWith(".exe") || it.endsWith(".dll") || it.endsWith(".sys") })
        val c = PackConverter.convert(files)
        for (s in c.strategies) assertEquals(s.id, File(assets, "${s.id}.txt").readText(), s.text())
    }
}
