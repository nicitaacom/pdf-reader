package com.nicitaacom.pdfreader

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

// the few views every screen is built from - the colours always come from Colours, never from a layout file

fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

fun Context.text(size: Int, colour: Int, isBold: Boolean = false, text: CharSequence = ""): TextView =
    TextView(this).apply {
        this.text = text
        textSize = size.toFloat()
        setTextColor(colour)
        if (isBold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

fun Context.icon(drawable: Int, colour: Int): ImageView = ImageView(this).apply {
    setImageResource(drawable)
    imageTintList = ColorStateList.valueOf(colour)
    scaleType = ImageView.ScaleType.CENTER
}

/** 48 x 48 dp, the smallest size a finger hits every time. `tile` = a round 40 dp spot behind the icon */
fun Context.iconButton(drawable: Int, label: Int, colour: Int, tile: Int? = null, onTap: () -> Unit): ImageView =
    icon(drawable, colour).apply {
        contentDescription = getString(label)
        background = touchable(colour, tile?.let { InsetDrawable(rounded(it, dp(20)), dp(4)) }, dp(24))
        layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
        setOnClickListener { onTap() }
    }

fun Context.textButton(label: Int, textColour: Int, fill: Int?, onTap: () -> Unit): TextView =
    text(15, textColour, isBold = true, text = getString(label)).apply {
        gravity = Gravity.CENTER
        minHeight = dp(48)
        setPadding(dp(20), 0, dp(20), 0)
        background = touchable(textColour, fill?.let { rounded(it, dp(24)) }, dp(24))
        layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT)
        setOnClickListener { onTap() }
    }

fun rounded(colour: Int, radius: Int): GradientDrawable = GradientDrawable().apply {
    setColor(colour)
    cornerRadius = radius.toFloat()
}

/** `fill`, with a wave under the finger on a tap */
fun touchable(wave: Int, fill: Drawable?, radius: Int): Drawable =
    RippleDrawable(ColorStateList.valueOf(faded(wave, 0.2f)), fill, rounded(wave, radius))

fun faded(colour: Int, alpha: Float): Int = (colour and 0xFFFFFF) or ((alpha * 255).roundToInt() shl 24)
