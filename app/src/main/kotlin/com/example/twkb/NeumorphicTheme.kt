package com.example.twkb

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.WindowInsetsController
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import kotlin.math.min

/**
 * Shared Typewriter Cream + Red Accent Neumorphism UI primitives.
 * Adapts automatically to Light, Dark, and System themes with zero external dependencies.
 */
object NeumorphicTheme {

    class Palette(
        val isDark: Boolean,
        val screenBg: Int,
        val cardTop: Int,
        val cardBottom: Int,
        val keyTop: Int,
        val keyBottom: Int,
        val keySide: Int,
        val wellTop: Int,
        val wellBottom: Int,
        val highlight: Int,
        val shadow: Int,
        val border: Int,
        val insetDark: Int,
        val insetLight: Int,
        val accent: Int,
        val accentTop: Int,
        val accentBottom: Int,
        val accentSide: Int,
        val accentText: Int,
        val primaryText: Int,
        val secondaryText: Int,
        val mutedText: Int,
    )

    fun paletteFor(context: Context): Palette {
        val night = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        return if (night) {
            Palette(
                isDark = true,
                screenBg = 0xFF141418.toInt(),
                cardTop = 0xFF28282E.toInt(),
                cardBottom = 0xFF1C1C21.toInt(),
                keyTop = 0xFF3A3A40.toInt(),
                keyBottom = 0xFF2A2A2F.toInt(),
                keySide = 0xFF101014.toInt(),
                wellTop = 0xFF121216.toInt(),
                wellBottom = 0xFF1F1F26.toInt(),
                highlight = 0xFF42424A.toInt(),
                shadow = 0xFF000000.toInt(),
                border = 0xFF3A3A42.toInt(),
                insetDark = 0xFF0A0A0D.toInt(),
                insetLight = 0xFF45454E.toInt(),
                accent = 0xFFFF6B63.toInt(),
                accentTop = 0xFFE24A42.toInt(),
                accentBottom = 0xFFCB2F28.toInt(),
                accentSide = 0xFF7E1713.toInt(),
                accentText = 0xFFFFFFFF.toInt(),
                primaryText = 0xFFF2EFE9.toInt(),
                secondaryText = 0xFFC9C4B8.toInt(),
                mutedText = 0xFF948F84.toInt(),
            )
        } else {
            Palette(
                isDark = false,
                screenBg = 0xFFF1EFEB.toInt(),
                cardTop = 0xFFFAF8F4.toInt(),
                cardBottom = 0xFFECE9E2.toInt(),
                keyTop = 0xFFFFFFFF.toInt(),
                keyBottom = 0xFFF0EEEA.toInt(),
                keySide = 0xFFD9D5CC.toInt(),
                wellTop = 0xFFE5E1D8.toInt(),
                wellBottom = 0xFFF5F3EE.toInt(),
                highlight = 0xFFFFFFFF.toInt(),
                shadow = 0xFF7A6E5A.toInt(),
                border = 0xFFD8D3C9.toInt(),
                insetDark = 0xFFC8C2B6.toInt(),
                insetLight = 0xFFFFFFFF.toInt(),
                accent = 0xFFCB2F28.toInt(),
                accentTop = 0xFFE24A42.toInt(),
                accentBottom = 0xFFCB2F28.toInt(),
                accentSide = 0xFF9E1F1A.toInt(),
                accentText = 0xFFFFFFFF.toInt(),
                primaryText = 0xFF272522.toInt(),
                secondaryText = 0xFF6B6760.toInt(),
                mutedText = 0xFF8C8A85.toInt(),
            )
        }
    }

