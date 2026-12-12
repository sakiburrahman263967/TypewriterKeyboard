package com.example.twkb

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Toast
import org.json.JSONObject
import java.io.File

/**
 * The keyboard service.
 *
 * Layout:  [ToolbarView] (tools / suggestions / recording)
 *          [KeyboardView] or one of the [PanelViews] (emoji, clipboard, edit, quick settings)
 *
 * Typing features: Banglish (phonetic) composing with candidates, English suggestions, live typo fix,
 * double-space full stop, smart punctuation, auto capitals, and all-language auto-correct (commas,
 * dari / full stop / question mark) on a typing pause and before sending.
 */
class TypewriterIME : InputMethodService(), ToolbarView.Listener {

    private lateinit var engine: KbEngine
    private lateinit var sounds: SoundEngine
    private lateinit var voice: VoiceController
    private lateinit var prefs: Prefs

    private var root: LinearLayout? = null
    private var toolbar: ToolbarView? = null
    private var holder: FrameLayout? = null
    private var kbView: KeyboardView? = null
    private var panelView: View? = null
    private var lastKbHeight = 0

    private val mainHandler = Handler(Looper.getMainLooper())
    private val loadedCustomLayouts = HashSet<String>()

    // ---- typing state
    private val roman = StringBuilder() // Banglish letters being composed
    private var lastSpaceAt = 0L
    private var autoShifted = false
    private var fieldAllowsCorrect = true
    private var lastAutoCorrectedText = ""
    private var lastCorrectedFinal = false
    private var lastComposed = ""
    private var lastComposeAt = 0L
    private var undoOriginal: String? = null
    private var undoCorrected: String? = null
    private var undoAt = 0L
    private var lastVoiceInsert = ""

    private var clipListener: ClipboardManager.OnPrimaryClipChangedListener? = null

    private val pauseRunnable = Runnable {
        if (runAutoCorrect(finalize = false)) flash("Auto-corrected")
    }

    // =====================================================================  lifecycle

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        engine = KbEngine()
        loadLayouts()
        engine.setLayout(prefs.sp.getInt("layout", 0))
        syncVoiceSettingsFromPrefs()
        engine.setNumberRow(prefs.showNumberRow)
        engine.setSkippedLayouts(prefs.skippedLayouts)
        sounds = SoundEngine(this)

