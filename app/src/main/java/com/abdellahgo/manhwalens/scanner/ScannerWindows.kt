package com.abdellahgo.manhwalens.scanner

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.hardware.display.DisplayManager
import android.os.Build
import android.text.InputType
import android.text.SpannableString
import android.text.Spanned
import android.text.TextPaint
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.abdellahgo.manhwalens.R
import com.abdellahgo.manhwalens.learning.FrenchSpeech
import com.abdellahgo.manhwalens.learning.StudyCard
import com.abdellahgo.manhwalens.learning.TranslationPhase
import com.abdellahgo.manhwalens.learning.frenchWords
import com.abdellahgo.manhwalens.ocr.ClassifiedDialogue
import com.abdellahgo.manhwalens.ocr.PixelBounds
import com.abdellahgo.manhwalens.ocr.TextKind
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

import com.abdellahgo.manhwalens.cloud.CloudSettings
import com.abdellahgo.manhwalens.cloud.Mode
import com.abdellahgo.manhwalens.cloud.Provider
import com.abdellahgo.manhwalens.ocr.PageRecognizer
import com.abdellahgo.manhwalens.MainActivity
import android.content.Intent
import android.view.KeyEvent

internal enum class ScanMode { ALL, SELECT, SAVED }

private val slate = 0xFF151D26.toInt()
private val surface = 0xFF232E39.toInt()
private val teal = 0xFF237B70.toInt()
private val mint = 0xFFA8D7CE.toInt()
private val ink = 0xFFEDF2F5.toInt()
private val muted = 0xFF9BAAB8.toInt()
private val border = 0xFF394650.toInt()
private val danger = 0xFFEF8C8C.toInt()

