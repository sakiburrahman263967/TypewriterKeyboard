package com.example.twkb

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Vellum companion Settings screen:
 * - Styled end-to-end in Typewriter Cream + Red Accent Neumorphism (Light, Dark & System adaptive)
 * - 100% English UI
 * - Automatically requests Microphone permission and suggests enabling/switching to Vellum on launch.
 */
class SettingsActivity : Activity() {

    private val prefs by lazy { getSharedPreferences("twkb", Context.MODE_PRIVATE) }
    private var engine: KbEngine? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    private var pal: NeumorphicTheme.Palette? = null
    private var statusBadge: TextView? = null
    private var micPermissionBtn: View? = null

    private var autoMicPrompted = false
    private var autoKeyboardSuggested = false
    private var waitingForImeEnable = false
    private var pendingSwitchPicker = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        var nativeError: String? = null
        try {
            val eng = KbEngine()
            prefs.getString("voice_settings", null)?.let {
                if (it.isNotBlank()) eng.setVoiceSettingsJson(it)
            }
            // layouts are needed to list the languages of the language key
            assets.list("layouts")?.sorted()?.forEach { n ->
                eng.addLayout(assets.open("layouts/$n").bufferedReader().use { it.readText() })
            }
            engine = eng
        } catch (t: Throwable) {
            nativeError = t.message ?: t.javaClass.simpleName
        }

        val palette = NeumorphicTheme.paletteFor(this)
        pal = palette

