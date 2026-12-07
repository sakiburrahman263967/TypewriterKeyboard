package com.example.twkb

import android.app.AlertDialog
import android.content.Context
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Downloads, validates (via Rust KbEngine), and installs additional keyboard language layouts
 * from an online catalog or any custom .json URL, styled in Vellum's Neumorphism theme.
 */
object OnlineLayoutInstaller {

    private data class CatalogEntry(
        val id: String,
        val title: String,
        val short: String,
        val url: String,
        val builtInFallbackRows: List<List<String>>? = null,
    )

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    fun showDialog(context: Context, geminiApiKey: String) {
        val pal = NeumorphicTheme.paletteFor(context)
        val d = context.resources.displayMetrics.density
        val pad = (18 * d).toInt()

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(pal.screenBg)
            setPadding(pad, pad, pad, pad)
        }

        val header = TextView(context).apply {
            text = "Install Languages Online"
            textSize = 18f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(pal.primaryText)
            setPadding(0, 0, 0, (4 * d).toInt())
        }
        root.addView(header)

        val statusText = TextView(context).apply {
            text = "Loading online language catalog..."
            textSize = 12.5f
            setTextColor(pal.secondaryText)
            setPadding(0, 0, 0, (10 * d).toInt())
        }
        root.addView(statusText)

