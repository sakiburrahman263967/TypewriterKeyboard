package com.example.twkb

import android.content.Context
import android.inputmethodservice.InputMethodService
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import java.io.File

class TypewriterIME : InputMethodService() {

    private lateinit var engine: KbEngine
    private lateinit var sounds: SoundEngine
    private var kbView: KeyboardView? = null

    private val prefs by lazy { getSharedPreferences("twkb", Context.MODE_PRIVATE) }

    override fun onCreate() {
        super.onCreate()
        engine = KbEngine()
        loadLayouts()
        engine.setLayout(prefs.getInt("layout", 0))
        sounds = SoundEngine(this)
    }

    override fun onCreateInputView(): View {
        val v = KeyboardView(this, engine, sounds, ::onKeyboardAction)
        kbView = v
        return v
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        kbView?.refreshTheme()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        prefs.edit().putInt("layout", engine.currentIndex()).apply()
        super.onFinishInputView(finishingInput)
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onDestroy() {
        prefs.edit().putInt("layout", engine.currentIndex()).apply()
        sounds.release()
        engine.destroy()
        super.onDestroy()
    }

    /** Bundled layouts first, then anything the user imported. */
    private fun loadLayouts() {
        val bundled = assets.list("layouts")?.sorted().orEmpty()
        for (name in bundled) {
            val json = assets.open("layouts/$name").bufferedReader().use { it.readText() }
            engine.addLayout(json)
        }
        File(filesDir, "layouts").listFiles()?.sortedBy { it.name }?.forEach {
            engine.addLayout(it.readText())
        }
    }

    private fun onKeyboardAction(action: String) {
        val ic = currentInputConnection ?: return
        when {
            action.startsWith("T:") -> ic.commitText(action.substring(2), 1)
            action == "SPACE" -> ic.commitText(" ", 1)
            action == "DEL" -> sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
            action == "ENTER" -> handleEnter()
        }
    }

    private fun handleEnter() {
        val ei = currentInputEditorInfo
        val actionId = ei?.imeOptions?.and(EditorInfo.IME_MASK_ACTION) ?: EditorInfo.IME_ACTION_NONE
        val noEnterAction = ei != null && (ei.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
        if (noEnterAction || actionId == EditorInfo.IME_ACTION_NONE ||
            actionId == EditorInfo.IME_ACTION_UNSPECIFIED
        ) {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
        } else {
            currentInputConnection?.performEditorAction(actionId)
        }
    }
}
