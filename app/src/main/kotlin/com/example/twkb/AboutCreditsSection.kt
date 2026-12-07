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
 * Self-contained "About / Credits" neumorphic + water theme card for SettingsActivity.
 * Supports Light, Dark, and System themes with zero external dependencies.
 */
object AboutCreditsSection {

    private data class LinkItem(
        val iconRes: Int,
        val labelRes: Int,
        val contentDescRes: Int,
        val url: String,
    )

    private class Palette(
        val surfaceTop: Int,
        val surfaceBottom: Int,
        val highlight: Int,
        val shadow: Int,
        val border: Int,
        val insetDark: Int,
        val insetLight: Int,
        val accent: Int,
        val primaryText: Int,
        val secondaryText: Int,
        val mutedText: Int,
    )

    private fun paletteFor(context: Context): Palette {
        val night = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        return if (night) {
            Palette(
                surfaceTop = 0xFF1A2533.toInt(),
                surfaceBottom = 0xFF121A24.toInt(),
                highlight = 0xFF263547.toInt(),
                shadow = 0xFF080C11.toInt(),
                border = 0xFF28384B.toInt(),
                insetDark = 0xFF0A0F15.toInt(),
                insetLight = 0xFF293A4E.toInt(),
                accent = 0xFF38BDF8.toInt(),
                primaryText = 0xFFF1F5F9.toInt(),
                secondaryText = 0xFFCBD5E1.toInt(),
                mutedText = 0xFF94A3B8.toInt(),
            )
        } else {
            Palette(
                surfaceTop = 0xFFF1F7FC.toInt(),
                surfaceBottom = 0xFFE3EEF7.toInt(),
                highlight = 0xFFFFFFFF.toInt(),
                shadow = 0xFFB8CCE0.toInt(),
                border = 0xFFD2E4F3.toInt(),
                insetDark = 0xFFB4C8DD.toInt(),
                insetLight = 0xFFFFFFFF.toInt(),
                accent = 0xFF0284C7.toInt(),
                primaryText = 0xFF0F172A.toInt(),
                secondaryText = 0xFF475569.toInt(),
                mutedText = 0xFF64748B.toInt(),
            )
        }
    }

    fun create(context: Context): View {
        val d = context.resources.displayMetrics.density
        fun dp(v: Float): Int = (v * d).toInt()
        val pal = paletteFor(context)

        val outerWrapper = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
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
            val hPad = dp(22f)
            val vPad = dp(24f)
            setPadding(hPad, vPad, hPad, vPad)
        }

        // Header: "About the developer"
        card.addView(TextView(context).apply {
            text = context.getString(R.string.about_header)
            textSize = 12f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            letterSpacing = 0.08f
            setTextColor(pal.accent)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(6f))
        })

        // Name: "Sakibur Rahman"
        card.addView(TextView(context).apply {
            text = context.getString(R.string.about_name)
            textSize = 20f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(pal.primaryText)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(4f))
        })

        // Subtitle: "Teledruvw · Made with 💧 and Kotlin"
        card.addView(TextView(context).apply {
            text = context.getString(R.string.about_subtitle)
            textSize = 13.5f
            setTextColor(pal.secondaryText)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(4f))
        })

        // Version line from PackageManager / BuildConfig
        val versionName = resolveVersionName(context)
        card.addView(TextView(context).apply {
            text = context.getString(R.string.about_version_format, versionName)
            textSize = 12f
            setTextColor(pal.mutedText)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(16f))
        })

        // Wrapping centered row of round neumorphic social icon buttons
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
     * Raised neumorphic card drawing outer highlight & shadow inside an internal inset
     * so surrounding ScrollView / LinearLayout containers never clip the soft glow.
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

            // Bottom-right soft shadow
            paint.color = (pal.shadow and 0x00FFFFFF) or (0x66 shl 24)
            rect.set(l + off * 0.5f, t + off * 0.5f, r + off, b + off)
            canvas.drawRoundRect(rect, radius, radius, paint)

            // Main surface gradient
            rect.set(l, t, r, b)
            paint.shader = LinearGradient(
                l, t, l, b,
                pal.surfaceTop, pal.surfaceBottom,
                Shader.TileMode.CLAMP
            )
            canvas.drawRoundRect(rect, radius, radius, paint)
            paint.shader = null

            // Subtle water-glass rim
            strokePaint.color = pal.border
            canvas.drawRoundRect(rect, radius, radius, strokePaint)

            super.onDraw(canvas)
        }
    }

    /**
     * ~52dp circular neumorphic button:
     * - Default: raised soft dual-shadow disc
     * - Pressed: inset concave shadow + slight downward content nudge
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
                child.translationY = if (isPressed) 1.2f * d else 0f
                child.scaleX = if (isPressed) 0.94f else 1f
                child.scaleY = if (isPressed) 0.94f else 1f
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
                val off = 3.2f * d
                // Outer raised top-left light glow
                paint.shader = null
                paint.color = (pal.highlight and 0x00FFFFFF) or (0x99 shl 24)
                canvas.drawCircle(cx - off, cy - off, r, paint)

                // Outer raised bottom-right shadow
                paint.color = (pal.shadow and 0x00FFFFFF) or (0x7A shl 24)
                canvas.drawCircle(cx + off, cy + off, r, paint)

                // Convex face gradient
                paint.shader = LinearGradient(
                    0f, 0f, w, h,
                    pal.surfaceTop, pal.surfaceBottom,
                    Shader.TileMode.CLAMP
                )
                canvas.drawCircle(cx, cy, r, paint)
                paint.shader = null

                strokePaint.strokeWidth = 1f * d
                strokePaint.color = pal.border
                canvas.drawCircle(cx, cy, r - 0.5f * d, strokePaint)
            } else {
                // Inset concave face gradient (inverted top-to-bottom)
                paint.shader = LinearGradient(
                    0f, 0f, w, h,
                    pal.surfaceBottom, pal.surfaceTop,
                    Shader.TileMode.CLAMP
                )
                canvas.drawCircle(cx, cy, r, paint)
                paint.shader = null

                // Inner top-left dark bevel arc & bottom-right highlight arc
                val insetStroke = 2.4f * d
                strokePaint.strokeWidth = insetStroke
                rect.set(insetStroke / 2f, insetStroke / 2f, w - insetStroke / 2f, h - insetStroke / 2f)

                strokePaint.color = (pal.insetDark and 0x00FFFFFF) or (0xAA shl 24)
                canvas.drawArc(rect, 135f, 180f, false, strokePaint)

                strokePaint.color = (pal.insetLight and 0x00FFFFFF) or (0x99 shl 24)
                canvas.drawArc(rect, 315f, 180f, false, strokePaint)

                strokePaint.strokeWidth = 1f * d
                strokePaint.color = (pal.accent and 0x00FFFFFF) or (0x55 shl 24)
                canvas.drawCircle(cx, cy, r - 0.5f * d, strokePaint)
            }

            super.onDraw(canvas)
        }
    }

    /**
     * Centered wrapping FlowRow container using only standard Android ViewGroup.
     * Ensures items stay centered on a single line or wrap symmetrically across narrow screens.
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

            val childWSpec = MeasureSpec.makeMeasureSpec(maxW, MeasureSpec.AT_MOST)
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
