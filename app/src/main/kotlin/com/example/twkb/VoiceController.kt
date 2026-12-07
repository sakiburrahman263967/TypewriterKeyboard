package com.example.twkb

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Base64
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import kotlin.math.sqrt

/**
 * Low-latency Android audio capture + Rust VoiceWriter controller.
 * - Prefers live streaming Android SpeechRecognizer (fast endpointing + real-time partial text).
 * - Commits pure Rust pipeline output synchronously (<1ms) with zero network wait.
 * - Falls back to PCM AudioRecord + Gemini only when system SpeechRecognizer is unavailable.
 * - Optionally refines/translates asynchronously in background when refine/translate mode is active.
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
    private var audioRecord: AudioRecord? = null
    private var speechRecognizer: SpeechRecognizer? = null
    private var lastPartialText = ""

    fun isRecording(): Boolean = recording

    fun hasMicPermission(): Boolean {
        return context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
    }

    fun startCapture(
        autoStopOnSilence: Boolean,
        useCloudTranscribe: Boolean,
        existingDraft: String,
        preferredLocale: String = "en-US",
    ) {
        if (recording) {
            stopCapture()
            return
        }
        if (!hasMicPermission()) {
            onStatus("Mic permission needed in Settings")
            return
        }

        lastPartialText = ""
        if (SpeechRecognizer.isRecognitionAvailable(context)) {
            startSystemSpeechCapture(existingDraft, preferredLocale, useCloudTranscribe, autoStopOnSilence)
        } else if (useCloudTranscribe) {
            startPcmCapture(autoStopOnSilence, existingDraft)
        } else {
            onStatus("Speech service unavailable")
        }
    }

    fun stopCapture() {
        recording = false
        mainHandler.post {
            try {
                speechRecognizer?.stopListening()
            } catch (_: Throwable) {
            }
            onRecordingChanged(false)
            onLevel(0f)
        }
    }

    private fun startSystemSpeechCapture(
        existingDraft: String,
        preferredLocale: String,
        fallbackToCloudPcm: Boolean,
        autoStopOnSilence: Boolean,
    ) {
        mainHandler.post {
            try {
                speechRecognizer?.destroy()
                val rec = SpeechRecognizer.createSpeechRecognizer(context)
                speechRecognizer = rec
                recording = true
                onRecordingChanged(true)
                onStatus("Listening...")

                rec.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {}
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {
                        val norm = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                        onLevel(norm)
                    }
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {
                        recording = false
                        onRecordingChanged(false)
                        onLevel(0f)
                    }
                    override fun onError(error: Int) {
                        recording = false
                        onRecordingChanged(false)
                        onLevel(0f)
                        val rescued = lastPartialText.trim()
                        lastPartialText = ""
                        if (rescued.isNotEmpty()) {
                            processTranscript(rescued, existingDraft)
                            return
                        }
                        if (fallbackToCloudPcm &&
                            (error == SpeechRecognizer.ERROR_NETWORK ||
                                error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT ||
                                error == SpeechRecognizer.ERROR_SERVER)
                        ) {
                            startPcmCapture(autoStopOnSilence, existingDraft)
                        } else {
                            onPartialText("")
                            onStatus("Voice ready")
                        }
                    }
                    override fun onResults(results: Bundle?) {
                        recording = false
                        onRecordingChanged(false)
                        onLevel(0f)
                        val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val text = list?.firstOrNull()?.trim().orEmpty().ifEmpty { lastPartialText.trim() }
                        lastPartialText = ""
                        if (text.isNotEmpty()) {
                            processTranscript(text, existingDraft)
                        } else {
                            onPartialText("")
                            onStatus("Voice ready")
                        }
                    }
                    override fun onPartialResults(partialResults: Bundle?) {
                        val list = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val partial = list?.firstOrNull()?.trim().orEmpty()
                        if (partial.isNotEmpty()) {
                            lastPartialText = partial
                            onPartialText(partial)
                            onStatus(partial.take(24))
                        }
                    }
                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })

                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, preferredLocale)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, preferredLocale)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 600L)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 450L)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 300L)
                }
                rec.startListening(intent)
            } catch (_: Throwable) {
                recording = false
                onRecordingChanged(false)
                if (fallbackToCloudPcm) {
                    startPcmCapture(autoStopOnSilence, existingDraft)
                } else {
                    onStatus("Voice ready")
                }
            }
        }
    }

    private fun startPcmCapture(autoStopOnSilence: Boolean, existingDraft: String) {
        val sampleRate = 16_000
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(3200)

        try {
            val ar = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2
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
                onStatus("Listening...")
            }

            executor.execute {
                val pcmOut = ByteArrayOutputStream()
                val buf = ShortArray(minBuf / 2)
                var hasSpoken = false
                var silenceStartMs = 0L
                val startMs = System.currentTimeMillis()

                try {
                    ar.startRecording()
                    while (recording) {
                        val read = ar.read(buf, 0, buf.size)
                        if (read > 0) {
                            var sumSq = 0.0
                            for (i in 0 until read) {
                                val s = buf[i]
                                sumSq += s.toDouble() * s.toDouble()
                                pcmOut.write(s.toInt() and 0xFF)
                                pcmOut.write((s.toInt() shr 8) and 0xFF)
                            }
                            val rms = sqrt(sumSq / read) / 32768.0
                            val norm = (rms * 7.5).toFloat().coerceIn(0f, 1f)
                            mainHandler.post { onLevel(norm) }

                            val now = System.currentTimeMillis()
                            if (autoStopOnSilence) {
                                if (norm > 0.06f) {
                                    hasSpoken = true
                                    silenceStartMs = 0L
                                } else if (hasSpoken) {
                                    if (silenceStartMs == 0L) silenceStartMs = now
                                    if (now - silenceStartMs > 700L) {
                                        recording = false
                                    }
                                } else if (now - startMs > 4500L) {
                                    recording = false
                                }
                            }
                        }
                    }
                } finally {
                    try {
                        ar.stop()
                    } catch (_: Throwable) {
                    }
                    ar.release()
                    audioRecord = null
                    mainHandler.post {
                        onRecordingChanged(false)
                        onLevel(0f)
                    }
                }

                val pcm = pcmOut.toByteArray()
                if (pcm.size > 2400) {
                    val wav = wrapWav(pcm, sampleRate, 1, 16)
                    val b64 = Base64.encodeToString(wav, Base64.NO_WRAP)
                    transcribeAndProcess(b64, "audio/wav", existingDraft)
                } else {
                    mainHandler.post { onStatus("Voice ready") }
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
        val taskJson = engine.buildGeminiTranscribeTask(audioBase64, mimeType)
        if (taskJson.isEmpty()) {
            mainHandler.post { onStatus("Offline STT ready") }
            return
        }
        val rawResp = executeHttpTask(taskJson)
        if (rawResp == null) {
            mainHandler.post { onStatus("Network error") }
            return
        }
        val transcript = engine.extractGeminiText(rawResp).trim()
        if (transcript.isEmpty()) {
            mainHandler.post { onStatus("No speech heard") }
            return
        }
        processTranscript(transcript, existingDraft)
    }

    fun processTranscript(transcript: String, existingDraft: String = "") {
        // 1) Synchronous pure-Rust pipeline (<1ms) commits immediately with zero network wait.
        val localJson = engine.processVoiceLocal(transcript, existingDraft)
        val emitInstant = {
            onResultJson(localJson)
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            emitInstant()
        } else {
            mainHandler.post(emitInstant)
        }

        // 2) Only invoke Gemini asynchronously when API key is set AND cloud refine/translate adds value.
        val localRes = try {
            JSONObject(localJson)
        } catch (_: Throwable) {
            return
        }
        if (localRes.optBoolean("blocked", false)) return

        val settingsObj = try {
            JSONObject(engine.getVoiceSettingsJson())
        } catch (_: Throwable) {
            return
        }
        val hasApiKey = settingsObj.optString("gemini_api_key", "").isNotBlank()
        if (!hasApiKey) return

        val outputMode = settingsObj.optString("output_mode", "auto")
        val cmd = localRes.optJSONObject("intent")?.optString("command", "") ?: ""
        val needsCloudAi = outputMode == "refine" ||
            outputMode == "translate" ||
            cmd == "refine" ||
            cmd == "translate_en" ||
            cmd == "translate_bn"
        if (!needsCloudAi) return

        val committedText = localRes.optString("processed_text", "").trim()
        if (committedText.isEmpty()) return

        executor.execute {
            val geminiTask = engine.buildGeminiPipelineTask(transcript)
            if (geminiTask.isEmpty()) return@execute
            val rawResp = executeHttpTask(geminiTask) ?: return@execute
            val upgradedJson = engine.applyGeminiPipelineResponse(transcript, rawResp, existingDraft)
            val upgradedText = try {
                JSONObject(upgradedJson).optString("processed_text", "").trim()
            } catch (_: Throwable) {
                ""
            }
            if (upgradedText.isNotEmpty() && upgradedText != committedText) {
                mainHandler.post {
                    onCloudUpgrade(committedText, upgradedJson)
                }
            }
        }
    }

    private fun executeHttpTask(taskJson: String): String? {
        return try {
            val obj = JSONObject(taskJson)
            val url = URL(obj.getString("url"))
            val body = obj.getString("body_json")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 6_000
                readTimeout = 10_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Connection", "Keep-Alive")
            }
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(body) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }
            conn.disconnect()
            if (code in 200..299) text else null
        } catch (_: Throwable) {
            null
        }
    }

    private fun wrapWav(pcm: ByteArray, sampleRate: Int, channels: Int, bitsPerSample: Int): ByteArray {
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val dataLen = pcm.size
        val totalLen = 36 + dataLen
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
        writeIntLE(totalLen)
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
        mainHandler.post {
            speechRecognizer?.destroy()
            speechRecognizer = null
        }
        executor.shutdownNow()
    }
}
