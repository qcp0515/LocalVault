package com.localvault.ui

import android.content.ClipData
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.OpenableColumns
import com.localvault.data.local.WalletRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException
import java.io.IOException
import java.io.OutputStream
import java.util.UUID

/** The user explicitly approved sending this exported PDF. No access to the vault is
 * delegated. Keep only that one copy in process memory through the external chooser. */
private class ShareCopy : OutputStream() {
    private val chunks = mutableListOf<ByteArray>()
    private val maxSize = minOf(24L * 1024 * 1024,Runtime.getRuntime().maxMemory()/8).toInt()
    private val block = 64 * 1024
    var size = 0
        private set
    override fun write(b:Int) = write(byteArrayOf(b.toByte()),0,1)
    override fun write(bytes:ByteArray,off:Int,len:Int) {
        if (len > maxSize - size) throw IOException("Direct share limit")
        var seen = 0
        while (seen < len) {
            val position = size % block
            if (position == 0) chunks.add(ByteArray(block))
            val n = minOf(block - position,len - seen)
            bytes.copyInto(chunks.last(),position,off+seen,off+seen+n)
            size += n
            seen += n
        }
    }
    fun drain(target:OutputStream) {
        chunks.forEachIndexed { i,data -> target.write(data,0,minOf(block,size-i*block)) }
    }
    fun erase() { chunks.forEach { it.fill(0) }; chunks.clear(); size = 0 }
}

private object ShareWindow {
    private var copy: ShareCopy? = null
    private var token: Uri? = null
    private var expires = 0L
    private val handler = Handler(Looper.getMainLooper())

    @Synchronized fun allow(context: Context,data:ShareCopy):Uri {
        copy?.erase()
        val target = Uri.Builder().scheme("content").authority(context.packageName + ".document-share")
            .appendPath(UUID.randomUUID().toString()).appendPath("Document.pdf").build()
        copy = data
        token = target
        expires = SystemClock.elapsedRealtime() + 90_000
        handler.postDelayed({ revoke(target) },90_000)
        return target
    }
    @Synchronized fun revoke(uri: Uri) {
        if (uri == token) {
            copy?.erase()
            copy = null
            token = null
        }
    }
    @Synchronized fun size(uri: Uri): Int? {
        if (uri != token) return null
        if (SystemClock.elapsedRealtime() >= expires) revoke(uri)
        return copy?.size
    }
    @Synchronized fun take(uri: Uri): ShareCopy {
        if (size(uri) == null) throw FileNotFoundException()
        val data = requireNotNull(copy)
        copy = null
        token = null
        return data
    }
}

class DocumentsShareProvider : ContentProvider() {
    override fun onCreate() = true
    override fun getType(uri: Uri) = "application/pdf"
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
        selectionArgs: Array<out String>?,sortOrder: String?): Cursor? {
        val bytes = ShareWindow.size(uri) ?: return null
        val available = listOf(OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE)
        val names = projection?.filter { it in available } ?: available
        return MatrixCursor(names.toTypedArray()).apply {
            addRow(names.map { if (it == OpenableColumns.DISPLAY_NAME) "Document.pdf" else bytes })
        }
    }
    override fun openFile(uri: Uri,mode: String): ParcelFileDescriptor {
        if (mode != "r") throw FileNotFoundException()
        val data = ShareWindow.take(uri)
        try {
            return openPipeHelper(uri,"application/pdf",null,data) { pipe, _, _, _, _ ->
                val timeout = Handler(Looper.getMainLooper())
                val close = Runnable { runCatching { pipe.close() } }
                timeout.postDelayed(close,90_000)
                try {
                    ParcelFileDescriptor.AutoCloseOutputStream(pipe).use { data.drain(it) }
                } catch (_: IOException) {
                    // A receiving app may stop reading before consuming the entire stream.
                } finally {
                    timeout.removeCallbacks(close)
                    data.erase()
                }
            }
        } catch (failure: Exception) {
            data.erase()
            throw failure
        }
    }
    override fun insert(uri:Uri,values:ContentValues?):Uri? = null
    override fun delete(uri:Uri,selection:String?,selectionArgs:Array<out String>?):Int = 0
    override fun update(uri:Uri,values:ContentValues?,selection:String?,selectionArgs:Array<out String>?):Int = 0
}

internal suspend fun shareDocument(model: VaultContentViewModel,context: Context,row: WalletRow,mark: String) {
    val copy = ShareCopy()
    var granted: Uri? = null
    try {
        withContext(Dispatchers.IO) { writeDocumentPdf(model,context,row,mark,copy) }
        check(!model.gateClosed())
        val uri = ShareWindow.allow(context,copy)
        granted = uri
        val share = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM,uri)
            clipData = ClipData.newRawUri("Document.pdf",uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(share,"分享 PDF"))
    } catch (failure: Throwable) {
        granted?.let { ShareWindow.revoke(it) } ?: copy.erase()
        throw failure
    }
}