        val listContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
        }
        root.addView(listContainer)

        root.addView(NeumorphicTheme.fieldLabel(context, pal, "Or install from custom .json URL:"))

        val urlInput = EditText(context).apply {
            hint = "https://.../layout.json"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        }
        root.addView(NeumorphicTheme.neuInsetField(context, pal, urlInput))

        lateinit var dialog: AlertDialog

        val urlBtnContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
        }
        root.addView(urlBtnContainer)

        val closeBtn = NeumorphicTheme.neuButton(context, pal, "Close") {
            dialog.dismiss()
        }

        fun refreshList(entries: List<CatalogEntry>) {
            listContainer.removeAllViews()
            val installedIds = listInstalledIds(context)
            for (entry in entries) {
                val isInstalled = installedIds.contains(entry.id)
                val label = if (isInstalled) {
                    "✓ ${entry.title} (${entry.short}) — Tap to Remove"
                } else {
                    "↓ Install ${entry.title} (${entry.short})"
                }
                val btn = NeumorphicTheme.neuButton(
                    context = context,
                    pal = pal,
                    label = label,
                    primaryAccent = !isInstalled
                ) {
                    if (isInstalled) {
                        removeLayout(context, entry.id)
                        Toast.makeText(context, "${entry.title} removed", Toast.LENGTH_SHORT).show()
                        refreshList(entries)
                    } else {
                        statusText.text = "Installing ${entry.title}..."
                        installCatalogEntry(context, entry) { _, msg ->
                            statusText.text = msg
                            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                            refreshList(entries)
                        }
                    }
                }
                listContainer.addView(btn)
            }
        }

        urlBtnContainer.addView(
            NeumorphicTheme.neuButton(context, pal, "Download & Install URL") {
                val rawUrl = urlInput.text.toString().trim()
                if (!rawUrl.startsWith("https://") && !rawUrl.startsWith("http://")) {
                    Toast.makeText(context, "Enter a valid https:// layout .json URL", Toast.LENGTH_SHORT).show()
                    return@neuButton
                }
                statusText.text = "Downloading layout from URL..."
                executor.execute {
                    val downloaded = fetchText(rawUrl, 8_000, 12_000)
                    val resultMsg = if (downloaded != null) {
                        validateAndSaveLayout(context, null, downloaded)
                    } else {
                        "Download failed. Check internet connection or URL."
                    }
                    mainHandler.post {
                        statusText.text = resultMsg
                        Toast.makeText(context, resultMsg, Toast.LENGTH_LONG).show()
                        loadCatalogAsync(geminiApiKey) { loaded, _ ->
                            refreshList(loaded)
                        }
                    }
                }
            }
        )
        root.addView(closeBtn)

        val scroll = ScrollView(context).apply {
            setBackgroundColor(pal.screenBg)
            addView(root)
        }
        dialog = AlertDialog.Builder(context)
            .setView(scroll)
            .create()
        dialog.show()

        loadCatalogAsync(geminiApiKey) { entries, online ->
            statusText.text = if (online) {
                "Online catalog synced (${entries.size} languages):"
            } else {
                "Language packs ready to install:"
            }
            refreshList(entries)
        }
    }

    private fun loadCatalogAsync(
        @Suppress("UNUSED_PARAMETER") geminiApiKey: String,
        onLoaded: (List<CatalogEntry>, Boolean) -> Unit,
    ) {
        executor.execute {
            val remoteJson = fetchText(AppLinks.ONLINE_LAYOUTS_CATALOG_URL, 3_500, 4_500)
            val parsed = parseCatalogJson(remoteJson)
            val entries = if (parsed.isNotEmpty()) parsed else curatedCatalog()
            mainHandler.post {
                onLoaded(entries, parsed.isNotEmpty())
            }
        }
    }

    private fun installCatalogEntry(
        context: Context,
        entry: CatalogEntry,
        onDone: (Boolean, String) -> Unit,
    ) {
        executor.execute {
            val remote = fetchText(entry.url, 4_000, 7_000)
            val json = if (remote != null && isValidLayout(remote)) {
                remote
            } else if (entry.builtInFallbackRows != null) {
                buildStandardLayoutJson(entry.id, entry.title, entry.short, entry.builtInFallbackRows)
            } else {
                null
            }

            val msg = if (json != null) {
                validateAndSaveLayout(context, entry.id, json)
            } else {
                "Could not download ${entry.title}. Check internet connection."
            }
            val ok = json != null && msg.contains("installed")
            mainHandler.post { onDone(ok, msg) }
        }
    }

    private fun validateAndSaveLayout(context: Context, forcedId: String?, jsonStr: String): String {
        val parsed = try {
            JSONObject(jsonStr)
        } catch (_: Throwable) {
            return "Invalid JSON file."
        }
        val probe = KbEngine()
        val ok = try {
            probe.addLayout(jsonStr) >= 0
        } finally {
            probe.destroy()
        }
        if (!ok) {
            return "Invalid Vellum layout format (missing base layer)."
        }

        val rawId = forcedId ?: parsed.optString("id", "online_${System.currentTimeMillis()}")
        val safeId = rawId.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { "online" }
        val name = parsed.optString("name", safeId)

        val dir = File(context.filesDir, "layouts").apply { mkdirs() }
        File(dir, "online_$safeId.json").writeText(jsonStr)
        return "$name installed! Tap the globe key on the keyboard to switch."
    }

    private fun isValidLayout(jsonStr: String): Boolean {
        val probe = KbEngine()
        return try {
            probe.addLayout(jsonStr) >= 0
        } catch (_: Throwable) {
            false
        } finally {
            probe.destroy()
        }
    }

    private fun listInstalledIds(context: Context): Set<String> {
        val dir = File(context.filesDir, "layouts")
        return dir.listFiles().orEmpty()
            .map { it.name }
            .filter { it.startsWith("online_") && it.endsWith(".json") }
            .map { it.removePrefix("online_").removeSuffix(".json") }
            .toSet()
    }

    private fun removeLayout(context: Context, id: String) {
        val safeId = id.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        File(context.filesDir, "layouts/online_$safeId.json").delete()
    }

    private fun parseCatalogJson(raw: String?): List<CatalogEntry> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            val list = mutableListOf<CatalogEntry>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val id = obj.optString("id").trim()
                val title = obj.optString("name").trim()
                val short = obj.optString("short", id.uppercase()).trim()
                val url = obj.optString("url").trim()
                if (id.isNotEmpty() && title.isNotEmpty() && url.isNotEmpty()) {
                    list.add(CatalogEntry(id, title, short, url))
                }
            }
            list
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun fetchText(urlStr: String, connectMs: Int, readMs: Int): String? {
        return try {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = connectMs
                readTimeout = readMs
            }
            val code = conn.responseCode
            val text = if (code in 200..299) {
                conn.inputStream.bufferedReader().use { it.readText() }
            } else {
                null
            }
            conn.disconnect()
            text
        } catch (_: Throwable) {
            null
        }
    }

    private fun curatedCatalog(): List<CatalogEntry> = listOf(
        CatalogEntry(
            id = "hi_inscript",
            title = "Hindi (InScript)",
            short = "HI",
            url = "${AppLinks.ONLINE_LAYOUTS_BASE_URL}hi_inscript.json",
            builtInFallbackRows = listOf(
                listOf("१", "२", "३", "४", "५", "६", "७", "८", "९", "०"),
                listOf("औ", "ऐ", "आ", "ई", "ऊ", "ब", "ह", "ग", "द", "ज"),
                listOf("ओ", "ए", "अ", "इ", "उ", "प", "र", "क", "त", "च"),
                listOf("ं", "म", "न", "व", "ल", "स", "य"),
            )
        ),
        CatalogEntry(
            id = "ar_standard",
            title = "Arabic",
            short = "AR",
            url = "${AppLinks.ONLINE_LAYOUTS_BASE_URL}ar_standard.json",
            builtInFallbackRows = listOf(
                listOf("١", "٢", "٣", "٤", "٥", "٦", "٧", "٨", "٩", "٠"),
                listOf("ض", "ص", "ث", "ق", "ف", "غ", "ع", "ه", "خ", "ح"),
                listOf("ش", "س", "ي", "ب", "ل", "ا", "ت", "ن", "م", "ك"),
                listOf("ئ", "ء", "ؤ", "ر", "لا", "ى", "ة"),
            )
        ),
        CatalogEntry(
            id = "es_qwerty",
            title = "Spanish",
            short = "ES",
            url = "${AppLinks.ONLINE_LAYOUTS_BASE_URL}es_qwerty.json",
            builtInFallbackRows = listOf(
                listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0"),
                listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p"),
                listOf("a", "s", "d", "f", "g", "h", "j", "k", "l", "ñ"),
                listOf("z", "x", "c", "v", "b", "n", "m"),
            )
        ),
        CatalogEntry(
            id = "fr_azerty",
            title = "French (AZERTY)",
            short = "FR",
            url = "${AppLinks.ONLINE_LAYOUTS_BASE_URL}fr_azerty.json",
            builtInFallbackRows = listOf(
                listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0"),
                listOf("a", "z", "e", "r", "t", "y", "u", "i", "o", "p"),
                listOf("q", "s", "d", "f", "g", "h", "j", "k", "l", "m"),
                listOf("w", "x", "c", "v", "b", "n", "é"),
            )
        ),
        CatalogEntry(
            id = "de_qwertz",
            title = "German (QWERTZ)",
            short = "DE",
            url = "${AppLinks.ONLINE_LAYOUTS_BASE_URL}de_qwertz.json",
            builtInFallbackRows = listOf(
                listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0"),
                listOf("q", "w", "e", "r", "t", "z", "u", "i", "o", "p"),
                listOf("a", "s", "d", "f", "g", "h", "j", "k", "l", "ü"),
                listOf("y", "x", "c", "v", "b", "n", "m"),
            )
        ),
        CatalogEntry(
            id = "ru_jcuken",
            title = "Russian (Cyrillic)",
            short = "RU",
            url = "${AppLinks.ONLINE_LAYOUTS_BASE_URL}ru_jcuken.json",
            builtInFallbackRows = listOf(
                listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0"),
                listOf("й", "ц", "у", "к", "е", "н", "г", "ш", "щ", "з"),
                listOf("ф", "ы", "в", "а", "п", "р", "о", "л", "д", "ж"),
                listOf("я", "ч", "с", "м", "и", "т", "ь"),
            )
        ),
    )

    private fun buildStandardLayoutJson(
        id: String,
        name: String,
        short: String,
        rows: List<List<String>>,
    ): String {
        fun keyObj(
            label: String,
            w: Double = 1.0,
            kind: String? = null,
            target: String? = null,
            accent: Boolean = false
        ): JSONObject {
            return JSONObject().apply {
                if (kind != null) put("kind", kind)
                if (label.isNotEmpty()) put("label", label)
                put("w", w)
                if (target != null) put("target", target)
                if (accent) put("accent", true)
            }
        }

        val baseRows = JSONArray()
        baseRows.put(JSONArray().apply { rows[0].forEach { put(keyObj(it)) } })
        baseRows.put(JSONArray().apply { rows[1].forEach { put(keyObj(it)) } })
        baseRows.put(JSONArray().apply {
            if (rows[2].size < 10) put(keyObj("", 0.5, "gap"))
            rows[2].forEach { put(keyObj(it)) }
            if (rows[2].size < 10) put(keyObj("", 0.5, "gap"))
        })
        baseRows.put(JSONArray().apply {
            put(keyObj("", 1.5, "shift"))
            rows[3].forEach { put(keyObj(it)) }
            put(keyObj("", 1.5, "del"))
        })
        baseRows.put(JSONArray().apply {
            put(keyObj("?123", 1.5, "layer", "symbols"))
            put(keyObj("", 1.0, "lang", accent = true))
            put(keyObj(",", 1.0))
            put(keyObj("", 3.0, "space"))
            put(keyObj(".", 1.0))
            put(keyObj("", 2.5, "enter"))
        })

        val symRows = JSONArray().apply {
            put(JSONArray().apply {
                listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0").forEach { put(keyObj(it)) }
            })
            put(JSONArray().apply {
                listOf("@", "#", "$", "%", "&", "-", "+", "(", ")", "/").forEach { put(keyObj(it)) }
            })
            put(JSONArray().apply {
                put(keyObj("", 0.5, "gap"))
                listOf("*", "\"", "'", ":", ";", "!", "?", ",", ".").forEach { put(keyObj(it)) }
                put(keyObj("", 0.5, "gap"))
            })
            put(JSONArray().apply {
                listOf("~", "`", "|", "^", "=", "{", "}", "[").forEach { put(keyObj(it)) }
                put(keyObj("", 2.0, "del"))
            })
            put(JSONArray().apply {
                put(keyObj(short, 1.5, "layer", "symbols"))
                put(keyObj("", 1.0, "lang", accent = true))
                put(keyObj(",", 1.0))
                put(keyObj("", 3.0, "space"))
                put(keyObj(".", 1.0))
                put(keyObj("", 2.5, "enter"))
            })
        }

        return JSONObject().apply {
            put("id", id)
            put("name", name)
            put("short", short)
            put("layers", JSONObject().apply {
                put("base", baseRows)
                put("symbols", symRows)
            })
        }.toString()
    }
}
