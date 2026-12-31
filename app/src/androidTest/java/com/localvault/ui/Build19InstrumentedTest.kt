package com.localvault.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.localvault.R
import com.localvault.data.local.WalletRow
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.math.BigDecimal
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class Build19InstrumentedTest {
    private val jan = LocalDate.of(2027,1,31)
    private val feb = jan.plusMonths(1)
    private val mar = jan.plusMonths(2)
    private fun old(json:String) = WalletRow("test","sub",json).subscription()

    @Test fun oldRowDoesNotRepriceOrDuplicatePurchase() {
        val original = old("""{"title":"Demo","start":"2027-01-31","due":"2027-02-28","anchor":31,"price":"10.00","currency":"CNY","unit":"MONTH","renewal":"AUTO"}""")
        val raised = original.copy(price="15.00",cardColor="1133FF").saved("test").subscription()
        val updated = raised.record(listOf(feb),feb,"CNY",BigDecimal("15.00"),feb)
        var data = updated.refund(updated.paid.last().id,mar,BigDecimal("3.00"),mar)
        repeat(3) { data = data.saved("test").subscription() }
        assertEquals(2,data.paid.size)
        assertEquals("¥22.00",data.netSummary())
        assertEquals("1133FF", data.cardColor)
        assertEquals(mar,data.nextBill(feb)?.date)
        assertEquals(1,old("""{"start":"2027-01-31","price":"10.00","paid":[{"date":"2027-01-31","amount":"10","currency":"CNY"}]}""").paid.size)
        assertTrue(old("""{"start":"2027-01-31","price":"10.00","renewal":"TRIAL"}""").paid.isEmpty())
        assertTrue(old("""{"price":"10.00"}""").missingDue)
    }

    @Test fun prepaidSkippedAndRetrySurviveStorage() {
        val original = Sub(title="Demo",price="15",start=jan,due=feb,anchor=31)
        val data = original.record(listOf(feb,mar),jan,"USD",BigDecimal.TEN,jan)
            .copy(skipped=setOf(jan.plusMonths(3)),retries=mapOf(jan.plusMonths(4) to jan.plusMonths(4).plusDays(2)))
            .saved("test").subscription()
        assertEquals(listOf(feb,mar),data.paid.single().bills)
        assertEquals(jan.plusMonths(4).plusDays(2),data.nextBill(jan)?.day)
        assertEquals("USD",data.paid.single().code)
        assertEquals("CNY",data.currency)
    }

    @Test fun widgetViewsInflateAndKeepPrivateFieldsHidden() {
        val ins=InstrumentationRegistry.getInstrumentation()
        val ctx=ins.targetContext
        val example=Sub(title="Demo",price="12",start=jan,due=feb,anchor=31,
            paid=listOf(Paid(jan,"CNY",BigDecimal("42.00"))))
        val totals=listOf("demo" to example).events(jan,mar,jan).moneyPeriods()
        val samples=mapOf(
            "quick" to quickView(ctx),
            "week" to weekView(ctx,jan,listOf(DesktopItem(jan,"今天待确认",name="Spotify",price="¥12.00"),
                DesktopItem(jan.plusDays(2),"证件到期",true)),2),
            "month" to monthView(ctx,jan,totals,true),
            "private" to monthView(ctx,jan,totals,false)
        )
        ins.runOnMainSync {
            for ((name,remote) in samples) {
                val view=remote.apply(ctx,FrameLayout(ctx))
                if(name=="private") assertFalse(view.findViewById<TextView>(R.id.month_net).text.contains("42"))
                if(name=="month") assertTrue(view.findViewById<TextView>(R.id.month_net).text.contains("42"))
                if(name=="week") {
                    assertTrue(view.findViewById<View>(R.id.day0).isClickable)
                    assertEquals("待确认  ¥12.00  Spotify",view.findViewById<TextView>(R.id.event_text0).text.toString())
                    assertEquals("今天",view.findViewById<TextView>(R.id.event_date0).text.toString())
                }
                if(name=="quick") assertTrue(view.findViewById<View>(R.id.quick_generate).isClickable)
                for(width in listOf(260,355)) {
                    val w=(width*ctx.resources.displayMetrics.density).toInt()
                    val h=((if(name=="week") 180 else 120)*ctx.resources.displayMetrics.density).toInt()
                    view.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY))
                    view.layout(0,0,w,h)
                    if(InstrumentationRegistry.getArguments().getString("render")=="true") {
                        val image=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
                        view.draw(Canvas(image))
                        File(ctx.cacheDir,"widget-$name-$width.png").outputStream().use {
                            image.compress(Bitmap.CompressFormat.PNG,100,it)
                        }
                        image.recycle()
                    }
                }
            }
        }
    }
}
