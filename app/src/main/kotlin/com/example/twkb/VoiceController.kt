package com.example.twkb

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Voice dictation controller.
 *
 * Two engines:
 *  - "system": Android SpeechRecognizer (fast, live partial text). We ask for up to 5 hypotheses and
 *    let the Rust scorer choose the one that fits the selected language / vocabulary best, which
 *    removes most "wrong word" results.
 *  - "cloud": record 16 kHz audio and transcribe with Gemini (most accurate for Bangla + English mix).
 *
 * Every transcript then runs through the Rust pipeline (clean, convert, auto-correct) and, when a
 * Gemini key is set, is double-checked in the background (`cloud_fix`).
 */
class VoiceController(
    private val context: Context,
    private val engine: KbEngine,
    private val onLevel: (Float) -> Unit,
    private val onStatus: (String) -> Unit,
    private val onPartialText: (String) -> Unit = {},
    private val onResultJson: (String) -> Unit,
    private val onCloudUpgrade: (originalCommitted: String, upgradedResultJson: String) -> Unit = { _, _ -> },
    private val onRecordingChanged: (Boolean) -> Unit,
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()

    @Volatile
    private var recording = false
    @Volatile
    private var session = 0
    @Volatile
    private var userStopped = false
    private var audioRecord: AudioRecord? = null
    private var speechRecognizer: SpeechRecognizer? = null
    private var lastPartialText = ""

    fun isRecording(): Boolean = recording

    fun hasMicPermission(): Boolean =
        context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun settings(): JSONObject = try {
        JSONObject(engine.getVoiceSettingsJson())
    } catch (_: Throwable) {
        JSONObject()
    }

    /** Starts listening, or stops (and keeps what was heard) when already listening. */
    fun startCapture(existingDraft: String, preferredLocale: String) {
        if (recording) {
            stopCapture()
            return
        }
        if (!hasMicPermission()) {
            onStatus("Mic permission needed")
            return
        }
        userStopped = false
        lastPartialText = ""
        beginSession(existingDraft, preferredLocale)
    }

    private fun beginSession(existingDraft: String, preferredLocale: String) {
        val s = settings()
        val hasKey = s.optString("gemini_api_key", "").isNotBlank()
        val lm = s.optString("language_mode", "auto")
        val banglaSpoken = lm == "bangla" || lm == "banglish" || (lm == "auto" && preferredLocale.startsWith("bn"))
        // Gemini hears Bangla (and Bangla + English mixing) far better than the phone recognizer
        val banglaCloud = hasKey && banglaSpoken && s.optBoolean("bangla_cloud", true)
        val wantsCloud = (s.optString("stt_engine", "system") == "cloud" && hasKey) || banglaCloud
        val sid = ++session
        when {
            wantsCloud -> startPcmCapture(sid, existingDraft, s)
            SpeechRecognizer.isRecognitionAvailable(context) ->
                startSystemSpeechCapture(sid, existingDraft, preferredLocale, hasKey, s)
            hasKey -> startPcmCapture(sid, existingDraft, s)
            else -> onStatus("Speech service unavailable")
        }
    }

    /** User pressed Stop: finish listening and still insert what was heard. */
    fun stopCapture() {
        userStopped = true
        mainHandler.post {
            try {
                speechRecognizer?.stopListening()
            } catch (_: Throwable) {
            }
        }
        // PCM loop ends by itself when `recording` becomes false and then transcribes
        if (audioRecord != null) recording = false
        if (speechRecognizer == null && audioRecord == null) {
            recording = false
            onRecordingChanged(false)
            onLevel(0f)
        }
    }

    /** User pressed Cancel: throw away everything that was heard. */
    fun cancelCapture() {
        userStopped = true
        session++ // invalidates every pending callback
        recording = false
        lastPartialText = ""
        mainHandler.post {
            try {
                speechRecognizer?.cancel()
                speechRecognizer?.destroy()
            } catch (_: Throwable) {
            }
            speechRecognizer = null
            onPartialText("")
            onRecordingChanged(false)
            onLevel(0f)
            onStatus("")
        }
    }

    // ------------------------------------------------------------------ system recognizer

    private fun startSystemSpeechCapture(
        sid: Int,
        existingDraft: String,
        preferredLocale: String,
        hasKey: Boolean,
        s: JSONObject,
    ) {
        val silenceMs = s.optInt("silence_ms", 1400).coerceIn(700, 4000).toLong()
        val offline = s.optBoolean("prefer_offline", false)
        val auto = s.optString("language_mode", "auto") == "auto"
        val maxLocaleList = arrayListOf("bn-BD", "en-US")
        mainHandler.post {
            try {
                speechRecognizer?.destroy()
                val rec = SpeechRecognizer.createSpeechRecognizer(context)
                speechRecognizer = rec
                recording = true
                onRecordingChanged(true)
                onStatus("Listening...")

                fun finish(text: String) {
                    recording = false
                    speechRecognizer?.destroy()
                    speechRecognizer = null
                    onRecordingChanged(false)
                    onLevel(0f)
                    onPartialText("")
                    lastPartialText = ""
                    if (text.isNotEmpty()) {
                        processTranscript(text, existingDraft)
                        // hands-free: keep listening until the user taps Stop
                        if (s.optBoolean("continuous_dictation", false) && !userStopped) {
                            mainHandler.postDelayed({
                                if (!userStopped && !recording) {
                                    userStopped = false
                                    beginSession("", preferredLocale)
                                }
                            }, 350)
                        }
                    } else {
                        onStatus("Didn't catch that")
                    }
                }

                rec.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {}
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {
                        if (sid != session) return
                        onLevel(((rmsdB + 2f) / 12f).coerceIn(0f, 1f))
                    }
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {
                        if (sid != session) return
                        onLevel(0f)
                        onStatus("Fixing text...")
                    }
                    override fun onError(error: Int) {
                        if (sid != session) return
                        val rescued = lastPartialText.trim()
                        val network = error == SpeechRecognizer.ERROR_NETWORK ||
                            error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT ||
                            error == SpeechRecognizer.ERROR_SERVER
                        if (rescued.isNotEmpty()) {
                            finish(rescued)
                        } else if (hasKey && network && !userStopped) {
                            recording = false
                            speechRecognizer?.destroy()
                            speechRecognizer = null
                            startPcmCapture(sid, existingDraft, s)
                        } else {
                            val silent = error == SpeechRecognizer.ERROR_NO_MATCH ||
                                error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                            finish("")
                            if (!silent) onStatus("Voice error ($error)")
                            // continuous mode: a quiet moment must not end the session
                            if (silent && s.optBoolean("continuous_dictation", false) && !userStopped) {
                                mainHandler.postDelayed({
                                    if (!userStopped && !recording) beginSession("", preferredLocale)
                                }, 300)
                            }
                        }
                    }
                    override fun onResults(results: Bundle?) {
                        if (sid != session) return
                        val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val scores = results?.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES)
                        val best = chooseBest(list, scores).ifEmpty { lastPartialText.trim() }
                        finish(best)
                    }
                    override fun onPartialResults(partialResults: Bundle?) {
                        if (sid != session) return
                        val partial = partialResults
                            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull()?.trim().orEmpty()
                        if (partial.isNotEmpty()) {
                            lastPartialText = partial
                            onPartialText(partial)
                            onStatus(partial)
                        }
                    }
                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })

                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, preferredLocale)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, preferredLocale)
                    putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
                    putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, offline)
                    // wait long enough so a thinking pause does not cut the sentence in half
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, silenceMs)
                    putExtra(
                        RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS,
                        max(600L, silenceMs - 300L),
                    )
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 400L)
                    if (auto && Build.VERSION.SDK_INT >= 34) {
                        // Android 14+: switch between Bangla and English while you talk
                        putExtra("android.speech.extra.ENABLE_LANGUAGE_SWITCH", "balanced")
                        putStringArrayListExtra(
                            "android.speech.extra.LANGUAGE_SWITCH_ALLOWED_LANGUAGES",
                            maxLocaleList,
                        )
                    } else if (auto && Build.VERSION.SDK_INT >= 33) {
                        // let the recognizer switch between Bangla and English by itself (Android 13+)
                        putExtra("android.speech.extra.ENABLE_LANGUAGE_DETECTION", true)
                        putStringArrayListExtra(
                            "android.speech.extra.LANGUAGE_DETECTION_ALLOWED_LANGUAGES",
                            maxLocaleList,
                        )
                    }
                }
                rec.startListening(intent)
            } catch (_: Throwable) {
                recording = false
                onRecordingChanged(false)
                if (hasKey) startPcmCapture(sid, existingDraft, s) else onStatus("Voice unavailable")
            }
        }
    }

    /** Lets the Rust scorer pick among the recognizer's hypotheses. */
    private fun chooseBest(list: List<String>?, scores: FloatArray?): String {
        if (list.isNullOrEmpty()) return ""
        if (list.size == 1) return list[0].trim()
        return try {
            val arr = JSONArray()
            list.forEachIndexed { i, t ->
                arr.put(JSONObject().put("t", t).put("c", scores?.getOrNull(i)?.toDouble() ?: -1.0))
            }
            val idx = engine.pickBestCandidate(arr.toString()).coerceIn(0, list.size - 1)
            list[idx].trim()
        } catch (_: Throwable) {
            list[0].trim()
        }
    }

    // ------------------------------------------------------------------ cloud (Gemini) capture

    private fun startPcmCapture(sid: Int, existingDraft: String, s: JSONObject) {
        val silenceMs = s.optInt("silence_ms", 1400).coerceIn(700, 4000).toLong()
        val autoStop = s.optBoolean("background_auto_listen", true)
        val sampleRate = 16_000
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(3200)

        try {
            val ar = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2,
            )
            if (ar.state != AudioRecord.STATE_INITIALIZED) {
                ar.release()
                mainHandler.post { onStatus("Mic unavailable") }
                return
            }

            audioRecord = ar
            recording = true
            mainHandler.post {
                onRecordingChanged(true)
                onStatus("Listening (cloud)...")
            }

            executor.execute {
                val pcmOut = ByteArrayOutputStream()
                val buf = ShortArray(minBuf / 2)
                var hasSpoken = false
                var silenceStartMs = 0L
                var noiseFloor = 0.02f
                var calibrated = 0
                val startMs = System.currentTimeMillis()

                try {
                    ar.startRecording()
                    while (recording && sid == session) {
                        val read = ar.read(buf, 0, buf.size)
                        if (read <= 0) continue
                        var sumSq = 0.0
                        for (i in 0 until read) {
                            val v = buf[i]
                            sumSq += v.toDouble() * v.toDouble()
                            pcmOut.write(v.toInt() and 0xFF)
                            pcmOut.write((v.toInt() shr 8) and 0xFF)
                        }
                        val rms = (sqrt(sumSq / read) / 32768.0 * 7.5).toFloat().coerceIn(0f, 1f)
                        mainHandler.post { onLevel(rms) }

                        val now = System.currentTimeMillis()
                        // learn the room noise from the first few chunks, then speak-detect above it
                        if (calibrated < 4) {
                            noiseFloor = max(noiseFloor, rms)
                            calibrated++
                            continue
                        }
                        val threshold = max(0.06f, noiseFloor * 1.8f)
                        if (rms > threshold) {
                            hasSpoken = true
                            silenceStartMs = 0L
                        } else if (autoStop) {
                            if (hasSpoken) {
                                if (silenceStartMs == 0L) silenceStartMs = now
                                if (now - silenceStartMs > silenceMs) recording = false
                            } else if (now - startMs > 7000L) {
                                recording = false
                            }
                        }
                        if (now - startMs > 90_000L) recording = false
                    }
                } finally {
                    try {
                        ar.stop()
                    } catch (_: Throwable) {
                    }
                    ar.release()
                    audioRecord = null
                    recording = false
                    mainHandler.post {
                        onRecordingChanged(false)
                        onLevel(0f)
                    }
                }

                if (sid != session) return@execute
                val pcm = pcmOut.toByteArray()
                if (pcm.size > 6400 && hasSpoken) {
                    val wav = wrapWav(pcm, sampleRate, 1, 16)
                    val b64 = Base64.encodeToString(wav, Base64.NO_WRAP)
                    transcribeAndProcess(b64, "audio/wav", existingDraft)
                    if (s.optBoolean("continuous_dictation", false) && !userStopped && sid == session) {
                        mainHandler.post {
                            if (!userStopped && !recording) beginSession("", "")
                        }
                    }
                } else {
                    mainHandler.post { onStatus("Didn't catch that") }
                }
            }
        } catch (_: SecurityException) {
            recording = false
            mainHandler.post {
                onRecordingChanged(false)
                onStatus("Mic permission needed")
            }
        }
    }

    private fun transcribeAndProcess(audioBase64: String, mimeType: String, existingDraft: String) {
        mainHandler.post { onStatus("Transcribing...") }
        var lastCode = 0
        // 1) dedicated transcription model (Interactions API); 2) plain generateContent fallback
        for (task in listOf(
            engine.buildGeminiTranscribeTask(audioBase64, mimeType),
            engine.buildGeminiTranscribeFallbackTask(audioBase64, mimeType),
        )) {
            if (task.isEmpty()) continue
            val resp = executeHttpTask(task, readTimeoutMs = 45_000)
            lastCode = resp.code
            if (resp.body != null) {
                val transcript = engine.extractGeminiText(resp.body).trim()
                if (transcript.isNotEmpty()) {
                    processTranscript(transcript, existingDraft)
                    return
                }
            }
        }
        mainHandler.post {
            onStatus(
                when {
                    lastCode == 0 -> "No internet for cloud voice"
                    lastCode == 401 || lastCode == 403 -> "Gemini key rejected ($lastCode)"
                    lastCode == 404 -> "Gemini model not found (404)"
                    lastCode == 429 -> "Gemini limit reached (429)"
                    lastCode in 200..299 -> "No speech heard"
                    else -> "Cloud voice error ($lastCode)"
                },
            )
        }
    }

    // ------------------------------------------------------------------ pipeline

    fun processTranscript(transcript: String, existingDraft: String = "") {
        // 1) instant local pipeline: clean + convert + auto-correct (no network wait)
        val localJson = engine.processVoiceLocal(transcript, existingDraft)
        val emit = { onResultJson(localJson) }
        if (Looper.myLooper() == Looper.getMainLooper()) emit() else mainHandler.post(emit)

        // 2) optional cloud double-check
        val localRes = try {
            JSONObject(localJson)
        } catch (_: Throwable) {
            return
        }
        if (localRes.optBoolean("blocked", false)) return
        val s = settings()
        if (s.optString("gemini_api_key", "").isBlank()) return

        val outputMode = s.optString("output_mode", "auto")
        val cmd = localRes.optJSONObject("intent")?.optString("command", "") ?: ""
        val isPureCommand = localRes.optString("ime_action", "").startsWith("CMD:") &&
            !localRes.optString("ime_action", "").startsWith("CMD:SEND_TEXT:")
        if (isPureCommand) return
        val needsCloudAi = outputMode == "refine" || outputMode == "translate" ||
            cmd == "refine" || cmd == "translate_en" || cmd == "translate_bn" ||
            s.optBoolean("cloud_fix", true)
        if (!needsCloudAi) return

        val committedText = localRes.optString("processed_text", "").trim()
        if (committedText.isEmpty()) return

        executor.execute {
            val task = engine.buildGeminiPipelineTask(transcript)
            if (task.isEmpty()) return@execute
            val resp = executeHttpTask(task, readTimeoutMs = 15_000)
            val raw = resp.body ?: return@execute
            val upgradedJson = engine.applyGeminiPipelineResponse(transcript, raw, existingDraft)
            val upgradedText = try {
                JSONObject(upgradedJson).optString("processed_text", "").trim()
            } catch (_: Throwable) {
                ""
            }
            if (upgradedText.isNotEmpty() && upgradedText != committedText) {
                mainHandler.post { onCloudUpgrade(committedText, upgradedJson) }
            }
        }
    }

    private class HttpResp(val code: Int, val body: String?)

    private fun executeHttpTask(taskJson: String, readTimeoutMs: Int): HttpResp {
        return try {
            val obj = JSONObject(taskJson)
            val url = URL(obj.getString("url"))
            val body = obj.getString("body_json")
            val key = obj.optString("api_key", "")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 8_000
                readTimeout = readTimeoutMs
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                if (key.isNotEmpty()) setRequestProperty("x-goog-api-key", key)
            }
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(body) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }
            conn.disconnect()
            HttpResp(code, if (code in 200..299) text else null)
        } catch (_: Throwable) {
            HttpResp(0, null)
        }
    }

    private fun wrapWav(pcm: ByteArray, sampleRate: Int, channels: Int, bitsPerSample: Int): ByteArray {
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val dataLen = pcm.size
        val out = ByteArrayOutputStream(44 + dataLen)

        fun writeIntLE(v: Int) {
            out.write(v and 0xFF)
            out.write((v shr 8) and 0xFF)
            out.write((v shr 16) and 0xFF)
            out.write((v shr 24) and 0xFF)
        }
        fun writeShortLE(v: Int) {
            out.write(v and 0xFF)
            out.write((v shr 8) and 0xFF)
        }

        out.write("RIFF".toByteArray())
        writeIntLE(36 + dataLen)
        out.write("WAVE".toByteArray())
        out.write("fmt ".toByteArray())
        writeIntLE(16)
        writeShortLE(1)
        writeShortLE(channels)
        writeIntLE(sampleRate)
        writeIntLE(byteRate)
        writeShortLE(channels * bitsPerSample / 8)
        writeShortLE(bitsPerSample)
        out.write("data".toByteArray())
        writeIntLE(dataLen)
        out.write(pcm)
        return out.toByteArray()
    }

    fun release() {
        recording = false
        userStopped = true
        session++
        mainHandler.post {
            try {
                speechRecognizer?.destroy()
            } catch (_: Throwable) {
            }
            speechRecognizer = null
        }
        executor.shutdownNow()
    }
}
