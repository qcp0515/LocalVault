package com.localvault.ui

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.localvault.data.local.BLOCK_BYTES
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class DocumentsInstrumentedTest {
    private fun id() = UUID.randomUUID().toString()

    @Test fun formRoundTripRetainsUnsavedEditsAndSharedPdfSource() {
        val source = id()
        val doc = DocumentInfo(title = " ",owner = "样例",type = "自定义资料",alert = false,days = "",
            pages = listOf(DocPage(source,id(),1),DocPage(source,id(),0)),custom = listOf("字段" to "附注"))
        assertEquals(doc,doc.saved("draft:doc").documentInfo())
        assertEquals(doc,doc.saved(id(),pending = true).documentInfo())
        val saved = doc.saved(id()).documentInfo()
        assertEquals(doc.type,saved.title)
        assertEquals(3,saved.files.size)
        assertEquals(1,saved.pages.first().pdfIndex)
        assertFalse(saved.alert)
    }

    private fun <T> proxy(data:ByteArray,read:(ParcelFileDescriptor) -> T):T {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        return readDocumentSource(ctx,data.size.toLong(),{ false },{ index ->
            val start = index * BLOCK_BYTES
            data.copyOfRange(start,minOf(start + BLOCK_BYTES,data.size))
        },read)
    }

    @Test fun watermarkIsRasterizedAndThePdfReopensFromASeekableProxy() = runBlocking {
        val output = ByteArrayOutputStream()
        val first = DocPage(id(),id())
        val second = DocPage(id(),id())
        writeDocumentPages(listOf(first,second),"SAMPLE",output,{ false }) { page ->
            Bitmap.createBitmap(if (page == first) 360 else 240,300,Bitmap.Config.ARGB_8888).apply {
                eraseColor(Color.WHITE)
            }
        }
        val data = output.toByteArray()
        assertFalse(data.toString(Charsets.ISO_8859_1).contains("SAMPLE"))
        proxy(data) { fd ->
            PdfRenderer(fd).use { renderer ->
                assertEquals(2,renderer.pageCount)
                renderer.openPage(0).use { page ->
                    assertTrue(page.width > page.height)
                    val target = Bitmap.createBitmap(360,300,Bitmap.Config.ARGB_8888)
                    page.render(target,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    assertTrue((10..280).any { y -> (10..340).any { x -> Color.red(target.getPixel(x,y)) < 218 } })
                    target.recycle()
                }
                renderer.openPage(1).use { assertTrue(it.width < it.height) }
            }
        }
    }

    @Test fun imageDecodeAndProxyReadsCrossBlockBoundaries() {
        val input = Bitmap.createBitmap(600,400,Bitmap.Config.ARGB_8888)
        val random = java.util.Random(42)
        input.setPixels(IntArray(600*400) { random.nextInt() or Color.BLACK },0,600,0,0,600,400)
        val data = ByteArrayOutputStream().also { assertTrue(input.compress(Bitmap.CompressFormat.PNG,100,it)) }.toByteArray()
        input.recycle()
        assertTrue(data.size > BLOCK_BYTES)
        proxy(data) { fd ->
            val image = decodeImage(fd,240)
            assertEquals(240,image.width)
            assertEquals(160,image.height)
            image.recycle()
        }
    }
}

