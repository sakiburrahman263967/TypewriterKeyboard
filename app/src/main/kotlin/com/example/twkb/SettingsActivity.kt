package com.example.twkb

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Companion setup & Vellum Voice configuration screen:
 * - Enable/Select Vellum Keyboard & request Microphone permission
 * - Configure Rust VoiceWriter settings (Auto-Correct Before Send, Language, Output Mode, Tone, Relationship, Vocabulary, optional Gemini API key)
 * - Live test chat & voice auto-correction powered directly by the Rust core
 */
class SettingsActivity : Activity() {

    private val prefs by lazy { getSharedPreferences("twkb", Context.MODE_PRIVATE) }
    private lateinit var engine: KbEngine
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        engine = KbEngine()
        prefs.getString("voice_settings", null)?.let {
            if (it.isNotBlank()) engine.setVoiceSettingsJson(it)
        }

        val d = resources.displayMetrics.density
        val pad = (18 * d).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }

        fun title(s: String) = TextView(this).apply {
            text = s
            textSize = 20f
            setPadding(0, (10 * d).toInt(), 0, (6 * d).toInt())
        }

        fun subtitle(s: String) = TextView(this).apply {
            text = s
            textSize = 13f
            setPadding(0, (4 * d).toInt(), 0, (6 * d).toInt())
        }

        fun button(s: String, onClick: () -> Unit) = Button(this).apply {
            text = s
            setOnClickListener { onClick() }
        }

        root.addView(title("Vellum · Voice & Typewriter"))
        root.addView(button("1. কিবোর্ড চালু করুন (Enable Keyboard)") {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        })
        root.addView(button("2. কিবোর্ড বেছে নিন (Select Keyboard)") {
            (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
        })

        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            root.addView(button("3. মাইক্রোফোন পারমিশন দিন (Allow Mic)") {
                requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_MIC)
            })
        }

        // --- Sound Settings ---
        root.addView(title("টাইপরাইটার সাউন্ড"))
        root.addView(Switch(this).apply {
            text = "টাইপরাইটারের আওয়াজ"
            isChecked = prefs.getBoolean("sound", true)
            setOnCheckedChangeListener { _, on -> prefs.edit().putBoolean("sound", on).apply() }
        })
        root.addView(subtitle("ভলিউম"))
        root.addView(SeekBar(this).apply {
            max = 100
            progress = (prefs.getFloat("volume", 0.8f) * 100).toInt()
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    prefs.edit().putFloat("volume", p / 100f).apply()
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        })

        // --- Vellum Voice Engine (Rust) Settings ---
        val settingsObj = JSONObject(engine.getVoiceSettingsJson())

        fun saveSettings() {
            val json = settingsObj.toString()
            engine.setVoiceSettingsJson(json)
            prefs.edit().putString("voice_settings", json).apply()
        }

        root.addView(title("Vellum Voice Engine (Rust)"))

        root.addView(Switch(this).apply {
            text = "Auto-Correct Before Send (Chat & Typing)"
            isChecked = settingsObj.optBoolean("auto_correct_before_send", true)
            setOnCheckedChangeListener { _, on ->
                settingsObj.put("auto_correct_before_send", on)
                saveSettings()
            }
        })

        root.addView(Switch(this).apply {
            text = "Background Voice Auto-Stop on Pause"
            isChecked = settingsObj.optBoolean("background_auto_listen", true)
            setOnCheckedChangeListener { _, on ->
                settingsObj.put("background_auto_listen", on)
                saveSettings()
            }
        })

        root.addView(Switch(this).apply {
            text = "Context-Aware Error Fix"
            isChecked = settingsObj.optBoolean("enable_context_fix", true)
            setOnCheckedChangeListener { _, on ->
                settingsObj.put("enable_context_fix", on)
                saveSettings()
            }
        })

        fun addSpinner(label: String, key: String, options: List<String>) {
            root.addView(subtitle(label))
            val spinner = Spinner(this)
            spinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, options)
            val current = settingsObj.optString(key, options.first())
            val idx = options.indexOf(current).coerceAtLeast(0)
            spinner.setSelection(idx)
            spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(p0: AdapterView<*>?, p1: View?, pos: Int, p3: Long) {
                    settingsObj.put(key, options[pos])
                    saveSettings()
                }
                override fun onNothingSelected(p0: AdapterView<*>?) {}
            }
            root.addView(spinner)
        }

        addSpinner("Language Mode", "language_mode", listOf("auto", "bangla", "english", "banglish"))
        addSpinner("Output Mode", "output_mode", listOf("auto", "clean", "refine", "translate"))
        addSpinner("Target Language", "target_language", listOf("en", "bn"))
        addSpinner("Refinement Tone", "tone", listOf("polite", "formal", "friendly", "respectful"))
        addSpinner("Recipient Relationship", "relationship", listOf("customer", "colleague", "boss", "friend", "family", "unknown"))

        root.addView(subtitle("Custom Vocabulary (comma-separated)"))
        val vocabArr = settingsObj.optJSONArray("custom_vocabulary") ?: JSONArray()
        val vocabJoined = (0 until vocabArr.length()).joinToString(", ") { vocabArr.getString(it) }
        val vocabInput = EditText(this).apply {
            setText(vocabJoined)
            hint = "Webix Solution, Tanvir, Mirpur 12, Gulshan 2, COD"
        }
        root.addView(vocabInput)

        root.addView(subtitle("Gemini API Key (Optional — Offline Rust works without key)"))
        val apiKeyInput = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(settingsObj.optString("gemini_api_key", ""))
            hint = "AIza..."
        }
        root.addView(apiKeyInput)

        root.addView(button("Save Vocabulary & Key") {
            val terms = vocabInput.text.toString()
                .split(",")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            settingsObj.put("custom_vocabulary", JSONArray(terms))
            settingsObj.put("gemini_api_key", apiKeyInput.text.toString().trim())
            saveSettings()
            Toast.makeText(this, "Saved to Rust engine", Toast.LENGTH_SHORT).show()
        })

        // --- Live Rust Auto-Correct Test Box ---
        root.addView(title("লাইভ টেস্ট (Auto-Correct Before Send)"))
        val testInput = EditText(this).apply {
            hint = "এখানে টাইপ বা ভয়েস দিন (যেমন: bhai parcel ta kal pathay dimu)"
        }
        val testOutput = TextView(this).apply {
            textSize = 14f
            setPadding(0, (8 * d).toInt(), 0, (12 * d).toInt())
        }

        fun runLocalTest(input: String) {
            if (input.isBlank()) {
                testOutput.text = ""
                return
            }
            val json = engine.processVoiceLocal(input, "")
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
                mainHandler.postDelayed(r, 1100)
            }
        })

        root.addView(testInput)
        root.addView(button("Test Rust Auto-Correct Now") {
            runLocalTest(testInput.text.toString())
        })
        root.addView(testOutput)

        root.addView(button("নতুন ভাষার লেআউট (.json) ইমপোর্ট") { pickLayout() })

        root.addView(AboutCreditsSection.create(this))

        val scroll = ScrollView(this).apply { addView(root) }
        setContentView(scroll)
    }

    override fun onDestroy() {
        engine.destroy()
        super.onDestroy()
    }

    private fun pickLayout() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        startActivityForResult(i, REQ_IMPORT)
    }

    @Deprecated("Fine for a tiny settings screen")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_IMPORT && resultCode == RESULT_OK) {
            data?.data?.let { importLayout(it) }
        }
    }

    private fun importLayout(uri: Uri) {
        val text = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
        if (text == null) {
            Toast.makeText(this, "ফাইল পড়া যায়নি", Toast.LENGTH_SHORT).show()
            return
        }
        // Validate with the same Rust parser the keyboard uses.
        val probe = KbEngine()
        val ok = probe.addLayout(text) >= 0
        probe.destroy()
        if (!ok) {
            Toast.makeText(this, "লেআউট ফাইলটা ঠিক নেই (base layer লাগবে)", Toast.LENGTH_LONG).show()
            return
        }
        val dir = File(filesDir, "layouts").apply { mkdirs() }
        File(dir, "imported_${System.currentTimeMillis()}.json").writeText(text)
        Toast.makeText(this, "লেআউট যোগ হয়েছে। কিবোর্ডে 🌐 চাপলে পাবেন", Toast.LENGTH_LONG).show()
    }

    companion object {
        private const val REQ_IMPORT = 42
        private const val REQ_MIC = 43
    }
}
