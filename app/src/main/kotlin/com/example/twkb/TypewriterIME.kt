package com.example.twkb

import android.content.Context
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.widget.Toast
import org.json.JSONObject
import java.io.File

class TypewriterIME : InputMethodService() {

    private lateinit var engine: KbEngine
    private lateinit var sounds: SoundEngine
    private lateinit var voice: VoiceController
    private var kbView: KeyboardView? = null

    private val prefs by lazy { getSharedPreferences("twkb", Context.MODE_PRIVATE) }
    private val mainHandler = Handler(Looper.getMainLooper())
    private val loadedCustomLayouts = HashSet<String>()

    private var lastAutoCorrectedText = ""
    private val pauseAutoCorrectRunnable = Runnable {
        runBackgroundAutoCorrectBeforeSend(sendAfter = false)
    }

    override fun onCreate() {
        super.onCreate()
        engine = KbEngine()
        loadLayouts()
        engine.setLayout(prefs.getInt("layout", 0))
        syncVoiceSettingsFromPrefs()
        sounds = SoundEngine(this)

        voice = VoiceController(
            context = this,
            engine = engine,
            onLevel = { lvl -> kbView?.setVoiceLevel(lvl) },
            onStatus = { status -> kbView?.setVoiceStatus(status) },
            onPartialText = ::handleVoicePartial,
            onResultJson = ::handlePipelineResultJson,
            onCloudUpgrade = ::handleCloudUpgrade,
            onRecordingChanged = { rec -> kbView?.setVoiceRecording(rec) }
        )
    }

