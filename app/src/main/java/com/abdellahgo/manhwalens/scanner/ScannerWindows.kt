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

internal class ScannerWindows(
    context: Context,
    private val scan: () -> Unit,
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
        resultScroll = null
        scrollY = 0
    }

    fun showButton() {
        val width = dp(88)
        val height = dp(52)
        val button = Button(windowContext).apply {
            setText(R.string.scan)
            setAllCaps(false)
            setTextColor(Color.WHITE)
            textSize = 15f
            background = shape(0xFF174E4F.toInt(), 26)
            elevation = dp(5).toFloat()
            setOnClickListener { scan() }
        }
        val params = parameters(width, height)
        params.x = buttonX ?: (availableSize().first - width - dp(14))
        params.y = buttonY ?: dp(92)
        button.setOnTouchListener(DragButton(params))
        show(button, params)
    }

    fun showMessage(message: Int, busy: Boolean = false, detail: String? = null) {
        val panel = panel()
        panel.addView(label(detail ?: windowContext.getString(message), 16f).apply {
            setPadding(0, dp(12), 0, dp(12))
            if (busy) accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        })
        if (!busy) {
            panel.addView(actionRow(action(R.string.close_panel, dismiss), action(R.string.rescan, scan)))
        }
        showPanel(panel, WindowManager.LayoutParams.WRAP_CONTENT)
    }

    fun showResults(
        groups: List<ClassifiedDialogue>, studyCards: List<StudyCard>, ocrMillis: Long, scanMillis: Long,
        showAll: Boolean, engine: String, toggleMode: () -> Unit, selectRegion: () -> Unit, clearArea: (() -> Unit)?,
        compareOcr: (() -> Unit)?, refresh: () -> Unit,
    ) {
        val panel = panel()
        val visible = groups.indices.filter { showAll || groups[it].kind == TextKind.DIALOGUE }
        panel.addView(LinearLayout(windowContext).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(action(if (showAll) R.string.dialogue_only else R.string.all_text, toggleMode))
            val summary = "$engine · " + windowContext.getString(R.string.result_visibility, visible.size, groups.size - visible.size) +
                "\n" + windowContext.getString(R.string.scan_timing, ocrMillis, scanMillis)
            addView(label(summary, 12f), LinearLayout.LayoutParams(0, -2, 1f))
            val rate = action(R.string.speech_rate) {}
            fun displayRate() {
                rate.text = speech.rate.label
                rate.contentDescription = windowContext.getString(R.string.speech_rate, speech.rate.label)
            }
            displayRate()
            rate.setOnClickListener { speech.cycleRate(); displayRate() }
            addView(rate)
        })
        val cards = LinearLayout(windowContext).apply { orientation = LinearLayout.VERTICAL }
        for (index in visible) {
            val card = studyCard(studyCards[index], groups[index].kind, refresh)
            cards.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        }
        if (groups.isEmpty()) cards.addView(label(windowContext.getString(R.string.capture_no_dialogue), 16f))
        else if (visible.isEmpty()) cards.addView(label(windowContext.getString(R.string.no_suggested_dialogue), 16f))
        val scroll = ScrollView(windowContext).apply { addView(cards) }
        panel.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        val region = action(R.string.select_region, selectRegion)
        if (clearArea != null || compareOcr != null) {
            val controls = listOfNotNull(
                clearArea?.let { action(R.string.clear_reading_area, it) },
                compareOcr?.let { action(R.string.compare_ocr, it) },
            )
            panel.addView(actionRow(*controls.toTypedArray()))
        }
        panel.addView(actionRow(region, action(R.string.close_panel, dismiss), action(R.string.rescan, scan)))
        showPanel(panel, panelHeight())
        resultScroll = scroll
        scroll.post { if (resultScroll == scroll) scroll.scrollTo(0, scrollY) }
    }

    private fun studyCard(study: StudyCard, kind: TextKind, refresh: () -> Unit): LinearLayout {
        val text = study.text
        val card = LinearLayout(windowContext).apply {
            orientation = LinearLayout.VERTICAL
            background = shape(Color.WHITE, 10)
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
                        ds.color = 0xFF174E4F.toInt()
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
            addView(translateButton)
            addView(icon(R.drawable.ic_study_speak, R.string.speak_dialogue) { study.speak(speech::speak) })
            addView(icon(R.drawable.ic_study_edit, R.string.edit_dialogue) { showEditor(study, refresh) })
            addView(icon(R.drawable.ic_study_copy, R.string.copy_dialogue) { copy(study.text) })
        })
        return card
    }

    private fun showWord(word: String, back: () -> Unit) {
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
        panel.addView(actionRow(action(R.string.back_to_results, back)))
        showPanel(panel, WindowManager.LayoutParams.WRAP_CONTENT)
    }

    private fun showEditor(study: StudyCard, back: () -> Unit) {
        val panel = panel(includeHeader = false)
        val form = LinearLayout(windowContext).apply { orientation = LinearLayout.VERTICAL }
        val field = EditText(windowContext).apply {
            hint = windowContext.getString(R.string.french_text)
            contentDescription = hint
            textDirection = View.TEXT_DIRECTION_LTR
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            gravity = Gravity.START or Gravity.TOP
            textLocale = Locale.FRENCH
            setTextColor(0xFF122927.toInt())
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
        line.addView(spinner, LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(8) })
        line.addView(text, LinearLayout.LayoutParams(0, -2, 1f))
        fun arabic(value: String) {
            text.textLocale = Locale.forLanguageTag("ar")
            text.layoutDirection = View.LAYOUT_DIRECTION_RTL
            text.textDirection = View.TEXT_DIRECTION_RTL
            text.gravity = Gravity.START
            text.text = value
            spinner.visibility = View.GONE
            line.visibility = View.VISIBLE
        }
        cachedTranslation(source)?.let(::arabic)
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
                if (result != null) arabic(result)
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
        panel.addView(actionRow(action(R.string.back_to_results, back)))
        showPanel(panel, panelHeight())
    }

    fun showRegion(image: Bitmap, back: () -> Unit, scanRegion: (PixelBounds) -> Unit, saveArea: (PixelBounds) -> Unit) {
        val panel = panel()
        panel.addView(label(windowContext.getString(R.string.region_hint), 14f))
        val picker = RegionPicker(windowContext, image)
        panel.addView(picker, LinearLayout.LayoutParams(-1, 0, 1f))
        val apply = action(R.string.scan_region) { picker.bounds()?.let(scanRegion) }.apply { isEnabled = false }
        val remember = action(R.string.use_reading_area) { picker.bounds()?.let(saveArea) }.apply { isEnabled = false }
        picker.selectionChanged = { apply.isEnabled = it; remember.isEnabled = it }
        panel.addView(actionRow(action(R.string.back_to_results, back), apply, remember))
        showPanel(panel, panelHeight())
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
        if (current !is Button) {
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

    private fun panel(includeHeader: Boolean = true) = LinearLayout(windowContext).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(12), 0, dp(12), dp(3))
        background = shape(0xFFF0F6F4.toInt(), 14)
        elevation = dp(7).toFloat()
        if (includeHeader) {
            addView(LinearLayout(windowContext).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(label(windowContext.getString(R.string.app_name), 18f), LinearLayout.LayoutParams(0, -2, 1f))
                addView(icon(R.drawable.ic_study_stop, R.string.stop_speech, speech::stop))
                addView(action(R.string.stop_scanner, stop))
            })
        }
    }

    private fun shape(color: Int, radius: Int) = GradientDrawable().apply {
        cornerRadius = dp(radius).toFloat()
        setColor(color)
    }

    private fun label(text: String, size: Float) = TextView(windowContext).apply {
        this.text = text
        textSize = size
        setTextColor(0xFF122927.toInt())
    }

    private fun action(text: Int, onClick: () -> Unit) = Button(windowContext).apply {
        setText(text)
        setAllCaps(false)
        minHeight = dp(48)
        minimumHeight = dp(48)
        minWidth = 0
        minimumWidth = 0
        setPadding(dp(8), 0, dp(8), 0)
        background = actionBackground()
        setOnClickListener { onClick() }
    }

    private fun icon(drawable: Int, description: Int, onClick: () -> Unit) = ImageButton(windowContext).apply {
        setImageResource(drawable)
        contentDescription = windowContext.getString(description)
        layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
        setPadding(dp(12), dp(12), dp(12), dp(12))
        background = actionBackground()
        setOnClickListener { onClick() }
    }

    private fun actionBackground() = RippleDrawable(
        ColorStateList.valueOf(0x22174E4F), null, shape(Color.WHITE, 8)
    )

    private fun actionRow(vararg buttons: Button) = LinearLayout(windowContext).apply {
        for (button in buttons) addView(button, LinearLayout.LayoutParams(0, -2, 1f))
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
        color = 0xFF00CF9E.toInt()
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

    override fun onDraw(canvas: Canvas) {
        canvas.drawBitmap(bitmap, null, imageBounds, paint)
        if (!selection.isEmpty) canvas.drawRect(selection, outline)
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
