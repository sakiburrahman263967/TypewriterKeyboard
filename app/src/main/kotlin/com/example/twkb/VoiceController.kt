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
 * Thin Android audio capture + TLS HTTP helper for the Rust VoiceWriter core.
 * Supports:
 * 1) Direct PCM AudioRecord -> WAV + Gemini transcription (when API key is set) with RMS silence auto-stop.
 * 2) Android SpeechRecognizer fallback when offline / no API key is configured.
 * 3) Executing Rust-built Gemini HTTP tasks via HttpsURLConnection.
 */
class VoiceController(
    private val context: Context,
    private val engine: KbEngine,
    private val onLevel: (Float) -> Unit,
    private val onStatus: (String) -> Unit,
    private val onResultJson: (String) -> Unit,
    private val onRecordingChanged: (Boolean) -> Unit,
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()

    @Volatile
    private var recording = false
    private var audioRecord: AudioRecord? = null
    private var speechRecognizer: SpeechRecognizer? = null

    fun isRecording(): Boolean = recording

    fun hasMicPermission(): Boolean {
        return context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
    }

    fun startCapture(autoStopOnSilence: Boolean, useCloudTranscribe: Boolean, existingDraft: String) {
        if (recording) {
            stopCapture()
            return
        }
        if (!hasMicPermission()) {
            onStatus("Mic permission needed in Settings")
            return
        }

        if (useCloudTranscribe) {
            startPcmCapture(autoStopOnSilence, existingDraft)
        } else {
            startSystemSpeechCapture(existingDraft)
        }
    }

    fun stopCapture() {
        recording = false
        mainHandler.post {
            speechRecognizer?.stopListening()
            onRecordingChanged(false)
            onLevel(0f)
        }
    }

    private fun startSystemSpeechCapture(existingDraft: String) {
        mainHandler.post {
            if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                startPcmCapture(true, existingDraft)
                return@post
            }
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
                        onStatus("Auto-correcting...")
                    }
                    override fun onError(error: Int) {
                        recording = false
                        onRecordingChanged(false)
                        onLevel(0f)
                        onStatus("Voice ready")
                    }
                    override fun onResults(results: Bundle?) {
                        recording = false
                        onRecordingChanged(false)
                        onLevel(0f)
                        val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val text = list?.firstOrNull()?.trim().orEmpty()
                        if (text.isNotEmpty()) {
                            processTranscript(text, existingDraft)
                        } else {
                            onStatus("Voice ready")
                        }
                    }
                    override fun onPartialResults(partialResults: Bundle?) {
                        val list = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val partial = list?.firstOrNull()?.trim().orEmpty()
                        if (partial.isNotEmpty()) {
                            onStatus(partial.take(26))
                        }
                    }
                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })

                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                }
                rec.startListening(intent)
            } catch (_: Throwable) {
                recording = false
                onRecordingChanged(false)
                onStatus("Voice ready")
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
                startSystemSpeechCapture(existingDraft)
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
                                if (norm > 0.08f) {
                                    hasSpoken = true
                                    silenceStartMs = 0L
                                } else if (hasSpoken) {
                                    if (silenceStartMs == 0L) silenceStartMs = now
                                    if (now - silenceStartMs > 1800L) {
                                        recording = false
                                    }
                                } else if (now - startMs > 8000L) {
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
                if (pcm.size > 3200) {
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
        mainHandler.post { onStatus("Auto-correcting...") }
        executor.execute {
            val geminiTask = engine.buildGeminiPipelineTask(transcript)
            val resultJson = if (geminiTask.isNotEmpty()) {
                val rawResp = executeHttpTask(geminiTask)
                if (rawResp != null) {
                    engine.applyGeminiPipelineResponse(transcript, rawResp, existingDraft)
                } else {
                    engine.processVoiceLocal(transcript, existingDraft)
                }
            } else {
                engine.processVoiceLocal(transcript, existingDraft)
            }

            mainHandler.post {
                onResultJson(resultJson)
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
                connectTimeout = 12_000
                readTimeout = 20_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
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
