package com.example.twkb

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

/**
 * Typewriter-style keyboard modelled on a retro Bluetooth typewriter keyboard:
 * off-white body, round dished caps, a red key at the start of the top row, and
 * a raised housing on top with a black paper slot, a metal coil spring and a
 * black round knob at each end. On every key press the slot (with its coil and
 * knobs) dips down and springs back up; the coil scrolls as you type and
 * snaps back on Enter.
 */
class KeyboardView(
    context: Context,
    private val engine: KbEngine,
    private val sounds: SoundEngine,
    private val onAction: (String) -> Unit,
) : View(context) {

    private class Pal(
        val body: Int, val cap: Int, val capSide: Int, val ring: Int, val text: Int,
        val accent: Int, val accentSide: Int, val accentText: Int, val lock: Int,
        val housing: Int, val housingEdge: Int,
        val bar: Int, val barRim: Int, val coil: Int, val coilDark: Int,
    )

    private val light = Pal(
        body = 0xFFEFEDE8.toInt(), cap = 0xFFFCFBF8.toInt(), capSide = 0xFFD3CFC6.toInt(),
        ring = 0xFFE3DFD6.toInt(), text = 0xFF3B3A38.toInt(),
        accent = 0xFFD8352E.toInt(), accentSide = 0xFFA5231E.toInt(), accentText = 0xFFFFFFFF.toInt(),
        lock = 0xFFFFD7D3.toInt(),
        housing = 0xFFFCFBF8.toInt(), housingEdge = 0xFFD3CFC6.toInt(),
        bar = 0xFF141416.toInt(), barRim = 0xFF3A3A40.toInt(),
        coil = 0xFFB4B4BA.toInt(), coilDark = 0xFF55555B.toInt(),
    )
    private val darkPal = Pal(
        body = 0xFF0C0C0E.toInt(), cap = 0xFF2B2B30.toInt(), capSide = 0xFF161618.toInt(),
        ring = 0xFF3A3A40.toInt(), text = 0xFFEDE8DA.toInt(),
        accent = 0xFFD8352E.toInt(), accentSide = 0xFF8E1D19.toInt(), accentText = 0xFFFFFFFF.toInt(),
        lock = 0xFF4A2A28.toInt(),
        housing = 0xFF1C1C20.toInt(), housingEdge = 0xFF050506.toInt(),
        bar = 0xFF000000.toInt(), barRim = 0xFF45454C.toInt(),
        coil = 0xFF9A9AA2.toInt(), coilDark = 0xFF3A3A40.toInt(),
    )
    private var pal = light

    private val d = resources.displayMetrics.density
    private fun dp(v: Float) = v * d

    private val topInset = dp(58f)
    private val pad = dp(6f)

    private var rects = FloatArray(0)
    private var labels: Array<String> = emptyArray()
    private var kinds = IntArray(0)
    private var shiftState = 0
    private val pressed = HashMap<Int, Int>() // pointerId -> key index

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val mono = Typeface.create("serif-monospace", Typeface.BOLD)
    private val box = RectF()

    // --- carriage animation state ---
    private var strike = 0f   // 0..1 progress of the dip
    private var scroll = 0f   // coil scroll in px
    private val strikeAnim = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 150
        addUpdateListener {
            strike = it.animatedValue as Float
            invalidate()
        }
    }
    private var returnAnim: ValueAnimator? = null

    // --- delete auto-repeat ---
    private val handler = Handler(Looper.getMainLooper())
    private var repeatPointer = -1
    private val repeatRunnable = object : Runnable {
        override fun run() {
            if (repeatPointer < 0) return
            onAction("DEL")
            sounds.play(KeyKind.DEL)
            kick()
            handler.postDelayed(this, 55)
        }
    }

    init {
        refreshTheme()
    }

    fun refreshTheme() {
        val night = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES
        pal = if (night) darkPal else light
        invalidate()
    }

    override fun onConfigurationChanged(newConfig: Configuration?) {
        super.onConfigurationChanged(newConfig)
        refreshTheme()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, dp(292f).toInt())
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        engine.resize(w.toFloat(), h.toFloat(), topInset, pad)
        syncAll()
    }

    private fun syncAll() {
        rects = engine.rects()
        kinds = engine.kinds()
        syncLabels()
    }

    private fun syncLabels() {
        labels = engine.labels()
        shiftState = engine.shiftState()
    }

    // ---------------------------------------------------------------- drawing

    override fun onDraw(c: Canvas) {
        val p = pal
        c.drawColor(p.body)
        drawTop(c, p)

        val n = kinds.size
        if (rects.size < n * 4 || labels.size < n) return
        val g = dp(3.5f)
        val sideH = dp(3.2f)
        val pressedSet = pressed.values.toSet()

        for (i in 0 until n) {
            val kind = kinds[i] and 0xFF
            if (kind == KeyKind.GAP) continue
            val accent = kinds[i] and KeyKind.ACCENT_FLAG != 0
            val x = rects[i * 4]
            val y = rects[i * 4 + 1]
            val w = rects[i * 4 + 2]
            val h = rects[i * 4 + 3]
            val down = i in pressedSet

            val kh = min(w, h) - 2 * g
            val kw = if (w > h * 1.15f) w - 2 * g else kh
            val cx = x + w / 2f
            val cy0 = y + h / 2f - sideH / 2f
            val capDy = if (down) sideH * 0.75f else 0f
            val r = kh / 2f

            // side / base of the cap
            fill.color = if (accent) p.accentSide else p.capSide
            box.set(cx - kw / 2, cy0 - kh / 2 + sideH, cx + kw / 2, cy0 + kh / 2 + sideH)
            c.drawRoundRect(box, r, r, fill)

            // cap top
            val locked = kind == KeyKind.SHIFT && shiftState == 2
            fill.color = when {
                accent -> p.accent
                locked -> p.lock
                else -> p.cap
            }
            box.set(cx - kw / 2, cy0 - kh / 2 + capDy, cx + kw / 2, cy0 + kh / 2 + capDy)
            c.drawRoundRect(box, r, r, fill)

            // dished ring
            stroke.color = if (accent) p.accentSide else p.ring
            stroke.strokeWidth = dp(1f)
            val inset = dp(4f)
            box.inset(inset, inset)
            c.drawRoundRect(box, r - inset, r - inset, stroke)

            // label
            val textColor = when {
                accent -> p.accentText
                kind == KeyKind.SHIFT && shiftState == 1 -> p.accent
                else -> p.text
            }
            val ty = cy0 + capDy
            if (kind == KeyKind.SPACE) {
                drawLabel(c, engine.layoutName(), cx, ty, kw * 0.6f, kh * 0.28f, p.text.withAlpha(0x99))
            } else {
                drawLabel(c, labels[i], cx, ty, kw * 0.78f, kh * 0.42f, textColor)
            }
        }
    }

    private fun Int.withAlpha(a: Int) = (this and 0x00FFFFFF) or (a shl 24)

    private fun drawLabel(c: Canvas, text: String, cx: Float, cy: Float, maxW: Float, size: Float, color: Int) {
        if (text.isEmpty()) return
        textPaint.typeface = if (text[0].code < 128) mono else Typeface.DEFAULT_BOLD
        textPaint.textSize = size
        val w = textPaint.measureText(text)
        if (w > maxW) textPaint.textSize = size * maxW / w
        textPaint.color = color
        val fm = textPaint.fontMetrics
        c.drawText(text, cx, cy - (fm.ascent + fm.descent) / 2f, textPaint)
    }

    /** Raised housing + black slot + coil spring + two round knobs. */
    private fun drawTop(c: Canvas, p: Pal) {
        val left = pad
        val right = width - pad

        // static housing with a soft lower edge
        fill.color = p.housingEdge
        box.set(left, dp(5f), right, dp(54f))
        c.drawRoundRect(box, dp(16f), dp(16f), fill)
        fill.color = p.housing
        box.set(left, dp(3f), right, dp(51f))
        c.drawRoundRect(box, dp(16f), dp(16f), fill)

        // everything below dips together
        val dy = sin(strike * PI.toFloat()) * dp(5.5f)

        val slotL = left + dp(26f)
        val slotR = right - dp(26f)
        val slotT = dp(15f) + dy
        val slotB = dp(35f) + dy
        val midY = (slotT + slotB) / 2f

        // black slot
        fill.color = p.bar
        box.set(slotL, slotT, slotR, slotB)
        c.drawRoundRect(box, dp(10f), dp(10f), fill)
        stroke.color = p.barRim
        stroke.strokeWidth = dp(1f)
        c.drawLine(slotL + dp(12f), slotT + dp(2.5f), slotR - dp(12f), slotT + dp(2.5f), stroke)

        // coil spring over part of the slot (like the photo), scrolls while typing
        val slotW = slotR - slotL
        val cx0 = slotL + slotW * 0.34f
        val cx1 = slotL + slotW * 0.76f
        val step = dp(4.5f)
        c.save()
        c.clipRect(cx0, slotT - dp(1f), cx1, slotB + dp(1f))
        var x = cx0 - (scroll % step) - step
        while (x < cx1 + step) {
            stroke.color = p.coilDark
            stroke.strokeWidth = dp(2.2f)
            c.drawLine(x, slotB - dp(1f), x + dp(3f), slotT + dp(1f), stroke)
            stroke.color = p.coil
            stroke.strokeWidth = dp(1.1f)
            c.drawLine(x + dp(0.4f), slotB - dp(1f), x + dp(3.4f), slotT + dp(1f), stroke)
            x += step
        }
        c.restore()

        // black round knobs at both ends
        drawKnob(c, p, left + dp(15f), midY, dp(11f))
        drawKnob(c, p, right - dp(15f), midY, dp(8.5f))
    }

    private fun drawKnob(c: Canvas, p: Pal, cx: Float, cy: Float, r: Float) {
        fill.color = p.bar
        c.drawCircle(cx, cy, r, fill)
        stroke.color = p.barRim
        stroke.strokeWidth = dp(1f)
        c.drawCircle(cx, cy, r, stroke)
        stroke.strokeWidth = dp(1f)
        c.drawCircle(cx, cy, r * 0.58f, stroke)
        fill.color = p.barRim
        c.drawCircle(cx - r * 0.25f, cy - r * 0.25f, r * 0.16f, fill)
    }

    // -------------------------------------------------------------- animation

    private fun kick() {
        strikeAnim.cancel()
        strikeAnim.start()
    }

    private fun advanceCarriage() {
        returnAnim?.cancel()
        scroll = min(scroll + dp(1.8f), dp(80f))
    }

    private fun returnCarriage() {
        returnAnim?.cancel()
        returnAnim = ValueAnimator.ofFloat(scroll, 0f).apply {
            duration = 240
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                scroll = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    // ------------------------------------------------------------------ touch

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = e.actionIndex
                down(e.getPointerId(i), e.getX(i), e.getY(i))
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> up(e.getPointerId(e.actionIndex))
            MotionEvent.ACTION_CANCEL -> {
                pressed.clear()
                stopRepeat()
                invalidate()
            }
        }
        return true
    }

    private fun down(pointerId: Int, x: Float, y: Float) {
        val idx = engine.hitTest(x, y)
        if (idx < 0 || idx >= kinds.size) return
        val kind = kinds[idx] and 0xFF
        if (kind == KeyKind.GAP) return

        pressed[pointerId] = idx
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        sounds.play(kind) // sound first: lowest latency
        kick()

        val action = engine.press(idx, SystemClock.uptimeMillis())
        when {
            action.startsWith("T:") || action == "SPACE" -> advanceCarriage()
            action == "ENTER" -> returnCarriage()
        }
        if (action == "LAYER" || action == "LANG") syncAll() else syncLabels()
        if (action != "NONE") onAction(action)

        if (kind == KeyKind.DEL) {
            repeatPointer = pointerId
            handler.postDelayed(repeatRunnable, 380)
        }
        invalidate()
    }

    private fun up(pointerId: Int) {
        pressed.remove(pointerId)
        if (pointerId == repeatPointer) stopRepeat()
        invalidate()
    }

    private fun stopRepeat() {
        repeatPointer = -1
        handler.removeCallbacks(repeatRunnable)
    }

    override fun onDetachedFromWindow() {
        stopRepeat()
        strikeAnim.cancel()
        returnAnim?.cancel()
        super.onDetachedFromWindow()
    }
}
