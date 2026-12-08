package com.example.twkb

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Programmatic panels that replace the keys: emoji, clipboard, edit tools and quick key settings.
 * Plain Android views only (no AndroidX), coloured with [KbTheme] so they match the keyboard.
 */
object PanelViews {

    private fun dp(ctx: Context, v: Float) = (v * ctx.resources.displayMetrics.density).toInt()

    private fun roundBg(ctx: Context, color: Int, strokeColor: Int, radiusDp: Float = 10f): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(ctx, radiusDp).toFloat()
            setStroke(dp(ctx, 0.8f).coerceAtLeast(1), strokeColor)
        }

    fun button(
        ctx: Context,
        c: KbTheme.Colors,
        text: String,
        selected: Boolean = false,
        accent: Boolean = false,
        sizeSp: Float = 14f,
        onClick: () -> Unit,
    ): TextView = TextView(ctx).apply {
        this.text = text
        textSize = sizeSp
        gravity = Gravity.CENTER
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        val bg = when {
            accent -> c.accent
            selected -> c.chipOn
            else -> c.chip
        }
        setTextColor(if (accent) c.accentText else if (selected) c.accent else c.text)
        background = RippleDrawable(
            ColorStateList.valueOf(c.chipDown),
            roundBg(ctx, bg, if (selected) c.accent else c.divider),
            null,
        )
        setPadding(dp(ctx, 6f), dp(ctx, 4f), dp(ctx, 6f), dp(ctx, 4f))
        isClickable = true
        setOnClickListener { onClick() }
    }

    private fun lp(weight: Float = 1f, margin: Int = 3, ctx: Context): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, weight).apply {
            setMargins(dp(ctx, margin.toFloat()), dp(ctx, margin.toFloat()), dp(ctx, margin.toFloat()), dp(ctx, margin.toFloat()))
        }

    private fun root(ctx: Context, c: KbTheme.Colors, heightPx: Int): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(c.body)
        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, heightPx)
        setPadding(dp(ctx, 4f), dp(ctx, 2f), dp(ctx, 4f), dp(ctx, 2f))
    }

    /** Top row: "ABC" back button, title, optional right button. */
    private fun header(
        ctx: Context,
        c: KbTheme.Colors,
        title: String,
        onBack: () -> Unit,
        rightText: String? = null,
        onRight: () -> Unit = {},
    ): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 42f))
        addView(button(ctx, c, "\u2328 ABC", accent = true, sizeSp = 13f, onClick = onBack).apply {
            layoutParams = LinearLayout.LayoutParams(dp(ctx, 82f), ViewGroup.LayoutParams.MATCH_PARENT).apply {
                setMargins(dp(ctx, 3f), dp(ctx, 4f), dp(ctx, 3f), dp(ctx, 4f))
            }
        })
        addView(TextView(ctx).apply {
            text = title
            textSize = 15f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(c.text)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(ctx, 8f), 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
        })
        if (rightText != null) {
            addView(button(ctx, c, rightText, sizeSp = 13f, onClick = onRight).apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT).apply {
                    setMargins(dp(ctx, 3f), dp(ctx, 4f), dp(ctx, 3f), dp(ctx, 4f))
                }
                minWidth = dp(ctx, 70f)
            })
        }
    }

    // ------------------------------------------------------------------- emoji

    private val emojiCats: List<Pair<String, List<String>>> = listOf(
        "\uD83D\uDE00" to ("😀 😃 😄 😁 😆 😅 😂 🤣 🥲 ☺️ 😊 😇 🙂 🙃 😉 😌 😍 🥰 😘 😗 😙 😚 😋 😛 😝 😜 🤪 🤨 🧐 🤓 😎 🥸 🤩 🥳 😏 😒 😞 😔 😟 😕 🙁 ☹️ 😣 😖 😫 😩 🥺 😢 😭 😤 😠 😡 🤬 🤯 😳 🥵 🥶 😱 😨 😰 😥 😓 🤗 🤔 🫡 🤭 🤫 🤥 😶 😐 😑 😬 🙄 😯 😦 😧 😮 😲 🥱 😴 🤤 😪 😵 🤐 🥴 🤢 🤮 🤧 😷 🤒 🤕".split(" ")),
        "\uD83D\uDC4D" to ("👍 👎 👌 🤌 🤏 ✌️ 🤞 🤟 🤘 🤙 👈 👉 👆 👇 ☝️ 👋 🤚 🖐 ✋ 🖖 👏 🙌 👐 🤲 🤝 🙏 ✍️ 💪 🦾 🫶 🫰 🫵 👀 👅 👄 🧠".split(" ")),
        "\u2764" to ("❤️ 🧡 💛 💚 💙 💜 🖤 🤍 🤎 💔 ❣️ 💕 💞 💓 💗 💖 💘 💝 ✨ ⭐ 🌟 💫 🔥 💯 ✅ ❌ ❗ ❓ 💢 💥 💦 💨 🎉 🎊 🎁 🏆 🥇 ✔️ ➕ ➖ ➡️ ⬅️ ⬆️ ⬇️ 🔴 🟢 🔵 ⚠️".split(" ")),
        "\uD83D\uDC36" to ("🐶 🐱 🐭 🐹 🐰 🦊 🐻 🐼 🐨 🐯 🦁 🐮 🐷 🐸 🐵 🙈 🙉 🙊 🐔 🐧 🐦 🐤 🦆 🦅 🦉 🦇 🐺 🐗 🐴 🦄 🐝 🐛 🦋 🐌 🐞 🐜 🐢 🐍 🦎 🐙 🦑 🦐 🦀 🐠 🐟 🐬 🐳 🐋 🦈 🌸 🌹 🌺 🌻 🌼 🌷 🌱 🌲 🌳 🌴 🌵 🍀 🍁 🍂".split(" ")),
        "\uD83C\uDF54" to ("🍎 🍐 🍊 🍋 🍌 🍉 🍇 🍓 🫐 🍈 🍒 🍑 🥭 🍍 🥥 🥝 🍅 🥑 🍆 🥔 🥕 🌽 🌶️ 🥒 🥬 🥦 🧄 🧅 🍄 🥜 🍞 🥐 🥖 🥞 🧇 🧀 🍖 🍗 🥩 🍔 🍟 🍕 🌭 🥪 🌮 🌯 🍝 🍜 🍲 🍛 🍣 🍱 🥟 🍤 🍙 🍚 🍘 🍥 🍦 🍧 🍨 🍩 🍪 🎂 🍰 🧁 🍫 🍬 🍭 ☕ 🍵 🥤 🍺 🍷".split(" ")),
        "\u26BD" to ("⚽ 🏀 🏈 ⚾ 🎾 🏐 🏉 🎱 🏓 🏸 🥊 🎮 🎯 🎲 🎵 🎶 🎤 🎧 📱 💻 ⌨️ 🖥 📷 🎥 📞 📧 📚 📝 ✏️ 📌 📎 🔑 🔒 💡 🔔 ⏰ ⌛ 🚗 🚕 🚌 ✈️ 🚀 🏠 🏢 🕌 🌙 ☀️ ⛅ 🌧 ⚡ ❄️ 🌈".split(" ")),
    )

    fun emojiPanel(
        ctx: Context,
        c: KbTheme.Colors,
        prefs: Prefs,
        heightPx: Int,
        onEmoji: (String) -> Unit,
        onDelete: () -> Unit,
        onBack: () -> Unit,
    ): View {
        val root = root(ctx, c, heightPx)
        root.addView(header(ctx, c, "Emoji", onBack, "\u232B", onDelete))

        val recent = (prefs.sp.getString("recent_emoji", "") ?: "").split('\n').filter { it.isNotBlank() }
        val cats = ArrayList<Pair<String, List<String>>>()
        if (recent.isNotEmpty()) cats.add("\uD83D\uDD52" to recent)
        cats.addAll(emojiCats)

        val gridHolder = ScrollView(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            isVerticalScrollBarEnabled = false
        }
        val tabs = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 40f))
        }

        fun remember(e: String) {
            val cur = (prefs.sp.getString("recent_emoji", "") ?: "").split('\n').filter { it.isNotBlank() }.toMutableList()
            cur.remove(e)
            cur.add(0, e)
            prefs.sp.edit().putString("recent_emoji", cur.take(24).joinToString("\n")).apply()
        }

        fun showCat(list: List<String>) {
            val cols = 8
            val grid = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
            var i = 0
            while (i < list.size) {
                val row = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 44f))
                }
                for (k in 0 until cols) {
                    val e = list.getOrNull(i + k)
                    val tv = TextView(ctx).apply {
                        gravity = Gravity.CENTER
                        textSize = 24f
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
                        if (e != null) {
                            text = e
                            setOnClickListener {
                                remember(e)
                                onEmoji(e)
                            }
                        }
                    }
                    row.addView(tv)
                }
                grid.addView(row)
                i += cols
            }
            gridHolder.removeAllViews()
            gridHolder.addView(grid)
            gridHolder.scrollTo(0, 0)
        }

        for ((idx, cat) in cats.withIndex()) {
            tabs.addView(button(ctx, c, cat.first, selected = false, sizeSp = 18f) {
                showCat(cat.second)
            }.apply { layoutParams = lp(1f, 2, ctx) })
            if (idx == 0) showCat(cat.second)
        }
        root.addView(gridHolder)
        root.addView(tabs)
        return root
    }

    // --------------------------------------------------------------- clipboard

    fun clipboardPanel(
        ctx: Context,
        c: KbTheme.Colors,
        heightPx: Int,
        clips: List<String>,
        onPick: (String) -> Unit,
        onDeleteOne: (String) -> Unit,
        onClear: () -> Unit,
        onBack: () -> Unit,
    ): View {
        val root = root(ctx, c, heightPx)
        root.addView(header(ctx, c, "Clipboard", onBack, if (clips.isEmpty()) null else "Clear all", onClear))
        val scroll = ScrollView(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            isVerticalScrollBarEnabled = false
        }
        val list = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        if (clips.isEmpty()) {
            list.addView(TextView(ctx).apply {
                text = "Nothing copied yet.\nCopy some text and it will show up here."
                setTextColor(c.sub)
                textSize = 14f
                gravity = Gravity.CENTER
                setPadding(dp(ctx, 16f), dp(ctx, 40f), dp(ctx, 16f), 0)
            })
        }
        for (clip in clips) {
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = roundBg(ctx, c.chip, c.divider, 10f)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    setMargins(dp(ctx, 3f), dp(ctx, 3f), dp(ctx, 3f), dp(ctx, 3f))
                }
            }
            row.addView(TextView(ctx).apply {
                text = clip
                maxLines = 3
                ellipsize = TextUtils.TruncateAt.END
                textSize = 14f
                setTextColor(c.text)
                setPadding(dp(ctx, 12f), dp(ctx, 10f), dp(ctx, 8f), dp(ctx, 10f))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener { onPick(clip) }
            })
            row.addView(TextView(ctx).apply {
                text = "\u2715"
                textSize = 16f
                setTextColor(c.sub)
                gravity = Gravity.CENTER
                setPadding(dp(ctx, 14f), dp(ctx, 10f), dp(ctx, 14f), dp(ctx, 10f))
                setOnClickListener { onDeleteOne(clip) }
            })
            list.addView(row)
        }
        scroll.addView(list)
        root.addView(scroll)
        return root
    }

    // -------------------------------------------------------------------- edit

    private class Tool(val label: String, val action: String, val accent: Boolean = false)

    fun editPanel(
        ctx: Context,
        c: KbTheme.Colors,
        heightPx: Int,
        onAction: (String) -> Unit,
        onBack: () -> Unit,
    ): View {
        val root = root(ctx, c, heightPx)
        root.addView(header(ctx, c, "Edit text", onBack))
        val rows: List<List<Tool>> = listOf(
            listOf(Tool("\u2190", "LEFT"), Tool("\u2192", "RIGHT"), Tool("\u2191", "UP"), Tool("\u2193", "DOWN")),
            listOf(Tool("\u21E4 Start", "HOME"), Tool("End \u21E5", "END"), Tool("Select \u2190", "SEL_LEFT"), Tool("Select \u2192", "SEL_RIGHT")),
            listOf(Tool("Select all", "SELALL"), Tool("Copy", "COPY"), Tool("Cut", "CUT"), Tool("Paste", "PASTE")),
            listOf(Tool("ABC", "UPPER"), Tool("abc", "LOWER"), Tool("Abc", "TITLE"), Tool("\u2728 Fix text", "FIX", true)),
            listOf(Tool("\u2192 \u09AC\u09BE\u0982\u09B2\u09BE", "TO_BANGLA"), Tool("\u2192 Roman", "TO_ROMAN"), Tool("Del word", "DEL_WORD"), Tool("Clear all", "CLEAR_ALL")),
        )
        for (r in rows) {
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            }
            for (t in r) {
                row.addView(button(ctx, c, t.label, accent = t.accent, sizeSp = 14f) { onAction(t.action) }
                    .apply { layoutParams = lp(1f, 3, ctx) })
            }
            root.addView(row)
        }
        return root
    }

    // ------------------------------------------------------------ quick settings

    class QuickState(
        val keyHeight: Int,
        val oneHand: String,
        val carriage: Boolean,
        val numberRow: Boolean,
        val sound: Boolean,
        val haptic: Boolean,
        val preview: Boolean,
        val suggestions: Boolean,
        val autoCorrect: Boolean,
        val theme: String,
        val languageMode: String,
        val sttEngine: String,
        val hasApiKey: Boolean,
    )

    fun quickPanel(
        ctx: Context,
        c: KbTheme.Colors,
        heightPx: Int,
        s: QuickState,
        onChange: (key: String, value: String) -> Unit,
        onMore: () -> Unit,
        onBack: () -> Unit,
    ): View {
        val root = root(ctx, c, heightPx)
        root.addView(header(ctx, c, "Keyboard settings", onBack, "More\u2026", onMore))
        val scroll = ScrollView(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            isVerticalScrollBarEnabled = false
        }
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }

        fun label(text: String) = TextView(ctx).apply {
            this.text = text
            textSize = 12f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(c.sub)
            setPadding(dp(ctx, 6f), dp(ctx, 10f), 0, dp(ctx, 2f))
        }

        fun chipRow(vararg items: Triple<String, Boolean, () -> Unit>): LinearLayout = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 42f))
            for (it in items) {
                addView(button(ctx, c, it.first, selected = it.second, sizeSp = 13f, onClick = it.third)
                    .apply { layoutParams = lp(1f, 2, ctx) })
            }
        }

        // --- key size
        col.addView(label("KEY SIZE  (${s.keyHeight}%)"))
        col.addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 44f))
            addView(button(ctx, c, "\u2212  Smaller", sizeSp = 14f) { onChange("key_height", (s.keyHeight - 5).coerceAtLeast(70).toString()) }
                .apply { layoutParams = lp(1f, 2, ctx) })
            addView(button(ctx, c, "Reset", sizeSp = 13f) { onChange("key_height", "100") }
                .apply { layoutParams = lp(0.7f, 2, ctx) })
            addView(button(ctx, c, "Bigger  +", sizeSp = 14f) { onChange("key_height", (s.keyHeight + 5).coerceAtMost(140).toString()) }
                .apply { layoutParams = lp(1f, 2, ctx) })
        })
        col.addView(chipRow(
            Triple("Small", s.keyHeight in 70..89) { onChange("key_height", "80") },
            Triple("Medium", s.keyHeight in 90..109) { onChange("key_height", "100") },
            Triple("Large", s.keyHeight in 110..124) { onChange("key_height", "120") },
            Triple("X-Large", s.keyHeight >= 125) { onChange("key_height", "135") },
        ))

        // --- one handed
        col.addView(label("ONE-HANDED MODE"))
        col.addView(chipRow(
            Triple("Off", s.oneHand == "off") { onChange("one_hand", "off") },
            Triple("\u25C0 Left hand", s.oneHand == "left") { onChange("one_hand", "left") },
            Triple("Right hand \u25B6", s.oneHand == "right") { onChange("one_hand", "right") },
        ))

        // --- toggles
        col.addView(label("KEYBOARD"))
        col.addView(chipRow(
            Triple("Number row", s.numberRow) { onChange("number_row", (!s.numberRow).toString()) },
            Triple("Typewriter bar", s.carriage) { onChange("carriage", (!s.carriage).toString()) },
            Triple("Key preview", s.preview) { onChange("preview", (!s.preview).toString()) },
        ))
        col.addView(chipRow(
            Triple("Sound", s.sound) { onChange("sound", (!s.sound).toString()) },
            Triple("Vibration", s.haptic) { onChange("haptic", (!s.haptic).toString()) },
            Triple("Suggestions", s.suggestions) { onChange("suggestions", (!s.suggestions).toString()) },
        ))
        col.addView(chipRow(
            Triple("Auto-correct (all languages)", s.autoCorrect) { onChange("auto_correct", (!s.autoCorrect).toString()) },
        ))

        // --- theme
        col.addView(label("THEME"))
        col.addView(chipRow(
            Triple("System", s.theme == "system") { onChange("theme", "system") },
            Triple("Light", s.theme == "light") { onChange("theme", "light") },
            Triple("Dark", s.theme == "dark") { onChange("theme", "dark") },
        ))

        // --- voice
        col.addView(label("VOICE LANGUAGE"))
        col.addView(chipRow(
            Triple("Auto", s.languageMode == "auto") { onChange("language_mode", "auto") },
            Triple("\u09AC\u09BE\u0982\u09B2\u09BE", s.languageMode == "bangla") { onChange("language_mode", "bangla") },
            Triple("English", s.languageMode == "english") { onChange("language_mode", "english") },
            Triple("Banglish", s.languageMode == "banglish") { onChange("language_mode", "banglish") },
        ))
        col.addView(label("VOICE ENGINE" + if (!s.hasApiKey) "  (Cloud needs a Gemini key in Settings)" else ""))
        col.addView(chipRow(
            Triple("Phone (fast)", s.sttEngine == "system") { onChange("stt_engine", "system") },
            Triple("Cloud (most accurate)", s.sttEngine == "cloud") { onChange("stt_engine", "cloud") },
        ))

        scroll.addView(col)
        root.addView(scroll)
        return root
    }

    @Suppress("unused")
    private fun hScroll(ctx: Context): HorizontalScrollView = HorizontalScrollView(ctx)
}
