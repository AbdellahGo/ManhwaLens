package com.abdellahgo.manhwalens

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.painterResource
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.abdellahgo.manhwalens.learning.FrenchSpeech
import com.abdellahgo.manhwalens.learning.LearningSettings
import com.abdellahgo.manhwalens.ocr.OcrBlock
import com.abdellahgo.manhwalens.ocr.PixelBounds

@Composable
internal fun OcrScreen(
    state: OcrScreenState,
    advanced: Boolean,
    leaveAdvanced: () -> Unit,
    canShowOverlay: Boolean,
    scannerEnabled: Boolean,
    toggleScanner: () -> Unit,
    chooseImage: () -> Unit,
    speech: FrenchSpeech,
    prepareModels: () -> Unit,
) {
    var showLearningSettings by rememberSaveable { mutableStateOf(false) }
    val mint = Color(0xFFA8D7CE)
    val slate = Color(0xFF151D26)
    val surface = Color(0xFF232E39)
    val ink = Color(0xFFEDF2F5)
    MaterialTheme(colorScheme = darkColorScheme(
        background = slate, surface = slate, surfaceContainer = surface, surfaceContainerHigh = surface,
        surfaceVariant = surface, primary = mint, onPrimary = slate, secondary = mint,
        onSurface = ink, onBackground = ink, onSurfaceVariant = Color(0xFF9BAAB8),
        outline = Color(0xFF394650),error = Color(0xFFEF8C8C)
    )) {
        Surface(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier.safeDrawingPadding().padding(horizontal = 16.dp)
                    .then(if (state == OcrScreenState.Ready) Modifier.verticalScroll(rememberScrollState()) else Modifier),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(Modifier.fillMaxWidth().padding(top = 12.dp),verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.app_name), Modifier.weight(1f).semantics { heading() },
                        style = MaterialTheme.typography.headlineMedium)
                    if (state != OcrScreenState.Ready) IconButton(onClick = { showLearningSettings = true }) {
                        Icon(painterResource(R.drawable.ic_settings),stringResource(R.string.learning_settings),tint = mint)
                    }
                }
                val scannerLabel = when {
                    scannerEnabled -> R.string.stop_scanner
                    canShowOverlay -> R.string.enable_scanner
                    else -> R.string.grant_overlay
                }
                Surface(color = surface,contentColor = ink,shape = RoundedCornerShape(22.dp)) {
                    Row(Modifier.fillMaxWidth().padding(18.dp),verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f),verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Floating scanner",style = MaterialTheme.typography.titleLarge)
                            Text(when {
                                scannerEnabled -> "Ready to read"
                                !canShowOverlay -> "Overlay permission required"
                                else -> "Off"
                            },color = mint)
                        }
                        Surface(onClick = toggleScanner,color = if (scannerEnabled) slate else Color(0xFF237B70),
                            shape = RoundedCornerShape(18.dp),modifier = Modifier.size(58.dp)) {
                            Icon(painterResource(if (scannerEnabled) R.drawable.ic_stop_circle else R.drawable.ic_center_focus_strong),
                                stringResource(scannerLabel),Modifier.padding(14.dp),
                                tint = if (scannerEnabled) MaterialTheme.colorScheme.error else ink)
                        }
                    }
                }
                @Composable fun option(icon: Int, label: Int, subtitle: String, onClick: () -> Unit) {
                    Surface(onClick = onClick,color = surface,contentColor = ink,shape = RoundedCornerShape(16.dp)) {
                        Row(Modifier.fillMaxWidth().padding(16.dp),verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            Icon(painterResource(icon),null,tint = mint)
                            Column(Modifier.weight(1f)) {
                                Text(stringResource(label),style = MaterialTheme.typography.titleMedium)
                                Text(subtitle,style = MaterialTheme.typography.bodySmall,color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Icon(painterResource(R.drawable.ic_chevron_right),null,tint = mint)
                        }
                    }
                }
                if (state == OcrScreenState.Ready) {
                    option(R.drawable.ic_tune,R.string.learning_settings,"Engines, speech and API Management") { showLearningSettings = true }
                    option(R.drawable.ic_image,R.string.choose_image,"Recognize an image on this device",chooseImage)
                } else IconButton(onClick = chooseImage,enabled = state != OcrScreenState.Processing) {
                    Icon(painterResource(R.drawable.ic_image),stringResource(R.string.choose_image))
                }
                when (state) {
                    OcrScreenState.Ready -> if (scannerEnabled) Text(stringResource(R.string.scanner_enabled_hint),
                        style = MaterialTheme.typography.bodyMedium,color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else Text("Shared images are recognized locally.",style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OcrScreenState.Processing -> Text(stringResource(R.string.processing))
                    is OcrScreenState.Error -> Text(
                        stringResource(state.message),
                        color = MaterialTheme.colorScheme.error,
                    )
                    is OcrScreenState.Result -> RecognitionResults(state)
                }
            }
        }
        if (advanced || showLearningSettings) {
            LearningSettings(speech, prepareModels) { showLearningSettings = false; if (advanced) leaveAdvanced() }
        }
    }
}

