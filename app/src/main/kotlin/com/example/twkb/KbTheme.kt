package com.example.twkb

import android.content.Context
import android.content.res.Configuration

/** Colours shared by the toolbar and the panels so they match the typewriter keys. */
object KbTheme {
    class Colors(
        val body: Int,
        val bar: Int,
        val barEdge: Int,
        val chip: Int,
        val chipDown: Int,
        val chipOn: Int,
        val text: Int,
        val sub: Int,
        val accent: Int,
        val accentText: Int,
        val divider: Int,
    )

    private val light = Colors(
        body = 0xFFF1EFEB.toInt(), bar = 0xFFFAF9F6.toInt(), barEdge = 0xFFD2CEC5.toInt(),
        chip = 0xFFFFFFFF.toInt(), chipDown = 0xFFE4E1DA.toInt(), chipOn = 0xFFFFE3E0.toInt(),
        text = 0xFF4A4843.toInt(), sub = 0xFF8C8A85.toInt(),
        accent = 0xFFD83A32.toInt(), accentText = 0xFFFFFFFF.toInt(), divider = 0xFFDAD6CD.toInt(),
    )
    private val dark = Colors(
        body = 0xFF0A0A0C.toInt(), bar = 0xFF17171A.toInt(), barEdge = 0xFF050506.toInt(),
        chip = 0xFF2A2A2F.toInt(), chipDown = 0xFF3A3A40.toInt(), chipOn = 0xFF4A2A28.toInt(),
        text = 0xFFE6E1D3.toInt(), sub = 0xFF9A968B.toInt(),
        accent = 0xFFE24A42.toInt(), accentText = 0xFFFFFFFF.toInt(), divider = 0xFF2E2E33.toInt(),
    )

    fun isNight(context: Context, prefs: Prefs): Boolean = when (prefs.theme) {
        "light" -> false
        "dark" -> true
        else -> context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES
    }

    fun colors(night: Boolean): Colors = if (night) dark else light
}
