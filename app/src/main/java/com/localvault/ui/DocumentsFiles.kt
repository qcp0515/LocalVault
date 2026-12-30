package com.localvault.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.pdf.PdfRenderer
import android.media.ExifInterface
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import android.os.ProxyFileDescriptorCallback
import android.os.storage.StorageManager
import android.system.ErrnoException
import android.system.OsConstants
import com.localvault.data.local.BLOCK_BYTES
import com.localvault.data.local.WalletRow
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.util.UUID
import kotlin.math.roundToInt

/** PdfRenderer needs a seekable file. The proxy reads SQLCipher blocks on demand without
 * creating a cleartext file. The callback must run off the rendering thread. */
@PublishedApi
internal class PageSource(
    private val length: Long,private val closed: () -> Boolean,
    private val readBlock: suspend (Int) -> ByteArray?,
) : ProxyFileDescriptorCallback() {
    private var cached = -1
    private var block = byteArrayOf()
    override fun onGetSize() = length
    @Synchronized override fun onRead(offset: Long,size: Int,data: ByteArray): Int {
        if (offset < 0L || closed()) throw ErrnoException("read",OsConstants.EIO)
        var copied = 0
        while (offset + copied < length && copied < size) {
            val pos = offset + copied
            val index = (pos / BLOCK_BYTES).toInt()
            if (cached != index) {
                cached = -1
                block.fill(0)
                block = runCatching { runBlocking { readBlock(index) } }.getOrNull()
                    ?: throw ErrnoException("read",OsConstants.EIO)
                cached = index
            }
            val start = (pos % BLOCK_BYTES).toInt()
            val count = minOf(size - copied,block.size - start,(length - pos).toInt())
            if (count <= 0) throw ErrnoException("read",OsConstants.EIO)
            block.copyInto(data,copied,start,start + count)
            copied += count
        }
        return copied
    }
    @Synchronized override fun onRelease() { block.fill(0); cached = -1 }
}

private suspend inline fun <T> withSource(
    model: VaultContentViewModel, context: Context, id: String, useFile: (ParcelFileDescriptor) -> T,
): T {
    return readDocumentSource(context,model.fileLength(id),model::gateClosed,{ seq -> model.fileBlock(id,seq) },useFile)
}

internal inline fun <T> readDocumentSource(
    context: Context,length: Long,noinline closed: () -> Boolean,
    noinline readBlock: suspend (Int) -> ByteArray?,useFile: (ParcelFileDescriptor) -> T,
): T {
    require(length in 1..com.localvault.data.local.FILE_LIMIT)
    val worker = HandlerThread("DocumentRead").apply { start() }
    val source = PageSource(length,closed,readBlock)
    try {
        val manager = requireNotNull(context.getSystemService(StorageManager::class.java))
        val fd = manager.openProxyFileDescriptor(ParcelFileDescriptor.MODE_READ_ONLY,source,Handler(worker.looper))
        return fd.use(useFile)
    } finally {
        source.onRelease()
        worker.quitSafely()
    }
}

private val renderLimit = Semaphore(1)