@Composable
private fun RecognitionResults(scan: OcrScreenState.Result) {
    val result = scan.recognition
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(result.engine)
            Text(
                stringResource(
                    R.string.processing_duration,
                    result.durationMillis,
                    result.imageWidth,
                    result.imageHeight,
                ),
                style = MaterialTheme.typography.bodyMedium,
            )
            if (result.sourceWidth != result.imageWidth || result.sourceHeight != result.imageHeight) {
                Text(stringResource(R.string.source_dimensions, result.sourceWidth, result.sourceHeight))
            }
        }
        item { ImagePreview(scan) }
        item {
            Text(
                stringResource(R.string.recognized_text),
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleLarge,
            )
            if (result.text.isEmpty()) {
                Text(stringResource(R.string.no_text))
            } else {
                SelectionContainer { Text(result.text) }
            }
        }
        if (scan.dialogues.isNotEmpty()) {
            item {
                Text(
                    stringResource(R.string.dialogue_groups),
                    modifier = Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleLarge,
                )
            }
            items(scan.dialogues) { dialogue ->
                Card(Modifier.fillMaxWidth()) {
                    SelectionContainer { Text(dialogue.text, Modifier.padding(12.dp)) }
                }
            }
        }
        if (result.blocks.isNotEmpty()) {
            item {
                Text(
                    stringResource(R.string.text_blocks),
                    modifier = Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleLarge,
                )
            }
            itemsIndexed(result.blocks) { index, block -> BlockDetails(index, block) }
        }
    }
}

@Composable
private fun BlockDetails(index: Int, block: OcrBlock) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column {
                Text(
                    stringResource(R.string.text_block, index + 1),
                    style = MaterialTheme.typography.titleMedium,
                )
                BoundsText(block.bounds)
                SelectionContainer { Text(block.text) }
            }
            block.lines.forEachIndexed { lineIndex, line ->
                Column {
                    Text(
                        stringResource(R.string.text_line, lineIndex + 1),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    SelectionContainer { Text(line.text) }
                    BoundsText(line.bounds)
                }
            }
        }
    }
}

@Composable
private fun BoundsText(bounds: PixelBounds?) {
    val label = if (bounds == null) {
        stringResource(R.string.bounds_unavailable)
    } else {
        stringResource(R.string.bounds, bounds.left, bounds.top, bounds.right, bounds.bottom)
    }
    Text(label, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun ImagePreview(scan: OcrScreenState.Result) {
    val image = remember(scan.image) { scan.image.asImageBitmap() }
    val boxes = remember(scan.recognition) {
        scan.recognition.blocks.flatMap { block -> block.lines.mapNotNull { it.bounds } }
    }

    Box(modifier = Modifier.fillMaxWidth().height(220.dp)) {
        Image(
            bitmap = image,
            contentDescription = stringResource(R.string.preview_description),
            contentScale = ContentScale.Fit,
            modifier = Modifier.matchParentSize(),
        )
        Canvas(modifier = Modifier.matchParentSize()) {
            val scale = minOf(size.width / image.width, size.height / image.height)
            val left = (size.width - image.width * scale) / 2f
            val top = (size.height - image.height * scale) / 2f
            val stroke = Stroke(width = 2.dp.toPx())
            for (bounds in boxes) {
                drawRect(
                    color = Color(0xFFA8D7CE),
                    topLeft = Offset(left + bounds.left * scale, top + bounds.top * scale),
                    size = Size((bounds.right - bounds.left) * scale, (bounds.bottom - bounds.top) * scale),
                    style = stroke,
                )
            }
        }
    }
}
