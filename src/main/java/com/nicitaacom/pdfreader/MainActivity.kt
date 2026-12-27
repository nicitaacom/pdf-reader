package com.nicitaacom.pdfreader

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.text.TextUtils
import android.text.format.Formatter
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Main screen: every PDF on the phone, newest first. A tap opens it, a finger held on it shows Share + Delete.
 * The trash is the same list: it opens from the 🗑 button, which is there only while the trash holds a PDF.
 */
class MainActivity : ComponentActivity() {
    private val worker = Executors.newSingleThreadExecutor()
    private val rows = PdfRows()
    private var pdfs: List<Pdf>? = null // null until the first search is done
    private var trash: List<Pdf> = emptyList()
    private val closeTrash = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = openTrash(false)
    }

    private lateinit var colours: Colours
    private lateinit var backButton: ImageView
    private lateinit var title: TextView
    private lateinit var trashButton: ImageView
    private lateinit var hint: TextView
    private lateinit var message: LinearLayout
    private lateinit var messageText: TextView
    private lateinit var accessButton: TextView

    // the callback is on exactly while the trash is open, so it is the 1 place that knows it
    private val isTrashOpen get() = closeTrash.isEnabled
    private val shown get() = if (isTrashOpen) trash else pdfs.orEmpty()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        onBackPressedDispatcher.addCallback(this, closeTrash)
        build()
    }

    // also after a PDF was opened, deleted or downloaded: the list is always what is on the phone now
    override fun onResume() {
        super.onResume()
        if (Environment.isExternalStorageManager() && !HAD_ACCESS_AT_START) restart()
        search()
    }

    override fun onDestroy() {
        super.onDestroy()
        worker.shutdown()
    }

    // once, right after the access is switched on: Android lets only a process that started with the access write
    // straight to a USB flash drive. Without this the 1st copy would need Android's "Use this folder" screen
    private fun restart() {
        startActivity(Intent.makeRestartActivityTask(componentName))
        Runtime.getRuntime().exit(0)
    }

    private fun search() {
        if (isDestroyed) return // a delete can end after this screen is closed
        if (!Environment.isExternalStorageManager()) {
            pdfs = null
            return update()
        }
        worker.execute {
            val foundPdfs = PdfFiles.selectAll(applicationContext)
            val foundTrash = PdfFiles.selectTrash(applicationContext)
            mainExecutor.execute {
                pdfs = foundPdfs
                trash = foundTrash
                if (trash.isEmpty()) closeTrash.isEnabled = false
                update()
            }
        }
    }

    // ---- the screen

    private fun build() {
        colours = Colours.select(this)
        colours.paint(window)
        backButton = iconButton(R.drawable.back, R.string.back, colours.text) { openTrash(false) }
        title = text(28, colours.text, isBold = true).apply { setPadding(dp(12), 0, 0, 0) }
        trashButton = iconButton(R.drawable.trash, R.string.trash, colours.text) { openTrash(true) }
        hint = text(13, colours.softText).apply { setPadding(dp(20), 0, dp(20), dp(12)) }
        messageText = text(16, colours.softText).apply { setLineSpacing(0f, 1.2f) }
        accessButton = textButton(R.string.access_button, colours.textOn(colours.fill), colours.fill) { openAccessSwitch() }

        val header = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(12), dp(8), 0)
            addView(backButton)
            addView(title, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(trashButton)
            addView(iconButton(R.drawable.colours, R.string.colours, colours.icon, colours.tile) { showColours() })
        }
        val list = ListView(this).apply {
            adapter = rows
            divider = null
            selector = touchable(colours.fill, null, 0)
            clipToPadding = false
            setPadding(0, 0, 0, dp(24))
            setOnItemClickListener { _, _, position, _ -> onTap(shown[position]) }
            setOnItemLongClickListener { _, row, position, _ -> onHold(row, shown[position]) }
        }
        message = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), 0)
            addView(messageText)
            addView(accessButton, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(24) })
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(header)
            addView(hint)
            addView(FrameLayout(context).apply {
                addView(list)
                addView(message)
            }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        })
        update()
    }

    private fun update() {
        val hasAccess = Environment.isExternalStorageManager()
        val count = shown.size
        title.setText(if (isTrashOpen) R.string.trash else R.string.pdfs)
        hint.text = resources.getQuantityString(if (isTrashOpen) R.plurals.trash_hint else R.plurals.pdfs_hint, count, count)
        messageText.setText(if (!hasAccess) R.string.access_text else if (pdfs == null) R.string.searching else R.string.no_pdfs)
        backButton.showIf(isTrashOpen)
        trashButton.showIf(!isTrashOpen && trash.isNotEmpty())
        hint.showIf(count > 0)
        message.showIf(count == 0)
        accessButton.showIf(!hasAccess)
        rows.notifyDataSetChanged()
    }

    private fun openTrash(isOpen: Boolean) {
        closeTrash.isEnabled = isOpen
        update()
    }

    // Android's own list of every Android app that asks for this access, pdf-reader is 1 of its lines
    private fun openAccessSwitch() = startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))

    // ---- 1 PDF

    private fun onTap(pdf: Pdf) {
        if (isTrashOpen) return askRestore(pdf)
        startActivity(Intent(this, ReaderActivity::class.java).setData(Uri.fromFile(pdf.file)))
    }

    private fun onHold(row: View, pdf: Pdf): Boolean {
        if (isTrashOpen) askRestore(pdf)
        else Card(this, colours).showMenu(row, listOf(
            MenuItem(R.drawable.share, R.string.share) { share(pdf.file) },
            MenuItem(R.drawable.trash, R.string.delete, isDanger = true) { askDelete(colours, pdf.file) { search() } },
        ))
        return true
    }

    private fun askRestore(pdf: Pdf) {
        val card = Card(this, colours)
        val cancel = textButton(R.string.cancel, colours.text, null) { card.dismiss() }
        val restore = textButton(R.string.restore, colours.textOn(colours.fill), colours.fill) {
            card.dismiss()
            worker.execute {
                val isRestored = PdfFiles.restore(applicationContext, pdf)
                mainExecutor.execute {
                    toast(if (isRestored) R.string.restored else R.string.not_restored)
                    search()
                }
            }
        }
        val text = getString(R.string.restore_text, pdf.name, pdf.folder)
        card.showQuestion(getString(R.string.restore_question), text, cancel, restore)
    }

    // ---- colours

    // the card stays open: each colour shows on the list behind it before the card is closed
    private fun showColours() {
        val card = Card(this, colours)
        fun pick(isDark: Boolean, accent: Accent) {
            Colours.update(this, isDark, accent)
            // Android's own start screen, the moment before build(): a light list must not start with a dark flash
            splashScreen.setSplashScreenTheme(if (isDark) R.style.Dark else R.style.Light)
            build()
            card.colours = colours
            card.show(modeRow(::pick), *accentRows(::pick))
        }
        card.show(modeRow(::pick), *accentRows(::pick))
    }

    private fun modeRow(pick: (Boolean, Accent) -> Unit): View = LinearLayout(this).apply {
        for (isDark in listOf(true, false)) {
            val isPicked = isDark == colours.isDark
            val fill = if (isPicked) colours.fill else faded(colours.text, 0.08f)
            val textColour = if (isPicked) colours.textOn(fill) else colours.text
            val button = textButton(if (isDark) R.string.dark else R.string.light, textColour, fill) {
                pick(isDark, colours.accent)
            }
            button.isSelected = isPicked
            addView(button, LinearLayout.LayoutParams(0, dp(48), 1f).apply { setMargins(dp(4), 0, dp(4), dp(16)) })
        }
    }

    // 2 rows of 4 circles
    private fun accentRows(pick: (Boolean, Accent) -> Unit): Array<View> = Accent.entries.chunked(4).map { accents ->
        LinearLayout(this).apply {
            for (accent in accents) {
                val circle = ImageView(context).apply {
                    if (accent == colours.accent) setImageResource(R.drawable.check)
                    setColorFilter(colours.textOn(accent.shade))
                    scaleType = ImageView.ScaleType.CENTER
                    background = touchable(colours.text, rounded(accent.shade, dp(24)), dp(24))
                    contentDescription = getString(accent.label)
                    isSelected = accent == colours.accent
                    setOnClickListener { pick(colours.isDark, accent) }
                }
                addView(FrameLayout(context).apply {
                    addView(circle, FrameLayout.LayoutParams(dp(48), dp(48), Gravity.CENTER))
                }, LinearLayout.LayoutParams(0, dp(64), 1f))
            }
        }
    }.toTypedArray()

    private inner class PdfRows : BaseAdapter() {
        override fun getCount(): Int = shown.size
        override fun getItem(position: Int): Pdf = shown[position]
        override fun getItemId(position: Int): Long = position.toLong()
        override fun getView(position: Int, old: View?, parent: ViewGroup): View =
            (old as? PdfRow ?: PdfRow(this@MainActivity, colours)).apply { show(getItem(position)) }
    }

    private companion object {
        val HAD_ACCESS_AT_START = Environment.isExternalStorageManager()
    }
}

