package com.example.twkb

/** Raw JNI entry points implemented in rust/src/bridge.rs. */
object NativeBridge {
    init {
        System.loadLibrary("vellum_core")
    }

    external fun nativeCreate(): Long
    external fun nativeDestroy(h: Long)
    external fun nativeAddLayout(h: Long, json: String): Int
    external fun nativeLayoutCount(h: Long): Int
    external fun nativeCurrentIndex(h: Long): Int
    external fun nativeLayoutName(h: Long): String
    external fun nativeSetLayout(h: Long, idx: Int)
    external fun nativeResize(h: Long, w: Float, hh: Float, top: Float, pad: Float): FloatArray
    external fun nativeRects(h: Long): FloatArray
    external fun nativeLabels(h: Long): Array<String>
    external fun nativeSubLabels(h: Long): Array<String>
    external fun nativeKinds(h: Long): IntArray
    external fun nativeHitTest(h: Long, x: Float, y: Float): Int
    external fun nativePress(h: Long, idx: Int, nowMs: Long): String
    external fun nativeShiftState(h: Long): Int

    // Vellum Voice Writer Rust pipeline JNI entry points
    external fun nativeGetVoiceSettings(h: Long): String
    external fun nativeSetVoiceSettings(h: Long, json: String): Boolean
    external fun nativeVoiceModeLabel(h: Long): String
    external fun nativeCycleOutputMode(h: Long): String
    external fun nativeToggleAutoCorrect(h: Long): Boolean
    external fun nativeProcessVoiceLocal(h: Long, transcript: String, existingDraft: String): String
    external fun nativeBuildGeminiPipelineTask(h: Long, transcript: String): String
    external fun nativeApplyGeminiPipelineResponse(
        h: Long,
        transcript: String,
        rawResponse: String,
        existingDraft: String,
    ): String
    external fun nativeBuildGeminiTranscribeTask(h: Long, audioBase64: String, mimeType: String): String
    external fun nativeExtractGeminiText(rawResponse: String): String
    external fun nativeConvertBanglish(h: Long, text: String): String
    external fun nativePushContextMessage(h: Long, msg: String)
    external fun nativeVoiceHistoryJson(h: Long): String

    // Banglish typing, auto-correct, suggestions
    external fun nativeLayoutId(h: Long): String
    external fun nativeLayoutIsPhonetic(h: Long): Boolean
    external fun nativeLayoutsJson(h: Long): String
    external fun nativeSetNumberRow(h: Long, show: Boolean)
    external fun nativeSetSkippedLayouts(h: Long, idsJson: String)
    external fun nativeBanglishCandidates(h: Long, word: String): String
    external fun nativeEnglishSuggestions(h: Long, prefix: String, max: Int): String
    external fun nativeCorrectTypedLine(h: Long, line: String, finalize: Boolean): String
    external fun nativeCorrectWord(h: Long, word: String): String
    external fun nativeAutoShift(h: Long, on: Boolean)
    external fun nativePickBestCandidate(h: Long, json: String): Int
    external fun nativeBuildGeminiTranscribeFallbackTask(h: Long, audioBase64: String, mimeType: String): String
    external fun nativeRomanize(text: String): String
    external fun nativeBaseRowCount(h: Long): Int
}

/** Kind codes shared with engine.rs `Kind::code()`. */
object KeyKind {
    const val CHAR = 0
    const val SHIFT = 1
    const val DEL = 2
    const val ENTER = 3
    const val SPACE = 4
    const val LAYER = 5
    const val LANG = 6
    const val GAP = 7
    const val ACCENT_FLAG = 0x100
}

/** Small friendly wrapper around the native Rust handle. */
class KbEngine {
    private var h: Long = NativeBridge.nativeCreate()

    fun addLayout(json: String): Int = NativeBridge.nativeAddLayout(h, json)
    fun layoutCount(): Int = NativeBridge.nativeLayoutCount(h)
    fun currentIndex(): Int = NativeBridge.nativeCurrentIndex(h)
    fun layoutName(): String = NativeBridge.nativeLayoutName(h)
    fun setLayout(i: Int) = NativeBridge.nativeSetLayout(h, i)
    fun resize(w: Float, hh: Float, top: Float, pad: Float): FloatArray =
        NativeBridge.nativeResize(h, w, hh, top, pad)
    fun rects(): FloatArray = NativeBridge.nativeRects(h)
    fun labels(): Array<String> = NativeBridge.nativeLabels(h)
    fun subLabels(): Array<String> = NativeBridge.nativeSubLabels(h)
    fun kinds(): IntArray = NativeBridge.nativeKinds(h)
    fun hitTest(x: Float, y: Float): Int = NativeBridge.nativeHitTest(h, x, y)
    fun press(idx: Int, nowMs: Long): String = NativeBridge.nativePress(h, idx, nowMs)
    fun shiftState(): Int = NativeBridge.nativeShiftState(h)

