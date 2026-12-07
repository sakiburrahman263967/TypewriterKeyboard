package com.example.twkb

/** Raw JNI entry points implemented in rust/src/bridge.rs. */
object NativeBridge {
    init {
        System.loadLibrary("twkb_core")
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

/** Small friendly wrapper around the native handle. */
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

    fun destroy() {
        if (h != 0L) {
            NativeBridge.nativeDestroy(h)
            h = 0L
        }
    }
}
