package com.example.craft

import android.content.Context
import java.io.File
import java.io.FileInputStream
import java.io.FilterInputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

/**
 * Where the Craft engine web bundles live. A bundle is either packed into the APK (assets/web/<id>)
 * or downloaded once from the engine's official release and kept in app storage, after which it
 * works offline.
 */
object CraftEngineStore {
    private val versions = mapOf(
        "wordcraft" to "0.19.1",
        "gridcraft" to "0.20.0",
        "deckcraft" to "0.20.0",
        "pdfcraft" to "0.23.2"
    )

    private fun root(context: Context) = File(context.filesDir, "engines")

    fun bundled(context: Context, id: String): Boolean = try {
        context.assets.open("web/$id/index.html").close()
        true
    } catch (_: Exception) {
        false
    }

    fun isAvailable(context: Context, id: String): Boolean =
        bundled(context, id) || File(root(context), "$id/index.html").isFile

    /** Opens a web asset, preferring a downloaded engine file, then the APK's assets. */
    fun open(context: Context, relPath: String): InputStream {
        if (relPath.contains('/')) {
            val base = root(context)
            val f = File(base, relPath)
            if (f.isFile && f.canonicalPath.startsWith(base.canonicalPath + File.separator)) {
                return FileInputStream(f)
            }
        }
        return context.assets.open("web/$relPath")
    }

    private class CountingStream(input: InputStream, val onBytes: (Long) -> Unit) : FilterInputStream(input) {
        private var n = 0L
        override fun read(): Int {
            val r = super.read()
            if (r >= 0) { n++; onBytes(n) }
            return r
        }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val r = super.read(b, off, len)
            if (r > 0) { n += r; onBytes(n) }
            return r
        }
    }

    /** Downloads and unpacks one engine. Blocking: call from a background thread. */
    fun download(context: Context, id: String, onProgress: (Float) -> Unit) {
        val ver = versions[id] ?: error("unknown engine $id")
        val url = URL("https://github.com/storytold/$id/releases/download/v$ver/$id-web-$ver.zip")
        val base = root(context)
        base.mkdirs()
        val tmp = File(base, "$id.tmp")
        tmp.deleteRecursively()
        tmp.mkdirs()
        val conn = url.openConnection() as HttpURLConnection
        conn.connectTimeout = 20_000
        conn.readTimeout = 30_000
        conn.instanceFollowRedirects = true
        try {
            if (conn.responseCode != 200) error("download failed (HTTP ${conn.responseCode})")
            val total = conn.contentLengthLong
            val counting = CountingStream(conn.inputStream) { n ->
                if (total > 0) onProgress((n.toFloat() / total.toFloat()).coerceIn(0f, 1f))
            }
            ZipInputStream(counting).use { zip ->
                val tmpPath = tmp.canonicalPath + File.separator
                while (true) {
                    val entry = zip.nextEntry ?: break
                    var name = entry.name
                    val first = name.substringBefore('/')
                    if (name.contains('/') && first.startsWith("$id-web")) name = name.substringAfter('/')
                    if (name.isEmpty()) continue
                    val out = File(tmp, name)
                    if (!out.canonicalPath.startsWith(tmpPath)) continue
                    if (entry.isDirectory) {
                        out.mkdirs()
                    } else {
                        out.parentFile?.mkdirs()
                        out.outputStream().use { zip.copyTo(it) }
                    }
                }
            }
            if (!File(tmp, "index.html").isFile) error("the download did not contain the engine")
            val dest = File(base, id)
            dest.deleteRecursively()
            if (!tmp.renameTo(dest)) error("could not store the engine")
        } catch (e: Exception) {
            tmp.deleteRecursively()
            throw e
        } finally {
            conn.disconnect()
        }
    }
}