private fun renderPdf(renderer: PdfRenderer, index: Int, edge: Int): Bitmap = renderer.openPage(index).use { page ->
    require(page.width > 0 && page.height > 0)
    val scale = edge.toFloat() / maxOf(page.width,page.height)
    val w = (page.width * scale).roundToInt().coerceAtLeast(1)
    val h = (page.height * scale).roundToInt().coerceAtLeast(1)
    val output = Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
    output.eraseColor(Color.WHITE)
    page.render(output,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
    output
}

internal fun decodeImage(fd: ParcelFileDescriptor, edge: Int): Bitmap {
    val descriptor = fd.fileDescriptor
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFileDescriptor(descriptor,null,opts)
    require(opts.outWidth in 1..100000 && opts.outHeight in 1..100000)
    opts.inJustDecodeBounds = false
    opts.inSampleSize = 1
    opts.inMutable = true
    while (maxOf(opts.outWidth,opts.outHeight) / opts.inSampleSize > edge * 1.5f) opts.inSampleSize *= 2
    val orientation = runCatching { ExifInterface(descriptor).getAttributeInt(ExifInterface.TAG_ORIENTATION,1) }.getOrDefault(1)
    android.system.Os.lseek(descriptor,0L,OsConstants.SEEK_SET)
    val source = requireNotNull(BitmapFactory.decodeFileDescriptor(descriptor,null,opts))
    val matrix = Matrix().apply {
        when (orientation) {
            2 -> setScale(-1f,1f)
            3 -> setRotate(180f)
            4 -> setScale(1f,-1f)
            5 -> { setRotate(90f); postScale(-1f,1f) }
            6 -> setRotate(90f)
            7 -> { setRotate(-90f); postScale(-1f,1f) }
            8 -> setRotate(-90f)
        }
        val scale = minOf(1f,edge.toFloat() / maxOf(source.width,source.height))
        postScale(scale,scale)
    }
    val image = Bitmap.createBitmap(source,0,0,source.width,source.height,matrix,true)
    if (image !== source) source.recycle()
    if (image.isMutable && !image.hasAlpha()) return image
    val plain = Bitmap.createBitmap(image.width,image.height,Bitmap.Config.ARGB_8888)
    plain.eraseColor(Color.WHITE)
    Canvas(plain).drawBitmap(image,0f,0f,null)
    image.recycle()
    return plain
}

internal suspend fun renderDocPage(
    model: VaultContentViewModel,context: Context, page: DocPage,edge: Int,
): Bitmap = withContext(Dispatchers.IO) {
    renderLimit.withPermit {
        ensureActive()
        withSource(model,context,page.source) { fd ->
            if (page.pdfIndex >= 0) PdfRenderer(fd).use { renderPdf(it,page.pdfIndex,edge) }
            else decodeImage(fd,edge)
        }
    }
}

internal suspend fun attachDocuments(
    model: VaultContentViewModel, context: Context, row: WalletRow, uris: List<Uri>,
): WalletRow = withContext(Dispatchers.IO) {
    val doc = row.documentInfo()
    val pages = doc.pages.toMutableList()
    val added = mutableListOf<String>()
    suspend fun thumbnail(id: String,index: Int,bitmap: Bitmap) {
        val thumb = UUID.randomUUID().toString()
        val encoded = ByteArrayOutputStream()
        try { check(bitmap.compress(Bitmap.CompressFormat.JPEG,84,encoded)) } finally { bitmap.recycle() }
        val data = encoded.toByteArray()
        added.add(thumb)
        try { check(model.storeFile(thumb,ByteArrayInputStream(data))) } finally { data.fill(0) }
        pages.add(DocPage(id,thumb,index))
    }
    try {
        for (uri in uris) {
            ensureActive()
            require(uri.scheme == "content")
            require(pages.size < 512)
            val id = UUID.randomUUID().toString()
            added.add(id)
            val pdf = requireNotNull(context.contentResolver.openInputStream(uri)).buffered().use { input ->
                input.mark(1024)
                val header = ByteArray(5)
                var n = 0
                while (n < header.size) {
                    val read = input.read(header,n,header.size - n)
                    require(read > 0)
                    n += read
                }
                input.reset()
                check(model.storeFile(id,input))
                header.contentEquals("%PDF-".toByteArray()) || context.contentResolver.getType(uri) == "application/pdf"
            }
            withSource(model,context,id) { fd ->
                if (pdf) PdfRenderer(fd).use { renderer ->
                    require(renderer.pageCount in 1..(512 - pages.size))
                    for (index in 0 until renderer.pageCount) {
                        ensureActive()
                        thumbnail(id,index,renderPdf(renderer,index,260))
                    }
                } else thumbnail(id,-1,decodeImage(fd,260))
            }
        }
        doc.copy(pages = pages).saved(row.id,pending = true)
    } catch (failure: Throwable) {
        withContext(NonCancellable) { added.forEach { model.discardFile(it) } }
        throw failure
    }
}

/** Watermark is rasterized into each page so the exported PDF has no separate clean layer. */
internal fun burnMark(bitmap: Bitmap, mark: String) {
    val text = mark.trim().take(64)
    if (text.isEmpty()) return
    val canvas = Canvas(bitmap)
    val w = bitmap.width.toFloat()
    val h = bitmap.height.toFloat()
    val edge = maxOf(w,h)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(96,34,88,153)
        textSize = edge * .046f
        isFakeBoldText = true
        textAlign = Paint.Align.CENTER
    }
    paint.textSize *= minOf(1f,edge * .66f / paint.measureText(text).coerceAtLeast(1f))
    canvas.save()
    canvas.rotate(-27f,w/2f,h/2f)
    val dx = maxOf(edge * .40f,paint.measureText(text) + edge * .10f)
    for (y in -5..5) for (x in -3..3) {
        canvas.drawText(text,w/2f + (x + (y % 2) * .5f) * dx,h/2f + y * edge * .17f,paint)
    }
    canvas.restore()
}