    // Vellum Voice Writer Rust bridge
    fun getVoiceSettingsJson(): String = NativeBridge.nativeGetVoiceSettings(h)
    fun setVoiceSettingsJson(json: String): Boolean = NativeBridge.nativeSetVoiceSettings(h, json)
    fun voiceModeLabel(): String = NativeBridge.nativeVoiceModeLabel(h)
    fun cycleOutputMode(): String = NativeBridge.nativeCycleOutputMode(h)
    fun toggleAutoCorrect(): Boolean = NativeBridge.nativeToggleAutoCorrect(h)
    fun processVoiceLocal(transcript: String, existingDraft: String = ""): String =
        NativeBridge.nativeProcessVoiceLocal(h, transcript, existingDraft)
    fun buildGeminiPipelineTask(transcript: String): String =
        NativeBridge.nativeBuildGeminiPipelineTask(h, transcript)
    fun applyGeminiPipelineResponse(transcript: String, rawResponse: String, existingDraft: String = ""): String =
        NativeBridge.nativeApplyGeminiPipelineResponse(h, transcript, rawResponse, existingDraft)
    fun buildGeminiTranscribeTask(audioBase64: String, mimeType: String): String =
        NativeBridge.nativeBuildGeminiTranscribeTask(h, audioBase64, mimeType)
    fun extractGeminiText(rawResponse: String): String =
        NativeBridge.nativeExtractGeminiText(rawResponse)
    fun convertBanglish(text: String): String = NativeBridge.nativeConvertBanglish(h, text)
    fun pushContextMessage(msg: String) = NativeBridge.nativePushContextMessage(h, msg)
    fun voiceHistoryJson(): String = NativeBridge.nativeVoiceHistoryJson(h)

    // Banglish / auto-correct / suggestions
    fun layoutId(): String = NativeBridge.nativeLayoutId(h)
    fun layoutIsPhonetic(): Boolean = NativeBridge.nativeLayoutIsPhonetic(h)
    fun layoutsJson(): String = NativeBridge.nativeLayoutsJson(h)
    fun setNumberRow(show: Boolean) = NativeBridge.nativeSetNumberRow(h, show)
    fun setSkippedLayouts(ids: Collection<String>) {
        val arr = org.json.JSONArray()
        ids.forEach { arr.put(it) }
        NativeBridge.nativeSetSkippedLayouts(h, arr.toString())
    }
    fun banglishCandidates(word: String): List<String> = jsonList(NativeBridge.nativeBanglishCandidates(h, word))
    fun englishSuggestions(prefix: String, max: Int = 3): List<String> =
        jsonList(NativeBridge.nativeEnglishSuggestions(h, prefix, max))
    /** `finalize=false` is the soft pass used while typing: no closing punctuation is added yet. */
    fun correctTypedLine(line: String, finalize: Boolean): String =
        NativeBridge.nativeCorrectTypedLine(h, line, finalize)
    /** Returns the corrected word, or an empty string when the word is fine. */
    fun correctWord(word: String): String = NativeBridge.nativeCorrectWord(h, word)
    fun autoShift(on: Boolean) = NativeBridge.nativeAutoShift(h, on)
    fun pickBestCandidate(json: String): Int = NativeBridge.nativePickBestCandidate(h, json)
    fun buildGeminiTranscribeFallbackTask(audioBase64: String, mimeType: String): String =
        NativeBridge.nativeBuildGeminiTranscribeFallbackTask(h, audioBase64, mimeType)
    fun romanize(text: String): String = NativeBridge.nativeRomanize(text)
    fun baseRowCount(): Int = NativeBridge.nativeBaseRowCount(h)

    private fun jsonList(json: String): List<String> {
        return try {
            val a = org.json.JSONArray(json)
            (0 until a.length()).map { a.getString(it) }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    fun destroy() {
        if (h != 0L) {
            NativeBridge.nativeDestroy(h)
            h = 0L
        }
    }
}