        voice = VoiceController(
            context = this,
            engine = engine,
            onLevel = { lvl ->
                toolbar?.setLevel(lvl)
                kbView?.setVoiceLevel(lvl)
            },
            onStatus = ::onVoiceStatus,
            onPartialText = ::handleVoicePartial,
            onResultJson = ::handlePipelineResultJson,
            onCloudUpgrade = ::handleCloudUpgrade,
            onRecordingChanged = { rec ->
                toolbar?.setRecording(rec)
                kbView?.setVoiceRecording(rec)
                if (!rec) toolbar?.setStatus("")
            },
        )
        registerClipboard()
    }

    override fun onCreateInputView(): View {
        val colors = KbTheme.colors(KbTheme.isNight(this, prefs))
        val tb = ToolbarView(this, prefs, this)
        val kb = KeyboardView(
            context = this,
            engine = engine,
            sounds = sounds,
            prefs = prefs,
            onAction = ::onKeyboardAction,
        )
        val frame = FrameLayout(this)
        frame.addView(kb, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(colors.body)
            addView(tb, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(frame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        toolbar = tb
        kbView = kb
        holder = frame
        root = col
        panelView = null
        applyOneHand()
        tb.setModeLabel(engine.voiceModeLabel())
        applyWindowColors()
        return col
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        syncVoiceSettingsFromPrefs()
        reloadNewCustomLayouts()
        engine.setNumberRow(prefs.showNumberRow)
        engine.setSkippedLayouts(prefs.skippedLayouts)
        applyWindowColors()
        fieldAllowsCorrect = computeFieldAllowsCorrect(info)
        roman.setLength(0)
        undoOriginal = null
        showKeys()
        kbView?.applyPrefs()
        kbView?.reloadKeys()
        toolbar?.applyTheme()
        toolbar?.setSuggestions(emptyList())
        toolbar?.setModeLabel(engine.voiceModeLabel())
        root?.setBackgroundColor(KbTheme.colors(KbTheme.isNight(this, prefs)).body)
        applyOneHand()
        currentInputConnection?.let { updateAutoShift(it) }
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        mainHandler.removeCallbacks(pauseRunnable)
        currentInputConnection?.let { commitRoman(it, withSpace = false) }
        voice.cancelCapture()
        prefs.sp.edit().putInt("layout", engine.currentIndex()).apply()
        super.onFinishInputView(finishingInput)
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onUpdateSelection(
        oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int,
        candidatesStart: Int, candidatesEnd: Int,
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        if (roman.isNotEmpty() && candidatesStart < 0) {
            // Events that arrive right after we set composing text can be stale (sent before the app
            // processed it): ignore those, otherwise the half-typed word is orphaned and doubled.
            if (SystemClock.uptimeMillis() - lastComposeAt > 600L) {
                roman.setLength(0)
                lastComposed = ""
                toolbar?.setSuggestions(emptyList())
            }
        } else if (roman.isEmpty()) {
            currentInputConnection?.let { refreshEnglishSuggestions(it) }
        }
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(pauseRunnable)
        prefs.sp.edit().putInt("layout", engine.currentIndex()).apply()
        try {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipListener?.let { cm.removePrimaryClipChangedListener(it) }
        } catch (_: Throwable) {
        }
        voice.release()
        sounds.release()
        engine.destroy()
        super.onDestroy()
    }

    // =====================================================================  settings helpers

    private fun syncVoiceSettingsFromPrefs() {
        val saved = prefs.sp.getString("voice_settings", null)
        if (!saved.isNullOrBlank()) engine.setVoiceSettingsJson(saved)
    }

    private fun saveVoiceSettingsToPrefs() {
        prefs.sp.edit().putString("voice_settings", engine.getVoiceSettingsJson()).apply()
    }

    private fun voiceSettings(): JSONObject = try {
        JSONObject(engine.getVoiceSettingsJson())
    } catch (_: Throwable) {
        JSONObject()
    }

    private fun updateVoiceSetting(key: String, value: Any) {
        val o = voiceSettings()
        o.put(key, value)
        engine.setVoiceSettingsJson(o.toString())
        saveVoiceSettingsToPrefs()
    }

    private fun loadLayouts() {
        val bundled = assets.list("layouts")?.sorted().orEmpty()
        for (name in bundled) {
            val json = assets.open("layouts/$name").bufferedReader().use { it.readText() }
            engine.addLayout(json)
        }
        File(filesDir, "layouts").listFiles()?.sortedBy { it.name }?.forEach { file ->
            if (engine.addLayout(file.readText()) >= 0) loadedCustomLayouts.add(file.name)
        }
    }

    private fun reloadNewCustomLayouts() {
        val files = File(filesDir, "layouts").listFiles()?.sortedBy { it.name }.orEmpty()
        var added = false
        for (file in files) {
            if (loadedCustomLayouts.contains(file.name)) continue
            val ok = try {
                engine.addLayout(file.readText()) >= 0
            } catch (_: Throwable) {
                false
            }
            if (ok) {
                loadedCustomLayouts.add(file.name)
                added = true
            }
        }
        if (added) kbView?.reloadKeys()
    }

    private fun computeFieldAllowsCorrect(info: EditorInfo?): Boolean {
        val type = info?.inputType ?: return true
        if (type and InputType.TYPE_MASK_CLASS != InputType.TYPE_CLASS_TEXT) return false
        return when (type and InputType.TYPE_MASK_VARIATION) {
            InputType.TYPE_TEXT_VARIATION_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
            InputType.TYPE_TEXT_VARIATION_URI -> false
            else -> true
        }
    }

    /** Paints the system navigation bar area like the keyboard (no black strip under the keys). */
    private fun applyWindowColors() {
        try {
            val w = window?.window ?: return
            val night = KbTheme.isNight(this, prefs)
            val body = KbTheme.colors(night).body
            w.navigationBarColor = body
            w.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(body))
            val decor = w.decorView
            val flags = decor.systemUiVisibility
            decor.systemUiVisibility = if (night) {
                flags and View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR.inv()
            } else {
                flags or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            }
        } catch (_: Throwable) {
        }
    }

    /** Delete + insert as one edit, so a failed delete can never leave the wrong word behind. */
    private fun replaceBeforeCursor(ic: InputConnection, deleteCount: Int, text: String) {
        ic.beginBatchEdit()
        try {
            ic.finishComposingText()
            if (deleteCount > 0) ic.deleteSurroundingText(deleteCount, 0)
            ic.commitText(text, 1)
        } finally {
            ic.endBatchEdit()
        }
    }

    private fun applyOneHand() {
        val r = root ?: return
        val side = (resources.displayMetrics.widthPixels * 0.2f).toInt()
        when (prefs.oneHand) {
            "left" -> r.setPadding(0, 0, side, 0)
            "right" -> r.setPadding(side, 0, 0, 0)
            else -> r.setPadding(0, 0, 0, 0)
        }
    }

    private fun flash(msg: String) {
        kbView?.setVoiceStatus(msg)
        mainHandler.postDelayed({ kbView?.setVoiceStatus("") }, 1400)
    }

    private fun isBn(c: Char): Boolean = c in '\u0980'..'\u09FF'

    private fun isLatinLayout(): Boolean = !engine.layoutIsPhonetic() && !engine.layoutId().startsWith("bn")

    // =====================================================================  keyboard actions

    private fun onKeyboardAction(action: String) {
        val ic = currentInputConnection ?: return
        when {
            action.startsWith("T:") -> onText(ic, action.substring(2))
            action == "SPACE" -> onSpace(ic)
            action == "DEL" -> onDelete(ic)
            action == "ENTER" -> handleEnter()
            action.startsWith("CURSOR:") -> {
                val d = action.removePrefix("CURSOR:").toIntOrNull() ?: 0
                commitRoman(ic, withSpace = false)
                sendDownUpKeyEvents(if (d > 0) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT)
            }
            action == "LANG" -> onLayoutChanged(ic)
            action == "LAYER" -> {
                commitRoman(ic, withSpace = false)
            }
        }
    }

    private fun onLayoutChanged(ic: InputConnection) {
        commitRoman(ic, withSpace = false)
        prefs.sp.edit().putInt("layout", engine.currentIndex()).apply()
        kbView?.requestLayout()
        toolbar?.setSuggestions(emptyList())
        updateAutoShift(ic)
    }

    private fun onText(ic: InputConnection, t: String) {
        undoOriginal = null
        if (engine.layoutIsPhonetic() && t.length == 1 && t[0].code < 128 && t[0].isLetter()) {
            roman.append(t)
            updateComposing(ic)
            schedulePause()
            return
        }
        commitRoman(ic, withSpace = false)
        typeSymbol(ic, t)
        schedulePause()
    }

    private fun typeSymbol(ic: InputConnection, t: String) {
        if (prefs.smartPunctuation && t.length == 1 && ",.?!;:\u0964".indexOf(t[0]) >= 0) {
            val b = ic.getTextBeforeCursor(2, 0)?.toString().orEmpty()
            if (b.length == 2 && b[1] == ' ' && (b[0].isLetterOrDigit() || isBn(b[0]))) {
                ic.deleteSurroundingText(1, 0)
            }
        }
        ic.commitText(t, 1)
        lastSpaceAt = 0L
        updateAfterTyping(ic)
    }

    private fun onSpace(ic: InputConnection) {
        undoOriginal = null
        if (roman.isNotEmpty()) {
            commitRoman(ic, withSpace = true)
            lastSpaceAt = SystemClock.uptimeMillis()
            updateAfterTyping(ic)
            schedulePause()
            return
        }
        val now = SystemClock.uptimeMillis()
        if (prefs.doubleSpacePeriod && now - lastSpaceAt < 600L) {
            val b = ic.getTextBeforeCursor(2, 0)?.toString().orEmpty()
            if (b.length == 2 && b[1] == ' ' && (b[0].isLetterOrDigit() || isBn(b[0]))) {
                ic.deleteSurroundingText(1, 0)
                ic.commitText(if (isBn(b[0])) "\u0964 " else ". ", 1)
                lastSpaceAt = 0L
                updateAfterTyping(ic)
                schedulePause()
                return
            }
        }
        lastSpaceAt = now
        if (prefs.liveWordFix && isLatinLayout()) fixLastWord(ic)
        ic.commitText(" ", 1)
        updateAfterTyping(ic)
        schedulePause()
    }

    private fun fixLastWord(ic: InputConnection) {
        val before = ic.getTextBeforeCursor(40, 0)?.toString().orEmpty()
        val word = before.takeLastWhile { (it.code < 128 && it.isLetter()) || it == '\'' }
        if (word.length < 2) return
        if (before.length > word.length && before[before.length - word.length - 1].isLetterOrDigit()) return
        val fixed = engine.correctWord(word)
        if (fixed.isNotEmpty() && fixed != word) {
            replaceBeforeCursor(ic, word.length, fixed)
        }
    }

    private fun onDelete(ic: InputConnection) {
        if (roman.isNotEmpty()) {
            roman.deleteCharAt(roman.length - 1)
            if (roman.isEmpty()) {
                ic.setComposingText("", 1)
                ic.finishComposingText()
                toolbar?.setSuggestions(emptyList())
            } else {
                updateComposing(ic)
            }
            return
        }
        // Backspace right after an auto-correction restores what the user typed
        val orig = undoOriginal
        val corr = undoCorrected
        if (orig != null && corr != null && SystemClock.uptimeMillis() - undoAt < 4000L) {
            val b = ic.getTextBeforeCursor(corr.length + 2, 0)?.toString().orEmpty()
            val trimmed = b.trimEnd()
            if (trimmed.endsWith(corr)) {
                val trail = b.length - trimmed.length
                replaceBeforeCursor(ic, corr.length + trail, orig)
                undoOriginal = null
                flash("Undo")
                return
            }
        }
        undoOriginal = null
        val sel = ic.getSelectedText(0)
        if (!sel.isNullOrEmpty()) {
            ic.commitText("", 1)
        } else {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
        }
        lastSpaceAt = 0L
        updateAfterTyping(ic)
        schedulePause()
    }

    // =====================================================================  Banglish composing

    private fun candidateList(word: String): List<String> {
        val base = engine.banglishCandidates(word).toMutableList()
        val learned = prefs.learnedBanglish(word.lowercase())
        if (learned != null) {
            base.remove(learned)
            base.add(0, learned)
        }
        val out = ArrayList<String>()
        for (c in base) if (c.isNotEmpty() && c !in out && out.size < 3) out.add(c)
        if (word !in out) out.add(word) // the Roman text itself, for English words / names
        return out
    }

    private fun updateComposing(ic: InputConnection) {
        val word = roman.toString()
        val cands = candidateList(word)
        ic.setComposingText(cands[0], 1)
        lastComposed = cands[0]
        lastComposeAt = SystemClock.uptimeMillis()
        toolbar?.setSuggestions(cands.take(4))
    }

    /** Commits the Banglish word being composed (first candidate). */
    private fun commitRoman(ic: InputConnection, withSpace: Boolean) {
        if (roman.isEmpty()) return
        val word = roman.toString()
        val best = candidateList(word)[0]
        roman.setLength(0)
        lastComposed = ""
        ic.commitText(if (withSpace) "$best " else best, 1)
        toolbar?.setSuggestions(emptyList())
    }

    // =====================================================================  suggestions

    override fun onSuggestion(index: Int, text: String) {
        val ic = currentInputConnection ?: return
        if (roman.isNotEmpty()) {
            val word = roman.toString()
            val first = candidateList(word)[0]
            if (text != first) prefs.learnBanglish(word.lowercase(), text)
            roman.setLength(0)
            lastComposed = ""
            ic.commitText("$text ", 1)
            lastSpaceAt = SystemClock.uptimeMillis()
        } else {
            val before = ic.getTextBeforeCursor(40, 0)?.toString().orEmpty()
            val prefix = before.takeLastWhile { it.code < 128 && it.isLetter() }
            replaceBeforeCursor(ic, prefix.length, "$text ")
            lastSpaceAt = SystemClock.uptimeMillis()
        }
        toolbar?.setSuggestions(emptyList())
        updateAfterTyping(ic)
        schedulePause()
    }

    private fun refreshEnglishSuggestions(ic: InputConnection) {
        val tb = toolbar ?: return
        if (!prefs.suggestions || !isLatinLayout() || roman.isNotEmpty()) {
            if (roman.isEmpty()) tb.setSuggestions(emptyList())
            return
        }
        val before = ic.getTextBeforeCursor(40, 0)?.toString().orEmpty()
        val prefix = before.takeLastWhile { it.code < 128 && it.isLetter() }
        if (prefix.isEmpty()) {
            tb.setSuggestions(emptyList())
            return
        }
        val low = prefix.lowercase()
        val list = ArrayList<String>()
        for (w in prefs.userWords()) if (w.lowercase().startsWith(low) && w.length > prefix.length && list.size < 2) list.add(w)
        for (w in engine.englishSuggestions(low, 4)) if (w !in list && list.size < 4) list.add(w)
        val capital = prefix[0].isUpperCase()
        val shown = list.map { if (capital) it.replaceFirstChar { c -> c.uppercase() } else it }
        tb.setSuggestions(shown)
    }

    // =====================================================================  auto capital / correct

    private fun updateAutoShift(ic: InputConnection) {
        if (!prefs.autoCapitalize || !isLatinLayout()) return
        val b = ic.getTextBeforeCursor(4, 0)?.toString().orEmpty()
        val want = b.isEmpty() || b.last() == '\n' ||
            (b.last() == ' ' && b.trimEnd().let { it.isEmpty() || it.last() in ".!?\u0964" })
        if (want) {
            engine.autoShift(true)
            autoShifted = true
            kbView?.refreshLabels()
        } else if (autoShifted) {
            engine.autoShift(false)
            autoShifted = false
            kbView?.refreshLabels()
        }
    }

    private fun updateAfterTyping(ic: InputConnection) {
        updateAutoShift(ic)
        refreshEnglishSuggestions(ic)
    }

    private fun schedulePause() {
        mainHandler.removeCallbacks(pauseRunnable)
        if (!prefs.autoCorrectOnPause) return
        if (!voiceSettings().optBoolean("auto_correct_before_send", true)) return
        mainHandler.postDelayed(pauseRunnable, prefs.pauseMs.toLong())
    }

    /**
     * Corrects the line before the cursor in every language: spacing, capitals, typos, commas and
     * (when [finalize]) the closing dari / full stop / question mark. Returns true when text changed.
     */
    private fun runAutoCorrect(finalize: Boolean): Boolean {
        val ic = currentInputConnection ?: return false
        if (!fieldAllowsCorrect || roman.isNotEmpty() || voice.isRecording()) return false
        if (!ic.getSelectedText(0).isNullOrEmpty()) return false
        val after = ic.getTextAfterCursor(1, 0)?.toString().orEmpty()
        if (after.isNotEmpty() && after != "\n") return false
        val before = ic.getTextBeforeCursor(500, 0)?.toString().orEmpty()
        val lineStart = before.lastIndexOf('\n') + 1
        if (lineStart == 0 && before.length >= 500) return false
        val line = before.substring(lineStart)
        val core = line.trimEnd()
        val trailing = line.substring(core.length)
        if (core.length < 3) return false
        if (core == lastAutoCorrectedText && (!finalize || lastCorrectedFinal)) return false

        val fixed = engine.correctTypedLine(core, finalize)
        if (fixed.isEmpty() || fixed == core) {
            lastAutoCorrectedText = core
            lastCorrectedFinal = finalize
            return false
        }
        replaceBeforeCursor(ic, line.length, fixed + trailing)
        lastAutoCorrectedText = fixed
        lastCorrectedFinal = finalize
        undoOriginal = core
        undoCorrected = fixed
        undoAt = SystemClock.uptimeMillis()
        updateAutoShift(ic)
        return true
    }

    private fun handleEnter() {
        mainHandler.removeCallbacks(pauseRunnable)
        val ic = currentInputConnection ?: return
        commitRoman(ic, withSpace = false)
        undoOriginal = null

        val ei = currentInputEditorInfo
        val actionId = ei?.imeOptions?.and(EditorInfo.IME_MASK_ACTION) ?: EditorInfo.IME_ACTION_NONE
        val noEnterAction = ei != null && (ei.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
        val isAction = !noEnterAction && actionId != EditorInfo.IME_ACTION_NONE &&
            actionId != EditorInfo.IME_ACTION_UNSPECIFIED

        if (voiceSettings().optBoolean("auto_correct_before_send", true)) runAutoCorrect(finalize = true)

        if (isAction) {
            ic.performEditorAction(actionId)
            lastAutoCorrectedText = ""
        } else {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
            lastAutoCorrectedText = ""
        }
        lastSpaceAt = 0L
        toolbar?.setSuggestions(emptyList())
        updateAutoShift(ic)
    }

    // =====================================================================  toolbar

    override fun onTool(id: String) {
        when (id) {
            "voice" -> toggleVoice()
            "cancel" -> voice.cancelCapture()
            "fix" -> {
                val ic = currentInputConnection ?: return
                commitRoman(ic, withSpace = false)
                lastAutoCorrectedText = ""
                if (runAutoCorrect(finalize = true)) flash("Text fixed") else flash("Nothing to fix")
            }
            "mode" -> {
                engine.cycleOutputMode()
                saveVoiceSettingsToPrefs()
                toolbar?.setModeLabel(engine.voiceModeLabel())
                flash(engine.voiceModeLabel())
            }
            "clip" -> showClipboard()
            "emoji" -> showEmoji()
            "edit" -> showEdit()
            "keys" -> showQuick()
        }
    }

    override fun onToolLong(id: String) {
        when (id) {
            "voice" -> {
                val on = !voiceSettings().optBoolean("continuous_dictation", false)
                updateVoiceSetting("continuous_dictation", on)
                Toast.makeText(this, if (on) "Hands-free dictation ON" else "Hands-free dictation OFF", Toast.LENGTH_SHORT).show()
            }
            "mode", "fix" -> {
                val on = engine.toggleAutoCorrect()
                saveVoiceSettingsToPrefs()
                Toast.makeText(this, if (on) "Auto-correct ON" else "Auto-correct OFF", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // =====================================================================  panels

    private fun colors() = KbTheme.colors(KbTheme.isNight(this, prefs))

    private fun showPanel(build: (heightPx: Int) -> View) {
        val kb = kbView ?: return
        val frame = holder ?: return
        if (kb.height > 0) lastKbHeight = kb.height
        val h = if (lastKbHeight > 0) lastKbHeight else (260 * resources.displayMetrics.density).toInt()
        panelView?.let { frame.removeView(it) }
        val p = build(h)
        panelView = p
        kb.visibility = View.GONE
        frame.addView(p)
        toolbar?.setSuggestions(emptyList())
    }

    private fun showKeys() {
        val frame = holder
        panelView?.let { frame?.removeView(it) }
        panelView = null
        kbView?.visibility = View.VISIBLE
        kbView?.requestLayout()
    }

    private fun showEmoji() {
        commitRomanNow()
        showPanel { h ->
            PanelViews.emojiPanel(
                this, colors(), prefs, h,
                onEmoji = { e -> currentInputConnection?.commitText(e, 1) },
                onDelete = { sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL) },
                onBack = { showKeys() },
            )
        }
    }

    private fun showClipboard() {
        commitRomanNow()
        showPanel { h ->
            PanelViews.clipboardPanel(
                this, colors(), h, prefs.clips(),
                onPick = { t ->
                    currentInputConnection?.commitText(t, 1)
                    showKeys()
                },
                onDeleteOne = { t ->
                    prefs.saveClips(prefs.clips().filter { it != t })
                    showClipboard()
                },
                onClear = {
                    prefs.saveClips(emptyList())
                    showClipboard()
                },
                onBack = { showKeys() },
            )
        }
    }

    private fun showEdit() {
        commitRomanNow()
        showPanel { h ->
            PanelViews.editPanel(this, colors(), h, onAction = ::onEditAction, onBack = { showKeys() })
        }
    }

    private fun showQuick() {
        commitRomanNow()
        val s = voiceSettings()
        showPanel { h ->
            PanelViews.quickPanel(
                this, colors(), h,
                PanelViews.QuickState(
                    keyHeight = prefs.keyHeightPct,
                    oneHand = prefs.oneHand,
                    carriage = prefs.showCarriage,
                    numberRow = prefs.showNumberRow,
                    sound = prefs.sound,
                    haptic = prefs.haptic,
                    preview = prefs.keyPreview,
                    suggestions = prefs.suggestions,
                    autoCorrect = s.optBoolean("auto_correct_before_send", true),
                    theme = prefs.theme,
                    languageMode = s.optString("language_mode", "auto"),
                    sttEngine = s.optString("stt_engine", "system"),
                    hasApiKey = s.optString("gemini_api_key", "").isNotBlank(),
                ),
                onChange = ::onQuickChange,
                onMore = {
                    val i = Intent(this, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    startActivity(i)
                },
                onBack = { showKeys() },
            )
        }
    }

    private fun commitRomanNow() {
        currentInputConnection?.let { commitRoman(it, withSpace = false) }
    }

    private fun onQuickChange(key: String, value: String) {
        val on = value == "true"
        when (key) {
            "key_height" -> prefs.keyHeightPct = value.toIntOrNull() ?: 100
            "one_hand" -> {
                prefs.oneHand = value
                applyOneHand()
            }
            "number_row" -> {
                prefs.showNumberRow = on
                engine.setNumberRow(on)
            }
            "carriage" -> prefs.showCarriage = on
            "preview" -> prefs.keyPreview = on
            "sound" -> prefs.sound = on
            "haptic" -> prefs.haptic = on
            "suggestions" -> prefs.suggestions = on
            "auto_correct" -> {
                updateVoiceSetting("auto_correct_before_send", on)
                prefs.autoCorrectOnPause = on
            }
            "theme" -> {
                prefs.theme = value
                toolbar?.applyTheme()
                root?.setBackgroundColor(colors().body)
                applyWindowColors()
            }
            "language_mode" -> updateVoiceSetting("language_mode", value)
            "stt_engine" -> {
                val hasKey = voiceSettings().optString("gemini_api_key", "").isNotBlank()
                if (value == "cloud" && !hasKey) {
                    Toast.makeText(this, "Add your Gemini key in Settings first", Toast.LENGTH_LONG).show()
                } else {
                    updateVoiceSetting("stt_engine", value)
                }
            }
        }
        kbView?.applyPrefs()
        kbView?.reloadKeys()
        toolbar?.setModeLabel(engine.voiceModeLabel())
        // rebuild the quick panel so the highlighted chips match
        mainHandler.post { showQuick() }
    }

    // ---- edit tools

    private fun sendShifted(ic: InputConnection, code: Int) {
        val t = SystemClock.uptimeMillis()
        ic.sendKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0, KeyEvent.META_SHIFT_ON))
        ic.sendKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0, KeyEvent.META_SHIFT_ON))
    }

    /** Selected text, or the word / line before the cursor when nothing is selected. */
    private fun targetText(ic: InputConnection, wholeLine: Boolean): Pair<String, Boolean> {
        val sel = ic.getSelectedText(0)?.toString().orEmpty()
        if (sel.isNotEmpty()) return Pair(sel, true)
        val before = ic.getTextBeforeCursor(500, 0)?.toString().orEmpty()
        val seg = if (wholeLine) before.substring(before.lastIndexOf('\n') + 1)
        else before.takeLastWhile { !it.isWhitespace() }
        return Pair(seg, false)
    }

    private fun replaceTarget(ic: InputConnection, original: String, selected: Boolean, replacement: String) {
        if (!selected) ic.deleteSurroundingText(original.length, 0)
        ic.commitText(replacement, 1)
    }

    private fun onEditAction(action: String) {
        val ic = currentInputConnection ?: return
        commitRoman(ic, withSpace = false)
        when (action) {
            "LEFT" -> sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_LEFT)
            "RIGHT" -> sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_RIGHT)
            "UP" -> sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_UP)
            "DOWN" -> sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_DOWN)
            "HOME" -> sendDownUpKeyEvents(KeyEvent.KEYCODE_MOVE_HOME)
            "END" -> sendDownUpKeyEvents(KeyEvent.KEYCODE_MOVE_END)
            "SEL_LEFT" -> sendShifted(ic, KeyEvent.KEYCODE_DPAD_LEFT)
            "SEL_RIGHT" -> sendShifted(ic, KeyEvent.KEYCODE_DPAD_RIGHT)
            "SELALL" -> ic.performContextMenuAction(android.R.id.selectAll)
            "COPY" -> ic.performContextMenuAction(android.R.id.copy)
            "CUT" -> ic.performContextMenuAction(android.R.id.cut)
            "PASTE" -> ic.performContextMenuAction(android.R.id.paste)
            "UPPER" -> {
                val (t, sel) = targetText(ic, false)
                if (t.isNotEmpty()) replaceTarget(ic, t, sel, t.uppercase())
            }
            "LOWER" -> {
                val (t, sel) = targetText(ic, false)
                if (t.isNotEmpty()) replaceTarget(ic, t, sel, t.lowercase())
            }
            "TITLE" -> {
                val (t, sel) = targetText(ic, false)
                if (t.isNotEmpty()) {
                    val titled = t.split(' ').joinToString(" ") { w ->
                        w.lowercase().replaceFirstChar { c -> c.uppercase() }
                    }
                    replaceTarget(ic, t, sel, titled)
                }
            }
            "FIX" -> {
                lastAutoCorrectedText = ""
                flash(if (runAutoCorrect(finalize = true)) "Text fixed" else "Nothing to fix")
            }
            "TO_BANGLA" -> {
                val (t, sel) = targetText(ic, true)
                if (t.isNotEmpty()) replaceTarget(ic, t, sel, engine.convertBanglish(t))
            }
            "TO_ROMAN" -> {
                val (t, sel) = targetText(ic, true)
                if (t.isNotEmpty()) replaceTarget(ic, t, sel, engine.romanize(t))
            }
            "DEL_WORD" -> {
                val before = ic.getTextBeforeCursor(80, 0)?.toString().orEmpty()
                val trimmed = before.trimEnd()
                val word = trimmed.takeLastWhile { !it.isWhitespace() }
                val n = (before.length - trimmed.length) + word.length
                if (n > 0) ic.deleteSurroundingText(n, 0)
            }
            "CLEAR_ALL" -> {
                val b = ic.getTextBeforeCursor(10000, 0)?.length ?: 0
                val a = ic.getTextAfterCursor(10000, 0)?.length ?: 0
                ic.deleteSurroundingText(b, a)
                lastAutoCorrectedText = ""
            }
        }
    }

    // =====================================================================  clipboard history

    private fun registerClipboard() {
        try {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val l = ClipboardManager.OnPrimaryClipChangedListener {
                try {
                    val desc = cm.primaryClipDescription
                    val sensitive = desc?.extras?.getBoolean("android.content.extra.IS_SENSITIVE", false) ?: false
                    if (sensitive) return@OnPrimaryClipChangedListener
                    val clip: ClipData = cm.primaryClip ?: return@OnPrimaryClipChangedListener
                    val t = clip.getItemAt(0)?.coerceToText(this)?.toString()?.trim().orEmpty()
                    if (t.isEmpty() || t.length > 2000) return@OnPrimaryClipChangedListener
                    val list = prefs.clips().toMutableList()
                    list.remove(t)
                    list.add(0, t)
                    prefs.saveClips(list)
                } catch (_: Throwable) {
                }
            }
            clipListener = l
            cm.addPrimaryClipChangedListener(l)
        } catch (_: Throwable) {
        }
    }

    // =====================================================================  voice

    private fun toggleVoice() {
        if (voice.isRecording()) {
            voice.stopCapture()
            return
        }
        if (!voice.hasMicPermission()) {
            Toast.makeText(this, "Allow the Microphone for Vellum in the app settings.", Toast.LENGTH_LONG).show()
            return
        }
        val ic = currentInputConnection
        if (ic != null) commitRoman(ic, withSpace = false)
        mainHandler.removeCallbacks(pauseRunnable)
        val s = voiceSettings()
        val locale = when (s.optString("language_mode", "auto")) {
            "bangla", "banglish" -> "bn-BD"
            "english" -> "en-US"
            else -> if (engine.layoutId().startsWith("bn")) "bn-BD" else "en-US"
        }
        val beforeCursor = ic?.getTextBeforeCursor(400, 0)?.toString().orEmpty()
        voice.startCapture(existingDraft = beforeCursor, preferredLocale = locale)
    }

    private val noticeWords = listOf(
        "error", "rejected", "not found", "limit", "no internet", "permission", "didn't catch",
        "unavailable", "needed", "mic",
    )

    private fun onVoiceStatus(status: String) {
        toolbar?.setStatus(status)
        kbView?.setVoiceStatus(status)
        if (!voice.isRecording() && status.isNotBlank() && noticeWords.any { status.contains(it, ignoreCase = true) }) {
            Toast.makeText(this, status, Toast.LENGTH_SHORT).show()
        }
    }

    private fun handleVoicePartial(partial: String) {
        val ic = currentInputConnection ?: return
        if (partial.isEmpty()) {
            ic.setComposingText("", 1)
            ic.finishComposingText()
            return
        }
        ic.setComposingText(partial, 1)
    }

    private fun handleCloudUpgrade(originalCommitted: String, upgradedJson: String) {
        val ic = currentInputConnection ?: return
        val res = try {
            JSONObject(upgradedJson)
        } catch (_: Throwable) {
            return
        }
        val upgraded = res.optString("processed_text", "").trim()
        if (upgraded.isEmpty() || upgraded == originalCommitted) return
        val before = ic.getTextBeforeCursor(originalCommitted.length + 12, 0)?.toString().orEmpty()
        if (before.endsWith(originalCommitted)) {
            replaceBeforeCursor(ic, originalCommitted.length, upgraded)
            lastAutoCorrectedText = upgraded
            lastVoiceInsert = upgraded
            flash("Refined")
        }
    }

    private fun handlePipelineResultJson(jsonStr: String) {
        val ic = currentInputConnection ?: return
        // remove the live preview so the partial speech is never duplicated
        ic.setComposingText("", 1)
        ic.finishComposingText()
        val res = try {
            JSONObject(jsonStr)
        } catch (_: Throwable) {
            return
        }

        val a = res.optString("ime_action", "")
        when {
            a.startsWith("BLOCKED:") -> {
                flash("Blocked")
                Toast.makeText(this, "Blocked: " + a.removePrefix("BLOCKED:"), Toast.LENGTH_SHORT).show()
            }
            a == "CMD:CLEAR" -> {
                val b = ic.getTextBeforeCursor(2000, 0)?.length ?: 0
                val af = ic.getTextAfterCursor(2000, 0)?.length ?: 0
                ic.deleteSurroundingText(b, af)
                lastAutoCorrectedText = ""
                flash("Cleared")
            }
            a == "CMD:DELETE_LAST" -> {
                deleteLastSentence(ic)
                flash("Deleted last")
            }
            a == "CMD:CANCEL" -> flash("Canceled")
            a == "CMD:NEWLINE" -> sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
            a == "CMD:UNDO" -> {
                val last = lastVoiceInsert
                val before = ic.getTextBeforeCursor(last.length + 2, 0)?.toString().orEmpty()
                if (last.isNotEmpty() && before.trimEnd().endsWith(last)) {
                    ic.deleteSurroundingText(last.length + (before.length - before.trimEnd().length), 0)
                    lastVoiceInsert = ""
                    flash("Undone")
                } else {
                    flash("Nothing to undo")
                }
            }
            a == "CMD:SEND" -> {
                handleEnter()
                flash("Sent")
            }
            a.startsWith("CMD:SEND_TEXT:") -> {
                val text = a.removePrefix("CMD:SEND_TEXT:")
                commitWithSpacing(ic, text)
                lastVoiceInsert = text
                handleEnter()
                flash("Sent")
            }
            a.startsWith("REPLACE:") -> {
                val text = a.removePrefix("REPLACE:")
                val before = ic.getTextBeforeCursor(400, 0)?.toString().orEmpty()
                replaceCurrentLine(ic, before, text)
                lastAutoCorrectedText = text
                lastVoiceInsert = text
                flash("Fixed")
            }
            a.startsWith("COMMIT:") -> {
                val text = a.removePrefix("COMMIT:")
                commitWithSpacing(ic, text)
                lastAutoCorrectedText = text
                lastVoiceInsert = text
                flash("Done")
            }
        }
        updateAfterTyping(ic)
    }

    private fun replaceCurrentLine(ic: InputConnection, before: String, replacement: String) {
        val lastNl = before.lastIndexOf('\n')
        val charsToDelete = if (lastNl >= 0) before.length - lastNl - 1 else before.length
        replaceBeforeCursor(ic, charsToDelete, replacement)
    }

    private fun commitWithSpacing(ic: InputConnection, text: String) {
        if (text.isEmpty()) return
        val before = ic.getTextBeforeCursor(2, 0)?.toString().orEmpty()
        val needsSpace = before.isNotEmpty() && !before.last().isWhitespace() &&
            text.first() !in ",.?!;:\u0964"
        ic.commitText(if (needsSpace) " $text" else text, 1)
    }

    private fun deleteLastSentence(ic: InputConnection) {
        val fullBefore = ic.getTextBeforeCursor(500, 0)?.toString().orEmpty()
        val before = fullBefore.trimEnd()
        if (before.isEmpty()) return
        val trailingWs = fullBefore.length - before.length
        var cut = -1
        for (i in before.length - 2 downTo 0) {
            val ch = before[i]
            if (ch == '\n' || ch == '.' || ch == '!' || ch == '?' || ch == '\u0964') {
                cut = i + 1
                break
            }
        }
        val deleteCount = if (cut >= 0) (before.length - cut) + trailingWs else fullBefore.length
        if (deleteCount > 0) ic.deleteSurroundingText(deleteCount, 0)
    }
}
