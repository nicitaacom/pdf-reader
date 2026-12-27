package com.nicitaacom.pdfreader

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Window
import android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
import android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS

// 1 shade per name, the same in dark and light mode, and it has to look like its name: cyan and turquoise are the CSS
// colours with that name. His words 27.12.2026, on a cyan of #18CFFF: "not blue / I asked turquoise and cyan"
enum class Accent(val label: Int, shade: Long) {
    RED(R.string.red, 0xFFFF5252),
    ORANGE(R.string.orange, 0xFFFF9800),
    YELLOW(R.string.yellow, 0xFFFFE600),
    GREEN(R.string.green, 0xFF4CC255),
    CYAN(R.string.cyan, 0xFF00FFFF),
    TURQUOISE(R.string.turquoise, 0xFF40E0D0),
    VIOLET(R.string.violet, 0xFF9B5CFF), // any lower hue looks blue
    PURPLE(R.string.purple, 0xFFB83DE0); // any higher hue looks pink

    val shade: Int = shade.toInt()
}

/** Every colour on the screen. Starts dark + red, a change is saved on the phone. */
class Colours private constructor(context: Context, val isDark: Boolean, val accent: Accent) {
    val background = context.getColor(if (isDark) R.color.dark_background else R.color.light_background)
    val card = Color.parseColor(if (isDark) "#242424" else "#FFFFFF")
    val text = Color.parseColor(if (isDark) "#F2F2F2" else "#1A1A1A")
    val softText = Color.parseColor(if (isDark) "#A8A8A8" else "#5F5F5F")
    val danger = Color.parseColor(if (isDark) "#FF5252" else "#D32F2F")

    // buttons, circles, the page label
    val fill = accent.shade

    // icons: in the accent on dark. On light a thin yellow or cyan line is invisible, so there the icon is dark and the
    // tile behind it shows the accent
    val icon = if (isDark) accent.shade else text
    val tile = faded(accent.shade, if (isDark) 0.14f else 0.5f)

    // black or white, whichever is easier to read on this colour
    fun textOn(colour: Int): Int = if (Color.luminance(colour) > 0.18f) Color.BLACK else Color.WHITE

    // the strips with the clock and with Android's own buttons take the colour of the screen
    @Suppress("DEPRECATION")
    fun paint(window: Window) {
        window.setBackgroundDrawable(ColorDrawable(background))
        window.statusBarColor = background
        window.navigationBarColor = background
        val lightBars = APPEARANCE_LIGHT_STATUS_BARS or APPEARANCE_LIGHT_NAVIGATION_BARS
        // from decorView: window.insetsController crashes before the first setContentView
        window.decorView.windowInsetsController?.setSystemBarsAppearance(if (isDark) 0 else lightBars, lightBars)
    }

    companion object {
        private const val FILE = "colours"
        private const val IS_DARK = "isDark"
        private const val ACCENT = "accent"

        fun select(context: Context): Colours {
            val saved = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            val accent = Accent.entries.find { it.name == saved.getString(ACCENT, null) } ?: Accent.RED
            return Colours(context, saved.getBoolean(IS_DARK, true), accent)
        }

        fun update(context: Context, isDark: Boolean, accent: Accent) {
            context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
                .putBoolean(IS_DARK, isDark).putString(ACCENT, accent.name).apply()
        }
    }
}
