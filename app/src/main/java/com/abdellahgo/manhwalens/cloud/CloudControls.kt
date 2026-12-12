package com.abdellahgo.manhwalens.cloud

import android.text.InputFilter
import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.abdellahgo.manhwalens.ocr.PageRecognizer
import kotlinx.coroutines.launch

@Composable
internal fun CloudControls() {
    val context = LocalContext.current
    val settings = remember { CloudSettings(context) }
    var manage by remember { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }
    Button(onClick = { manage = true }) { Text("API Management") }
    if (manage) Management(settings) { manage = false; revision++ }
    key(revision) {
        for (p in Provider.entries) {
            val ocr = p == Provider.OCR
            var mode by remember(p) { mutableStateOf(settings.mode(p)) }
            var tiny by remember(p) { mutableStateOf(PageRecognizer.fastMode(context)) }
            var menu by remember(p) { mutableStateOf(false) }
            val local = if (!ocr) "ML Kit" else if (tiny) PageRecognizer.FAST else PageRecognizer.PRIMARY
            val automatic = "Automatic · cloud first"
            val label = when(mode) {
                Mode.AUTO -> automatic
                Mode.CLOUD -> p.title
                Mode.LOCAL -> local
            }
            Text(if (ocr) "OCR engine" else "Translation engine", style = MaterialTheme.typography.titleSmall)
            Box {
                OutlinedButton(onClick = { menu = true }) { Text("$label ▾") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    val options = if (ocr) listOf(automatic,p.title,PageRecognizer.PRIMARY,PageRecognizer.FAST)
                        else listOf(automatic,p.title,local)
                    options.forEachIndexed { index, name ->
                        DropdownMenuItem(text = { Text(name) }, onClick = {
                            mode = when(index) { 0 -> Mode.AUTO; 1 -> Mode.CLOUD; else -> Mode.LOCAL }
                            if (ocr && index >= 2) {
                                tiny = index == 3
                                PageRecognizer.selectFast(context,tiny)
                            }
                            settings.prefs.edit().putString("$p.mode",mode.name).apply()
                            menu = false
                        })
                    }
                }
            }
            Toggle(settings,p.name,if (ocr) "Allow cloud OCR" else "Allow cloud translation")
            Text(if (ocr) "Scan uploads the selected area or the entire visible reader frame to OCR.space, including any visible UI. Imports stay local. Local engine · $local"
                else "DeepL receives only the word or dialogue you request. Automatic stays local until enabled.",
                style = MaterialTheme.typography.bodySmall)
        }
    }
    Toggle(settings,"fallback","Automatic local fallback")
    Toggle(settings,"cache","Cache translations in memory")
    var cleared by remember { mutableStateOf(false) }
    TextButton(onClick = { CloudSettings.clearCache(); cleared = true }) {
        Text(if (cleared) "Cache cleared · Clear again" else "Clear translation cache")
    }
}

@Composable
private fun Toggle(settings: CloudSettings, name: String, label: String) {
    var checked by remember(name) { mutableStateOf(settings.prefs.getBoolean(name,name == "fallback" || name == "cache")) }
    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Checkbox(checked, onCheckedChange = { checked = it; settings.toggle(name,it) })
        Text(label)
    }
}

@Composable
private fun Management(settings: CloudSettings, close: () -> Unit) {
    val api = remember { ProviderApi(settings) }
    AlertDialog(
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        onDismissRequest = close,
        title = { Text("API Management") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Keys are stored on this device. Saving tests the new key before replacing the old one.")
                Provider.entries.forEach { p -> key(p) { KeyForm(api,p) } }
            }
        },
        confirmButton = { TextButton(onClick = close) { Text("Close") } }
    )
}

@Composable
private fun KeyForm(api: ProviderApi, p: Provider) {
    val scope = rememberCoroutineScope()
    val settings = api.settings
    val prefs = settings.prefs
    var field by remember { mutableStateOf<EditText?>(null) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf(prefs.getString("$p.status",null) ?: "Not tested") }
    fun test(save: Boolean) {
        val candidate = if (save) field?.text?.toString()?.trim().orEmpty() else null
        if (candidate == "") { status = "Enter a key"; return }
        busy = true
        field?.text?.clear()
        scope.launch {
            try {
                api.validate(p,candidate)
                status = if (save) "Connected · saved" else "Connected"
            } catch (e: CloudError) {
                status = e.reason + if (save) " · not saved" else ""
            } finally { busy = false }
        }
    }
    val saved = settings.configured(p)
    Text((if (p == Provider.DEEPL) "DeepL Developer / Free" else p.title) + if (saved) " · key stored" else " · no key", style = MaterialTheme.typography.titleMedium)
    Text(if (busy) "Testing…" else status)
    if (p == Provider.OCR) {
        Text(settings.ocrUsage(false) + " Each test sends a generated Bonjour image and uses one request.",
            style = MaterialTheme.typography.bodySmall)
    } else if (saved) {
        Text("Last usage check · " + prefs.getLong("used",0) + "/" + prefs.getLong("limit",0) +
            " used · " + prefs.getLong("remaining",0) + " available. Since check · " +
            prefs.getLong("pending",0) + " billed. Test to refresh. Provider updates may lag.",
            style = MaterialTheme.typography.bodySmall)
    }
    AndroidView(factory = { context ->
        EditText(context).apply {
            setTextColor(0xFFEDF2F5.toInt())
            setHintTextColor(0xFF9BAAB8.toInt())
            hint = "New API key"
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING or EditorInfo.IME_ACTION_DONE
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            isSaveEnabled = false
            filters = arrayOf(InputFilter.LengthFilter(256))
            field = this
        }
    }, update = { it.isEnabled = !busy }, modifier = Modifier.fillMaxWidth())
    FlowRow {
        TextButton(enabled = !busy,onClick = { test(true) }) { Text(if (saved) "Replace" else "Add key") }
        if (saved) {
            TextButton(enabled = !busy,onClick = { test(false) }) { Text("Test connection") }
            TextButton(enabled = !busy,onClick = {
                settings.remove(p)
                field?.text?.clear()
                status = "Removed · cloud disabled"
            }) { Text("Remove") }
        }
    }
}
