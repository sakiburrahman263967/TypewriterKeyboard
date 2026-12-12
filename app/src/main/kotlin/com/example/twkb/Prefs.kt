package com.example.twkb

import android.content.Context
import android.content.SharedPreferences

/**
 * Every keyboard (non-voice) setting in one place. Voice settings live in the Rust engine
 * (`voice_settings` JSON); these are the UI / typing preferences shared by the IME and the
 * Settings screen. All reads are cheap SharedPreferences lookups.
 */
class Prefs(context: Context) {
    val sp: SharedPreferences = context.getSharedPreferences("twkb", Context.MODE_PRIVATE)

    // ---- size & layout
    /** Key height in percent of the default (70..140). */
    var keyHeightPct: Int
        get() = sp.getInt("key_height_pct", 100).coerceIn(70, 140)
        set(v) = sp.edit().putInt("key_height_pct", v.coerceIn(70, 140)).apply()

    /** Layout ids that the language key skips (comma separated). */
    var skippedLayouts: Set<String>
        get() = (sp.getString("skipped_layouts", "") ?: "").split(',').filter { it.isNotBlank() }.toSet()
        set(v) = sp.edit().putString("skipped_layouts", v.joinToString(",")).apply()

    /** "off", "left" or "right": shrinks the keyboard towards one side for one-handed use. */
    var oneHand: String
        get() = sp.getString("one_hand", "off") ?: "off"
        set(v) = sp.edit().putString("one_hand", v).apply()

    var showCarriage: Boolean
        get() = sp.getBoolean("show_carriage", true)
        set(v) = sp.edit().putBoolean("show_carriage", v).apply()

    var showNumberRow: Boolean
        get() = sp.getBoolean("show_number_row", true)
        set(v) = sp.edit().putBoolean("show_number_row", v).apply()

    /** "system", "light" or "dark". */
    var theme: String
        get() = sp.getString("theme", "system") ?: "system"
        set(v) = sp.edit().putString("theme", v).apply()

    // ---- feel
    var sound: Boolean
        get() = sp.getBoolean("sound", true)
        set(v) = sp.edit().putBoolean("sound", v).apply()

    var haptic: Boolean
        get() = sp.getBoolean("haptic", true)
        set(v) = sp.edit().putBoolean("haptic", v).apply()

    var keyPreview: Boolean
        get() = sp.getBoolean("key_preview", true)
        set(v) = sp.edit().putBoolean("key_preview", v).apply()

    var longPressAlts: Boolean
        get() = sp.getBoolean("long_press_alts", true)
        set(v) = sp.edit().putBoolean("long_press_alts", v).apply()

    var spaceSwipeCursor: Boolean
        get() = sp.getBoolean("space_swipe_cursor", true)
        set(v) = sp.edit().putBoolean("space_swipe_cursor", v).apply()

    // ---- typing
    var suggestions: Boolean
        get() = sp.getBoolean("suggestions", true)
        set(v) = sp.edit().putBoolean("suggestions", v).apply()

    var autoCapitalize: Boolean
        get() = sp.getBoolean("auto_capitalize_keys", true)
        set(v) = sp.edit().putBoolean("auto_capitalize_keys", v).apply()

    var doubleSpacePeriod: Boolean
        get() = sp.getBoolean("double_space_period", true)
        set(v) = sp.edit().putBoolean("double_space_period", v).apply()

    var smartPunctuation: Boolean
        get() = sp.getBoolean("smart_punctuation", true)
        set(v) = sp.edit().putBoolean("smart_punctuation", v).apply()

    /** Fix typos like "teh" -> "the" as soon as the space is typed. */
    var liveWordFix: Boolean
        get() = sp.getBoolean("live_word_fix", true)
        set(v) = sp.edit().putBoolean("live_word_fix", v).apply()

    /** Soft-correct the current line (spacing, capitals, typos, commas) after a typing pause. */
    var autoCorrectOnPause: Boolean
        get() = sp.getBoolean("auto_correct_on_pause", true)
        set(v) = sp.edit().putBoolean("auto_correct_on_pause", v).apply()

    var pauseMs: Int
        get() = sp.getInt("pause_ms", 2200).coerceIn(1200, 5000)
        set(v) = sp.edit().putInt("pause_ms", v.coerceIn(1200, 5000)).apply()

    // ---- Banglish learning: remembers which spelling you pick for a Roman word
    fun learnedBanglish(roman: String): String? = sp.getString("bl_$roman", null)
    fun learnBanglish(roman: String, bangla: String) {
        if (roman.length in 1..32) sp.edit().putString("bl_$roman", bangla).apply()
    }

    // ---- personal English dictionary (words the user typed and accepted)
    fun userWords(): List<String> =
        (sp.getString("user_words", "") ?: "").split('\n').filter { it.isNotBlank() }

    fun addUserWord(word: String) {
        val w = word.trim()
        if (w.length < 3 || w.length > 24 || !w.all { it.isLetter() }) return
        val cur = userWords().toMutableList()
        cur.remove(w)
        cur.add(0, w)
        sp.edit().putString("user_words", cur.take(300).joinToString("\n")).apply()
    }

    // ---- clipboard history (newest first)
    fun clips(): List<String> {
        val raw = sp.getString("clips", null) ?: return emptyList()
        return try {
            val a = org.json.JSONArray(raw)
            (0 until a.length()).map { a.getString(it) }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    fun saveClips(list: List<String>) {
        sp.edit().putString("clips", org.json.JSONArray(list.take(30)).toString()).apply()
    }
}
