package com.nicitaacom.pdfreader

import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.ComponentDialog

class MenuItem(val icon: Int, val label: Int, val hint: String = "", val isDanger: Boolean = false, val onTap: () -> Unit)

/** The rounded card over the screen: the ☰ menu, each question and the colours. A tap next to it or Back closes it. */
class Card(private val activity: ComponentActivity, var colours: Colours) : ComponentDialog(activity, R.style.Card) {
    private val content = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }

    init {
        setContentView(content)
    }

    /** under `anchor`, at the right edge: the ☰ button or the PDF the finger is held on. No room there: above it */
    fun showMenu(anchor: View, items: List<MenuItem>) {
        fill(items.map(::menuRow))
        content.setPadding(0, activity.dp(8), 0, activity.dp(8))
        val height = activity.dp(ROW_HEIGHT * items.size + 16)
        val bars = anchor.rootWindowInsets.getInsets(WindowInsets.Type.systemBars())
        val top = IntArray(2).also(anchor::getLocationInWindow)[1] - bars.top
        val isRoomBelow = top + anchor.height + height <= anchor.rootView.height - bars.top - bars.bottom
        window?.apply {
            setLayout(activity.dp(220), WRAP_CONTENT)
            setDimAmount(0.3f)
            setGravity(Gravity.TOP or Gravity.END)
            attributes = attributes.apply {
                x = activity.dp(8)
                y = if (isRoomBelow) top + anchor.height else top - height
            }
        }
        show()
    }

    /** a title, a text and up to 2 buttons */
    fun showQuestion(title: String, text: String, vararg buttons: TextView) {
        val titleView = activity.text(20, colours.text, isBold = true, text = title)
        val textView = activity.text(15, colours.softText, text = text).apply {
            setPadding(0, activity.dp(12), 0, activity.dp(20))
            setLineSpacing(0f, 1.2f)
        }
        val buttonRow = LinearLayout(activity).apply {
            gravity = Gravity.END
            buttons.forEach(::addView)
        }
        show(titleView, textView, buttonRow)
    }

    /** `rows` in the middle of the screen */
    fun show(vararg rows: View) {
        fill(rows.asList())
        content.setPadding(activity.dp(20), activity.dp(24), activity.dp(20), activity.dp(16))
        val screenWidth = activity.resources.displayMetrics.widthPixels
        window?.setLayout(minOf(screenWidth - activity.dp(48), activity.dp(400)), WRAP_CONTENT)
        show()
    }

    private fun fill(rows: List<View>) {
        content.removeAllViews()
        content.background = rounded(colours.card, activity.dp(20))
        content.clipToOutline = true
        rows.forEach(content::addView)
    }

    private fun menuRow(item: MenuItem): View = LinearLayout(activity).apply {
        val colour = if (item.isDanger) colours.danger else colours.text
        gravity = Gravity.CENTER_VERTICAL
        background = touchable(colour, null, 0)
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, activity.dp(ROW_HEIGHT))
        setPadding(activity.dp(20), 0, activity.dp(20), 0)
        addView(activity.icon(item.icon, if (item.isDanger) colours.danger else colours.icon))
        addView(
            activity.text(16, colour, text = activity.getString(item.label)),
            LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = activity.dp(16) },
        )
        addView(activity.text(14, colours.softText, text = item.hint))
        setOnClickListener {
            dismiss()
            item.onTap()
        }
    }

    private companion object {
        const val ROW_HEIGHT = 52 // dp
    }
}
