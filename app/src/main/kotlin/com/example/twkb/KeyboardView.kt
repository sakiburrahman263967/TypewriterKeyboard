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
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Retro typewriter keyboard look: raised white disc keys (side wall, soft shadow,
 * dished top, light grey capital legends with a tiny shifted symbol), a red key at
 * the start of the top row and (optionally) a black ribbed coil in a slot on top that
 * dips with every key press.
 *
 * The voice / tools buttons now live in [ToolbarView]; this view is only the keys plus:
 *  - adjustable key height, optional carriage, optional number row
 *  - key preview bubble, long-press alternates, space-bar swipe to move the cursor
 */
class KeyboardView(
    context: Context,
    private val engine: KbEngine,
    private val sounds: SoundEngine,
    private val prefs: Prefs,
    private val onAction: (String) -> Unit,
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

    private var topInset = dp(40f)
    private val pad = dp(3f)

    private var rects = FloatArray(0)
    private var labels: Array<String> = emptyArray()
    private var subs: Array<String> = emptyArray()
    private var kinds = IntArray(0)
    private var shiftState = 0

    private class Touch(val idx: Int, val kind: Int, val downX: Float) {
        var deferred = false
        var swiping = false
        var lastStepX = downX
        var alts: List<String> = emptyList()
        var popupShown = false
        var altSel = -1
        var longPress: Runnable? = null
    }
    private val touches = HashMap<Int, Touch>()

    // --- voice status shown inside the carriage slot ---
    private var voiceRecording = false
    private var voiceLevel = 0f
    private var voiceStatusText = ""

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
    private var repeatCount = 0
    private val repeatRunnable = object : Runnable {
        override fun run() {
            if (repeatPointer < 0) return
            onAction("DEL")
            sounds.play(KeyKind.DEL)
            kick()
            repeatCount++
            handler.postDelayed(this, if (repeatCount > 8) 28L else 55L)
        }
    }

    init {
        applyPrefs()
    }

    /** Re-reads size / carriage / theme preferences. Call after the user changed a setting. */
    fun applyPrefs() {
        topInset = if (prefs.showCarriage) dp(40f) else dp(4f)
        val night = KbTheme.isNight(context, prefs)
        pal = if (night) darkPal else light
        shaderCache.clear()
        requestLayout()
        invalidate()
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

    /** Kept for callers that only want a theme refresh. */
    fun refreshTheme() = applyPrefs()

    override fun onConfigurationChanged(newConfig: Configuration?) {
        super.onConfigurationChanged(newConfig)
        applyPrefs()
    }

    private fun tick() {
        if (prefs.haptic) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val rows = engine.baseRowCount().coerceIn(3, 7)
        val rowsH = rows * dp(47.2f) * prefs.keyHeightPct / 100f
        setMeasuredDimension(w, (topInset + rowsH + pad).toInt())
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        engine.resize(w.toFloat(), h.toFloat(), topInset, pad)
        syncAll()
    }

    /** Called after the engine geometry changed (layout switch, number row toggled, size...). */
    fun reloadKeys() {
        if (width > 0 && height > 0) engine.resize(width.toFloat(), height.toFloat(), topInset, pad)
        syncAll()
        invalidate()
    }

    /** Light-weight refresh of key legends (shift state, auto-capitalisation). */
    fun refreshLabels() {
        syncLabels()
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
        if (prefs.showCarriage) drawTop(c, p)

        val n = kinds.size
        if (rects.size < n * 4 || labels.size < n) return
        val pressedSet = touches.values.filter { !it.swiping }.map { it.idx }.toSet()
        for (i in 0 until n) {
            val kind = kinds[i] and 0xFF
            if (kind == KeyKind.GAP) continue
            drawKey(c, p, i, kind, i in pressedSet)
        }
        drawOverlays(c, p)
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
            KeyKind.SPACE -> {
                val name = labels.getOrElse(i) { "" }
                if (name.isNotEmpty()) drawLabel(c, name, 0f, 0f, kw * 0.5f, kh * 0.26f, p.subText)
            }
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

    private fun keyCenterX(i: Int) = rects[i * 4] + rects[i * 4 + 2] / 2f

    private fun drawBubble(c: Canvas, p: Pal, r: RectF, text: String, selected: Boolean, size: Float) {
        fill.shader = null
        fill.color = (p.shadow and 0x00FFFFFF) or (0x30 shl 24)
        box.set(r.left, r.top + dp(2f), r.right, r.bottom + dp(3f))
        c.drawRoundRect(box, dp(10f), dp(10f), fill)
        fill.color = if (selected) p.accentBottom else p.housingTop
        c.drawRoundRect(r, dp(10f), dp(10f), fill)
        stroke.strokeWidth = dp(0.8f)
        stroke.color = if (selected) p.accentSide else p.housingEdge
        c.drawRoundRect(r, dp(10f), dp(10f), stroke)
        drawLabel(c, text, r.centerX(), r.centerY(), r.width() - dp(6f), size, if (selected) p.accentText else p.text)
    }

    private fun drawOverlays(c: Canvas, p: Pal) {
        val popupTouch = touches.values.firstOrNull { it.popupShown }
        if (popupTouch != null) {
            val i = popupTouch.idx
            val alts = popupTouch.alts
            val cell = max(dp(40f), rects[i * 4 + 2])
            val total = cell * alts.size
            val left = (keyCenterX(i) - total / 2f).coerceIn(pad, max(pad, width - pad - total))
            val top = max(dp(2f), rects[i * 4 + 1] - dp(54f))
            for ((k, a) in alts.withIndex()) {
                box.set(left + cell * k + dp(1f), top, left + cell * (k + 1) - dp(1f), top + dp(46f))
                drawBubble(c, p, box, a, k == popupTouch.altSel, dp(22f))
            }
            return
        }
        if (!prefs.keyPreview) return
        for (t in touches.values) {
            if (t.kind != KeyKind.CHAR || t.swiping) continue
            val i = t.idx
            if (i >= labels.size) continue
            val txt = labels[i]
            if (txt.isEmpty()) continue
            val bw = max(dp(46f), rects[i * 4 + 2] * 1.25f)
            val left = (keyCenterX(i) - bw / 2f).coerceIn(dp(1f), max(dp(1f), width - dp(1f) - bw))
            val top = max(dp(1f), rects[i * 4 + 1] - dp(54f))
            box.set(left, top, left + bw, top + dp(50f))
            drawBubble(c, p, box, txt, false, dp(28f))
        }
    }

    /** White housing on top with a black slot and the ribbed coil; shows voice status text. */
    private fun drawTop(c: Canvas, p: Pal) {
        val left = pad
        val right = width - pad
        val hTop = dp(3f)
        val hBot = topInset - dp(4f)
        val rad = (hBot - hTop) / 2f

        for (k in 3 downTo 1) {
            fill.color = (p.shadow and 0x00FFFFFF) or (0x12 shl 24)
            box.set(left - dp(1f) * k, hTop + dp(2f), right + dp(1f) * k, hBot + dp(2f) + dp(1.6f) * k)
            c.drawRoundRect(box, rad + dp(2f), rad + dp(2f), fill)
        }
        fill.color = p.housingEdge
        box.set(left, hTop + dp(2f), right, hBot + dp(2f))
        c.drawRoundRect(box, rad, rad, fill)
        fill.shader = LinearGradient(0f, hTop, 0f, hBot, p.housingTop, p.housingBottom, Shader.TileMode.CLAMP)
        box.set(left, hTop, right, hBot)
        c.drawRoundRect(box, rad, rad, fill)
        fill.shader = null

        // slot + coil dip together
        val dy = sin(strike * PI.toFloat()) * dp(3.5f)
        val slotW = (right - left) * 0.78f
        val slotL = (width - slotW) / 2f
        val slotR = slotL + slotW
        val slotT = hTop + dp(6f) + dy
        val slotB = hBot - dp(6f) + dy
        val slotR2 = (slotB - slotT) / 2f

        fill.color = p.slot
        box.set(slotL, slotT, slotR, slotB)
        c.drawRoundRect(box, slotR2, slotR2, fill)
        stroke.color = p.slotRim
        stroke.strokeWidth = dp(1f)
        c.drawRoundRect(box, slotR2, slotR2, stroke)

        if (voiceRecording || voiceStatusText.isNotEmpty()) {
            if (voiceRecording && voiceLevel > 0.02f) {
                val barW = (slotW - dp(16f)) * voiceLevel
                fill.color = (p.accentTop and 0x00FFFFFF) or (0x55 shl 24)
                box.set(slotL + dp(8f), slotT + dp(2f), slotL + dp(8f) + barW, slotB - dp(2f))
                c.drawRoundRect(box, dp(6f), dp(6f), fill)
            }
            val label = if (voiceStatusText.isNotEmpty()) voiceStatusText else "Listening..."
            drawLabel(c, label, width / 2f, (slotT + slotB) / 2f, slotW - dp(16f), dp(11f), 0xFFF8FAFC.toInt())
        } else {
            val cl = slotL + slotW * 0.12f
            val cr = slotR - slotW * 0.12f
            clip.reset()
            clip.addRoundRect(cl, slotT + dp(2f), cr, slotB - dp(2f), dp(5f), dp(5f), Path.Direction.CW)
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
            fill.color = (p.coilShine and 0x00FFFFFF) or (0x40 shl 24)
            box.set(cl, slotT + dp(2f), cr, slotT + dp(6f))
            c.drawRect(box, fill)
            c.restore()
        }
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
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until e.pointerCount) move(e.getPointerId(i), e.getX(i), e.getY(i))
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> up(e.getPointerId(e.actionIndex))
            MotionEvent.ACTION_CANCEL -> {
                for (t in touches.values) t.longPress?.let { handler.removeCallbacks(it) }
                touches.clear()
                stopRepeat()
                invalidate()
            }
        }
        return true
    }

    private fun numberRowHidden(): Boolean = !prefs.showNumberRow

    private fun down(pointerId: Int, x: Float, y: Float) {
        val idx = engine.hitTest(x, y)
        if (idx < 0 || idx >= kinds.size || idx >= labels.size) return
        val kind = kinds[idx] and 0xFF
        if (kind == KeyKind.GAP) return

        val t = Touch(idx, kind, x)
        touches[pointerId] = t
        tick()
        sounds.play(kind) // sound first: lowest latency
        kick()

        var defer = false
        if (kind == KeyKind.CHAR && prefs.longPressAlts) {
            val alts = Alts.forKey(labels[idx], engine.layoutId(), numberRowHidden())
            if (alts.isNotEmpty()) {
                t.alts = alts
                defer = true
                val r = Runnable {
                    if (touches[pointerId] === t && !t.swiping) {
                        t.popupShown = true
                        t.altSel = -1
                        if (prefs.haptic) performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        invalidate()
                    }
                }
                t.longPress = r
                handler.postDelayed(r, 360)
            }
        } else if (kind == KeyKind.SPACE && prefs.spaceSwipeCursor) {
            defer = true
        }
        t.deferred = defer
        if (!defer) execPress(pointerId, idx, kind)
        invalidate()
    }

    private fun execPress(pointerId: Int, idx: Int, kind: Int) {
        val action = engine.press(idx, SystemClock.uptimeMillis())
        when {
            action.startsWith("T:") || action == "SPACE" -> advanceCarriage()
            action == "ENTER" -> returnCarriage()
        }
        if (action == "LAYER" || action == "LANG") syncAll() else syncLabels()
        if (action != "NONE") onAction(action)

        if (kind == KeyKind.DEL) {
            repeatPointer = pointerId
            repeatCount = 0
            handler.postDelayed(repeatRunnable, 380)
        }
    }

    private fun move(pointerId: Int, x: Float, y: Float) {
        val t = touches[pointerId] ?: return
        if (t.popupShown) {
            val i = t.idx
            val cell = max(dp(40f), rects[i * 4 + 2])
            val total = cell * t.alts.size
            val left = (keyCenterX(i) - total / 2f).coerceIn(pad, max(pad, width - pad - total))
            val sel = ((x - left) / cell).toInt()
            val newSel = if (sel in t.alts.indices) sel else -1
            if (newSel != t.altSel) {
                t.altSel = newSel
                invalidate()
            }
            return
        }
        if (t.kind == KeyKind.SPACE && t.deferred) {
            val step = dp(13f)
            var dx = x - t.lastStepX
            while (abs(dx) >= step) {
                val dir = if (dx > 0) 1 else -1
                t.swiping = true
                t.lastStepX += dir * step
                dx = x - t.lastStepX
                onAction(if (dir > 0) "CURSOR:1" else "CURSOR:-1")
                if (prefs.haptic) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            }
            if (t.swiping) invalidate()
            return
        }
        if (t.kind == KeyKind.CHAR && !t.popupShown && abs(x - t.downX) > dp(22f)) {
            t.longPress?.let { handler.removeCallbacks(it) }
        }
    }

    private fun up(pointerId: Int) {
        val t = touches.remove(pointerId)
        if (t != null) {
            t.longPress?.let { handler.removeCallbacks(it) }
            if (t.popupShown) {
                if (t.altSel in t.alts.indices) {
                    onAction("T:" + t.alts[t.altSel])
                    // a one-shot shift was not consumed by engine.press: release it
                    if (shiftState == 1) {
                        engine.autoShift(false)
                        syncLabels()
                    }
                }
            } else if (t.deferred && !t.swiping) {
                execPress(pointerId, t.idx, t.kind)
            }
        }
        if (pointerId == repeatPointer) stopRepeat()
        invalidate()
    }

    private fun stopRepeat() {
        repeatPointer = -1
        handler.removeCallbacks(repeatRunnable)
    }

    override fun onDetachedFromWindow() {
        stopRepeat()
        for (t in touches.values) t.longPress?.let { handler.removeCallbacks(it) }
        touches.clear()
        strikeAnim.cancel()
        returnAnim?.cancel()
        super.onDetachedFromWindow()
    }
}
