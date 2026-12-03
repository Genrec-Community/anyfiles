package com.example.craft

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.data.local.DocumentEntity
import com.example.data.repository.FolioRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Entry point for opening a document in a Craft engine. When the engine is not packed into the APK
 * it is downloaded once first (and then works offline); if that fails the built-in viewer is used.
 */
@Composable
fun CraftEditorScreen(
    engine: CraftEngine,
    document: DocumentEntity,
    repository: FolioRepository,
    onNavigateBack: () -> Unit,
    onEngineFailed: () -> Unit
) {
    val context = LocalContext.current
    var ready by remember(engine) { mutableStateOf(CraftEngineStore.isAvailable(context, engine.id)) }
    var progress by remember(engine) { mutableFloatStateOf(0f) }

    LaunchedEffect(engine, ready) {
        if (!ready) {
            val result = withContext(Dispatchers.IO) {
                runCatching { CraftEngineStore.download(context, engine.id) { p -> progress = p } }
            }
            if (result.isSuccess) {
                ready = true
            } else {
                Toast.makeText(
                    context,
                    "Could not download ${engine.title} (${result.exceptionOrNull()?.message ?: "no connection"}); using the built-in viewer",
                    Toast.LENGTH_LONG
                ).show()
                onEngineFailed()
            }
        }
    }

    if (ready) {
        CraftEditorInner(engine, document, repository, onNavigateBack, onEngineFailed)
    } else {
        BackHandler { onNavigateBack() }
        Box(
            modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(modifier = Modifier.size(36.dp))
                Text(
                    text = "Downloading ${engine.title} (one time, then it works offline)" +
                        if (progress > 0f) " ${(progress * 100).toInt()}%" else "\u2026",
                    modifier = Modifier.padding(top = 16.dp),
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
    }
}
