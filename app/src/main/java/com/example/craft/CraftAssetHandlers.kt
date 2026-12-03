package com.example.craft

import android.content.Context
import android.net.Uri
import android.webkit.WebResourceResponse
import androidx.webkit.WebViewAssetLoader
import java.io.ByteArrayInputStream
import java.io.FileNotFoundException

const val CRAFT_HOST = "appassets.androidplatform.net"

/** Serves the bundled web assets with the MIME types the WASM bundles need (notably application/wasm). */
class CraftWebAssetHandler(private val context: Context) : WebViewAssetLoader.PathHandler {
    override fun handle(path: String): WebResourceResponse? {
        val clean = path.trimStart('/')
        if (clean.contains("..")) return notFound()
        return try {
            val stream = CraftEngineStore.open(context, clean)
            WebResourceResponse(mimeFor(clean), if (isText(clean)) "utf-8" else null, 200, "OK", headers(), stream)
        } catch (_: FileNotFoundException) {
            notFound()
        } catch (_: Exception) {
            notFound()
        }
    }

    private fun headers() = mapOf("Cache-Control" to "no-cache", "Cross-Origin-Resource-Policy" to "same-origin")

    private fun notFound() = WebResourceResponse(
        "text/plain", "utf-8", 404, "Not Found", emptyMap(), ByteArrayInputStream(ByteArray(0))
    )

    private fun isText(p: String) = mimeFor(p).let {
        it.startsWith("text/") || it == "application/json" || it == "image/svg+xml"
    }

    private fun mimeFor(path: String): String = when (path.substringAfterLast('.', "").lowercase()) {
        "html", "htm" -> "text/html"
        "js", "mjs" -> "text/javascript"
        "wasm" -> "application/wasm"
        "css" -> "text/css"
        "json", "webmanifest" -> "application/json"
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "svg" -> "image/svg+xml"
        "ico" -> "image/x-icon"
        "ttf" -> "font/ttf"
        "otf" -> "font/otf"
        "woff" -> "font/woff"
        "woff2" -> "font/woff2"
        "txt" -> "text/plain"
        else -> "application/octet-stream"
    }
}

/** Streams the document being edited to the page (GET /doc/<token>), straight from its content URI. */
class CraftDocHandler(
    private val context: Context,
    private val lookup: (String) -> Uri?
) : WebViewAssetLoader.PathHandler {
    override fun handle(path: String): WebResourceResponse? {
        val uri = lookup(path.trim('/')) ?: return missing()
        return try {
            val stream = context.contentResolver.openInputStream(uri) ?: return missing()
            WebResourceResponse(
                "application/octet-stream", null, 200, "OK",
                mapOf("Cache-Control" to "no-store"), stream
            )
        } catch (_: Exception) {
            missing()
        }
    }

    private fun missing() = WebResourceResponse(
        "text/plain", "utf-8", 404, "Not Found", emptyMap(), ByteArrayInputStream(ByteArray(0))
    )
}