internal class ScannerWindows(
    context: Context,
    private val scan: (ScanMode) -> Unit,
    private val saved: () -> Boolean,
    private val resumeResults: () -> (() -> Unit)?,
    private val cancel: () -> Unit,
    private val dismiss: () -> Unit,
    private val stop: () -> Unit,
    private val speech: FrenchSpeech,
    private val cachedTranslation: (String) -> String?,
    private val translate: (String, (TranslationPhase) -> Unit, (String?) -> Unit) -> Unit,
) {
    private val windowContext = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        val display = checkNotNull(context.getSystemService(DisplayManager::class.java)
            .getDisplay(Display.DEFAULT_DISPLAY))
        context.createDisplayContext(display)
            .createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
    } else {
        context
    }
    private val windowManager = windowContext.getSystemService(WindowManager::class.java)
    private val keyboard = windowContext.getSystemService(InputMethodManager::class.java)
    private var window: View? = null
    private var layout: WindowManager.LayoutParams? = null
    private var buttonX: Int? = null
    private var buttonY: Int? = null
    private var resultScroll: ScrollView? = null
    private var scrollY = 0

    fun resetResultsScroll() {
        translations.clear()
        resultScroll = null
        scrollY = 0
    }

    private var playbackButton: ImageButton? = null
    private var backAction: () -> Unit = dismiss
    private var details = false
    private val translations = mutableMapOf<String,String>()
    private var scanMode = ScanMode.ALL

    fun updateSpeech(state: FrenchSpeech.Playback) {
        playbackButton?.apply {
            visibility = if (state == FrenchSpeech.Playback.IDLE) View.GONE else View.VISIBLE
            setImageResource(if (state == FrenchSpeech.Playback.PREPARING) R.drawable.ic_record_voice_over else R.drawable.ic_study_stop)
            contentDescription = if (state == FrenchSpeech.Playback.PREPARING) "Preparing speech · Stop" else "Stop speech"
            tooltipText = contentDescription
        }
    }

    private fun start(mode: ScanMode) {
        scanMode = mode
        scan(mode)
    }

    fun showButton() {
        playbackButton = null
        backAction = dismiss
        val size = dp(52)
        val button = icon(R.drawable.ic_center_focus_strong,R.string.open_tools,::showMenu).apply {
            background = shape(teal,26)
            setColorFilter(ink)
            elevation = dp(5).toFloat()
        }
        val params = parameters(size,size)
        params.x = buttonX ?: (availableSize().first - size - dp(14))
        params.y = buttonY ?: dp(92)
        button.setOnTouchListener(DragButton(params))
        show(button,params)
    }

    fun showMenu() {
        playbackButton = null
        backAction = dismiss
        val buttons = mutableListOf<View>(
            icon(R.drawable.ic_center_focus_strong,R.string.scan_all) { start(ScanMode.ALL) },
            icon(R.drawable.ic_crop_free,R.string.select_region) { start(ScanMode.SELECT) })
        if (saved()) buttons.add(icon(R.drawable.ic_crop,R.string.scan_saved) { start(ScanMode.SAVED) })
        resumeResults()?.let { buttons.add(icon(R.drawable.ic_visibility,R.string.back_to_results,it)) }
        buttons.add(icon(R.drawable.ic_settings,R.string.quick_settings) { quick(::showMenu) })
        buttons.add(icon(R.drawable.ic_stop_circle,R.string.stop_scanner,stop).apply { setColorFilter(danger) })
        buttons.add(icon(R.drawable.ic_close,R.string.collapse,dismiss))
        val screen = availableSize().first
        val width = minOf(dp(48 * buttons.size + 8),screen)
        val x = buttonX ?: (screen - dp(66))
        val row = actionRow(*buttons.toTypedArray()).apply {
            tag = "menu"
            background = shape(slate,26)
            elevation = dp(6).toFloat()
            setPadding(dp(4),dp(2),dp(4),dp(2))
        }
        val params = parameters(width,dp(52))
        params.flags = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        row.isFocusableInTouchMode = true
        row.setOnKeyListener { _, key, event ->
            if (key == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) { dismiss(); true } else false
        }
        params.x = if (x + width <= screen) x else x + dp(52) - width
        params.y = buttonY ?: dp(92)
        show(row,params)
    }

    fun showMessage(message: Int, busy: Boolean = false, detail: String? = null) {
        backAction = cancel
        playbackButton = null
        val panel = panel(false)
        val row = LinearLayout(windowContext).apply { gravity = Gravity.CENTER_VERTICAL }
        row.addView(icon(R.drawable.ic_arrow_back,R.string.reading_back,cancel))
        if (busy) row.addView(ProgressBar(windowContext),dp(24),dp(24))
        row.addView(label(detail ?: windowContext.getString(message), 15f).apply {
            setPadding(dp(8),dp(12),dp(6),dp(12))
            if (busy) accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            else setTextColor(danger)
        },LinearLayout.LayoutParams(0,-2,1f))
        if (!busy) row.addView(icon(R.drawable.ic_refresh,R.string.rescan) { start(scanMode) })
        row.addView(icon(R.drawable.ic_close,R.string.close_panel) { if (busy) cancel(); dismiss() })
        panel.addView(row)
        showPanel(panel,WindowManager.LayoutParams.WRAP_CONTENT)
    }

    fun showResults(
        groups: List<ClassifiedDialogue>, studyCards: List<StudyCard>, ocrMillis: Long, scanMillis: Long,
        showAll: Boolean, engine: String, toggleMode: () -> Unit, rescan: () -> Unit, clearArea: (() -> Unit)?,
        compareOcr: (() -> Unit)?, refresh: () -> Unit,
    ) {
        backAction = ::showMenu
        val panel = panel(false)
        val visible = groups.indices.filter { showAll || groups[it].kind == TextKind.DIALOGUE }
        val diagnostics = label("$engine · " + windowContext.getString(R.string.scan_timing, ocrMillis, scanMillis),12f)
        diagnostics.setPadding(dp(8),0,dp(8),dp(8))
        diagnostics.visibility = if (details) View.VISIBLE else View.GONE
        panel.addView(LinearLayout(windowContext).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(icon(R.drawable.ic_arrow_back,R.string.reading_back,::showMenu))
            addView(label("${visible.size} / ${groups.size}",15f).apply {
                contentDescription = windowContext.getString(R.string.result_visibility,visible.size,groups.size-visible.size)
            },LinearLayout.LayoutParams(0,-2,1f))
            addView(stopAudio())
            addView(icon(R.drawable.ic_filter_list,if (showAll) R.string.dialogue_only else R.string.all_text,toggleMode).apply {
                if (!showAll) background = shape(teal,16)
            })
            addView(icon(R.drawable.ic_info,R.string.details) {
                details = !details
                diagnostics.visibility = if (details) View.VISIBLE else View.GONE
            })
            addView(icon(R.drawable.ic_settings,R.string.quick_settings) { quick(refresh) })
            addView(icon(R.drawable.ic_close,R.string.close_panel,dismiss))
        })
        panel.addView(diagnostics)
        val cards = LinearLayout(windowContext).apply { orientation = LinearLayout.VERTICAL }
        for (index in visible) {
            val card = studyCard(studyCards[index], groups[index].kind, refresh)
            cards.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        }
        if (groups.isEmpty()) cards.addView(label(windowContext.getString(R.string.capture_no_dialogue), 16f))
        else if (visible.isEmpty()) cards.addView(label(windowContext.getString(R.string.no_suggested_dialogue), 16f))
        val scroll = ScrollView(windowContext).apply { addView(cards) }
        panel.tag = "cards"
        panel.addView(scroll, LinearLayout.LayoutParams(-1, -2, 1f))
        val tools = mutableListOf<View>(
            icon(R.drawable.ic_center_focus_strong,R.string.scan_all) { start(ScanMode.ALL) },
            icon(R.drawable.ic_crop_free,R.string.select_region) { start(ScanMode.SELECT) })
        if (clearArea != null) {
            tools.add(icon(R.drawable.ic_crop,R.string.scan_saved) { start(ScanMode.SAVED) })
            tools.add(icon(R.drawable.ic_delete_outline,R.string.clear_reading_area,clearArea))
        }
        compareOcr?.let { tools.add(icon(R.drawable.ic_compare,R.string.compare_ocr,it)) }
        tools.add(rateButton())
        tools.add(icon(R.drawable.ic_refresh,R.string.rescan,rescan))
        panel.addView(actionRow(*tools.toTypedArray()))
        showPanel(panel, WindowManager.LayoutParams.WRAP_CONTENT)
        resultScroll = scroll
        scroll.post { if (resultScroll == scroll) scroll.scrollTo(0, scrollY) }
    }

    private fun studyCard(study: StudyCard, kind: TextKind, refresh: () -> Unit): LinearLayout {
        val text = study.text
        val card = LinearLayout(windowContext).apply {
            orientation = LinearLayout.VERTICAL
            background = shape(surface, 14)
            setPadding(dp(12), dp(7), dp(8), 0)
        }
        val status = when {
            kind == TextKind.SECONDARY -> R.string.secondary_text
            kind == TextKind.UNCERTAIN -> R.string.uncertain_text
            study.edited -> R.string.edited_dialogue
            else -> null
        }
        if (status != null) card.addView(label(windowContext.getString(status), 12f))
        card.addView(frenchLabel(text, 17f).apply {
            val linked = SpannableString(text)
            for (word in frenchWords(text)) {
                linked.setSpan(object : ClickableSpan() {
                    override fun onClick(widget: View) = showWord(word.value, refresh)
                    override fun updateDrawState(ds: TextPaint) {
                        ds.color = ink
                        ds.isUnderlineText = false
                    }
                }, word.range.first, word.range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            this.text = linked
            movementMethod = LinkMovementMethod.getInstance()
        })
        val output = study.forTranslation(::translationRow)
        card.addView(output.first)
        val translateButton = icon(R.drawable.ic_study_translate, R.string.translate_dialogue) {}
        translateButton.setOnClickListener { output.second(translateButton) }
        card.addView(LinearLayout(windowContext).apply {
            addView(icon(R.drawable.ic_study_speak, R.string.speak_dialogue) { study.speak(speech::speak) })
            addView(translateButton)
            addView(icon(R.drawable.ic_study_edit, R.string.edit_dialogue) { showEditor(study, refresh) })
            addView(icon(R.drawable.ic_study_copy, R.string.copy_dialogue) { copy(study.text) })
        })
        return card
    }

    private fun showWord(word: String, back: () -> Unit) {
        backAction = back
        val panel = panel()
        panel.addView(label(windowContext.getString(R.string.selected_word), 13f))
        panel.addView(frenchLabel(word, 22f))
        val output = translationRow(word)
        panel.addView(output.first)
        val translateButton = icon(R.drawable.ic_study_translate, R.string.translate_word) {}
        translateButton.setOnClickListener { output.second(translateButton) }
        panel.addView(LinearLayout(windowContext).apply {
            addView(translateButton)
            addView(icon(R.drawable.ic_study_speak, R.string.speak_word) { speech.speak(word) })
            addView(icon(R.drawable.ic_study_copy, R.string.copy_word) { copy(word) })
        })
        showPanel(panel, WindowManager.LayoutParams.WRAP_CONTENT)
    }

    private fun showEditor(study: StudyCard, back: () -> Unit) {
        backAction = back
        playbackButton = null
        val panel = panel(includeHeader = false)
        val form = LinearLayout(windowContext).apply { orientation = LinearLayout.VERTICAL }
        val field = EditText(windowContext).apply {
            setOnKeyListener { _, key, event ->
                if (key == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) { back(); true } else false
            }
            hint = windowContext.getString(R.string.french_text)
            contentDescription = hint
            textDirection = View.TEXT_DIRECTION_LTR
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            gravity = Gravity.START or Gravity.TOP
            textLocale = Locale.FRENCH
            setTextColor(ink)
            setHintTextColor(muted)
            backgroundTintList = ColorStateList.valueOf(mint)
            textSize = 17f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI
            minLines = 2
            maxLines = 6
            setText(study.text)
            setSelection(length())
        }
        form.addView(field, LinearLayout.LayoutParams(-1, -2))
        form.addView(label(windowContext.getString(R.string.original_ocr), 13f))
        form.addView(frenchLabel(study.original, 15f))
        val save = action(R.string.save_edit) {
            val edited = field.text.toString()
            if (edited.isBlank()) {
                field.error = windowContext.getString(R.string.edit_blank)
            } else {
                study.save(edited)
                back()
            }
        }
        val reset = action(R.string.restore_ocr) { study.restore(); back() }
        // Actions remain above the keyboard even when a floating window isn't resized by the IME.
        panel.addView(actionRow(action(R.string.cancel_edit, back), reset, save))
        panel.addView(ScrollView(windowContext).apply {
            addView(form)
            isFillViewport = true
        }, LinearLayout.LayoutParams(-1, 0, 1f))
        showPanel(panel, editorHeight(), edit = true)
        field.requestFocus()
        field.post { if (field.isAttachedToWindow) keyboard.showSoftInput(field, InputMethodManager.SHOW_IMPLICIT) }
    }

    private fun translationRow(source: String): Pair<LinearLayout, (ImageButton) -> Unit> {
        val line = LinearLayout(windowContext).apply {
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
        }
        val text = label("", 16f).apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        val spinner = ProgressBar(windowContext).apply { visibility = View.GONE }
        line.addView(label("",11f).apply { tag = "provider"; setTextColor(muted) })
        line.addView(spinner, LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(8) })
        line.addView(text, LinearLayout.LayoutParams(0, -2, 1f))
        fun arabic(value: String) {
            text.textLocale = Locale.forLanguageTag("ar")
            text.layoutDirection = View.LAYOUT_DIRECTION_RTL
            text.textDirection = View.TEXT_DIRECTION_RTL
            text.gravity = Gravity.START
            val parts = value.split('\n',limit = 2)
            text.text = parts.last()
            text.tooltipText = parts.first()
            if (parts.size == 2) {
                line.findViewWithTag<TextView>("provider")?.text = parts.first().substringBefore(" ·") +
                    if ("fallback" in parts.first()) " ↩" else ""
            }
            spinner.visibility = View.GONE
            line.visibility = View.VISIBLE
        }
        (translations[source] ?: cachedTranslation(source))?.let(::arabic)
        return line to { button ->
            button.isEnabled = false
            translate(source, { phase ->
                val message = when (phase) {
                    TranslationPhase.WAITING -> R.string.translation_waiting
                    TranslationPhase.FRENCH_MODEL -> R.string.translation_french_model
                    TranslationPhase.ARABIC_MODEL -> R.string.translation_arabic_model
                    TranslationPhase.TRANSLATING -> R.string.translation_running
                    TranslationPhase.OFFLINE -> R.string.translation_offline
                    TranslationPhase.MODEL_FAILED -> R.string.translation_model_failed
                    TranslationPhase.FAILED -> R.string.translation_failed
                }
                spinner.visibility = if (phase <= TranslationPhase.TRANSLATING) View.VISIBLE else View.GONE
                text.layoutDirection = View.LAYOUT_DIRECTION_LOCALE
                text.textDirection = View.TEXT_DIRECTION_FIRST_STRONG
                text.setText(message)
                line.visibility = View.VISIBLE
            }, { result ->
                if (result != null) {
                    if ('\n' in result) translations[source] = result
                    arabic(result)
                }
                button.isEnabled = true
            })
        }
    }

    private fun frenchLabel(value: String, size: Float) = label(value, size).apply {
        textLocale = Locale.FRENCH
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        textDirection = View.TEXT_DIRECTION_LTR
        gravity = Gravity.START
    }

    private fun copy(text: String) {
        windowContext.getSystemService(ClipboardManager::class.java)
            .setPrimaryClip(ClipData.newPlainText(windowContext.getString(R.string.app_name), text))
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            Toast.makeText(windowContext, R.string.dialogue_copied, Toast.LENGTH_SHORT).show()
        }
    }

    fun showComparison(original: String, enhanced: String?, back: () -> Unit) {
        backAction = back
        val panel = panel()
        val results = LinearLayout(windowContext).apply {
            orientation = LinearLayout.VERTICAL
            addView(label(windowContext.getString(R.string.original_ocr), 13f))
            addView(label(original.ifBlank { windowContext.getString(R.string.no_text) }, 17f).apply {
                textDirection = View.TEXT_DIRECTION_LTR
                setTextIsSelectable(true)
            })
            addView(label(windowContext.getString(R.string.enhanced_ocr), 13f).apply { setPadding(0, dp(12), 0, 0) })
            val text = enhanced?.ifBlank { windowContext.getString(R.string.no_text) }
                ?: windowContext.getString(R.string.recognition_failed)
            addView(label(text, 17f).apply {
                textDirection = View.TEXT_DIRECTION_LTR
                setTextIsSelectable(true)
            })
        }
        panel.addView(ScrollView(windowContext).apply { addView(results) }, LinearLayout.LayoutParams(-1, 0, 1f))
        showPanel(panel, panelHeight())
    }

    fun showRegion(image: Bitmap, back: () -> Unit, scanRegion: (PixelBounds) -> Unit, saveArea: (PixelBounds) -> Unit) {
        backAction = back
        playbackButton = null
        val panel = panel(false)
        panel.addView(label(windowContext.getString(R.string.region_hint), 14f))
        val picker = RegionPicker(windowContext, image)
        panel.addView(picker, LinearLayout.LayoutParams(-1, 0, 1f))
        val apply = action(R.string.scan_region) { picker.bounds()?.let(scanRegion) }.apply { isEnabled = false }
        val remember = action(R.string.use_reading_area) { picker.bounds()?.let(saveArea) }.apply { isEnabled = false }
        picker.selectionChanged = { apply.isEnabled = it; remember.isEnabled = it }
        panel.addView(actionRow(icon(R.drawable.ic_arrow_back,R.string.reading_back,back),
            icon(R.drawable.ic_undo,R.string.reset_selection,picker::reset), apply, remember))
        showPanel(panel,availableSize().second - dp(24))
    }

    fun hide() {
        val old = window ?: return
        resultScroll?.let { scrollY = it.scrollY }
        resultScroll = null
        val input = old.findFocus()
        if (input is EditText) keyboard.hideSoftInputFromWindow(input.windowToken, 0)
        window = null
        layout = null
        windowManager.removeViewImmediate(old)
    }

    fun fitToScreen() {
        val current = window ?: return
        val params = layout ?: return
        if (current.tag == "menu") return showMenu()
        if (current !is ImageButton) {
            params.width = panelWidth()
            if (params.height != WindowManager.LayoutParams.WRAP_CONTENT) {
                params.height = if (current.findFocus() is EditText) editorHeight() else panelHeight()
            }
        }
        clamp(params, current)
        windowManager.updateViewLayout(current, params)
    }

    fun readerArea(frame: Bitmap): Bitmap {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return frame
        val metrics = windowManager.maximumWindowMetrics
        // A shared app window normally has its own bounds and does not include system chrome.
        if (frame.width != metrics.bounds.width() || frame.height != metrics.bounds.height()) return frame
        val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
            WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
        )
        val width = frame.width - insets.left - insets.right
        val height = frame.height - insets.top - insets.bottom
        return if (width > 0 && height > 0) {
            Bitmap.createBitmap(frame, insets.left, insets.top, width, height)
        } else {
            frame
        }
    }

    @Suppress("DEPRECATION")
    fun displayRotation(): Int = windowManager.defaultDisplay.rotation

    private fun show(view: View, params: WindowManager.LayoutParams) {
        hide()
        clamp(params, view)
        windowManager.addView(view, params)
        window = view
        layout = params
    }

    private fun showPanel(panel: LinearLayout, height: Int, edit: Boolean = false) {
        panel.isFocusableInTouchMode = true
        panel.setOnKeyListener { _, key, event ->
            if (key != KeyEvent.KEYCODE_BACK) false else {
                if (event.action == KeyEvent.ACTION_UP) backAction()
                true
            }
        }
        val params = parameters(panelWidth(), height)
        params.flags = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        params.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        params.y = dp(12)
        if (edit) {
            @Suppress("DEPRECATION")
            params.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
        }
        show(panel, params)
    }

    @Suppress("DEPRECATION")
    private fun parameters(width: Int, height: Int) = WindowManager.LayoutParams(
        width, height, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.LEFT
        title = "Manhwa Lens"
    }

    private fun panel(includeHeader: Boolean = true): LinearLayout = object : LinearLayout(windowContext) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val height = if (tag == "cards") MeasureSpec.makeMeasureSpec(
                minOf(panelHeight(),MeasureSpec.getSize(heightMeasureSpec)),MeasureSpec.AT_MOST
            ) else heightMeasureSpec
            super.onMeasure(widthMeasureSpec,height)
        }
    }.apply {
        orientation = LinearLayout.VERTICAL
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        setPadding(dp(8),dp(4),dp(8),dp(5))
        background = shape(slate,20)
        elevation = dp(7).toFloat()
        if (includeHeader) addView(LinearLayout(windowContext).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(icon(R.drawable.ic_arrow_back,R.string.reading_back,backAction))
            addView(label("",13f),LinearLayout.LayoutParams(0,-2,1f))
            addView(stopAudio())
            addView(icon(R.drawable.ic_close,R.string.close_panel,dismiss))
        })
    }

    private fun stopAudio() = icon(R.drawable.ic_study_stop,R.string.stop_speech,speech::stop).also {
        playbackButton = it
        it.setColorFilter(danger)
        updateSpeech(speech.playback.value)
    }

    private fun shape(color: Int, radius: Int) = GradientDrawable().apply {
        cornerRadius = dp(radius).toFloat()
        setColor(color)
        if (color == slate || color == surface) setStroke(dp(1),border)
    }

    private fun label(text: String, size: Float) = TextView(windowContext).apply {
        this.text = text
        textSize = size
        setTextColor(if (size <= 13f) muted else ink)
    }

    private fun action(text: Int, onClick: () -> Unit) = icon(when(text) {
        R.string.restore_ocr -> R.drawable.ic_restore
        R.string.save_edit, R.string.use_reading_area -> R.drawable.ic_save
        R.string.scan_region -> R.drawable.ic_done
        else -> R.drawable.ic_arrow_back
    },text,onClick)

    private fun rateButton() = label(speech.rate.label,14f).apply {
        gravity = Gravity.CENTER
        setTextColor(mint)
        contentDescription = windowContext.getString(R.string.speech_rate,speech.rate.label)
        tooltipText = contentDescription
        background = actionBackground()
        setOnClickListener {
            speech.cycleRate()
            text = speech.rate.label
            contentDescription = windowContext.getString(R.string.speech_rate,speech.rate.label)
            tooltipText = contentDescription
        }
    }

    private fun icon(drawable: Int, description: Int, onClick: () -> Unit) = ImageButton(windowContext).apply {
        setImageResource(drawable)
        imageTintList = ColorStateList(arrayOf(intArrayOf(-android.R.attr.state_enabled),intArrayOf()),intArrayOf(border,mint))
        contentDescription = windowContext.getString(description)
        tooltipText = contentDescription
        layoutParams = LinearLayout.LayoutParams(dp(48),dp(48))
        setPadding(dp(10),dp(10),dp(10),dp(10))
        scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
        background = actionBackground()
        setOnClickListener { onClick() }
    }

    private fun actionBackground() = RippleDrawable(
        ColorStateList.valueOf(0x55237B70), null, shape(Color.WHITE, 12)
    )

    private fun actionRow(vararg buttons: View) = LinearLayout(windowContext).apply {
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        for (button in buttons) addView(button, LinearLayout.LayoutParams(0,dp(48),1f))
    }

    private var resumeSettings: (() -> Unit)? = null
    fun returnFromSettings() {
        val resume = resumeSettings ?: return
        resumeSettings = null
        if (window == null) resume()
    }

    private fun quick(back: () -> Unit) {
        backAction = back
        val cfg = CloudSettings(windowContext)
        playbackButton = null
        val root = panel(false)
        val body = LinearLayout(windowContext).apply { orientation = LinearLayout.VERTICAL }
        root.addView(LinearLayout(windowContext).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(icon(R.drawable.ic_arrow_back,R.string.reading_back,back))
            addView(label("Quick settings",17f),LinearLayout.LayoutParams(0,-2,1f))
            addView(icon(R.drawable.ic_launch,R.string.advanced_settings) {
                resumeSettings = { quick(back) }
                hide()
                windowContext.startActivity(Intent(windowContext,MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .putExtra("learning",true))
            })
            addView(icon(R.drawable.ic_close,R.string.close_panel,dismiss))
        })
        fun entry(title: String, value: () -> String, next: () -> Unit) {
            val row = LinearLayout(windowContext).apply {
                background = shape(surface,12)
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12),dp(6),dp(8),dp(6))
                minimumHeight = dp(54)
            }
            val text = label(value(),15f)
            row.addView(LinearLayout(windowContext).apply {
                orientation = LinearLayout.VERTICAL
                addView(label(title,12f))
                addView(text)
            },LinearLayout.LayoutParams(0,-2,1f))
            row.addView(android.widget.ImageView(windowContext).apply {
                setImageResource(R.drawable.ic_chevron_right)
                setColorFilter(mint)
            })
            if (title == "French voice" && speech.voices.value.options.size <= 1) {
                row.getChildAt(1).visibility = View.GONE
            } else row.setOnClickListener { next(); text.text = value() }
            body.addView(row,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin = dp(6) })
        }
        entry("Speech rate",{ speech.rate.label },speech::cycleRate)
        entry("French voice",{ speech.voices.value.selected ?: "Preparing…" }) {
            val state = speech.voices.value
            if (state.options.isNotEmpty()) speech.selectVoice(state.options[
                (state.options.indexOfFirst { it.id == state.selected } + 1) % state.options.size].id)
        }
        for (p in listOf(Provider.OCR,Provider.DEEPL)) {
            val ocr = p == Provider.OCR
            val names = listOf("Automatic",p.title) + if (ocr) listOf("Paddle Small","Paddle Tiny") else listOf("ML Kit")
            var index = when (cfg.mode(p)) {
                Mode.AUTO -> 0
                Mode.CLOUD -> 1
                Mode.LOCAL -> if (ocr && PageRecognizer.fastMode(windowContext)) 3 else 2
            }
            entry(if (ocr) "OCR" else "Translation",{
                names[index] + if (index <= 1 && !cfg.enabled(p)) " · cloud off" else ""
            }) {
                index = (index+1) % names.size
                if (ocr && index >= 2) PageRecognizer.selectFast(windowContext,index == 3)
                val mode = when(index) { 0 -> Mode.AUTO; 1 -> Mode.CLOUD; else -> Mode.LOCAL }
                cfg.prefs.edit().putString("$p.mode",mode.name).apply()
            }
        }
        entry("Automatic local fallback",{ if (cfg.fallback) "On" else "Off" }) { cfg.toggle("fallback",!cfg.fallback) }
        root.addView(ScrollView(windowContext).apply { addView(body) },LinearLayout.LayoutParams(-1,0,1f))
        showPanel(root,minOf(panelHeight(),dp(370)))
    }

    private fun panelWidth() = minOf(dp(390), (availableSize().first - dp(16)).coerceAtLeast(1))

    private fun panelHeight() = minOf(dp(490), (availableSize().second - dp(24)).coerceAtLeast(1))

    private fun editorHeight() = minOf(dp(330), panelHeight())

    @Suppress("DEPRECATION")
    private fun availableSize(): Pair<Int, Int> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val metrics = windowManager.currentWindowMetrics
            val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
            )
            return (metrics.bounds.width() - insets.left - insets.right) to
                (metrics.bounds.height() - insets.top - insets.bottom)
        }
        val size = android.graphics.Point()
        windowManager.defaultDisplay.getSize(size)
        return size.x to size.y
    }

    private fun clamp(params: WindowManager.LayoutParams, view: View) {
        val (width, height) = availableSize()
        val layoutHeight = if (params.height >= 0) params.height else view.height
        params.x = params.x.coerceIn(0, (width - params.width).coerceAtLeast(0))
        params.y = params.y.coerceIn(0, (height - layoutHeight).coerceAtLeast(0))
    }

    private fun dp(value: Int) = (value * windowContext.resources.displayMetrics.density).roundToInt()

    private inner class DragButton(private val params: WindowManager.LayoutParams) : View.OnTouchListener {
        private val slop = ViewConfiguration.get(windowContext).scaledTouchSlop
        private var startX = 0f
        private var startY = 0f
        private var originalX = 0
        private var originalY = 0
        private var dragging = false

        override fun onTouch(view: View, event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = event.rawX
                    startY = event.rawY
                    originalX = params.x
                    originalY = params.y
                    dragging = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - startX
                    val dy = event.rawY - startY
                    if (abs(dx) > slop || abs(dy) > slop) dragging = true
                    if (dragging) {
                        params.x = originalX + dx.roundToInt()
                        params.y = originalY + dy.roundToInt()
                        clamp(params, view)
                        windowManager.updateViewLayout(view, params)
                        buttonX = params.x
                        buttonY = params.y
                    }
                }
                MotionEvent.ACTION_UP -> if (!dragging) view.performClick()
            }
            return true
        }
    }
}

