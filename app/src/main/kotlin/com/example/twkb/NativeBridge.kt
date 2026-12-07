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

    fun destroy() {
        if (h != 0L) {
            NativeBridge.nativeDestroy(h)
            h = 0L
        }
    }
}
