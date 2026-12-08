package com.example.twkb

/** Long-press alternates (accents, punctuation, digits on the top row). */
object Alts {
    private val latin = mapOf(
        "a" to listOf("à", "á", "â", "ä", "ã", "å", "ā"),
        "e" to listOf("è", "é", "ê", "ë", "ē"),
        "i" to listOf("ì", "í", "î", "ï", "ī"),
        "o" to listOf("ò", "ó", "ô", "ö", "õ", "ø", "ō"),
        "u" to listOf("ù", "ú", "û", "ü", "ū"),
        "c" to listOf("ç", "ć", "č"),
        "n" to listOf("ñ", "ń"),
        "s" to listOf("ß", "ś", "š"),
        "y" to listOf("ý", "ÿ"),
        "z" to listOf("ž", "ź", "ż"),
        "l" to listOf("ł"),
    )
    private val punct = mapOf(
        "." to listOf(",", "?", "!", ":", ";", "'", "\"", "-", "…"),
        "," to listOf(".", "?", "!", ";", "'"),
        "।" to listOf(".", "?", "!", ",", ";"),
        "?" to listOf("!", "¿", "."),
        "!" to listOf("?", "¡", "."),
        "-" to listOf("–", "—", "_", "•"),
        "'" to listOf("‘", "’", "\"", "“", "”"),
        "\"" to listOf("“", "”", "«", "»"),
        "$" to listOf("€", "£", "¥", "₹", "৳", "¢"),
        "৳" to listOf("$", "€", "£", "₹"),
        "/" to listOf("\\", "|"),
        "(" to listOf("[", "{", "<"),
        ")" to listOf("]", "}", ">"),
        "&" to listOf("§", "¶"),
        "=" to listOf("≠", "≈", "±", "×", "÷"),
        "+" to listOf("±", "×", "÷"),
        "%" to listOf("‰", "°"),
    )
    private const val TOP = "qwertyuiop"
    private const val TOP_DIGITS = "1234567890"

    /**
     * @param label  the legend on the key (lower or upper case)
     * @param numberRowHidden when true the Q..P keys also offer their digit first
     */
    fun forKey(label: String, layoutId: String, numberRowHidden: Boolean): List<String> {
        if (label.isEmpty()) return emptyList()
        val lower = label.lowercase()
        val isUpper = label != lower
        val out = ArrayList<String>()
        if (numberRowHidden && label.length == 1 && TOP.indexOf(lower[0]) >= 0) {
            out.add(TOP_DIGITS[TOP.indexOf(lower[0])].toString())
        }
        val isLatinLayout = layoutId == "en_us" || layoutId.startsWith("en")
        if (isLatinLayout) {
            latin[lower]?.let { list -> out.addAll(if (isUpper) list.map { it.uppercase() } else list) }
        }
        punct[label]?.let { out.addAll(it) }
        return out.distinct()
    }
}
