package com.example.twkb

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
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
 * Retro typewriter keyboard look: raised white disc keys (side wall, soft shadow,
 * dished top, light grey capital legends with a tiny shifted symbol), a red key at
 * the start of the top row, a black ribbed coil in a slot on top that dips
 * with every key press, plus integrated Voice Mic & Auto-Correct Mode buttons
 * on the left and right flanks of the carriage housing.
 */
class KeyboardView(
    context: Context,
    private val engine: KbEngine,
    private val sounds: SoundEngine,
    private val onAction: (String) -> Unit,
    private val onVoiceMicClick: () -> Unit = {},
    private val onVoiceModeClick: () -> Unit = {},
    private val onVoiceModeLongClick: () -> Unit = {},
) : View(context) {

    private class Pal(
        val body: Int, val housingTop: Int, val housingBottom: Int, val housingEdge: Int,
        val shadow: Int,
        val capTop: Int, val capBottom: Int, val capSide: Int, val capEdge: Int, val capHi: Int,
        val dishTop: Int, val dishBottom: Int,
        val text: Int, val subText: Int,
        val accentTop: Int, val accentBottom: Int, val accentSide: Int, val accentText: Int,
        val lock: Int,
        val slot: Int, val slotRim: Int, val coilBase: Int, val coilRib: Int, val coilShine: Int,
    )

    private val light = Pal(
        body = 0xFFF1EFEB.toInt(),
        housingTop = 0xFFFFFFFF.toInt(), housingBottom = 0xFFEDEBE6.toInt(), housingEdge = 0xFFD2CEC5.toInt(),
        shadow = 0xFF7A6E5A.toInt(),
        capTop = 0xFFFFFFFF.toInt(), capBottom = 0xFFF0EEEA.toInt(), capSide = 0xFFD9D5CC.toInt(),
        capEdge = 0xFFE1DDD4.toInt(), capHi = 0xFFFFFFFF.toInt(),
        dishTop = 0xFFEFEDE8.toInt(), dishBottom = 0xFFFFFFFF.toInt(),
        text = 0xFF8C8A85.toInt(), subText = 0xFFABA8A1.toInt(),
        accentTop = 0xFFE24A42.toInt(), accentBottom = 0xFFCB2F28.toInt(),
        accentSide = 0xFF9E1F1A.toInt(), accentText = 0xFFFFFFFF.toInt(),
        lock = 0xFFFFE3E0.toInt(),
        slot = 0xFF0E0E10.toInt(), slotRim = 0xFF3A3A40.toInt(),
        coilBase = 0xFF121214.toInt(), coilRib = 0xFF74747C.toInt(), coilShine = 0xFFB9B9C0.toInt(),
    )
    private val darkPal = Pal(
        body = 0xFF0A0A0C.toInt(),
        housingTop = 0xFF26262B.toInt(), housingBottom = 0xFF1A1A1E.toInt(), housingEdge = 0xFF050506.toInt(),
        shadow = 0xFF000000.toInt(),
        capTop = 0xFF3A3A40.toInt(), capBottom = 0xFF2A2A2F.toInt(), capSide = 0xFF141416.toInt(),
        capEdge = 0xFF1C1C20.toInt(), capHi = 0xFF55555C.toInt(),
        dishTop = 0xFF27272B.toInt(), dishBottom = 0xFF383840.toInt(),
        text = 0xFFD9D4C6.toInt(), subText = 0xFF8E8A80.toInt(),
        accentTop = 0xFFE24A42.toInt(), accentBottom = 0xFFC02A23.toInt(),
        accentSide = 0xFF7E1713.toInt(), accentText = 0xFFFFFFFF.toInt(),
        lock = 0xFF4A2A28.toInt(),
        slot = 0xFF000000.toInt(), slotRim = 0xFF45454C.toInt(),
        coilBase = 0xFF0A0A0B.toInt(), coilRib = 0xFF8A8A92.toInt(), coilShine = 0xFFC8C8CF.toInt(),
    )
    private var pal = light

    private val d = resources.displayMetrics.density
    private fun dp(v: Float) = v * d

    private val topInset = dp(60f)
    private val pad = dp(3f)

    private var rects = FloatArray(0)
    private var labels: Array<String> = emptyArray()
    private var subs: Array<String> = emptyArray()
    private var kinds = IntArray(0)
    private var shiftState = 0
    private val pressed = HashMap<Int, Int>() // pointerId -> key index

    // --- Voice & Auto-Correct Carriage Controls ---
    private val micRect = RectF()
    private val modeRect = RectF()
    private var micDown = false
    private var modeDown = false
    private var voiceRecording = false
    private var voiceLevel = 0f
    private var voiceStatusText = ""
    private var voiceModeText = "AUTO"
    private var modePointer = -1
    private val modeLongPressRunnable = Runnable {
        if (modeDown) {
            modeDown = false
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            onVoiceModeLongClick()
            syncVoiceMeta()
            invalidate()
        }
    }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val mono = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private val box = RectF()
    private val clip = Path()

    // gradients are built once per key size, relative to the key centre
    private class Shaders(val cap: LinearGradient, val dish: LinearGradient, val red: LinearGradient)
    private val shaderCache = HashMap<Long, Shaders>()

    // --- carriage animation state ---
    private var strike = 0f
    private var scroll = 0f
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
        syncVoiceMeta()
    }

    fun setVoiceRecording(active: Boolean) {
        voiceRecording = active
        if (!active) voiceLevel = 0f
        invalidate()
    }

    fun setVoiceLevel(level: Float) {
        voiceLevel = level.coerceIn(0f, 1f)
        invalidate()
    }

    fun setVoiceStatus(status: String) {
        voiceStatusText = status
        invalidate()
    }

    fun syncVoiceMeta() {
        voiceModeText = engine.voiceModeLabel()
        invalidate()
    }

    fun refreshTheme() {
        val night = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES
        pal = if (night) darkPal else light
        shaderCache.clear()
        syncVoiceMeta()
        invalidate()
    }

    override fun onConfigurationChanged(newConfig: Configuration?) {
        super.onConfigurationChanged(newConfig)
        refreshTheme()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, dp(296f).toInt())
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        engine.resize(w.toFloat(), h.toFloat(), topInset, pad)
        syncAll()
    }

    fun reloadKeys() {
        syncAll()
        invalidate()
    }

    private fun syncAll() {
        rects = engine.rects()
        kinds = engine.kinds()
        syncLabels()
    }

    private fun syncLabels() {
        labels = engine.labels()
        subs = engine.subLabels()
        shiftState = engine.shiftState()
    }

    private fun shadersFor(kw: Float, kh: Float): Shaders {
        val key = (kw.toInt().toLong() shl 20) or kh.toInt().toLong()
        return shaderCache.getOrPut(key) {
            val p = pal
            val dish = dp(3.5f)
            Shaders(
                cap = LinearGradient(0f, -kh / 2, 0f, kh / 2, p.capTop, p.capBottom, Shader.TileMode.CLAMP),
                dish = LinearGradient(0f, -kh / 2 + dish, 0f, kh / 2 - dish, p.dishTop, p.dishBottom, Shader.TileMode.CLAMP),
                red = LinearGradient(0f, -kh / 2, 0f, kh / 2, p.accentTop, p.accentBottom, Shader.TileMode.CLAMP),
            )
        }
    }

    // ---------------------------------------------------------------- drawing

    override fun onDraw(c: Canvas) {
        val p = pal
        c.drawColor(p.body)
        drawTop(c, p)

        val n = kinds.size
        if (rects.size < n * 4 || labels.size < n) return
        val pressedSet = pressed.values.toSet()
        for (i in 0 until n) {
            val kind = kinds[i] and 0xFF
            if (kind == KeyKind.GAP) continue
            drawKey(c, p, i, kind, i in pressedSet)
        }
    }

    private fun drawKey(c: Canvas, p: Pal, i: Int, kind: Int, down: Boolean) {
        val accent = kinds[i] and KeyKind.ACCENT_FLAG != 0
        val x = rects[i * 4]
        val y = rects[i * 4 + 1]
        val w = rects[i * 4 + 2]
        val h = rects[i * 4 + 3]

        val g = dp(0.6f)
        val sideH = dp(4.2f)
        val kh = min(w, h) - 2 * g - sideH * 0.15f
        val kw = if (w > h * 1.15f) w - 2 * g else kh
        val cx = x + w / 2f
        val cy = y + h / 2f - sideH / 2f
        val capDy = if (down) sideH * 0.8f else 0f
        val r = kh / 2f
        val sh = shadersFor(kw, kh)

        c.save()
        c.translate(cx, cy)

        // soft drop shadow: a few translucent layers growing outward
        val sAlpha = if (down) 0x0C else 0x14
        for (k in 3 downTo 1) {
            fill.shader = null
            fill.color = (p.shadow and 0x00FFFFFF) or (sAlpha shl 24)
            val e = dp(1.3f) * k
            box.set(-kw / 2 - e, -kh / 2 + sideH - e * 0.2f, kw / 2 + e, kh / 2 + sideH + e * 1.4f)
            c.drawRoundRect(box, r + e, r + e, fill)
        }

        // side wall
        fill.shader = null
        fill.color = if (accent) p.accentSide else p.capSide
        box.set(-kw / 2, -kh / 2 + sideH, kw / 2, kh / 2 + sideH)
        c.drawRoundRect(box, r, r, fill)

        // top face
        val locked = kind == KeyKind.SHIFT && shiftState == 2
        c.save()
        c.translate(0f, capDy)
        box.set(-kw / 2, -kh / 2, kw / 2, kh / 2)
        if (locked) {
            fill.shader = null
            fill.color = p.lock
        } else {
            fill.shader = if (accent) sh.red else sh.cap
        }
        c.drawRoundRect(box, r, r, fill)
        fill.shader = null

        // outer edge + inner highlight
        stroke.strokeWidth = dp(0.8f)
        stroke.color = if (accent) p.accentSide else p.capEdge
        c.drawRoundRect(box, r, r, stroke)
        if (!accent) {
            stroke.color = p.capHi
            stroke.strokeWidth = dp(1f)
            box.inset(dp(1f), dp(1f))
            c.drawRoundRect(box, r - dp(1f), r - dp(1f), stroke)
        }

        // dished centre
        val dish = dp(3.5f)
        box.set(-kw / 2 + dish, -kh / 2 + dish, kw / 2 - dish, kh / 2 - dish)
        if (!accent && !locked) {
            fill.shader = sh.dish
            c.drawRoundRect(box, r - dish, r - dish, fill)
            fill.shader = null
        }

        // legends
        val textColor = when {
            accent -> p.accentText
            kind == KeyKind.SHIFT && shiftState == 1 -> p.accentBottom
            else -> p.text
        }
        when (kind) {
            KeyKind.SPACE -> {}
            else -> {
                var t = labels[i]
                if (kind == KeyKind.CHAR && t.length == 1 && t[0] in 'a'..'z') t = t.uppercase()
                val big = if (kind == KeyKind.CHAR) kh * 0.40f else kh * 0.36f
                drawLabel(c, t, 0f, 0f, kw * 0.7f, big, textColor)
                val sub = subs.getOrElse(i) { "" }
                if (sub.isNotEmpty()) {
                    drawLabel(c, sub, kw * 0.24f, -kh * 0.26f, kw * 0.3f, kh * 0.2f, p.subText)
                }
            }
        }
        c.restore()
        c.restore()
    }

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

    /** White housing on top with a black slot, ribbed coil, left Voice Mic key, and right Mode key. */
    private fun drawTop(c: Canvas, p: Pal) {
        val left = pad
        val right = width - pad

        // housing shadow + body
        for (k in 3 downTo 1) {
            fill.color = (p.shadow and 0x00FFFFFF) or (0x12 shl 24)
            box.set(left - dp(1f) * k, dp(4f), right + dp(1f) * k, dp(54f) + dp(1.6f) * k)
            c.drawRoundRect(box, dp(18f), dp(18f), fill)
        }
        fill.color = p.housingEdge
        box.set(left, dp(4f), right, dp(54f))
        c.drawRoundRect(box, dp(18f), dp(18f), fill)
        fill.shader = LinearGradient(0f, dp(2f), 0f, dp(52f), p.housingTop, p.housingBottom, Shader.TileMode.CLAMP)
        box.set(left, dp(2f), right, dp(52f))
        c.drawRoundRect(box, dp(18f), dp(18f), fill)
        fill.shader = null

        // slot + coil dip together
        val dy = sin(strike * PI.toFloat()) * dp(5.5f)
        val slotW = (right - left) * 0.56f
        val slotL = (width - slotW) / 2f
        val slotR = slotL + slotW
        val slotT = dp(14f) + dy
        val slotB = dp(38f) + dy

        fill.color = p.slot
        box.set(slotL, slotT, slotR, slotB)
        c.drawRoundRect(box, dp(12f), dp(12f), fill)
        stroke.color = p.slotRim
        stroke.strokeWidth = dp(1f)
        c.drawRoundRect(box, dp(12f), dp(12f), stroke)

        if (voiceRecording || voiceStatusText.isNotEmpty()) {
            // Show live level bar or auto-correction status cleanly inside the dark carriage slot
            if (voiceRecording && voiceLevel > 0.02f) {
                val barW = (slotW - dp(16f)) * voiceLevel
                fill.color = (p.accentTop and 0x00FFFFFF) or (0x55 shl 24)
                box.set(slotL + dp(8f), slotT + dp(3f), slotL + dp(8f) + barW, slotB - dp(3f))
                c.drawRoundRect(box, dp(8f), dp(8f), fill)
            }
            val label = if (voiceStatusText.isNotEmpty()) voiceStatusText else "Listening..."
            drawLabel(c, label, width / 2f, (slotT + slotB) / 2f, slotW - dp(16f), dp(11f), 0xFFF8FAFC.toInt())
        } else {
            // ribbed coil in the middle ~70% of the slot
            val cl = slotL + slotW * 0.15f
            val cr = slotR - slotW * 0.15f
            clip.reset()
            clip.addRoundRect(cl, slotT + dp(2f), cr, slotB - dp(2f), dp(6f), dp(6f), Path.Direction.CW)
            c.save()
            c.clipPath(clip)
            fill.color = p.coilBase
            c.drawRect(cl, slotT, cr, slotB, fill)
            val step = dp(4.2f)
            var x = cl - (scroll % step) - step
            while (x < cr + step) {
                fill.shader = LinearGradient(x, 0f, x + dp(2.6f), 0f, p.coilBase, p.coilRib, Shader.TileMode.CLAMP)
                box.set(x, slotT, x + dp(2.6f), slotB)
                c.drawRect(box, fill)
                fill.shader = null
                x += step
            }
            // glossy band along the top of the coil
            fill.color = (p.coilShine and 0x00FFFFFF) or (0x40 shl 24)
            box.set(cl, slotT + dp(2f), cr, slotT + dp(8f))
            c.drawRect(box, fill)
            c.restore()
        }

        // Left flank: Voice Mic button
        val btnTop = dp(10f)
        val btnBot = dp(44f)
        val leftGap = slotL - left - dp(10f)
        val micW = leftGap.coerceIn(dp(36f), dp(54f))
        val micX = left + dp(8f)
        micRect.set(micX, btnTop, micX + micW, btnBot)
        drawCarriageButton(c, p, micRect, voiceRecording, micDown)
        drawMicGlyph(
            c,
            micRect.centerX(),
            micRect.centerY() + (if (micDown) dp(1.5f) else 0f),
            if (voiceRecording) p.accentText else p.text
        )

        // Right flank: Mode / Auto-Correct button
        val rightGap = right - slotR - dp(10f)
        val modeW = rightGap.coerceIn(dp(44f), dp(64f))
        val modeX = right - dp(8f) - modeW
        modeRect.set(modeX, btnTop, modeX + modeW, btnBot)
        drawCarriageButton(c, p, modeRect, false, modeDown)
        drawLabel(
            c,
            voiceModeText,
            modeRect.centerX(),
            modeRect.centerY() + (if (modeDown) dp(1.5f) else 0f),
            modeW - dp(8f),
            dp(10f),
            p.text
        )
    }

    private fun drawCarriageButton(c: Canvas, p: Pal, r: RectF, accent: Boolean, down: Boolean) {
        val rad = r.height() / 2f
        val dy = if (down) dp(1.5f) else 0f

        fill.shader = null
        fill.color = if (accent) p.accentSide else p.capSide
        box.set(r.left, r.top + dp(2.2f), r.right, r.bottom + dp(2.2f))
        c.drawRoundRect(box, rad, rad, fill)

        box.set(r.left, r.top + dy, r.right, r.bottom + dy)
        fill.shader = LinearGradient(
            0f,
            box.top,
            0f,
            box.bottom,
            if (accent) p.accentTop else p.capTop,
            if (accent) p.accentBottom else p.capBottom,
            Shader.TileMode.CLAMP
        )
        c.drawRoundRect(box, rad, rad, fill)
        fill.shader = null

        stroke.strokeWidth = dp(0.8f)
        stroke.color = if (accent) p.accentSide else p.capEdge
        c.drawRoundRect(box, rad, rad, stroke)
    }

    private fun drawMicGlyph(c: Canvas, cx: Float, cy: Float, color: Int) {
        // Capsule
        fill.shader = null
        fill.color = color
        val cw = dp(5.5f)
        val ch = dp(9.5f)
        box.set(cx - cw / 2f, cy - ch / 2f - dp(1.5f), cx + cw / 2f, cy + ch / 2f - dp(1.5f))
        c.drawRoundRect(box, cw / 2f, cw / 2f, fill)

        // Cradle arc + stem
        stroke.color = color
        stroke.strokeWidth = dp(1.4f)
        val aw = dp(9.5f)
        box.set(cx - aw / 2f, cy - dp(4f), cx + aw / 2f, cy + dp(4.5f))
        c.drawArc(box, 0f, 180f, false, stroke)
        c.drawLine(cx, cy + dp(4.5f), cx, cy + dp(7.5f), stroke)
        c.drawLine(cx - dp(3f), cy + dp(7.5f), cx + dp(3f), cy + dp(7.5f), stroke)
    }

    // -------------------------------------------------------------- animation

    private fun kick() {
        strikeAnim.cancel()
        strikeAnim.start()
    }

    private fun advanceCarriage() {
        returnAnim?.cancel()
        scroll += dp(1.4f)
    }

    private fun returnCarriage() {
        returnAnim?.cancel()
        val from = scroll % dp(4.2f)
        returnAnim = ValueAnimator.ofFloat(from, 0f).apply {
            duration = 200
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
                micDown = false
                modeDown = false
                handler.removeCallbacks(modeLongPressRunnable)
                stopRepeat()
                invalidate()
            }
        }
        return true
    }

    private fun down(pointerId: Int, x: Float, y: Float) {
        if (micRect.contains(x, y)) {
            micDown = true
            performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            sounds.play(KeyKind.LANG)
            kick()
            onVoiceMicClick()
            invalidate()
            return
        }
        if (modeRect.contains(x, y)) {
            modeDown = true
            modePointer = pointerId
            performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            sounds.play(KeyKind.LAYER)
            kick()
            handler.postDelayed(modeLongPressRunnable, 450)
            invalidate()
            return
        }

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
        if (micDown) {
            micDown = false
            invalidate()
        }
        if (pointerId == modePointer) {
            handler.removeCallbacks(modeLongPressRunnable)
            if (modeDown) {
                modeDown = false
                onVoiceModeClick()
                syncVoiceMeta()
            }
            modePointer = -1
            invalidate()
        }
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
        handler.removeCallbacks(modeLongPressRunnable)
        strikeAnim.cancel()
        returnAnim?.cancel()
        super.onDetachedFromWindow()
    }
}
