package com.example.twkb

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import kotlin.math.max
import kotlin.math.min

/**
 * Self-contained "About / Credits" card matching Vellum's typewriter cream + red accent theme
 * across Light, Dark, and System themes, with zero external dependencies.
 */
object AboutCreditsSection {

    private data class LinkItem(
        val iconRes: Int,
        val labelRes: Int,
        val contentDescRes: Int,
        val url: String,
    )

    private class Palette(
        val cardTop: Int,
        val cardBottom: Int,
        val keyTop: Int,
        val keyBottom: Int,
        val keySide: Int,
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

    private fun paletteFor(context: Context): Palette {
        val night = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        return if (night) {
            Palette(
                cardTop = 0xFF28282E.toInt(),
                cardBottom = 0xFF1C1C21.toInt(),
                keyTop = 0xFF3A3A40.toInt(),
                keyBottom = 0xFF2A2A2F.toInt(),
                keySide = 0xFF141416.toInt(),
                highlight = 0xFF42424A.toInt(),
                shadow = 0xFF000000.toInt(),
                border = 0xFF3A3A42.toInt(),
                insetDark = 0xFF0E0E10.toInt(),
                insetLight = 0xFF4C4C54.toInt(),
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
                cardTop = 0xFFFAF8F4.toInt(),
                cardBottom = 0xFFECE9E2.toInt(),
                keyTop = 0xFFFFFFFF.toInt(),
                keyBottom = 0xFFF0EEEA.toInt(),
                keySide = 0xFFD9D5CC.toInt(),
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

    fun create(context: Context): View {
        val d = context.resources.displayMetrics.density
        fun dp(v: Float): Int = (v * d).toInt()
        val pal = paletteFor(context)

        val outerWrapper = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(20f)
                bottomMargin = dp(12f)
            }
        }

        val card = NeumorphicCardLayout(context, pal).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            clipChildren = false
            clipToPadding = false
            val hPad = dp(22f)
            val vPad = dp(24f)
            setPadding(hPad, vPad, hPad, vPad)
        }

        // Small typewriter-key detail flanking the header
        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(8f))
        }

        headerRow.addView(MiniTypewriterKeyBadge(context, pal, "V").apply {
            val badgeSize = dp(24f)
            layoutParams = LinearLayout.LayoutParams(badgeSize, badgeSize).apply {
                rightMargin = dp(8f)
            }
        })

        headerRow.addView(TextView(context).apply {
            text = context.getString(R.string.about_header)
            textSize = 12f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            letterSpacing = 0.08f
            setTextColor(pal.accent)
            gravity = Gravity.CENTER_VERTICAL
        })
        card.addView(headerRow)