    fun applySystemBars(activity: Activity, pal: Palette) {
        try {
            val window = activity.window ?: return
            window.statusBarColor = pal.screenBg
            window.navigationBarColor = pal.screenBg
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val controller = window.insetsController
                val lightMask = if (pal.isDark) {
                    0
                } else {
                    WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                        WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                }
                controller?.setSystemBarsAppearance(
                    lightMask,
                    WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                        WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                )
            } else {
                @Suppress("DEPRECATION")
                val flags = window.decorView.systemUiVisibility
                @Suppress("DEPRECATION")
                window.decorView.systemUiVisibility = if (pal.isDark) {
                    flags and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv()
                } else {
                    flags or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                }
            }
        } catch (_: Throwable) {
        }
    }

    fun sectionHeader(context: Context, pal: Palette, text: String): TextView {
        val d = context.resources.displayMetrics.density
        return TextView(context).apply {
            this.text = text.uppercase()
            textSize = 11.5f
            letterSpacing = 0.09f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(pal.accent)
            setPadding((6 * d).toInt(), (4 * d).toInt(), 0, (8 * d).toInt())
        }
    }

    fun fieldLabel(context: Context, pal: Palette, text: String): TextView {
        val d = context.resources.displayMetrics.density
        return TextView(context).apply {
            this.text = text
            textSize = 12.5f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(pal.secondaryText)
            setPadding((2 * d).toInt(), (10 * d).toInt(), 0, (4 * d).toInt())
        }
    }

    fun raisedCard(context: Context, pal: Palette): LinearLayout {
        val d = context.resources.displayMetrics.density
        return RaisedCardLayout(context, pal).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            val hPad = (20 * d).toInt()
            val vPad = (20 * d).toInt()
            setPadding(hPad, vPad, hPad, vPad)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = (14 * d).toInt()
            }
        }
    }

    fun neuButton(
        context: Context,
        pal: Palette,
        label: String,
        primaryAccent: Boolean = false,
        onClick: () -> Unit,
    ): View {
        val d = context.resources.displayMetrics.density
        return NeuButtonView(context, pal, label, primaryAccent).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = (6 * d).toInt()
                bottomMargin = (6 * d).toInt()
            }
            setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                onClick()
            }
        }
    }

    fun neuInsetField(
        context: Context,
        pal: Palette,
        editText: EditText,
    ): View {
        val d = context.resources.displayMetrics.density
        editText.apply {
            background = null
            setTextColor(pal.primaryText)
            setHintTextColor(pal.mutedText)
            textSize = 14f
            setPadding((14 * d).toInt(), (12 * d).toInt(), (14 * d).toInt(), (12 * d).toInt())
        }
        return InsetWellLayout(context, pal, radiusDp = 14f).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = (2 * d).toInt()
                bottomMargin = (8 * d).toInt()
            }
            addView(editText)
        }
    }

    fun neuSpinner(
        context: Context,
        pal: Palette,
        options: List<String>,
        selected: String,
        onSelected: (String) -> Unit,
    ): View {
        val d = context.resources.displayMetrics.density
        val spinner = Spinner(context).apply {
            val adapter = object : ArrayAdapter<String>(
                context,
                android.R.layout.simple_spinner_item,
                options
            ) {
                override fun getView(position: Int, convertView: View?, parent: android.view.ViewGroup): View {
                    val v = super.getView(position, convertView, parent)
                    (v as? TextView)?.apply {
                        setTextColor(pal.primaryText)
                        textSize = 14f
                        setPadding((12 * d).toInt(), (10 * d).toInt(), (12 * d).toInt(), (10 * d).toInt())
                    }
                    return v
                }

                override fun getDropDownView(position: Int, convertView: View?, parent: android.view.ViewGroup): View {
                    val v = super.getDropDownView(position, convertView, parent)
                    (v as? TextView)?.apply {
                        setBackgroundColor(pal.cardTop)
                        setTextColor(pal.primaryText)
                        setPadding((14 * d).toInt(), (12 * d).toInt(), (14 * d).toInt(), (12 * d).toInt())
                    }
                    return v
                }
            }
            adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
            this.adapter = adapter
            val idx = options.indexOf(selected).coerceAtLeast(0)
            setSelection(idx)
            var initialDispatch = true
            onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onItemSelected(
                    p0: android.widget.AdapterView<*>?,
                    p1: View?,
                    pos: Int,
                    p3: Long
                ) {
                    if (initialDispatch) {
                        initialDispatch = false
                        return
                    }
                    onSelected(options[pos])
                }

                override fun onNothingSelected(p0: android.widget.AdapterView<*>?) {}
            }
        }
        return InsetWellLayout(context, pal, radiusDp = 14f).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = (8 * d).toInt()
            }
            addView(spinner)
        }
    }

    fun neuSwitchRow(
        context: Context,
        pal: Palette,
        title: String,
        subtitle: String,
        initialChecked: Boolean,
        onToggle: (Boolean) -> Unit,
    ): View {
        val d = context.resources.displayMetrics.density
        var checked = initialChecked
        val toggle = NeuSwitchKnob(context, pal, checked)

        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            setPadding((2 * d).toInt(), (8 * d).toInt(), (2 * d).toInt(), (8 * d).toInt())
        }

        val textCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                rightMargin = (12 * d).toInt()
            }
        }
        textCol.addView(TextView(context).apply {
            text = title
            textSize = 14.5f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(pal.primaryText)
        })
        textCol.addView(TextView(context).apply {
            text = subtitle
            textSize = 12f
            setTextColor(pal.secondaryText)
            setPadding(0, (2 * d).toInt(), 0, 0)
        })

        row.addView(textCol)
        row.addView(toggle.apply {
            layoutParams = LinearLayout.LayoutParams((50 * d).toInt(), (28 * d).toInt())
        })

        row.setOnClickListener {
            checked = !checked
            toggle.setChecked(checked)
            it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            onToggle(checked)
        }

        return row
    }

    fun neuSeekBar(
        context: Context,
        pal: Palette,
        initialProgress: Int,
        onChanged: (Int) -> Unit,
    ): View {
        val d = context.resources.displayMetrics.density
        val sb = SeekBar(context).apply {
            max = 100
            progress = initialProgress
            progressTintList = ColorStateList.valueOf(pal.accentBottom)
            thumbTintList = ColorStateList.valueOf(pal.accentTop)
            progressBackgroundTintList = ColorStateList.valueOf(pal.insetDark)
            setPadding((14 * d).toInt(), (10 * d).toInt(), (14 * d).toInt(), (10 * d).toInt())
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, p: Int, fromUser: Boolean) {
                    if (fromUser) onChanged(p)
                }

                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        return InsetWellLayout(context, pal, radiusDp = 14f).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = (4 * d).toInt()
                bottomMargin = (6 * d).toInt()
            }
            addView(sb)
        }
    }

    fun miniKeyBadge(context: Context, pal: Palette, legend: String, sizeDp: Float = 26f): View {
        val d = context.resources.displayMetrics.density
        return MiniKeycapView(context, pal, legend).apply {
            val px = (sizeDp * d).toInt()
            layoutParams = LinearLayout.LayoutParams(px, px)
        }
    }

    private class MiniKeycapView(
        context: Context,
        private val pal: Palette,
        private val legend: String,
    ) : View(context) {
        private val d = context.resources.displayMetrics.density
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            color = pal.accentText
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            val cx = w / 2f
            val cy = h / 2f - 1.2f * d
            val r = min(w, h) / 2f - 1.5f * d
            if (r <= 0f) return

            paint.shader = null
            paint.color = pal.accentSide
            canvas.drawCircle(cx, cy + 2f * d, r, paint)

            paint.shader = LinearGradient(
                0f, cy - r, 0f, cy + r,
                pal.accentTop, pal.accentBottom,
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, r, paint)
            paint.shader = null

            textPaint.textSize = r * 1.05f
            val fm = textPaint.fontMetrics
            canvas.drawText(legend, cx, cy - (fm.ascent + fm.descent) / 2f, textPaint)
        }
    }

    private class RaisedCardLayout(
        context: Context,
        private val pal: Palette,
    ) : LinearLayout(context) {
        private val d = context.resources.displayMetrics.density
        private val cardInset = 6f * d
        private val radius = 20f * d
        private val rect = RectF()
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1f * d
        }

        init {
            setWillNotDraw(false)
        }

        override fun onDraw(canvas: Canvas) {
            val l = cardInset
            val t = cardInset
            val r = width - cardInset
            val b = height - cardInset
            if (r <= l || b <= t) {
                super.onDraw(canvas)
                return
            }

            val off = 3.6f * d
            paint.shader = null
            paint.color = (pal.highlight and 0x00FFFFFF) or (0x80 shl 24)
            rect.set(l - off, t - off, r - off * 0.4f, b - off * 0.4f)
            canvas.drawRoundRect(rect, radius, radius, paint)

            paint.color = (pal.shadow and 0x00FFFFFF) or (0x3D shl 24)
            rect.set(l + off * 0.4f, t + off * 0.4f, r + off, b + off)
            canvas.drawRoundRect(rect, radius, radius, paint)

            rect.set(l, t, r, b)
            paint.shader = LinearGradient(
                l, t, l, b,
                pal.cardTop, pal.cardBottom,
                Shader.TileMode.CLAMP
            )
            canvas.drawRoundRect(rect, radius, radius, paint)
            paint.shader = null

            strokePaint.color = pal.border
            canvas.drawRoundRect(rect, radius, radius, strokePaint)

            super.onDraw(canvas)
        }
    }

    private class InsetWellLayout(
        context: Context,
        private val pal: Palette,
        radiusDp: Float = 14f,
    ) : FrameLayout(context) {
        private val d = context.resources.displayMetrics.density
        private val radius = radiusDp * d
        private val rect = RectF()
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
        }

        init {
            setWillNotDraw(false)
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return

            rect.set(1f * d, 1f * d, w - 1f * d, h - 1f * d)
            paint.shader = LinearGradient(
                0f, 0f, 0f, h,
                pal.wellTop, pal.wellBottom,
                Shader.TileMode.CLAMP
            )
            canvas.drawRoundRect(rect, radius, radius, paint)
            paint.shader = null

            strokePaint.strokeWidth = 1.4f * d
            strokePaint.color = (pal.insetDark and 0x00FFFFFF) or (0xB0 shl 24)
            canvas.drawRoundRect(rect, radius, radius, strokePaint)

            rect.inset(1f * d, 1f * d)
            strokePaint.strokeWidth = 0.8f * d
            strokePaint.color = (pal.insetLight and 0x00FFFFFF) or (0x66 shl 24)
            canvas.drawRoundRect(rect, radius - 1f * d, radius - 1f * d, strokePaint)

            super.onDraw(canvas)
        }
    }

    private class NeuButtonView(
        context: Context,
        private val pal: Palette,
        label: String,
        private val primaryAccent: Boolean,
    ) : FrameLayout(context) {
        private val d = context.resources.displayMetrics.density
        private val pad = 4f * d
        private val radius = 15f * d
        private val rect = RectF()
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1f * d
        }
        private val textView: TextView

        init {
            setWillNotDraw(false)
            isClickable = true
            isFocusable = true
            clipChildren = false
            clipToPadding = false
            setPadding((16 * d).toInt(), (13 * d).toInt(), (16 * d).toInt(), (14 * d).toInt())

            textView = TextView(context).apply {
                text = label
                textSize = 14f
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                gravity = Gravity.CENTER
                setTextColor(if (primaryAccent) pal.accentText else pal.primaryText)
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER)
            }
            addView(textView)
        }

        override fun drawableStateChanged() {
            super.drawableStateChanged()
            textView.translationY = if (isPressed) 1.4f * d else 0f
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            val l = pad
            val t = pad
            val r = width - pad
            val b = height - pad - 2f * d
            if (r <= l || b <= t) {
                super.onDraw(canvas)
                return
            }

            if (!isPressed) {
                val off = 2.6f * d
                paint.shader = null
                paint.color = (pal.highlight and 0x00FFFFFF) or (0x88 shl 24)
                rect.set(l - off, t - off, r - off * 0.3f, b - off * 0.3f)
                canvas.drawRoundRect(rect, radius, radius, paint)

                paint.color = (pal.shadow and 0x00FFFFFF) or (0x3D shl 24)
                rect.set(l + off * 0.3f, t + off * 0.3f, r + off, b + off + 1.5f * d)
                canvas.drawRoundRect(rect, radius, radius, paint)

                // Keycap side lip
                paint.color = if (primaryAccent) pal.accentSide else pal.keySide
                rect.set(l, t + 2f * d, r, b + 2f * d)
                canvas.drawRoundRect(rect, radius, radius, paint)

                // Raised top face
                rect.set(l, t, r, b)
                paint.shader = LinearGradient(
                    0f, t, 0f, b,
                    if (primaryAccent) pal.accentTop else pal.keyTop,
                    if (primaryAccent) pal.accentBottom else pal.keyBottom,
                    Shader.TileMode.CLAMP
                )
                canvas.drawRoundRect(rect, radius, radius, paint)
                paint.shader = null

                strokePaint.color = if (primaryAccent) pal.accentSide else pal.border
                canvas.drawRoundRect(rect, radius, radius, strokePaint)
            } else {
                // Pressed inset face
                rect.set(l, t + 1.5f * d, r, b + 1.5f * d)
                paint.shader = LinearGradient(
                    0f, rect.top, 0f, rect.bottom,
                    if (primaryAccent) pal.accentBottom else pal.wellTop,
                    if (primaryAccent) pal.accentTop else pal.wellBottom,
                    Shader.TileMode.CLAMP
                )
                canvas.drawRoundRect(rect, radius, radius, paint)
                paint.shader = null

                strokePaint.color = if (primaryAccent) pal.accentSide else pal.insetDark
                canvas.drawRoundRect(rect, radius, radius, strokePaint)
            }

            super.onDraw(canvas)
        }
    }

    private class NeuSwitchKnob(
        context: Context,
        private val pal: Palette,
        private var checked: Boolean,
    ) : View(context) {
        private val d = context.resources.displayMetrics.density
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1f * d
        }
        private val rect = RectF()

        fun setChecked(value: Boolean) {
            checked = value
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            val rad = h / 2f

            // Track
            rect.set(1f * d, 1f * d, w - 1f * d, h - 1f * d)
            if (checked) {
                paint.shader = LinearGradient(
                    0f, 0f, w, h,
                    pal.accentBottom, pal.accentTop,
                    Shader.TileMode.CLAMP
                )
                canvas.drawRoundRect(rect, rad, rad, paint)
                paint.shader = null
                strokePaint.color = pal.accentSide
            } else {
                paint.shader = LinearGradient(
                    0f, 0f, 0f, h,
                    pal.wellTop, pal.wellBottom,
                    Shader.TileMode.CLAMP
                )
                canvas.drawRoundRect(rect, rad, rad, paint)
                paint.shader = null
                strokePaint.color = pal.insetDark
            }
            canvas.drawRoundRect(rect, rad, rad, strokePaint)

            // Raised circular thumb
            val knobR = h / 2f - 4f * d
            val cx = if (checked) w - h / 2f else h / 2f
            val cy = h / 2f

            paint.color = (pal.shadow and 0x00FFFFFF) or (0x44 shl 24)
            canvas.drawCircle(cx, cy + 1.2f * d, knobR, paint)

            paint.shader = LinearGradient(
                0f, cy - knobR, 0f, cy + knobR,
                pal.keyTop, pal.keyBottom,
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, knobR, paint)
            paint.shader = null
        }
    }
}
