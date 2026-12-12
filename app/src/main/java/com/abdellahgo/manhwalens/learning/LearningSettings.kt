package com.abdellahgo.manhwalens.learning

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import com.abdellahgo.manhwalens.R
import com.abdellahgo.manhwalens.ocr.PageRecognizer

@Composable
internal fun LearningSettings(speech: FrenchSpeech, prepareModels: () -> Unit, close: () -> Unit) {
    val model by TranslationModels.state.collectAsState()
    val voices by speech.voices.collectAsState()
    var chooseVoice by remember { mutableStateOf(false) }
    val preview = stringResource(R.string.speech_preview_text)
    LaunchedEffect(speech) { speech.loadVoices() }

    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.learning_settings)) },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val context = LocalContext.current
                val ocr by PageRecognizer.diagnostic.collectAsState()
                var fast by remember { mutableStateOf(PageRecognizer.fastMode(context)) }
                Text("OCR · " + if (fast) PageRecognizer.FAST else PageRecognizer.PRIMARY)
                Text(ocr, style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = {
                    fast = !fast
                    PageRecognizer.selectFast(context, fast)
                }) { Text(if (fast) "Use Small for accuracy" else "Use Tiny for speed") }
                Text(stringResource(R.string.translation_models), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(when (model) {
                    ModelState.CHECKING -> R.string.models_checking
                    ModelState.NOT_INSTALLED -> R.string.models_missing
                    ModelState.DOWNLOADING_FRENCH -> R.string.translation_french_model
                    ModelState.DOWNLOADING_ARABIC -> R.string.translation_arabic_model
                    ModelState.READY -> R.string.models_ready
                    ModelState.OFFLINE -> R.string.models_offline
                    ModelState.FAILED -> R.string.models_failed
                }))
                if (model == ModelState.NOT_INSTALLED || model == ModelState.OFFLINE || model == ModelState.FAILED) {
                    Button(onClick = prepareModels) {
                        Text(stringResource(if (model == ModelState.NOT_INSTALLED) R.string.models_prepare
                            else R.string.models_retry))
                    }
                }
                Text(stringResource(R.string.french_voice), style = MaterialTheme.typography.titleSmall)
                if (voices.loading) Text(stringResource(R.string.speech_preparing))
                voices.error?.let { Text(stringResource(it)) }
                voices.engine?.let { Text(it) }
                voices.selected?.let { Text(it) }
                if (voices.options.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { speech.speak(preview) }) { Text(stringResource(R.string.speech_preview)) }
                        if (voices.options.size > 1) {
                            TextButton(onClick = { chooseVoice = !chooseVoice }) {
                                Text(stringResource(R.string.speech_choose_voice))
                            }
                        }
                    }
                }
                if (chooseVoice) {
                    voices.options.forEach { option ->
                        TextButton(onClick = { speech.selectVoice(option.id); chooseVoice = false }) {
                            Text("${option.locale} · ${option.id}")
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = close) { Text(stringResource(R.string.close_panel)) } },
    )
}
