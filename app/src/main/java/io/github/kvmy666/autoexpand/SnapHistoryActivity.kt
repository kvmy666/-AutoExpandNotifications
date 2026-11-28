package io.github.kvmy666.autoexpand

import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import io.github.kvmy666.autoexpand.ui.components.AppButton
import io.github.kvmy666.autoexpand.ui.components.AppButtonVariant
import io.github.kvmy666.autoexpand.ui.components.AppChoiceSheet
import io.github.kvmy666.autoexpand.ui.components.AppDialog
import io.github.kvmy666.autoexpand.ui.components.AppScreen
import io.github.kvmy666.autoexpand.ui.components.AppText
import io.github.kvmy666.autoexpand.ui.components.Hairline
import io.github.kvmy666.autoexpand.ui.theme.AppTheme
import io.github.kvmy666.autoexpand.ui.theme.AutoExpandTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class SnapHistoryActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AutoExpandTheme {
                SnapHistoryScreen(onBack = { finish() })
            }
        }
    }
}

@Composable
private fun SnapHistoryScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors  = AppTheme.colors
    val db      = remember { SnapHistoryDb(context) }
    var entries by remember { mutableStateOf(db.getAll()) }
    var showClearConfirm by remember { mutableStateOf(false) }

    if (showClearConfirm) {
        AppDialog(
            title = stringResource(R.string.snap_history_clear_title),
            body = stringResource(R.string.snap_history_clear_body, entries.size),
            onDismiss = { showClearConfirm = false },
            dismissLabel = stringResource(R.string.common_cancel),
            confirmLabel = stringResource(R.string.snap_history_clear),
            onConfirm = {
                showClearConfirm = false
                entries.forEach { File(it.filePath).delete() }
                db.deleteAll()
                entries = emptyList()
            },
        )
    }

    AppScreen(title = stringResource(R.string.snap_history_title), onBack = onBack) {
        if (entries.isEmpty()) {
            Box(
                modifier         = Modifier.fillMaxSize().navigationBarsPadding(),
                contentAlignment = Alignment.Center
            ) {
                AppText(
                    text  = stringResource(R.string.snap_history_empty),
                    style = AppTheme.type.body,
                    color = colors.muted,
                )
            }
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier              = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment     = Alignment.CenterVertically,
                ) {
                    AppButton(
                        label   = stringResource(R.string.snap_history_clear),
                        onClick = { showClearConfirm = true },
                        variant = AppButtonVariant.Ghost,
                    )
                }
                LazyVerticalGrid(
                    columns               = GridCells.Fixed(2),
                    modifier              = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .navigationBarsPadding()
                        .padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement   = Arrangement.spacedBy(4.dp)
                ) {
                    items(items = entries, key = { it.id }) { entry ->
                        SnapHistoryItem(
                            entry         = entry,
                            onDelete      = {
                                File(entry.filePath).delete()
                                db.delete(entry.id)
                                entries = db.getAll()
                            },
                            onShare       = {
                                val file = File(entry.filePath)
                                if (file.exists()) {
                                    val uri = FileProvider.getUriForFile(
                                        context,
                                        "io.github.kvmy666.autoexpand.fileprovider",
                                        file
                                    )
                                    context.startActivity(
                                        Intent.createChooser(
                                            Intent(Intent.ACTION_SEND).apply {
                                                type = "image/png"
                                                putExtra(Intent.EXTRA_STREAM, uri)
                                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                            }, context.getString(R.string.snap_share_chooser)
                                        ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                                    )
                                }
                            },
                            onFloat       = {
                                // Re-open this snap as a floating overlay via SnapperService
                                val svc = Intent(context, SnapperService::class.java).apply {
                                    action = SnapperService.ACTION_FLOAT_SNAP
                                    putExtra(SnapperService.EXTRA_SNAP_PATH, entry.filePath)
                                }
                                context.startForegroundService(svc)
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.snap_pinned),
                                    Toast.LENGTH_SHORT,
                                ).show()
                            },
                            onOpenGallery = {
                                val file = File(entry.filePath)
                                if (file.exists()) {
                                    val uri = FileProvider.getUriForFile(
                                        context,
                                        "io.github.kvmy666.autoexpand.fileprovider",
                                        file
                                    )
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW).apply {
                                            setDataAndType(uri, "image/png")
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or
                                                     Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                    )
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SnapHistoryItem(
    entry         : SnapHistoryDb.Entry,
    onDelete      : () -> Unit,
    onShare       : () -> Unit,
    onFloat       : () -> Unit,
    onOpenGallery : () -> Unit,
) {
    val context  = LocalContext.current
    val colors   = AppTheme.colors
    val scope    = rememberCoroutineScope()
    var bitmap   by remember { mutableStateOf<Bitmap?>(null) }
    var showMenu by remember { mutableStateOf(false) }

    val dateStr = remember(entry.timestamp) {
        SimpleDateFormat("MMM d · HH:mm", Locale.getDefault()).format(Date(entry.timestamp))
    }

    LaunchedEffect(entry.filePath) {
        bitmap = withContext(Dispatchers.IO) {
            val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
            BitmapFactory.decodeFile(entry.filePath, opts)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { showMenu = true }
    ) {
        Hairline()
        Box {
            if (bitmap != null) {
                Image(
                    bitmap             = bitmap!!.asImageBitmap(),
                    contentDescription = dateStr,
                    modifier           = Modifier.fillMaxWidth(),
                    contentScale       = ContentScale.Crop
                )
            } else {
                Box(
                    modifier         = Modifier
                        .fillMaxWidth()
                        .background(colors.surface)
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    AppText(
                        text  = stringResource(R.string.common_loading),
                        style = AppTheme.type.bodySmall,
                        color = colors.muted,
                    )
                }
            }

            AppText(
                text      = dateStr,
                style     = AppTheme.type.label,
                color     = colors.ink,
                textAlign = TextAlign.Center,
                modifier  = Modifier
                    .align(Alignment.BottomCenter)
                    .background(colors.elevated.copy(alpha = 0.85f))
                    .fillMaxWidth()
                    .padding(4.dp),
            )
        }
        Hairline()
    }

    if (showMenu) {
        val floatLabel = stringResource(R.string.snap_float)
        val openLabel = stringResource(R.string.snap_open_gallery)
        val saveLabel = stringResource(R.string.snap_save_gallery)
        val shareLabel = stringResource(R.string.snap_share)
        val deleteLabel = stringResource(R.string.snap_delete)
        AppChoiceSheet(
            title    = stringResource(R.string.snap_sheet_title),
            options  = listOf(floatLabel, openLabel, saveLabel, shareLabel, deleteLabel),
            selected = null,
            onSelect = { option ->
                showMenu = false
                when (option) {
                    floatLabel -> onFloat()
                    openLabel -> onOpenGallery()
                    saveLabel -> scope.launch {
                        val saved = withContext(Dispatchers.IO) {
                            saveEntryToGallery(context, entry.filePath)
                        }
                        Toast.makeText(
                            context,
                            context.getString(
                                if (saved) R.string.snap_saved else R.string.snap_save_failed,
                            ),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    shareLabel -> onShare()
                    deleteLabel -> onDelete()
                }
            },
            onDismiss = { showMenu = false },
        )
    }
}

/** Copies the snap file into the system MediaStore (Pictures/Snapper). */
private fun saveEntryToGallery(context: android.content.Context, filePath: String): Boolean {
    return try {
        val bmp = BitmapFactory.decodeFile(filePath) ?: return false
        val cv  = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "Snap_${System.currentTimeMillis()}.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Snapper")
        }
        val uri: Uri? = context.contentResolver.insert(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv)
        uri?.let { context.contentResolver.openOutputStream(it)?.use { s ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, s)
        }}
        uri != null
    } catch (_: Exception) { false }
}
