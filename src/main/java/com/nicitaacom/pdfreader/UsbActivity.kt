package com.nicitaacom.pdfreader

import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.storage.StorageManager
import android.os.storage.StorageVolume
import android.provider.DocumentsContract
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlin.concurrent.thread

/**
 * "USB" in Android's share list. A flash drive is in the phone: the PDF is copied at once, without a question.
 * It is not in yet: the card waits and copies as soon as Android has read the drive.
 */
class UsbActivity : ComponentActivity() {
    private lateinit var colours: Colours
    private lateinit var pdf: File
    private lateinit var card: Card
    private lateinit var storage: StorageManager
    private var hasDrive = false // true from the first copy on: 1 share = 1 copy

    private val onDriveChange = object : StorageManager.StorageVolumeCallback() {
        override fun onStateChanged(volume: StorageVolume) = next()
    }

    // Android's "Use this folder" screen, only for a drive that is closed to direct access. Android remembers the yes
    private val folderScreen = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val folder = result.data?.data ?: return@registerForActivityResult finish()
        val access = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        contentResolver.takePersistableUriPermission(folder, access)
        copy(getString(R.string.usb_drive)) { copyToAddress(folder) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        colours = Colours.select(this)
        pdf = File(intent.getStringExtra(PATH) ?: return finish())
        card = Card(this, colours).apply { setOnDismissListener { finish() } }
        storage = getSystemService(StorageManager::class.java)
        storage.registerStorageVolumeCallback(mainExecutor, onDriveChange)
        next()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::storage.isInitialized) storage.unregisterStorageVolumeCallback(onDriveChange)
    }

    private fun next() {
        if (hasDrive || isFinishing) return
        val drive = storage.storageVolumes.find(::isFlashDrive)
        when (drive?.state) {
            Environment.MEDIA_MOUNTED -> copyTo(drive)
            Environment.MEDIA_UNMOUNTABLE, Environment.MEDIA_NOFS ->
                show(getString(R.string.usb_format_title), getString(R.string.usb_format_text), R.string.cancel)
            null -> if (isComputerConnected()) {
                val folder = PdfFiles.folderName(this, pdf)
                show(getString(R.string.usb_computer_title), getString(R.string.usb_computer_text, folder, pdf.name), R.string.done)
            } else {
                show(getString(R.string.usb_wait_title), getString(R.string.usb_wait_text, pdf.name), R.string.cancel)
            }
            else -> Unit // Android still reads the drive, onDriveChange comes again
        }
    }

    // an SD card is removable too. Android keeps a flash drive under /mnt/media_rw and calls it "… USB …" in every language
    private fun isFlashDrive(volume: StorageVolume): Boolean {
        // debug build only: the phone's own storage plays the drive, because the laptop cable is in the only USB port
        if (BuildConfig.DEBUG && intent.hasExtra(TEST_DRIVE)) return volume.isPrimary
        return volume.isRemovable &&
            (volume.directory?.path?.startsWith("/mnt/media_rw/") == true || volume.getDescription(this).contains("USB"))
    }

    private fun isComputerConnected(): Boolean =
        registerReceiver(null, IntentFilter("android.hardware.usb.action.USB_STATE"))?.getBooleanExtra("connected", false) ?: false

    private fun copyTo(drive: StorageVolume) {
        hasDrive = true
        val name = drive.getDescription(this)
        val folder = drive.directory
        val knownFolder = contentResolver.persistedUriPermissions.map { it.uri }
            .find { DocumentsContract.getTreeDocumentId(it) == "${drive.uuid}:" }
        when {
            folder != null && folder.canWrite() -> copy(name) { copyToFolder(folder) }
            knownFolder != null -> copy(name) { copyToAddress(knownFolder) }
            else -> folderScreen.launch(drive.createOpenDocumentTreeIntent())
        }
    }

    private fun copy(driveName: String, work: () -> Unit) {
        show(getString(R.string.usb_copying), pdf.name, null)
        thread {
            val error = runCatching(work).exceptionOrNull()
            mainExecutor.execute {
                if (isFinishing) return@execute
                if (error == null) show(getString(R.string.usb_done_title), getString(R.string.usb_done_text, pdf.name, driveName), R.string.done)
                else show(getString(R.string.usb_not_copied), error.message ?: error.toString(), R.string.done)
            }
        }
    }

    private fun copyToFolder(folder: File) {
        val copy = freeName(folder)
        try {
            FileOutputStream(copy).use(::copyInto)
        } catch (error: IOException) {
            copy.delete() // half a PDF is worse than none
            throw error
        }
    }

    private fun copyToAddress(folder: Uri) {
        val main = DocumentsContract.buildDocumentUriUsingTree(folder, DocumentsContract.getTreeDocumentId(folder))
        val copy = DocumentsContract.createDocument(contentResolver, main, "application/pdf", pdf.name) ?: throw IOException()
        try {
            contentResolver.openFileDescriptor(copy, "w")?.use { FileOutputStream(it.fileDescriptor).use(::copyInto) }
        } catch (error: IOException) {
            DocumentsContract.deleteDocument(contentResolver, copy)
            throw error
        }
    }

    // sync() returns when the last byte is on the drive, so "You can take it out now" is true
    private fun copyInto(copy: FileOutputStream) {
        pdf.inputStream().use { it.copyTo(copy) }
        copy.fd.sync()
    }

    // a different PDF with the same name stays: the copy becomes "invoice (1).pdf"
    private fun freeName(folder: File): File = generateSequence(0) { it + 1 }
        .map { File(folder, if (it == 0) pdf.name else "${pdf.nameWithoutExtension} ($it).${pdf.extension}") }
        .first { !it.exists() }

    // no button = the copy is being made: Back and a tap next to the card do nothing until it is done
    private fun show(title: String, text: String, button: Int?) {
        card.setCancelable(button != null)
        if (button == null) card.showQuestion(title, text)
        else card.showQuestion(title, text, textButton(button, colours.textOn(colours.fill), colours.fill) { card.dismiss() })
    }

    companion object {
        const val PATH = "path"
        private const val TEST_DRIVE = "testDrive"
    }
}