        val d = resources.displayMetrics.density
        val pad = (14 * d).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            setPadding(pad, pad, pad, pad)
        }

        // --- Hero Header Card ---
        val heroCard = NeumorphicTheme.raisedCard(this, palette).apply {
            val headerRow = LinearLayout(this@SettingsActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            headerRow.addView(NeumorphicTheme.miniKeyBadge(this@SettingsActivity, palette, "V", 32f).apply {
                (layoutParams as LinearLayout.LayoutParams).rightMargin = (12 * d).toInt()
            })
            val titleCol = LinearLayout(this@SettingsActivity).apply {
                orientation = LinearLayout.VERTICAL
            }
            titleCol.addView(TextView(this@SettingsActivity).apply {
                text = "Vellum"
                textSize = 22f
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                setTextColor(palette.primaryText)
            })
            titleCol.addView(TextView(this@SettingsActivity).apply {
                text = "Typewriter Keyboard · Instant Voice & Rust Engine"
                textSize = 12.5f
                setTextColor(palette.secondaryText)
            })
            headerRow.addView(titleCol)
            addView(headerRow)
        }
        root.addView(heroCard)

        if (nativeError != null) {
            val errCard = NeumorphicTheme.raisedCard(this, palette)
            errCard.addView(NeumorphicTheme.sectionHeader(this, palette, "Engine Notice"))
            errCard.addView(TextView(this).apply {
                text = "Native Rust engine could not load ($nativeError). Basic keyboard setup remains available."
                textSize = 13f
                setTextColor(palette.accent)
            })
            root.addView(errCard)
        }

        // --- Section 1: Keyboard Setup ---
        val setupCard = NeumorphicTheme.raisedCard(this, palette)
        setupCard.addView(NeumorphicTheme.sectionHeader(this, palette, "Keyboard Setup"))

        val badge = TextView(this).apply {
            textSize = 13f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setPadding((2 * d).toInt(), 0, 0, (8 * d).toInt())
        }
        statusBadge = badge
        setupCard.addView(badge)

        setupCard.addView(NeumorphicTheme.neuButton(this, palette, "1. Enable Vellum Keyboard", primaryAccent = true) {
            waitingForImeEnable = true
            try {
                startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
            } catch (_: Throwable) {
                Toast.makeText(this, "Open Android Language & Input settings manually", Toast.LENGTH_SHORT).show()
            }
        })
        setupCard.addView(NeumorphicTheme.neuButton(this, palette, "2. Switch Active Keyboard") {
            openKeyboardPicker()
        })

        val micBtn = NeumorphicTheme.neuButton(this, palette, "3. Allow Microphone Access") {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_MIC)
        }
        micPermissionBtn = micBtn
        setupCard.addView(micBtn)
        root.addView(setupCard)

        // --- Section 2: Typewriter Sound ---
        val soundCard = NeumorphicTheme.raisedCard(this, palette)
        soundCard.addView(NeumorphicTheme.sectionHeader(this, palette, "Typewriter Sound"))
        soundCard.addView(
            NeumorphicTheme.neuSwitchRow(
                context = this,
                pal = palette,
                title = "Mechanical Key Sounds",
                subtitle = "Classic typewriter strike & carriage audio",
                initialChecked = prefs.getBoolean("sound", true)
            ) { on ->
                prefs.edit().putBoolean("sound", on).apply()
            }
        )
        soundCard.addView(NeumorphicTheme.fieldLabel(this, palette, "Sound Volume"))
        soundCard.addView(
            NeumorphicTheme.neuSeekBar(
                context = this,
                pal = palette,
                initialProgress = (prefs.getFloat("volume", 0.8f) * 100).toInt()
            ) { p ->
                prefs.edit().putFloat("volume", p / 100f).apply()
            }
        )
        root.addView(soundCard)

        // --- Keyboard size, layout & feel ---
        val kp = Prefs(this)
        fun prefSwitch(card: LinearLayout, title: String, sub: String, initial: Boolean, set: (Boolean) -> Unit) {
            card.addView(
                NeumorphicTheme.neuSwitchRow(
                    context = this, pal = palette, title = title, subtitle = sub, initialChecked = initial,
                ) { on -> set(on) }
            )
        }
        val sizeCard = NeumorphicTheme.raisedCard(this, palette)
        sizeCard.addView(NeumorphicTheme.sectionHeader(this, palette, "Keyboard Size & Feel"))
        val sizeLabel = NeumorphicTheme.fieldLabel(this, palette, "Key height: ${kp.keyHeightPct}%  (70% - 140%)")
        sizeCard.addView(sizeLabel)
        sizeCard.addView(
            NeumorphicTheme.neuSeekBar(this, palette, ((kp.keyHeightPct - 70) * 100) / 70) { p ->
                val pct = 70 + p * 70 / 100
                kp.keyHeightPct = pct
                sizeLabel.text = "Key height: $pct%  (70% - 140%)"
            }
        )
        sizeCard.addView(NeumorphicTheme.fieldLabel(this, palette, "One-handed mode (off / left / right)"))
        sizeCard.addView(NeumorphicTheme.neuSpinner(this, palette, listOf("off", "left", "right"), kp.oneHand) { kp.oneHand = it })
        sizeCard.addView(NeumorphicTheme.fieldLabel(this, palette, "Theme (system / light / dark)"))
        sizeCard.addView(NeumorphicTheme.neuSpinner(this, palette, listOf("system", "light", "dark"), kp.theme) { kp.theme = it })
        // which languages the language key cycles through
        sizeCard.addView(NeumorphicTheme.fieldLabel(this, palette, "Languages on the language key"))
        try {
            val layouts = org.json.JSONArray(engine?.layoutsJson() ?: "[]")
            for (i in 0 until layouts.length()) {
                val lo = layouts.getJSONObject(i)
                val id = lo.optString("id")
                prefSwitch(sizeCard, lo.optString("name"), "Show in the language cycle", id !in kp.skippedLayouts) { on ->
                    val cur = kp.skippedLayouts.toMutableSet()
                    if (on) cur.remove(id) else cur.add(id)
                    // keep at least one language enabled
                    if (cur.size < layouts.length()) kp.skippedLayouts = cur
                }
            }
        } catch (_: Throwable) {
        }
        prefSwitch(sizeCard, "Number Row", "Show 1-0 above the letters", kp.showNumberRow) { kp.showNumberRow = it }
        prefSwitch(sizeCard, "Typewriter Bar", "Hide it to make the keyboard shorter", kp.showCarriage) { kp.showCarriage = it }
        prefSwitch(sizeCard, "Key Preview", "Bubble above the key you press", kp.keyPreview) { kp.keyPreview = it }
        prefSwitch(sizeCard, "Vibration", "Tiny buzz on every key", kp.haptic) { kp.haptic = it }
        prefSwitch(sizeCard, "Long-press Extra Characters", "Hold a key for accents & punctuation", kp.longPressAlts) { kp.longPressAlts = it }
        prefSwitch(sizeCard, "Space-bar Cursor Swipe", "Slide on the space bar to move the cursor", kp.spaceSwipeCursor) { kp.spaceSwipeCursor = it }
        prefSwitch(sizeCard, "Word Suggestions", "Suggestions & Banglish candidates above the keys", kp.suggestions) { kp.suggestions = it }
        root.addView(sizeCard)

        // --- Section 3: Voice & Auto-Correct (Rust Engine) ---
        val settingsObj = try {
            val raw = engine?.getVoiceSettingsJson() ?: prefs.getString("voice_settings", null) ?: "{}"
            JSONObject(raw)
        } catch (_: Throwable) {
            JSONObject()
        }

        fun saveSettings() {
            val json = settingsObj.toString()
            engine?.setVoiceSettingsJson(json)
            prefs.edit().putString("voice_settings", json).apply()
        }

        // --- Typing & auto-correct (all languages) ---
        fun voiceSwitch(card: LinearLayout, title: String, sub: String, key: String, def: Boolean) {
            card.addView(
                NeumorphicTheme.neuSwitchRow(
                    context = this, pal = palette, title = title, subtitle = sub,
                    initialChecked = settingsObj.optBoolean(key, def),
                ) { on ->
                    settingsObj.put(key, on)
                    saveSettings()
                }
            )
        }
        val typeCard = NeumorphicTheme.raisedCard(this, palette)
        typeCard.addView(NeumorphicTheme.sectionHeader(this, palette, "Typing & Auto-Correct (All Languages)"))
        voiceSwitch(typeCard, "Auto Punctuation", "Adds dari (\u0964), full stop or question mark at the end", "auto_punctuation", true)
        voiceSwitch(typeCard, "Auto Commas", "Hi, / \u09B9\u09CD\u09AF\u09BE\u0981, and before but / \u0995\u09BF\u09A8\u09CD\u09A4\u09C1", "auto_commas", true)
        voiceSwitch(typeCard, "Auto Capital Letters", "Capital at the start of English sentences", "auto_capitalize", true)
        voiceSwitch(typeCard, "Fix Typos", "teh \u2192 the, dont \u2192 don't ...", "fix_typos", true)
        voiceSwitch(typeCard, "Bangla Digits in Bangla Text", "5 \u2192 \u09EB inside Bangla sentences", "bangla_digits", true)
        voiceSwitch(typeCard, "Convert Typed Banglish", "Roman Bangla typed on the English keyboard becomes Bangla on send", "convert_typed_banglish", false)
        prefSwitch(typeCard, "Auto-Correct While Typing", "Soft fix of the line after you pause", kp.autoCorrectOnPause) { kp.autoCorrectOnPause = it }
        prefSwitch(typeCard, "Auto Capital on Keys", "Shift turns on by itself after . ? !", kp.autoCapitalize) { kp.autoCapitalize = it }
        prefSwitch(typeCard, "Double Space = Full Stop", "Tap space twice to end the sentence", kp.doubleSpacePeriod) { kp.doubleSpacePeriod = it }
        prefSwitch(typeCard, "Smart Punctuation", "Removes the space before , . ? !", kp.smartPunctuation) { kp.smartPunctuation = it }
        prefSwitch(typeCard, "Live Word Fix", "Fixes a typo the moment you press space", kp.liveWordFix) { kp.liveWordFix = it }
        root.addView(typeCard)

        val voiceCard = NeumorphicTheme.raisedCard(this, palette)
        voiceCard.addView(NeumorphicTheme.sectionHeader(this, palette, "Voice & Auto-Correct (Rust)"))

        voiceCard.addView(
            NeumorphicTheme.neuSwitchRow(
                context = this,
                pal = palette,
                title = "Auto-Correct Before Send",
                subtitle = "Cleans speech & typed lines in chat and text apps",
                initialChecked = settingsObj.optBoolean("auto_correct_before_send", true)
            ) { on ->
                settingsObj.put("auto_correct_before_send", on)
                saveSettings()
            }
        )

        voiceCard.addView(
            NeumorphicTheme.neuSwitchRow(
                context = this,
                pal = palette,
                title = "Fast Silence Auto-Stop",
                subtitle = "Stops mic automatically right after you pause speaking",
                initialChecked = settingsObj.optBoolean("background_auto_listen", true)
            ) { on ->
                settingsObj.put("background_auto_listen", on)
                saveSettings()
            }
        )

        voiceCard.addView(
            NeumorphicTheme.neuSwitchRow(
                context = this,
                pal = palette,
                title = "Context-Aware Error Fix",
                subtitle = "Resolves Bangla, Banglish & English intent from recent words",
                initialChecked = settingsObj.optBoolean("enable_context_fix", true)
            ) { on ->
                settingsObj.put("enable_context_fix", on)
                saveSettings()
            }
        )

        fun addNeuSpinner(label: String, key: String, options: List<String>) {
            voiceCard.addView(NeumorphicTheme.fieldLabel(this, palette, label))
            val current = settingsObj.optString(key, options.first())
            voiceCard.addView(NeumorphicTheme.neuSpinner(this, palette, options, current) { chosen ->
                settingsObj.put(key, chosen)
                saveSettings()
            })
        }

        addNeuSpinner("Language Mode", "language_mode", listOf("auto", "bangla", "english", "banglish"))
        addNeuSpinner("Output Mode", "output_mode", listOf("auto", "clean", "refine", "translate"))
        addNeuSpinner("Target Language", "target_language", listOf("en", "bn"))
        addNeuSpinner("Refinement Tone", "tone", listOf("polite", "formal", "friendly", "respectful"))
        addNeuSpinner("Recipient Relationship", "relationship", listOf("customer", "colleague", "boss", "friend", "family", "unknown"))

        addNeuSpinner("Voice Engine (system = phone, cloud = Gemini)", "stt_engine", listOf("system", "cloud"))
        voiceSwitch(voiceCard, "Use Gemini for Bangla Voice", "More accurate Bangla / Banglish dictation (needs the Gemini key)", "bangla_cloud", true)
        voiceSwitch(voiceCard, "AI Double-Check (Gemini)", "Re-checks every dictated sentence when a key is set", "cloud_fix", true)
        voiceSwitch(voiceCard, "Hands-free Dictation", "Keeps listening until you tap Stop", "continuous_dictation", false)
        voiceSwitch(voiceCard, "Prefer Offline Recognition", "Use the phone's offline language pack when available", "prefer_offline", false)
        voiceSwitch(voiceCard, "Spoken Punctuation", "Say comma, full stop, question mark, new line, \u09A6\u09BE\u0981\u09DC\u09BF", "spoken_punctuation", true)
        voiceSwitch(voiceCard, "Remove Filler Words", "Drops mane, asole, basically, you know...", "soft_fillers", true)
        voiceSwitch(voiceCard, "Voice Commands", "Say send, clear, delete last, new line, undo", "voice_commands", true)
        voiceSwitch(voiceCard, "Safety Filter", "Blocks dictation of harmful or private data dumps", "safety_filter", true)
        val silenceMs = settingsObj.optInt("silence_ms", 1400).coerceIn(700, 4000)
        val silenceLabel = NeumorphicTheme.fieldLabel(this, palette, "Wait after you stop talking: ${silenceMs} ms")
        voiceCard.addView(silenceLabel)
        voiceCard.addView(
            NeumorphicTheme.neuSeekBar(this, palette, ((silenceMs - 700) * 100) / 3300) { p ->
                val ms = 700 + p * 3300 / 100
                settingsObj.put("silence_ms", ms)
                saveSettings()
                silenceLabel.text = "Wait after you stop talking: $ms ms"
            }
        )

        voiceCard.addView(NeumorphicTheme.fieldLabel(this, palette, "Custom Vocabulary (comma-separated)"))
        val vocabArr = settingsObj.optJSONArray("custom_vocabulary") ?: JSONArray()
        val vocabJoined = (0 until vocabArr.length()).joinToString(", ") { i ->
            vocabArr.optString(i, "")
        }.trim()
        val vocabInput = EditText(this).apply {
            setText(vocabJoined)
            hint = "Vellum, Webix Solution, Tanvir, Mirpur 12, Gulshan 2"
        }
        voiceCard.addView(NeumorphicTheme.neuInsetField(this, palette, vocabInput))

        voiceCard.addView(NeumorphicTheme.fieldLabel(this, palette, "Gemini API Key (Optional — Offline Rust works without key)"))
        val apiKeyInput = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(settingsObj.optString("gemini_api_key", ""))
            hint = "AIza..."
        }
        voiceCard.addView(NeumorphicTheme.neuInsetField(this, palette, apiKeyInput))

        voiceCard.addView(NeumorphicTheme.fieldLabel(this, palette, "Gemini text model (fixes & refine)"))
        val textModelInput = EditText(this).apply {
            setText(settingsObj.optString("gemini_model", "gemini-3.5-flash-lite"))
            hint = "gemini-3.5-flash-lite"
        }
        voiceCard.addView(NeumorphicTheme.neuInsetField(this, palette, textModelInput))
        voiceCard.addView(NeumorphicTheme.fieldLabel(this, palette, "Gemini speech model (cloud voice)"))
        val sttModelInput = EditText(this).apply {
            setText(settingsObj.optString("transcribe_model", "gemini-3.5-transcribe"))
            hint = "gemini-3.5-transcribe"
        }
        voiceCard.addView(NeumorphicTheme.neuInsetField(this, palette, sttModelInput))

        voiceCard.addView(NeumorphicTheme.neuButton(this, palette, "Save Vocabulary & API Key") {
            val terms = vocabInput.text.toString()
                .split(",")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            settingsObj.put("custom_vocabulary", JSONArray(terms))
            settingsObj.put("gemini_api_key", apiKeyInput.text.toString().trim())
            settingsObj.put("gemini_model", textModelInput.text.toString().trim().ifEmpty { "gemini-3.5-flash-lite" })
            settingsObj.put("transcribe_model", sttModelInput.text.toString().trim().ifEmpty { "gemini-3.5-transcribe" })
            saveSettings()
            Toast.makeText(this, "Saved to Rust engine", Toast.LENGTH_SHORT).show()
        })
        voiceCard.addView(NeumorphicTheme.neuButton(this, palette, "Test Gemini Connection") {
            val eng = engine
            val task = eng?.buildGeminiPipelineTask("hello") ?: ""
            if (task.isEmpty()) {
                Toast.makeText(this, "Save your Gemini API key first", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "Testing...", Toast.LENGTH_SHORT).show()
                Thread {
                    val msg = probeGemini(task)
                    runOnUiThread { Toast.makeText(this, msg, Toast.LENGTH_LONG).show() }
                }.start()
            }
        })
        root.addView(voiceCard)

        // --- Section 4: Live Rust Auto-Correct Test ---
        val testCard = NeumorphicTheme.raisedCard(this, palette)
        testCard.addView(NeumorphicTheme.sectionHeader(this, palette, "Live Rust Auto-Correct Test"))
        val testInput = EditText(this).apply {
            hint = "Type or dictate a sample phrase (e.g. bhai parcel ta kal pathay dimu)"
        }
        val testOutput = TextView(this).apply {
            textSize = 13.5f
            setTextColor(palette.secondaryText)
            setPadding((4 * d).toInt(), (8 * d).toInt(), (4 * d).toInt(), (4 * d).toInt())
        }

        fun runLocalTest(input: String) {
            if (input.isBlank()) {
                testOutput.text = ""
                return
            }
            val eng = engine
            if (eng == null) {
                testOutput.text = "Native Rust engine unavailable"
                return
            }
            val json = eng.processVoiceLocal(input, "")
            val res = JSONObject(json)
            val intent = res.optJSONObject("intent")
            val processed = res.optString("processed_text", "")
            val lang = intent?.optString("detected_language", "") ?: ""
            val action = intent?.optString("action", "") ?: ""
            testOutput.text = "Output: $processed\nDetected: $lang · Action: $action"
        }

        var testPending: Runnable? = null
        testInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                testPending?.let { mainHandler.removeCallbacks(it) }
                if (!settingsObj.optBoolean("auto_correct_before_send", true)) return
                val text = s?.toString().orEmpty()
                if (text.trim().length < 4) return
                val r = Runnable { runLocalTest(text) }
                testPending = r
                mainHandler.postDelayed(r, 900)
            }
        })

        testCard.addView(NeumorphicTheme.neuInsetField(this, palette, testInput))
        testCard.addView(NeumorphicTheme.neuButton(this, palette, "Test Auto-Correct Now") {
            runLocalTest(testInput.text.toString())
        })
        testCard.addView(testOutput)
        root.addView(testCard)

        // --- Section 5: Languages & Layouts ---
        val langCard = NeumorphicTheme.raisedCard(this, palette)
        langCard.addView(NeumorphicTheme.sectionHeader(this, palette, "Languages & Layouts"))
        langCard.addView(NeumorphicTheme.neuButton(this, palette, "Install Languages Online", primaryAccent = true) {
            OnlineLayoutInstaller.showDialog(this, settingsObj.optString("gemini_api_key", ""))
        })
        langCard.addView(NeumorphicTheme.neuButton(this, palette, "Import Custom Layout (.json)") {
            pickLayout()
        })
        root.addView(langCard)

        // --- Section 6: About / Credits (at the very bottom) ---
        root.addView(AboutCreditsSection.create(this))

        val scroll = ScrollView(this).apply {
            setBackgroundColor(palette.screenBg)
            addView(root)
        }
        setContentView(scroll)

        // Apply system bar styling strictly AFTER setContentView so DecorView is initialized
        NeumorphicTheme.applySystemBars(this, palette)

        refreshSetupStatus()
        runLaunchAutoOnboarding()
    }

    override fun onResume() {
        super.onResume()
        refreshSetupStatus()
        if (waitingForImeEnable) {
            waitingForImeEnable = false
            if (isVellumEnabled() && !isVellumSelected()) {
                pendingSwitchPicker = true
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            refreshSetupStatus()
            if (pendingSwitchPicker) {
                pendingSwitchPicker = false
                mainHandler.postDelayed({
                    if (!isFinishing && !isDestroyed && !isVellumSelected()) {
                        openKeyboardPicker()
                    }
                }, 220L)
            }
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refreshSetupStatus()
        if (requestCode == REQ_MIC) {
            suggestKeyboardSetupIfNeeded()
        }
    }

    private fun runLaunchAutoOnboarding() {
        val micGranted = checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (!micGranted && !autoMicPrompted) {
            autoMicPrompted = true
            mainHandler.postDelayed({
                if (!isFinishing && !isDestroyed) {
                    try {
                        requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_MIC)
                    } catch (_: Throwable) {
                    }
                }
            }, 300L)
            return
        }
        suggestKeyboardSetupIfNeeded()
    }

    /** POSTs a prepared Gemini task and returns a human-readable result (for the connection test). */
    private fun probeGemini(taskJson: String): String {
        return try {
            val obj = JSONObject(taskJson)
            val conn = (java.net.URL(obj.getString("url")).openConnection() as java.net.HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 8000
                readTimeout = 15000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                val key = obj.optString("api_key", "")
                if (key.isNotEmpty()) setRequestProperty("x-goog-api-key", key)
            }
            java.io.OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(obj.getString("body_json")) }
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            conn.disconnect()
            when {
                code in 200..299 -> "Gemini connected (OK)"
                code == 400 || code == 401 || code == 403 -> "Key rejected ($code). Check the API key."
                code == 404 -> "Model not found (404). Check the model name."
                code == 429 -> "Rate limit reached (429). Try again later."
                else -> "Gemini error $code: " + body.take(120)
            }
        } catch (t: Throwable) {
            "No connection: " + (t.message ?: t.javaClass.simpleName)
        }
    }

    private fun isVellumEnabled(): Boolean {
        return try {
            val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
            imm.enabledInputMethodList.any { it.packageName == packageName }
        } catch (_: Throwable) {
            false
        }
    }

    private fun isVellumSelected(): Boolean {
        val currentDefault = try {
            Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD).orEmpty()
        } catch (_: Throwable) {
            ""
        }
        return currentDefault.startsWith("$packageName/")
    }

    private fun openKeyboardPicker() {
        try {
            val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
            imm.showInputMethodPicker()
            Toast.makeText(this, "Choose Vellum as your active keyboard", Toast.LENGTH_SHORT).show()
        } catch (_: Throwable) {
        }
    }

    private fun suggestKeyboardSetupIfNeeded() {
        if (autoKeyboardSuggested || isFinishing || isDestroyed) return
        val enabled = isVellumEnabled()
        val selected = isVellumSelected()
        if (enabled && selected) return

        autoKeyboardSuggested = true
        mainHandler.postDelayed({
            if (isFinishing || isDestroyed) return@postDelayed
            try {
                if (!isVellumEnabled()) {
                    AlertDialog.Builder(this)
                        .setTitle("Enable Vellum Keyboard")
                        .setMessage("Turn on Vellum in System Keyboard Settings to start typing and using instant voice input.")
                        .setPositiveButton("Enable Now") { _, _ ->
                            waitingForImeEnable = true
                            try {
                                startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
                            } catch (_: Throwable) {
                            }
                        }
                        .setNegativeButton("Later", null)
                        .show()
                } else if (!isVellumSelected()) {
                    AlertDialog.Builder(this)
                        .setTitle("Switch to Vellum Keyboard")
                        .setMessage("Vellum is enabled! Switch your active keyboard to Vellum now.")
                        .setPositiveButton("Switch Now") { _, _ ->
                            openKeyboardPicker()
                        }
                        .setNegativeButton("Later", null)
                        .show()
                }
            } catch (_: Throwable) {
            }
        }, 380L)
    }

    private fun refreshSetupStatus() {
        val palette = pal ?: return
        val micGranted = checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        micPermissionBtn?.visibility = if (micGranted) View.GONE else View.VISIBLE

        val enabled = isVellumEnabled()
        val selected = isVellumSelected()
        statusBadge?.apply {
            when {
                enabled && selected -> {
                    text = "Status: Vellum is active & ready ✓"
                    setTextColor(palette.secondaryText)
                }
                enabled -> {
                    text = "Status: Enabled — Switch active keyboard to Vellum"
                    setTextColor(palette.accent)
                }
                else -> {
                    text = "Status: Not enabled yet — Enable Vellum below"
                    setTextColor(palette.accent)
                }
            }
        }
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        engine?.destroy()
        engine = null
        super.onDestroy()
    }

    private fun pickLayout() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        try {
            startActivityForResult(i, REQ_IMPORT)
        } catch (_: Throwable) {
            Toast.makeText(this, "No file picker available", Toast.LENGTH_SHORT).show()
        }
    }

    @Deprecated("Fine for a compact settings screen")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_IMPORT && resultCode == RESULT_OK) {
            data?.data?.let { importLayout(it) }
        }
    }

    private fun importLayout(uri: Uri) {
        val text = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
        if (text == null) {
            Toast.makeText(this, "Could not read file", Toast.LENGTH_SHORT).show()
            return
        }
        val ok = try {
            val probe = KbEngine()
            val added = probe.addLayout(text) >= 0
            probe.destroy()
            added
        } catch (_: Throwable) {
            false
        }
        if (!ok) {
            Toast.makeText(this, "Invalid layout file (missing base layer)", Toast.LENGTH_LONG).show()
            return
        }
        val dir = File(filesDir, "layouts").apply { mkdirs() }
        File(dir, "imported_${System.currentTimeMillis()}.json").writeText(text)
        Toast.makeText(this, "Layout added! Tap the globe key on the keyboard to switch.", Toast.LENGTH_LONG).show()
    }

    companion object {
        private const val REQ_IMPORT = 42
        private const val REQ_MIC = 43
    }
}
