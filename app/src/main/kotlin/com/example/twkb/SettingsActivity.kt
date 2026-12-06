package com.example.twkb

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.io.File

/** Minimal setup screen: enable / pick the keyboard, sound settings, import a language layout. */
class SettingsActivity : Activity() {

    private val prefs by lazy { getSharedPreferences("twkb", Context.MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val d = resources.displayMetrics.density
        val pad = (20 * d).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }

        fun title(s: String) = TextView(this).apply {
            text = s
            textSize = 22f
            setPadding(0, 0, 0, pad / 2)
        }

        fun button(s: String, onClick: () -> Unit) = Button(this).apply {
            text = s
            setOnClickListener { onClick() }
        }

        root.addView(title("Typewriter Keyboard"))
        root.addView(button("1. কিবোর্ড চালু করুন") {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        })
        root.addView(button("2. কিবোর্ড বেছে নিন") {
            (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
        })

        val sound = Switch(this).apply {
            text = "টাইপরাইটারের আওয়াজ"
            isChecked = prefs.getBoolean("sound", true)
            setOnCheckedChangeListener { _, on -> prefs.edit().putBoolean("sound", on).apply() }
        }
        root.addView(sound)

        root.addView(TextView(this).apply { text = "ভলিউম" })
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

        root.addView(button("নতুন ভাষার লেআউট (.json) ইমপোর্ট") { pickLayout() })
        root.addView(EditText(this).apply { hint = "এখানে টাইপ করে টেস্ট করুন" })

        setContentView(root)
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
    }
}
