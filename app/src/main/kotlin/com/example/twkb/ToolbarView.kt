package com.example.twkb

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View

/**
 * The strip above the keys. It has three faces:
 *  - TOOLS:      Voice, Fix, mode chip, Clipboard, Emoji, Edit, Keys — every button has an icon AND a label
 *  - SUGGEST:    word / Banglish candidates (tap to use) plus a "⋯" button that brings the tools back
 *  - RECORDING:  big red Stop button, live level + what is being heard, Cancel
 */
class ToolbarView(
    context: Context,
    private val prefs: Prefs,
    private val listener: Listener,
) : View(context) {

    interface Listener {
        fun onTool(id: String)
        fun onToolLong(id: String)
        fun onSuggestion(index: Int, text: String)
    }

    enum class Mode { TOOLS, SUGGEST, RECORDING }

    private class Cell(val id: String, val rect: RectF, val text: String = "")

    private val d = resources.displayMetrics.density
    private fun dp(v: Float) = v * d

    private var colors = KbTheme.colors(false)
    private var mode = Mode.TOOLS
    private var suggestions: List<String> = emptyList()
    private var toolsPinned = false
    private var modeLabel = "Auto-fix"
    private var recording = false
    private var level = 0f
    private var status = ""

    private val cells = ArrayList<Cell>()
    private var downCell: Cell? = null
    private var longFired = false
    private val handler = Handler(Looper.getMainLooper())
    private val longRunnable = Runnable {
        val c = downCell ?: return@Runnable
        if (c.id.startsWith("sug:") || c.id == "cancel") return@Runnable
        longFired = true
        if (prefs.haptic) performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        listener.onToolLong(c.id)
        invalidate()
    }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val glyphPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val box = RectF()

    private val toolDefs = listOf(
        Triple("voice", "\uD83C\uDFA4", "Voice"),
        Triple("fix", "\u2728", "Fix text"),
        Triple("mode", "Aa", ""),
        Triple("clip", "\uD83D\uDCCB", "Clipboard"),
        Triple("emoji", "\uD83D\uDE0A", "Emoji"),
        Triple("edit", "\u270E", "Edit"),
        Triple("keys", "\u2699", "Keys"),
    )

    init {
        applyTheme()
    }

    fun applyTheme() {
        colors = KbTheme.colors(KbTheme.isNight(context, prefs))
        invalidate()
    }

    fun setModeLabel(label: String) {
        modeLabel = label
        invalidate()
    }

    fun setRecording(on: Boolean) {
        recording = on
        if (!on) {
            level = 0f
            status = ""
        }
        updateMode()
    }

    fun setLevel(l: Float) {
        level = l.coerceIn(0f, 1f)
        if (recording) invalidate()
    }

    fun setStatus(s: String) {
        status = s
        invalidate()
    }

    /** Candidates for the word being typed. Empty list = show the tools. */
    fun setSuggestions(list: List<String>) {
        if (list != suggestions) {
            suggestions = list
            if (list.isEmpty()) toolsPinned = false
            updateMode()
        }
    }

    private fun updateMode() {
        mode = when {
            recording -> Mode.RECORDING
            suggestions.isNotEmpty() && prefs.suggestions && !toolsPinned -> Mode.SUGGEST
            else -> Mode.TOOLS
        }
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), dp(46f).toInt())
    }

    // ------------------------------------------------------------------ drawing

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        fill.color = colors.bar
        c.drawRect(0f, 0f, w, h, fill)
        fill.color = colors.barEdge
        c.drawRect(0f, h - dp(0.8f), w, h, fill)
        cells.clear()
        when (mode) {
            Mode.TOOLS -> drawTools(c, w, h)
            Mode.SUGGEST -> drawSuggestions(c, w, h)
            Mode.RECORDING -> drawRecording(c, w, h)
        }
    }

    private fun chip(c: Canvas, r: RectF, color: Int, radius: Float = dp(12f)) {
        fill.color = color
        c.drawRoundRect(r, radius, radius, fill)
    }

    private fun drawTools(c: Canvas, w: Float, h: Float) {
        val n = toolDefs.size
        val cw = w / n
        for ((i, def) in toolDefs.withIndex()) {
            val r = RectF(i * cw + dp(2.5f), dp(4f), (i + 1) * cw - dp(2.5f), h - dp(5f))
            val cell = Cell(def.first, r)
            cells.add(cell)
            val down = downCell?.id == def.first
            val caption = if (def.first == "mode") modeLabel else def.third
            chip(c, r, if (down) colors.chipDown else colors.chip)
            glyphPaint.color = if (def.first == "voice") colors.accent else colors.text
            glyphPaint.textSize = dp(if (def.first == "mode") 15f else 17f)
            glyphPaint.typeface = if (def.first == "mode") Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            val gy = r.top + r.height() * 0.46f - (glyphPaint.fontMetrics.ascent + glyphPaint.fontMetrics.descent) / 2f
            c.drawText(def.second, r.centerX(), gy - dp(2.5f), glyphPaint)
            textPaint.color = colors.sub
            textPaint.textSize = dp(9.5f)
            var tw = textPaint.measureText(caption)
            val maxW = r.width() - dp(4f)
            textPaint.textSize = if (tw > maxW) dp(9.5f) * maxW / tw else dp(9.5f)
            tw = textPaint.measureText(caption)
            c.drawText(caption, r.centerX(), r.bottom - dp(5f), textPaint)
        }
    }

    private fun drawSuggestions(c: Canvas, w: Float, h: Float) {
        val menuW = dp(44f)
        val menu = RectF(dp(4f), dp(4f), menuW - dp(2f), h - dp(5f))
        cells.add(Cell("tools", menu))
        chip(c, menu, if (downCell?.id == "tools") colors.chipDown else colors.chip)
        glyphPaint.color = colors.sub
        glyphPaint.textSize = dp(18f)
        glyphPaint.typeface = Typeface.DEFAULT_BOLD
        val gy = menu.centerY() - (glyphPaint.fontMetrics.ascent + glyphPaint.fontMetrics.descent) / 2f
        c.drawText("\u22EF", menu.centerX(), gy, glyphPaint)

        val n = suggestions.size.coerceAtMost(4)
        if (n == 0) return
        val cw = (w - menuW) / n
        for (i in 0 until n) {
            val r = RectF(menuW + i * cw + dp(2f), dp(4f), menuW + (i + 1) * cw - dp(2f), h - dp(5f))
            val id = "sug:$i"
            cells.add(Cell(id, r, suggestions[i]))
            val down = downCell?.id == id
            chip(c, r, if (down) colors.chipDown else if (i == 0) colors.chipOn else colors.chip)
            textPaint.color = if (i == 0) colors.accent else colors.text
            textPaint.typeface = if (i == 0) Typeface.DEFAULT_BOLD else Typeface.create("sans-serif-medium", Typeface.NORMAL)
            textPaint.textSize = dp(17f)
            val txt = suggestions[i]
            val maxW = r.width() - dp(10f)
            val tw = textPaint.measureText(txt)
            if (tw > maxW) textPaint.textSize = dp(17f) * maxW / tw
            val ty = r.centerY() - (textPaint.fontMetrics.ascent + textPaint.fontMetrics.descent) / 2f
            c.drawText(txt, r.centerX(), ty, textPaint)
        }
        textPaint.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private fun drawRecording(c: Canvas, w: Float, h: Float) {
        // Stop
        val stop = RectF(dp(4f), dp(4f), dp(88f), h - dp(5f))
        cells.add(Cell("voice", stop))
        chip(c, stop, if (downCell?.id == "voice") colors.chipDown else colors.accent, dp(14f))
        fill.color = colors.accentText
        box.set(stop.left + dp(14f), stop.centerY() - dp(6f), stop.left + dp(26f), stop.centerY() + dp(6f))
        c.drawRoundRect(box, dp(2f), dp(2f), fill)
        textPaint.color = colors.accentText
        textPaint.textSize = dp(13f)
        textPaint.textAlign = Paint.Align.LEFT
        val ty = stop.centerY() - (textPaint.fontMetrics.ascent + textPaint.fontMetrics.descent) / 2f
        c.drawText("Stop", stop.left + dp(34f), ty, textPaint)

        // Cancel
        val cancel = RectF(w - dp(78f), dp(4f), w - dp(4f), h - dp(5f))
        cells.add(Cell("cancel", cancel))
        chip(c, cancel, if (downCell?.id == "cancel") colors.chipDown else colors.chip, dp(14f))
        textPaint.color = colors.text
        textPaint.textAlign = Paint.Align.CENTER
        c.drawText("\u2715 Cancel", cancel.centerX(), ty, textPaint)

        // level + live text
        val left = stop.right + dp(8f)
        val right = cancel.left - dp(8f)
        val bar = RectF(left, dp(4f), right, h - dp(5f))
        chip(c, bar, colors.chip, dp(14f))
        if (level > 0.02f) {
            fill.color = (colors.accent and 0x00FFFFFF) or (0x33 shl 24)
            box.set(bar.left, bar.top, bar.left + bar.width() * level, bar.bottom)
            c.drawRoundRect(box, dp(14f), dp(14f), fill)
        }
        val label = if (status.isNotEmpty()) status else "Listening\u2026 speak now"
        textPaint.color = colors.text
        textPaint.textSize = dp(13.5f)
        textPaint.textAlign = Paint.Align.CENTER
        val maxW = bar.width() - dp(16f)
        var shown = label
        if (textPaint.measureText(label) > maxW) {
            val fit = textPaint.breakText(label, 0, label.length, false, maxW - dp(12f), null)
            shown = "\u2026" + label.takeLast(fit)
        }
        c.drawText(shown, bar.centerX(), bar.centerY() - (textPaint.fontMetrics.ascent + textPaint.fontMetrics.descent) / 2f, textPaint)
    }

    // -------------------------------------------------------------------- touch

    private fun hit(x: Float, y: Float): Cell? = cells.firstOrNull { it.rect.contains(x, y) }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downCell = hit(e.x, e.y)
                longFired = false
                if (downCell != null) {
                    if (prefs.haptic) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    handler.postDelayed(longRunnable, 450)
                }
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                val cur = hit(e.x, e.y)
                if (cur?.id != downCell?.id) {
                    handler.removeCallbacks(longRunnable)
                    downCell = null
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP -> {
                handler.removeCallbacks(longRunnable)
                val cell = downCell
                downCell = null
                if (cell != null && !longFired) click(cell)
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> {
                handler.removeCallbacks(longRunnable)
                downCell = null
                invalidate()
            }
        }
        return true
    }

    private fun click(cell: Cell) {
        when {
            cell.id == "tools" -> {
                toolsPinned = true
                updateMode()
            }
            cell.id.startsWith("sug:") -> {
                val i = cell.id.removePrefix("sug:").toIntOrNull() ?: return
                listener.onSuggestion(i, cell.text)
            }
            else -> listener.onTool(cell.id)
        }
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacks(longRunnable)
        super.onDetachedFromWindow()
    }
}