    override fun onCreateInputView(): View {
        val v = KeyboardView(
            context = this,
            engine = engine,
            sounds = sounds,
            onAction = ::onKeyboardAction,
            onVoiceMicClick = ::onVoiceMicClick,
            onVoiceModeClick = ::onVoiceModeClick,
            onVoiceModeLongClick = ::onVoiceModeLongClick,
        )
        kbView = v
        return v
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        syncVoiceSettingsFromPrefs()
        reloadNewCustomLayouts()
        kbView?.refreshTheme()
        kbView?.setVoiceStatus("")
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        mainHandler.removeCallbacks(pauseAutoCorrectRunnable)
        voice.stopCapture()
        prefs.edit().putInt("layout", engine.currentIndex()).apply()
        super.onFinishInputView(finishingInput)
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onDestroy() {
        mainHandler.removeCallbacks(pauseAutoCorrectRunnable)
        prefs.edit().putInt("layout", engine.currentIndex()).apply()
        voice.release()
        sounds.release()
        engine.destroy()
        super.onDestroy()
    }

    private fun syncVoiceSettingsFromPrefs() {
        val savedJson = prefs.getString("voice_settings", null)
        if (!savedJson.isNullOrBlank()) {
            engine.setVoiceSettingsJson(savedJson)
        }
    }

    private fun saveVoiceSettingsToPrefs() {
        prefs.edit().putString("voice_settings", engine.getVoiceSettingsJson()).apply()
    }

    /** Bundled layouts first, then anything the user imported or installed online. */
    private fun loadLayouts() {
        val bundled = assets.list("layouts")?.sorted().orEmpty()
        for (name in bundled) {
            val json = assets.open("layouts/$name").bufferedReader().use { it.readText() }
            engine.addLayout(json)
        }
        File(filesDir, "layouts").listFiles()?.sortedBy { it.name }?.forEach { file ->
            if (engine.addLayout(file.readText()) >= 0) {
                loadedCustomLayouts.add(file.name)
            }
        }
    }

    private fun reloadNewCustomLayouts() {
        val dir = File(filesDir, "layouts")
        val files = dir.listFiles()?.sortedBy { it.name }.orEmpty()
        var added = false
        for (file in files) {
            if (!loadedCustomLayouts.contains(file.name)) {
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
        }
        if (added) {
            kbView?.reloadKeys()
        }
    }

    private fun onVoiceMicClick() {
        if (!voice.hasMicPermission()) {
            Toast.makeText(this, "Please allow Microphone permission in Vellum settings.", Toast.LENGTH_LONG).show()
            kbView?.setVoiceStatus("Mic needed")
            return
        }
        mainHandler.removeCallbacks(pauseAutoCorrectRunnable)
        val settingsObj = JSONObject(engine.getVoiceSettingsJson())
        val autoStop = settingsObj.optBoolean("background_auto_listen", true)
        val hasApiKey = settingsObj.optString("gemini_api_key", "").isNotBlank()
        val langMode = settingsObj.optString("language_mode", "auto")
        val locale = when (langMode) {
            "bangla", "banglish" -> "bn-BD"
            "english" -> "en-US"
            else -> if (engine.layoutName().contains("বাংলা")) "bn-BD" else "en-US"
        }
        val beforeCursor = currentInputConnection?.getTextBeforeCursor(400, 0)?.toString().orEmpty()
        voice.startCapture(
            autoStopOnSilence = autoStop,
            useCloudTranscribe = hasApiKey,
            existingDraft = beforeCursor,
            preferredLocale = locale,
        )
    }

    private fun onVoiceModeClick() {
        engine.cycleOutputMode()
        saveVoiceSettingsToPrefs()
        kbView?.syncVoiceMeta()
    }

    private fun onVoiceModeLongClick() {
        val on = engine.toggleAutoCorrect()
        saveVoiceSettingsToPrefs()
        kbView?.setVoiceStatus(if (on) "Auto-Correct: ON" else "Auto-Correct: OFF")
        mainHandler.postDelayed({ kbView?.setVoiceStatus("") }, 1500)
    }

    private fun onKeyboardAction(action: String) {
        val ic = currentInputConnection ?: return
        when {
            action.startsWith("T:") -> {
                ic.commitText(action.substring(2), 1)
                schedulePauseAutoCorrect()
            }
            action == "SPACE" -> {
                ic.commitText(" ", 1)
                schedulePauseAutoCorrect()
            }
            action == "DEL" -> {
                sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
                schedulePauseAutoCorrect()
            }
            action == "ENTER" -> handleEnter()
        }
    }

    private fun schedulePauseAutoCorrect() {
        mainHandler.removeCallbacks(pauseAutoCorrectRunnable)
        val settingsObj = JSONObject(engine.getVoiceSettingsJson())
        if (!settingsObj.optBoolean("auto_correct_before_send", true)) return
        mainHandler.postDelayed(pauseAutoCorrectRunnable, 1150)
    }

    private fun handleEnter() {
        mainHandler.removeCallbacks(pauseAutoCorrectRunnable)
        val ei = currentInputEditorInfo
        val actionId = ei?.imeOptions?.and(EditorInfo.IME_MASK_ACTION) ?: EditorInfo.IME_ACTION_NONE
        val noEnterAction = ei != null && (ei.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
        val isChatSendAction = !noEnterAction &&
            actionId != EditorInfo.IME_ACTION_NONE &&
            actionId != EditorInfo.IME_ACTION_UNSPECIFIED

        val settingsObj = JSONObject(engine.getVoiceSettingsJson())
        val autoCorrectOn = settingsObj.optBoolean("auto_correct_before_send", true)

        if (isChatSendAction && autoCorrectOn) {
            runBackgroundAutoCorrectBeforeSend(sendAfter = true, editorActionId = actionId)
            return
        }

        if (!isChatSendAction) {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
        } else {
            currentInputConnection?.performEditorAction(actionId)
        }
    }

    private fun runBackgroundAutoCorrectBeforeSend(
        sendAfter: Boolean,
        editorActionId: Int = EditorInfo.IME_ACTION_SEND
    ) {
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(400, 0)?.toString().orEmpty()
        val line = before.substringAfterLast('\n').trim()

        if (line.length < 3 || line == lastAutoCorrectedText) {
            if (sendAfter) ic.performEditorAction(editorActionId)
            return
        }

        val jsonStr = engine.processVoiceLocal(line, line)
        val res = JSONObject(jsonStr)
        if (res.optBoolean("blocked", false)) {
            kbView?.setVoiceStatus("Blocked")
            return
        }

        val processed = res.optString("processed_text", "").trim()
        if (processed.isNotEmpty() && processed != line) {
            replaceCurrentLine(ic, before, processed)
            lastAutoCorrectedText = processed
            kbView?.setVoiceStatus("Auto-corrected")
            mainHandler.postDelayed({ kbView?.setVoiceStatus("") }, 1400)
        } else {
            lastAutoCorrectedText = line
        }

        if (sendAfter) {
            ic.performEditorAction(editorActionId)
            lastAutoCorrectedText = ""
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
            ic.deleteSurroundingText(originalCommitted.length, 0)
            ic.commitText(upgraded, 1)
            lastAutoCorrectedText = upgraded
            kbView?.setVoiceStatus("Refined")
            mainHandler.postDelayed({ kbView?.setVoiceStatus("") }, 1200)
        }
    }

    private fun handlePipelineResultJson(jsonStr: String) {
        val ic = currentInputConnection ?: return
        // Replace interim voice preview cleanly so raw partial speech is never duplicated
        ic.setComposingText("", 1)
        ic.finishComposingText()
        val res = try {
            JSONObject(jsonStr)
        } catch (_: Throwable) {
            kbView?.setVoiceStatus("")
            return
        }

        val imeAction = res.optString("ime_action", "")
        when {
            imeAction.startsWith("BLOCKED:") -> {
                val msg = imeAction.removePrefix("BLOCKED:")
                kbView?.setVoiceStatus("Blocked")
                Toast.makeText(this, "Blocked: $msg", Toast.LENGTH_SHORT).show()
            }
            imeAction == "CMD:CLEAR" -> {
                val before = ic.getTextBeforeCursor(2000, 0)?.length ?: 0
                val after = ic.getTextAfterCursor(2000, 0)?.length ?: 0
                ic.deleteSurroundingText(before, after)
                lastAutoCorrectedText = ""
                kbView?.setVoiceStatus("Cleared")
            }
            imeAction == "CMD:DELETE_LAST" -> {
                deleteLastSentence(ic)
                kbView?.setVoiceStatus("Deleted last")
            }
            imeAction == "CMD:CANCEL" -> {
                kbView?.setVoiceStatus("Canceled")
            }
            imeAction == "CMD:SEND" -> {
                runBackgroundAutoCorrectBeforeSend(sendAfter = true)
                kbView?.setVoiceStatus("Sent")
            }
            imeAction.startsWith("CMD:SEND_TEXT:") -> {
                val text = imeAction.removePrefix("CMD:SEND_TEXT:")
                commitWithSpacing(ic, text)
                lastAutoCorrectedText = text
                val ei = currentInputEditorInfo
                val actionId = ei?.imeOptions?.and(EditorInfo.IME_MASK_ACTION) ?: EditorInfo.IME_ACTION_SEND
                if (actionId != EditorInfo.IME_ACTION_NONE && actionId != EditorInfo.IME_ACTION_UNSPECIFIED) {
                    ic.performEditorAction(actionId)
                } else {
                    sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
                }
                kbView?.setVoiceStatus("Sent")
            }
            imeAction.startsWith("REPLACE:") -> {
                val text = imeAction.removePrefix("REPLACE:")
                val before = ic.getTextBeforeCursor(400, 0)?.toString().orEmpty()
                replaceCurrentLine(ic, before, text)
                lastAutoCorrectedText = text
                kbView?.setVoiceStatus("Auto-corrected")
            }
            imeAction.startsWith("COMMIT:") -> {
                val text = imeAction.removePrefix("COMMIT:")
                commitWithSpacing(ic, text)
                lastAutoCorrectedText = text
                kbView?.setVoiceStatus("Auto-corrected")
            }
        }
        mainHandler.postDelayed({ kbView?.setVoiceStatus("") }, 1600)
    }

    private fun replaceCurrentLine(ic: InputConnection, before: String, replacement: String) {
        val lastNl = before.lastIndexOf('\n')
        val charsToDelete = if (lastNl >= 0) before.length - lastNl - 1 else before.length
        if (charsToDelete > 0) {
            ic.deleteSurroundingText(charsToDelete, 0)
        }
        ic.commitText(replacement, 1)
    }

    private fun commitWithSpacing(ic: InputConnection, text: String) {
        val before = ic.getTextBeforeCursor(2, 0)?.toString().orEmpty()
        val needsSpace = before.isNotEmpty() && !before.last().isWhitespace()
        ic.commitText(if (needsSpace) " $text" else text, 1)
    }

    private fun deleteLastSentence(ic: InputConnection) {
        val before = ic.getTextBeforeCursor(500, 0)?.toString().orEmpty().trimEnd()
        if (before.isEmpty()) return
        val fullBefore = ic.getTextBeforeCursor(500, 0)?.toString().orEmpty()
        val trailingWs = fullBefore.length - before.length
        var cut = -1
        for (i in before.length - 2 downTo 0) {
            val ch = before[i]
            if (ch == '\n' || ch == '.' || ch == '!' || ch == '?' || ch == '।') {
                cut = i + 1
                break
            }
        }
        val deleteCount = if (cut >= 0) {
            (before.length - cut) + trailingWs
        } else {
            fullBefore.length
        }
        if (deleteCount > 0) {
            ic.deleteSurroundingText(deleteCount, 0)
        }
    }
}
