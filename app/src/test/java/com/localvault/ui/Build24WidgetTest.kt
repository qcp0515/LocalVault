package com.localvault.ui

import com.localvault.R
import java.time.LocalDate

import org.junit.Assert.*
import org.junit.Test

class Build24WidgetTest {
    private val today = LocalDate.of(2027,1,1)

    @Test fun pinSuccessAloneRequestsAnotherRefresh() {
        var calls = 0
        assertFalse(handlePinResult(null) { calls++ })
        assertFalse(handlePinResult("android.appwidget.action.APPWIDGET_UPDATE") { calls++ })
        assertTrue(handlePinResult(widgetPinned) { calls++ })
        assertEquals(1,calls)
    }

    @Test fun midnightReplacesStaleSummaryAndRebasesSevenDays() {
        val stale = today.minusDays(1)
        for (week in listOf(true,false))
            assertNull(refreshTargets(stale.toEpochDay(),today,week,weekTargets(stale,emptyList())))
        val fresh = weekTargets(today,emptyList())
        assertEquals("date.2027-01-01",fresh[R.id.day0])
        assertEquals("date.2027-01-07",fresh[R.id.day6])
    }

    @Test fun invalidLaunchClearsUnconsumedTarget() {
        val route = WidgetRoute()
        val prefix = "com.localvault.widget."
        for (invalid in listOf(null,"android.intent.action.MAIN",prefix+"bad",prefix+"date.2027-02-29",prefix)) {
            route.accept(prefix+"calendar")
            assertEquals("calendar",route.action)
            route.accept(invalid)
            assertEquals("",route.action)
        }
        route.accept(prefix+"date.2027-02-28")
        assertEquals("date.2027-02-28",route.action)
    }

    @Test fun monthRingStrokeFitsScaledBitmap() {
        assertEquals(7f,ringInset,0f)
        assertEquals(6f,(ringInset-ringStroke/2)*3,0f)
        assertTrue((100-ringInset+ringStroke/2)*3 < 300)
    }

    @Test fun trialEndUsesExpiryIconRegardlessOfWording() {
        fun item(type:EventType,label:String) = WidgetVisibility().item(
            SubEvent("test",Sub(),today,type,label),Catalog(emptyList()))
        assertTrue(item(EventType.EXPIRY,"试用结束").expiry)
        assertTrue(DesktopItem(today,"证件",true).expiry)
        assertFalse(item(EventType.EXPECTED,"到期续费").expiry)
    }


    @Test fun sameDayUpdateRebindsTargetsEvenAfterProcessLoss() {
        val routes = weekTargets(today,listOf(DesktopItem(today,"证件到期",true),DesktopItem(today.plusDays(1),"待确认")))
        assertEquals("document",routes[R.id.day0])
        assertEquals("date.2027-01-02",routes[R.id.event_text1])
        assertEquals(routes,refreshTargets(today.toEpochDay(),today,true,routes))
        assertEquals("stats",refreshTargets(today.toEpochDay(),today,false,null)?.get(R.id.widget_root))
        assertNull(refreshTargets(today.toEpochDay(),today,true,null))
        assertEquals("calendar",weekTargets(today,emptyList())[R.id.event_text1])
    }

    @Test fun warmOrBackgroundHomeCannotConsumeRouteOrPublishEmptyRows() {
        assertFalse(widgetsReady(false,true))
        assertFalse(widgetsReady(true,false))
        assertFalse(widgetsReady(false,false))
        assertTrue(widgetsReady(true,true))
    }
}