internal suspend fun exportDocumentPdf(
    model: VaultContentViewModel, context: Context, row: WalletRow, mark: String, uri: Uri,
) = withContext(Dispatchers.IO) {
    require(uri.scheme == "content")
    check(!model.gateClosed())
    val stream = requireNotNull(context.contentResolver.openOutputStream(uri,"wt"))
    try {
        stream.buffered().use { output ->
            writeDocumentPdf(model,context,row,mark,output)
        }
    } catch (failure: Throwable) {
        // Only touch the exact output we already opened for truncation. A failed stream
        // can otherwise leave complete, unencrypted page images inside a partial PDF.
        runCatching { context.contentResolver.openOutputStream(uri,"wt")?.close() }
        throw failure
    }
}

/** Stream fixed-format image objects and their offsets. Only one raster is retained at once.
 * All PDF operators below are constants or numeric values, never user-supplied strings. */
internal suspend fun writeDocumentPdf(
    model: VaultContentViewModel,context: Context,row: WalletRow,mark: String,output: OutputStream,
) {
    writeDocumentPages(row.documentInfo().pages,mark,output,model::gateClosed) { page ->
        renderDocPage(model,context,page,2000)
    }
}

internal suspend fun writeDocumentPages(
    pages: List<DocPage>,mark: String,output: OutputStream,closed: () -> Boolean,
    render: suspend (DocPage) -> Bitmap,
) {
    require(pages.size in 1..512)
    var count = 0L
    fun emit(text: String) {
        val bytes = text.toByteArray(Charsets.US_ASCII)
        output.write(bytes)
        count += bytes.size
    }
    val entries = 3 + pages.size * 3
    val offsets = LongArray(entries)
    fun start(id: Int) { offsets[id] = count; emit("$id 0 obj\n") }
    emit("%PDF-1.4\n")
    start(1)
    emit("<< /Type /Catalog /Pages 2 0 R >>\nendobj\n")
    start(2)
    emit("<< /Type /Pages /Count ${pages.size} /Kids [" + pages.indices.joinToString(" ") { "${3 + it*3} 0 R" } +
        "] >>\nendobj\n")
    for ((index,page) in pages.withIndex()) {
        currentCoroutineContext().ensureActive()
        check(!closed())
        val image = render(page)
        val jpeg = ByteArrayOutputStream()
        val width = image.width
        val height = image.height
        try {
            burnMark(image,mark)
            if (!image.compress(Bitmap.CompressFormat.JPEG,94,jpeg)) throw IOException("JPEG encode failed")
        } finally { image.recycle() }
        val w = (width * 842f / maxOf(width,height)).roundToInt().coerceAtLeast(1)
        val h = (height * 842f / maxOf(width,height)).roundToInt().coerceAtLeast(1)
        val root = 3 + index * 3
        start(root)
        emit("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 $w $h] /Contents ${root+1} 0 R " +
            "/Resources << /XObject << /Im ${root+2} 0 R >> >> >>\nendobj\n")
        val paint = "q $w 0 0 $h 0 0 cm /Im Do Q\n"
        start(root+1)
        emit("<< /Length ${paint.length} >>\nstream\n${paint}endstream\nendobj\n")
        start(root+2)
        emit("<< /Type /XObject /Subtype /Image /Width $width /Height $height /BitsPerComponent 8 " +
            "/ColorSpace /DeviceRGB /Filter /DCTDecode /Length ${jpeg.size()} >>\nstream\n")
        check(!closed())
        jpeg.writeTo(output)
        count += jpeg.size()
        emit("\nendstream\nendobj\n")
    }
    val xref = count
    emit("xref\n0 $entries\n0000000000 65535 f \n")
    for (id in 1 until entries) emit(offsets[id].toString().padStart(10,'0') + " 00000 n \n")
    emit("trailer\n<< /Size $entries /Root 1 0 R >>\nstartxref\n$xref\n%%EOF\n")
}
