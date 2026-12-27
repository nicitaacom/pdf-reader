package com.nicitaacom.pdfreader

import android.content.ClipData
import android.content.Intent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.content.FileProvider
import java.io.File
import kotlin.concurrent.thread

// Share and Delete work the same from both menus: ☰ in an open PDF, and a finger held on a PDF in the main screen list

/** Android's own share list (Telegram, Bluetooth, Gmail …) with 1 more entry: "pdf-reader USB" */
fun ComponentActivity.share(file: File) {
    val uri = FileProvider.getUriForFile(this, "$packageName.share", file)
    val send = Intent(Intent.ACTION_SEND).setType("application/pdf").putExtra(Intent.EXTRA_STREAM, uri)
    send.clipData = ClipData.newRawUri(file.name, uri)
    send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    val usb = Intent(this, UsbActivity::class.java).putExtra(UsbActivity.PATH, file.path)
    startActivity(Intent.createChooser(send, null).putExtra(Intent.EXTRA_INITIAL_INTENTS, arrayOf(usb)))
}

/** The question first, then the PDF goes into Android's trash. `onDeleted` only when it is there. */
fun ComponentActivity.askDelete(colours: Colours, file: File, onDeleted: () -> Unit) {
    val card = Card(this, colours)
    val cancel = textButton(R.string.cancel, colours.text, null) { card.dismiss() }
    val delete = textButton(R.string.delete, colours.textOn(colours.danger), colours.danger) {
        card.dismiss()
        thread {
            val isDeleted = PdfFiles.moveToTrash(applicationContext, file)
            mainExecutor.execute {
                toast(if (isDeleted) R.string.deleted else R.string.not_deleted)
                if (isDeleted) onDeleted()
            }
        }
    }
    card.showQuestion(getString(R.string.delete_question), getString(R.string.delete_text, file.name), cancel, delete)
}

fun ComponentActivity.toast(text: Int) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