        // Name (large, bold): "Sakibur Rahman"
        card.addView(TextView(context).apply {
            text = context.getString(R.string.about_name)
            textSize = 21f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(pal.primaryText)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(4f))
        })

        // Subtitle: "Vellum · Made with ⌨️, Kotlin and Rust"
        card.addView(TextView(context).apply {
            text = context.getString(R.string.about_subtitle)
            textSize = 13.5f
            setTextColor(pal.secondaryText)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(4f))
        })

        // Version line read dynamically from PackageManager / BuildConfig
        val versionName = resolveVersionName(context)
        card.addView(TextView(context).apply {
            text = context.getString(R.string.about_version_format, versionName)
            textSize = 12f
            setTextColor(pal.mutedText)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(10f))
        })

        // Subtle crimson divider accent
        card.addView(View(context).apply {
            setBackgroundColor((pal.accent and 0x00FFFFFF) or (0x44 shl 24))
            layoutParams = LinearLayout.LayoutParams(dp(44f), dp(2f)).apply {
                bottomMargin = dp(14f)
            }
        })

        // Centered wrapping FlowRow of 52dp round neumorphic keycap social buttons
        val flowRow = CenteredFlowLayout(
            context = context,
            horizontalGapPx = dp(12f),
            verticalGapPx = dp(12f)
        ).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            clipChildren = false
            clipToPadding = false
        }

        val items = listOf(
            LinkItem(R.drawable.ic_portfolio, R.string.label_portfolio, R.string.cd_portfolio, AppLinks.PORTFOLIO_URL),
            LinkItem(R.drawable.ic_github, R.string.label_github, R.string.cd_github, AppLinks.GITHUB_URL),
            LinkItem(R.drawable.ic_linkedin, R.string.label_linkedin, R.string.cd_linkedin, AppLinks.LINKEDIN_URL),
            LinkItem(R.drawable.ic_instagram, R.string.label_instagram, R.string.cd_instagram, AppLinks.INSTAGRAM_URL),
            LinkItem(R.drawable.ic_facebook, R.string.label_facebook, R.string.cd_facebook, AppLinks.FACEBOOK_URL),
        ).filter { it.url.isNotBlank() }

        for (item in items) {
            flowRow.addView(buildSocialTile(context, pal, item, d))
        }

        card.addView(flowRow)
        outerWrapper.addView(card)
        return outerWrapper
    }

    private fun buildSocialTile(
        context: Context,
        pal: Palette,
        item: LinkItem,
        density: Float,
    ): View {
        fun dp(v: Float): Int = (v * density).toInt()
        val labelStr = context.getString(item.labelRes)
        val descStr = context.getString(item.contentDescRes)

        val tile = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            isClickable = true
            isFocusable = true
            contentDescription = descStr
            clipChildren = false
            clipToPadding = false
            setPadding(dp(4f), dp(4f), dp(4f), dp(2f))
        }

        val circleBtn = NeumorphicCircleContainer(context, pal).apply {
            val size = dp(52f)
            layoutParams = LinearLayout.LayoutParams(size, size)
            isDuplicateParentStateEnabled = true
        }

        val iconView = ImageView(context).apply {
            val iconSize = dp(24f)
            layoutParams = FrameLayout.LayoutParams(iconSize, iconSize, Gravity.CENTER)
            setImageResource(item.iconRes)
            setColorFilter(pal.accent, PorterDuff.Mode.SRC_IN)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        circleBtn.addView(iconView)

        val labelView = TextView(context).apply {
            text = labelStr
            textSize = 11f
            setTextColor(pal.secondaryText)
            gravity = Gravity.CENTER
            maxLines = 1
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            setPadding(0, dp(6f), 0, 0)
        }

        tile.addView(circleBtn)
        tile.addView(labelView)

        tile.setOnClickListener { view ->
            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            openUrlSafely(context, item.url)
        }

        return tile
    }

    private fun openUrlSafely(context: Context, url: String) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Throwable) {
            Toast.makeText(context, context.getString(R.string.about_link_error), Toast.LENGTH_SHORT).show()
        }
    }

    private fun resolveVersionName(context: Context): String {
        val pmVersion = try {
            val pm = context.packageManager
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(context.packageName, 0)
            }
            info.versionName
        } catch (_: Throwable) {
            null
        }
        return if (!pmVersion.isNullOrBlank()) pmVersion else BuildConfig.VERSION_NAME
    }

    /**
     * Miniature raised red typewriter keycap emblem echoing KeyboardView's accent key.
     */
    private class MiniTypewriterKeyBadge(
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

            // Key side wall
            paint.shader = null
            paint.color = pal.accentSide
            canvas.drawCircle(cx, cy + 2f * d, r, paint)

            // Red keycap top gradient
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

    /**
     * Raised typewriter-cream / dark-charcoal neumorphic card with internal shadow inset.
     */
    private class NeumorphicCardLayout(
        context: Context,
        private val pal: Palette,
    ) : LinearLayout(context) {
        private val d = context.resources.displayMetrics.density
        private val cardInset = 8f * d
        private val radius = 22f * d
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

            val off = 4f * d
            // Top-left soft highlight
            paint.shader = null
            paint.color = (pal.highlight and 0x00FFFFFF) or (0x88 shl 24)
            rect.set(l - off, t - off, r - off * 0.5f, b - off * 0.5f)
            canvas.drawRoundRect(rect, radius, radius, paint)

            // Bottom-right soft warm shadow
            paint.color = (pal.shadow and 0x00FFFFFF) or (0x44 shl 24)
            rect.set(l + off * 0.5f, t + off * 0.5f, r + off, b + off)
            canvas.drawRoundRect(rect, radius, radius, paint)

            // Card surface gradient
            rect.set(l, t, r, b)
            paint.shader = LinearGradient(
                l, t, l, b,
                pal.cardTop, pal.cardBottom,
                Shader.TileMode.CLAMP
            )
            canvas.drawRoundRect(rect, radius, radius, paint)
            paint.shader = null

            // Subtle cream/charcoal rim
            strokePaint.color = pal.border
            canvas.drawRoundRect(rect, radius, radius, strokePaint)

            super.onDraw(canvas)
        }
    }

    /**
     * ~52dp circular neumorphic typewriter keycap button:
     * - Default: raised soft shadow + subtle dished cap ring
     * - Pressed: concave inset shadow + slight downward strike
     */
    private class NeumorphicCircleContainer(
        context: Context,
        private val pal: Palette,
    ) : FrameLayout(context) {
        private val d = context.resources.displayMetrics.density
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
        }
        private val rect = RectF()

        init {
            setWillNotDraw(false)
            clipChildren = false
            clipToPadding = false
        }

        override fun drawableStateChanged() {
            super.drawableStateChanged()
            val child = if (childCount > 0) getChildAt(0) else null
            if (child != null) {
                child.translationY = if (isPressed) 1.4f * d else 0f
                child.scaleX = if (isPressed) 0.93f else 1f
                child.scaleY = if (isPressed) 0.93f else 1f
            }
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            val cx = w / 2f
            val cy = h / 2f
            val r = min(w, h) / 2f
            if (r <= 0f) return

            if (!isPressed) {
                val off = 2.8f * d
                // Outer raised top-left highlight
                paint.shader = null
                paint.color = (pal.highlight and 0x00FFFFFF) or (0x99 shl 24)
                canvas.drawCircle(cx - off, cy - off, r, paint)

                // Outer raised bottom-right shadow + subtle keycap wall
                paint.color = (pal.shadow and 0x00FFFFFF) or (0x4D shl 24)
                canvas.drawCircle(cx + off, cy + off, r, paint)

                paint.color = pal.keySide
                canvas.drawCircle(cx, cy + 1.8f * d, r - 0.5f * d, paint)

                // Convex keycap top face
                paint.shader = LinearGradient(
                    0f, 0f, 0f, h,
                    pal.keyTop, pal.keyBottom,
                    Shader.TileMode.CLAMP
                )
                canvas.drawCircle(cx, cy, r - 0.5f * d, paint)
                paint.shader = null

                // Subtle dished center ring echoing KeyboardView keycaps
                val dishR = r - 4f * d
                if (dishR > 0f) {
                    paint.shader = LinearGradient(
                        0f, cy - dishR, 0f, cy + dishR,
                        pal.keyBottom, pal.keyTop,
                        Shader.TileMode.CLAMP
                    )
                    canvas.drawCircle(cx, cy, dishR, paint)
                    paint.shader = null
                }

                strokePaint.strokeWidth = 0.9f * d
                strokePaint.color = pal.border
                canvas.drawCircle(cx, cy, r - 0.5f * d, strokePaint)
            } else {
                // Concave inset pressed state
                paint.shader = LinearGradient(
                    0f, 0f, w, h,
                    pal.keyBottom, pal.keyTop,
                    Shader.TileMode.CLAMP
                )
                canvas.drawCircle(cx, cy, r, paint)
                paint.shader = null

                val insetStroke = 2.4f * d
                strokePaint.strokeWidth = insetStroke
                rect.set(insetStroke / 2f, insetStroke / 2f, w - insetStroke / 2f, h - insetStroke / 2f)

                strokePaint.color = (pal.insetDark and 0x00FFFFFF) or (0xB0 shl 24)
                canvas.drawArc(rect, 135f, 180f, false, strokePaint)

                strokePaint.color = (pal.insetLight and 0x00FFFFFF) or (0x99 shl 24)
                canvas.drawArc(rect, 315f, 180f, false, strokePaint)

                strokePaint.strokeWidth = 1f * d
                strokePaint.color = (pal.accent and 0x00FFFFFF) or (0x66 shl 24)
                canvas.drawCircle(cx, cy, r - 0.5f * d, strokePaint)
            }

            super.onDraw(canvas)
        }
    }

    /**
     * Centered wrapping FlowRow container using only standard Android ViewGroup.
     */
    private class CenteredFlowLayout(
        context: Context,
        private val horizontalGapPx: Int,
        private val verticalGapPx: Int,
    ) : ViewGroup(context) {

        private data class Row(
            val views: MutableList<View> = mutableListOf(),
            var width: Int = 0,
            var height: Int = 0,
        )

        private val rows = mutableListOf<Row>()

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val availWidth = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
            val maxW = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) {
                Int.MAX_VALUE
            } else {
                max(0, availWidth)
            }

            rows.clear()
            var currentRow = Row()

            val childWSpec = if (maxW == Int.MAX_VALUE) {
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
            } else {
                MeasureSpec.makeMeasureSpec(maxW, MeasureSpec.AT_MOST)
            }
            val childHSpec = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)

            for (i in 0 until childCount) {
                val child = getChildAt(i)
                if (child.visibility == View.GONE) continue

                child.measure(childWSpec, childHSpec)
                val cw = child.measuredWidth
                val ch = child.measuredHeight
                val nextW = if (currentRow.views.isEmpty()) cw else currentRow.width + horizontalGapPx + cw

                if (currentRow.views.isNotEmpty() && nextW > maxW) {
                    rows.add(currentRow)
                    currentRow = Row()
                    currentRow.views.add(child)
                    currentRow.width = cw
                    currentRow.height = ch
                } else {
                    currentRow.views.add(child)
                    currentRow.width = nextW
                    currentRow.height = max(currentRow.height, ch)
                }
            }
            if (currentRow.views.isNotEmpty()) {
                rows.add(currentRow)
            }

            var totalH = paddingTop + paddingBottom
            var maxRowW = 0
            for (idx in rows.indices) {
                val r = rows[idx]
                totalH += r.height
                if (idx > 0) totalH += verticalGapPx
                maxRowW = max(maxRowW, r.width)
            }

            val finalW = resolveSize(maxRowW + paddingLeft + paddingRight, widthMeasureSpec)
            val finalH = resolveSize(totalH, heightMeasureSpec)
            setMeasuredDimension(finalW, finalH)
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            val contentW = (r - l) - paddingLeft - paddingRight
            var y = paddingTop

            for (row in rows) {
                var x = paddingLeft + max(0, (contentW - row.width) / 2)
                for (child in row.views) {
                    val cw = child.measuredWidth
                    val ch = child.measuredHeight
                    child.layout(x, y, x + cw, y + ch)
                    x += cw + horizontalGapPx
                }
                y += row.height + verticalGapPx
            }
        }
    }
}
