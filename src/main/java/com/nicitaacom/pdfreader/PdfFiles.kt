package com.nicitaacom.pdfreader

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.MediaStore
import android.provider.MediaStore.Files.FileColumns
import java.io.File
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.FileVisitResult.CONTINUE
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** 1 row on the main screen. [date] is the last change in ms, in the trash the day Android deletes it for good. */
class Pdf(val file: File, val name: String, val folder: String, val bytes: Long, val date: Long, val trashUri: Uri? = null)

/** Only names, sizes and dates are read here - a PDF is opened by PdfPagesView, after a tap on it. */
object PdfFiles {
    // the debug build knows this 1 folder only, so a screenshot made during a test never shows the phone's own PDFs
    private const val TEST_FOLDER = "pdf-reader-test"

    /** Every PDF on the phone and on an SD card, newest first. Walks the folders: that is what is there at this moment. */
    fun selectAll(context: Context): List<Pdf> {
        val found = ArrayList<Pdf>()
        for (root in storageFolders(context)) {
            Files.walkFileTree(root.toPath(), object : SimpleFileVisitor<Path>() {
                override fun visitFile(path: Path, attributes: BasicFileAttributes): FileVisitResult {
                    val file = path.toFile()
                    if (isPdf(file.name)) {
                        val changedAt = attributes.lastModifiedTime().toMillis()
                        found.add(Pdf(file, file.name, folderName(context, file), attributes.size(), changedAt))
                    }
                    return CONTINUE
                }

                // Android/data and Android/obb are closed to every other Android app: skip them, keep going
                override fun visitFileFailed(path: Path, error: IOException): FileVisitResult = CONTINUE
                override fun postVisitDirectory(path: Path, error: IOException?): FileVisitResult = CONTINUE
            })
        }
        return found.sortedByDescending { it.date }
    }

    // .trashed-… is a PDF in Android's trash, .pending-… 1 that is still being downloaded
    private fun isPdf(name: String): Boolean =
        name.endsWith(".pdf", ignoreCase = true) && !name.startsWith(".trashed-") && !name.startsWith(".pending-")

    private fun storageFolders(context: Context): List<File> {
        if (BuildConfig.DEBUG) return listOf(File(Environment.getExternalStorageDirectory(), TEST_FOLDER))
        return context.getSystemService(StorageManager::class.java).storageVolumes.mapNotNull { it.directory }
    }

    /** "Documents/Invoices", or the storage's own name for a PDF outside of any folder */
    fun folderName(context: Context, file: File): String {
        val storage = context.getSystemService(StorageManager::class.java).getStorageVolume(file)
        val root = storage?.directory ?: return file.parent.orEmpty()
        val folder = file.parentFile?.relativeTo(root)?.path.orEmpty()
        val storageName = if (storage.isPrimary) context.getString(R.string.phone_storage) else storage.getDescription(context)
        return when {
            folder.isEmpty() -> storageName
            storage.isPrimary -> folder
            else -> "$storageName/$folder"
        }
    }

    /** Into Android's own trash: Android renames the file to .trashed-…, deletes it after 30 days and can undo it until then. */
    fun moveToTrash(context: Context, file: File): Boolean {
        val uri = selectUri(context, file) ?: return false
        return updateTrashed(context, uri, isTrashed = true) && !file.exists()
    }

    fun restore(context: Context, pdf: Pdf): Boolean =
        pdf.trashUri != null && updateTrashed(context, pdf.trashUri, isTrashed = false)

    fun selectTrash(context: Context): List<Pdf> {
        val filter = Bundle().apply {
            putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_ONLY)
            putString(ContentResolver.QUERY_ARG_SQL_SELECTION, "${FileColumns.MIME_TYPE} = 'application/pdf'")
            putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER, "${FileColumns.DATE_EXPIRES} DESC")
        }
        val columns = arrayOf(
            FileColumns._ID, FileColumns.DATA, FileColumns.DISPLAY_NAME, FileColumns.SIZE, FileColumns.DATE_EXPIRES,
        )
        val table = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)
        val found = ArrayList<Pdf>()
        context.contentResolver.query(table, columns, filter, null)?.use { row ->
            while (row.moveToNext()) {
                val file = File(row.getString(1))
                if (BuildConfig.DEBUG && TEST_FOLDER !in file.path) continue
                val uri = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL, row.getLong(0))
                val goneAt = row.getLong(4) * 1000
                found.add(Pdf(file, row.getString(2), folderName(context, file), row.getLong(3), goneAt, uri))
            }
        }
        return found
    }

    // the PDF's address in Android's file table. scanFile adds the row first when a brand new PDF has none yet
    private fun selectUri(context: Context, file: File): Uri? {
        var found: Uri? = null
        val isDone = CountDownLatch(1)
        MediaScannerConnection.scanFile(context, arrayOf(file.path), arrayOf("application/pdf")) { _, uri ->
            found = uri
            isDone.countDown()
        }
        isDone.await(10, TimeUnit.SECONDS)
        return found
    }

    private fun updateTrashed(context: Context, uri: Uri, isTrashed: Boolean): Boolean = try {
        val change = ContentValues().apply { put(FileColumns.IS_TRASHED, if (isTrashed) 1 else 0) }
        context.contentResolver.update(uri, change, null, null) == 1
    } catch (error: RuntimeException) {
        false // a drive without a trash, for example a USB flash drive: the PDF stays where it is
    }
}