private class RegionPicker(context: Context, private val bitmap: Bitmap) : View(context) {
    private val imageBounds = RectF()
    private val selection = RectF()
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = mint
        style = Paint.Style.STROKE
        strokeWidth = 3f * resources.displayMetrics.density
    }
    private var startX = 0f
    private var startY = 0f
    var selectionChanged: (Boolean) -> Unit = {}

    init {
        contentDescription = context.getString(R.string.region_hint)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val scale = minOf(w.toFloat() / bitmap.width, h.toFloat() / bitmap.height)
        val left = (w - bitmap.width * scale) / 2f
        val top = (h - bitmap.height * scale) / 2f
        imageBounds.set(left, top, w - left, h - top)
        selection.setEmpty()
        post { selectionChanged(false) }
    }

    fun reset() { selection.setEmpty(); selectionChanged(false); invalidate() }

    override fun onDraw(canvas: Canvas) {
        canvas.drawBitmap(bitmap, null, imageBounds, paint)
        if (!selection.isEmpty) {
            val save = canvas.save()
            canvas.clipRect(imageBounds)
            canvas.clipOutRect(selection)
            canvas.drawColor(0x88151D26.toInt())
            canvas.restoreToCount(save)
            canvas.drawRect(selection,outline)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (imageBounds.isEmpty) return false
        val x = event.x.coerceIn(imageBounds.left, imageBounds.right)
        val y = event.y.coerceIn(imageBounds.top, imageBounds.bottom)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startX = x
                startY = y
                selection.setEmpty()
                selectionChanged(false)
            }
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                selection.set(minOf(x, startX), minOf(y, startY), maxOf(x, startX), maxOf(y, startY))
                selectionChanged(selection.width() >= 8f && selection.height() >= 8f)
                if (event.actionMasked == MotionEvent.ACTION_UP) performClick()
            }
            MotionEvent.ACTION_CANCEL -> {
                selection.setEmpty()
                selectionChanged(false)
            }
            else -> return false
        }
        invalidate()
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    fun bounds(): PixelBounds? {
        if (selection.isEmpty || imageBounds.isEmpty) return null
        val sx = bitmap.width / imageBounds.width()
        val sy = bitmap.height / imageBounds.height()
        val x = floor((selection.left - imageBounds.left) * sx).toInt().coerceIn(0, bitmap.width - 1)
        val y = floor((selection.top - imageBounds.top) * sy).toInt().coerceIn(0, bitmap.height - 1)
        val right = ceil((selection.right - imageBounds.left) * sx).toInt().coerceIn(x + 1, bitmap.width)
        val bottom = ceil((selection.bottom - imageBounds.top) * sy).toInt().coerceIn(y + 1, bitmap.height)
        return PixelBounds(x, y, right, bottom)
    }
}
