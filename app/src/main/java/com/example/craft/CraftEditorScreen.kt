package com.example.craft

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.util.Base64
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewAssetLoader
import com.example.data.local.DocumentEntity
import com.example.data.repository.FolioRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.UUID

private const val START_TIMEOUT_MS = 90_000L

internal class PendingSave(val name: String, val saveAs: Boolean, val export: Boolean, val id: String, val bytes: ByteArray)

/**
 * Opens a document in one of the Craft WASM engines inside a WebView and writes saves back to the
 * document (or to a file the user picks for exports and Save As).
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun CraftEditorInner(
    engine: CraftEngine,
    document: DocumentEntity,
    repository: FolioRepository,
    onNavigateBack: () -> Unit,
    onEngineFailed: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val main = remember { Handler(Looper.getMainLooper()) }

    val token = remember(document.id) { UUID.randomUUID().toString() }
    var target by remember(document.id) { mutableStateOf(Uri.parse(document.uriString)) }
    var ready by remember(document.id) { mutableStateOf(false) }
    var dirty by remember(document.id) { mutableStateOf(false) }
    var showDiscard by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var pendingPicker by remember { mutableStateOf<PendingSave?>(null) }
    var fileChooserCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }

    fun toast(msg: String) = Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()

    fun confirmSaved(id: String) {
        if (id.isNotEmpty()) {
            webViewRef?.evaluateJavascript("window.anyFilesSaved && window.anyFilesSaved(${JSONObject.quote(id)})", null)
        }
    }

    fun writeTo(uri: Uri, save: PendingSave, isOriginal: Boolean) {
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val out = context.contentResolver.openOutputStream(uri, "wt")
                        ?: error("cannot open $uri for writing")
                    out.use { it.write(save.bytes) }
                }
            }
            if (result.isSuccess) {
                toast(if (isOriginal) "Saved" else "Saved a copy")
                confirmSaved(save.id)
                if (isOriginal) {
                    runCatching { repository.updateAfterSave(document.id, save.bytes.size.toLong(), 1) }
                }
            } else if (isOriginal) {
                // The original is read-only (for example a shared file): fall back to a picker.
                pendingPicker = save
            } else {
                toast("Could not save: ${result.exceptionOrNull()?.message ?: "unknown error"}")
            }
        }
    }

    val createDocLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val save = pendingPicker
        pendingPicker = null
        val uri = res.data?.data
        if (save != null && res.resultCode == Activity.RESULT_OK && uri != null) {
            // A Save As that keeps the document (not a PDF/text export) becomes the new target.
            if (save.saveAs || !save.export) target = uri
            writeTo(uri, save, isOriginal = false)
        }
    }

    val chooserLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val cb = fileChooserCallback
        fileChooserCallback = null
        val data = res.data
        val uris: Array<Uri>? = when {
            res.resultCode != Activity.RESULT_OK || data == null -> null
            data.clipData != null -> Array(data.clipData!!.itemCount) { data.clipData!!.getItemAt(it).uri }
            data.data != null -> arrayOf(data.data!!)
            else -> null
        }
        cb?.onReceiveValue(uris)
    }

    fun handleSave(save: PendingSave) {
        val origExt = document.displayName.substringAfterLast('.', "").lowercase()
        val newExt = save.name.substringAfterLast('.', "").lowercase()
        val overwrite = !save.saveAs && !save.export && (newExt == origExt || newExt.isEmpty())
        if (overwrite) {
            writeTo(target, save, isOriginal = true)
        } else {
            pendingPicker = save
        }
    }

    LaunchedEffect(pendingPicker) {
        val save = pendingPicker ?: return@LaunchedEffect
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = mimeForName(save.name)
            putExtra(Intent.EXTRA_TITLE, save.name)
        }
        createDocLauncher.launch(intent)
    }

    // The engine has this long to say it is ready, otherwise fall back to the built-in viewer.
    LaunchedEffect(document.id) {
        delay(START_TIMEOUT_MS)
        if (!ready) {
            toast("${engine.title} did not start; using the built-in viewer")
            onEngineFailed()
        }
    }

    // The document stream always serves the document's original URI as opened, not a Save As target.
    val sourceUri = remember(document.id) { Uri.parse(document.uriString) }
    val docLoader = remember(sourceUri) {
        WebViewAssetLoader.Builder()
            .setDomain(CRAFT_HOST)
            .addPathHandler("/web/", CraftWebAssetHandler(context))
            .addPathHandler("/doc/", CraftDocHandler(context) { t -> if (t == token) sourceUri else null })
            .build()
    }

    val bridge = remember(document.id) {
        CraftBridge(
            onOpened = {
                android.util.Log.i("CraftWeb", "OPENED ${engine.id}")
                main.post { ready = true }
            },
            onDirty = { value -> main.post { dirty = value } },
            onFailed = { message ->
                android.util.Log.w("CraftWeb", "FAILED ${engine.id}: $message")
                main.post {
                    toast("${engine.title}: $message")
                    if (!ready) onEngineFailed()
                }
            },
            onSave = { save -> main.post { handleSave(save) } }
        )
    }

    BackHandler {
        if (dirty) showDiscard = true else onNavigateBack()
    }

    if (showDiscard) {
        AlertDialog(
            onDismissRequest = { showDiscard = false },
            title = { Text("Unsaved changes") },
            text = { Text("Use the app's File menu to save, or leave and lose your changes.") },
            confirmButton = {
                TextButton(onClick = { showDiscard = false; onNavigateBack() }) { Text("Discard") }
            },
            dismissButton = { TextButton(onClick = { showDiscard = false }) { Text("Keep editing") } }
        )
    }

    DisposableEffect(document.id) {
        onDispose {
            webViewRef?.let {
                it.stopLoading()
                it.removeAllViews()
                it.destroy()
            }
            webViewRef = null
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { if (dirty) showDiscard = true else onNavigateBack() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
                Text(
                    text = document.displayName + if (dirty) " \u2022" else "",
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = engine.title,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(end = 16.dp)
                )
            }
            Box(modifier = Modifier.weight(1f).fillMaxWidth().background(MaterialTheme.colorScheme.surface)) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
                            settings.mediaPlaybackRequiresUserGesture = false
                            settings.cacheMode = WebSettings.LOAD_DEFAULT
                            settings.setSupportZoom(false)
                            overScrollMode = android.view.View.OVER_SCROLL_NEVER
                            WebView.setWebContentsDebuggingEnabled(com.example.BuildConfig.DEBUG)
                            addJavascriptInterface(bridge, "AnyFilesBridge")
                            webViewClient = object : WebViewClient() {
                                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                                    docLoader.shouldInterceptRequest(request.url)
                            }
                            webChromeClient = object : WebChromeClient() {
                                override fun onConsoleMessage(m: ConsoleMessage): Boolean {
                                    android.util.Log.d("CraftWeb", "${m.messageLevel()} ${m.message()} (${m.sourceId()}:${m.lineNumber()})")
                                    return true
                                }

                                override fun onShowFileChooser(
                                    view: WebView,
                                    callback: ValueCallback<Array<Uri>>,
                                    params: FileChooserParams
                                ): Boolean {
                                    fileChooserCallback?.onReceiveValue(null)
                                    fileChooserCallback = callback
                                    return try {
                                        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                                            addCategory(Intent.CATEGORY_OPENABLE)
                                            type = "*/*"
                                            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, params.mode == FileChooserParams.MODE_OPEN_MULTIPLE)
                                        }
                                        chooserLauncher.launch(intent)
                                        true
                                    } catch (_: Exception) {
                                        fileChooserCallback = null
                                        callback.onReceiveValue(null)
                                        false
                                    }
                                }
                            }
                            val displayName = Uri.encode(document.displayName)
                            loadUrl("https://$CRAFT_HOST/web/host.html?app=${engine.id}&doc=$token&name=$displayName")
                            webViewRef = this
                        }
                    }
                )
                if (!ready) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(modifier = Modifier.size(36.dp))
                            Text(
                                text = "Opening in ${engine.title}\u2026",
                                modifier = Modifier.padding(top = 16.dp),
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun mimeForName(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
    "pdf" -> "application/pdf"
    "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
    "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
    "odt" -> "application/vnd.oasis.opendocument.text"
    "rtf" -> "application/rtf"
    "md" -> "text/markdown"
    "txt" -> "text/plain"
    "csv" -> "text/csv"
    "png" -> "image/png"
    else -> "application/octet-stream"
}

@Suppress("unused")
private fun displayNameOf(context: android.content.Context, uri: Uri): String? =
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
        if (it.moveToFirst()) it.getString(0) else null
    }

/** The object the host page calls as `AnyFilesBridge`. Methods run on a WebView binder thread. */
class CraftBridge internal constructor(
    private val onOpened: () -> Unit,
    private val onDirty: (Boolean) -> Unit,
    private val onFailed: (String) -> Unit,
    private val onSave: (PendingSave) -> Unit
) {
    private val buffers = HashMap<String, ByteArrayOutputStream>()

    @JavascriptInterface fun opened() = onOpened()

    @JavascriptInterface fun dirty(value: Boolean) = onDirty(value)

    @JavascriptInterface fun failed(message: String) = onFailed(message)

    @JavascriptInterface
    fun saveChunk(sid: String, index: Int, total: Int, name: String, saveAs: Boolean, export: Boolean, id: String, b64: String) {
        val bytes = Base64.decode(b64, Base64.DEFAULT)
        synchronized(buffers) {
            val buf = buffers.getOrPut(sid) { ByteArrayOutputStream() }
            buf.write(bytes)
            if (index == total - 1) {
                buffers.remove(sid)
                onSave(PendingSave(name, saveAs, export, id, buf.toByteArray()))
            }
        }
    }
}