/** 1 line per fact: name, folder, size · date */
private class PdfRow(context: Context, colours: Colours) : LinearLayout(context) {
    private val name = context.text(16, colours.text, isBold = true).apply {
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
    }
    private val folder = context.text(13, colours.softText)
    private val details = context.text(13, colours.softText)

    init {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(context.dp(20), context.dp(12), context.dp(20), context.dp(12))
        addView(context.icon(R.drawable.pdf, colours.icon).apply {
            background = rounded(colours.tile, context.dp(14))
        }, LayoutParams(context.dp(48), context.dp(48)))
        addView(LinearLayout(context).apply {
            orientation = VERTICAL
            addView(name)
            addView(folder)
            addView(details)
        }, LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = context.dp(16) })
    }

    fun show(pdf: Pdf) {
        val size = Formatter.formatShortFileSize(context, pdf.bytes)
        val date = SimpleDateFormat("dd.MM.yyyy", Locale.ROOT).format(Date(pdf.date))
        name.text = pdf.name
        folder.text = pdf.folder
        details.text = if (pdf.trashUri == null) "$size · $date" else context.getString(R.string.gone_on, size, date)
    }
}

private fun View.showIf(isShown: Boolean) {
    visibility = if (isShown) View.VISIBLE else View.GONE
}
