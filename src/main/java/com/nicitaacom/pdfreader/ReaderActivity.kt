package com.nicitaacom.pdfreader

import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.text.TextUtils
import android.text.format.DateUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import java.io.File
import java.io.FileNotFoundException
import java.util.UUID
import kotlin.concurrent.thread
import kotlin.math.roundToInt

/**
 * 1 open PDF with the ☰ menu: Zoom in, Share, Delete.
 * From the main screen it gets the file itself. From Gmail or Telegram it gets a content:// address: Android's PDF engine
 * and Share both need a file, so the PDF is copied into this Android app's own folder and deleted again on close.
 */
class ReaderActivity : ComponentActivity() {
    private lateinit var colours: Colours
    private lateinit var title: TextView
    private lateinit var message: TextView
    private lateinit var pages: PdfPagesView
    private lateinit var menuButton: View
    private var file: File? = null
    private var isCopy = false
    private var isShared = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        colours = Colours.select(this)
        colours.paint(window)
        build()
        val startAt = savedInstanceState?.getFloat(POSITION) ?: 0f
        val uri = intent.data ?: return finish()
        isCopy = uri.scheme != "file"
        if (!isCopy) return open(File(uri.path.orEmpty()), startAt)
        thread {
            val copy = runCatching { copyOf(uri) }
            mainExecutor.execute {
                copy.onSuccess { if (isDestroyed) deleteCopy(it) else open(it, startAt) }.onFailure(::showError)
            }
        }
    }

    // Android closed this screen in the background to free memory: the PDF opens again at the same place
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putFloat(POSITION, pages.position)
    }

    override fun onDestroy() {
        super.onDestroy()
        pages.close()
        // a shared copy stays: Bluetooth reads it only after the other phone has accepted. The next copyOf() after a day deletes it
        if (isCopy && !isShared) file?.let(::deleteCopy)
    }

    private fun build() {
        title = text(16, colours.text, isBold = true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.MIDDLE
            isSingleLine = true
        }
        message = text(16, colours.softText, text = getString(R.string.opening)).apply {
            setPadding(dp(24), dp(24), dp(24), 0)
            setLineSpacing(0f, 1.2f)
            // most PDFs are open after 0.1 s: "Opening…" shows only for a big one
            alpha = 0f
            animate().alpha(1f).startDelay = 400
        }
        pages = PdfPagesView(this, colours)
        menuButton = iconButton(R.drawable.menu, R.string.menu, colours.icon, colours.tile) { showMenu() }
        menuButton.visibility = View.INVISIBLE
        val header = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(4), dp(4), dp(4))
            addView(iconButton(R.drawable.back, R.string.back, colours.text) { finish() })
            addView(title, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { setMargins(dp(4), 0, dp(4), 0) })
            addView(menuButton)
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(header)
            addView(FrameLayout(context).apply {
                addView(message)
                addView(pages)
            }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        })
    }

    private fun open(file: File, startAt: Float) {
        this.file = file
        title.text = file.name
        menuButton.visibility = View.VISIBLE
        pages.open(file, startAt, onOpen = { message.visibility = View.GONE }, onError = ::showError)
    }

    private fun showError(error: Throwable) = message.setText(
        when (error) {
            is SecurityException -> R.string.needs_password
            is FileNotFoundException -> R.string.not_found
            is NoClassDefFoundError -> R.string.no_engine
            else -> R.string.damaged
        }
    )

    private fun showMenu() {
        val file = file ?: return
        val next = pages.nextZoom
        val isZoomIn = next > pages.zoom
        Card(this, colours).showMenu(menuButton, listOf(
            MenuItem(
                if (isZoomIn) R.drawable.zoom_in else R.drawable.zoom_out,
                if (isZoomIn) R.string.zoom_in else R.string.zoom_out,
                hint = getString(R.string.percent, (next * 100).roundToInt()),
            ) { pages.zoomToNext() },
            MenuItem(R.drawable.share, R.string.share) {
                isShared = true
                share(file)
            },
            MenuItem(R.drawable.trash, R.string.delete, isDanger = true) {
                if (isCopy) toast(R.string.delete_elsewhere) else askDelete(colours, file) { finish() }
            },
        ))
    }

    // ---- a PDF from another Android app

    private fun copyOf(uri: Uri): File {
        val sentName = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
        // File(…).name keeps the last part only: "../../x.pdf" from a hostile sender becomes "x.pdf"
        val name = File(sentName ?: "PDF.pdf").name.ifEmpty { "PDF.pdf" }
        val copies = File(filesDir, COPIES)
        // left over: shared ones, and those of a pdf-reader that Android ended in the background without onDestroy
        val yesterday = System.currentTimeMillis() - DateUtils.DAY_IN_MILLIS
        copies.listFiles()?.filter { it.lastModified() < yesterday }?.forEach { it.deleteRecursively() }
        val folder = File(copies, UUID.randomUUID().toString())
        folder.mkdirs()
        val copy = File(folder, name)
        val input = contentResolver.openInputStream(uri) ?: throw FileNotFoundException()
        input.use { from -> copy.outputStream().use { from.copyTo(it) } }
        return copy
    }

    private fun deleteCopy(copy: File) {
        copy.parentFile?.deleteRecursively()
    }

    private companion object {
        const val POSITION = "position"
        const val COPIES = "opened" // the same name as in res/xml/share_folders.xml
    }
}
