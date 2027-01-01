package com.localvault.ui

import com.localvault.data.local.WalletRow
import com.localvault.domain.subscription.Renewal
import java.time.LocalDate
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

// Uses Android's real org.json implementation, not the local JVM android.jar stubs.
class Build25StorageTest {
    private val jan = LocalDate.of(2027,1,31)
    private val day = jan.withDayOfMonth(20)
    private val base = Sub(title = "Test",start = jan.minusMonths(3),price = "20.00",
        due = jan,renewal = Renewal.MANUAL)

    @Test fun oldUnknownJsonHasNoInventedSnapshot() {
        val raw = """{"ledger":2,"due":"2027-02-20","anchor":20,"renewal":"MANUAL",
            "unknown":[{"id":"old","date":"2027-01-20","currency":"CNY","label":"手动续费"}]}"""
        val s = WalletRow("test","sub",raw).subscription().saved("test").subscription()
        assertEquals(UnknownPaid(day,"CNY",emptyList(),"old","手动续费"),s.unknown.single())
        val undone = s.undoPayment("old")
        assertEquals(day.plusMonths(1),undone.due)
        assertEquals(20,undone.anchor)
    }

    private fun pending(): Sub {
        val recorded = base.record(emptyList(),day,"USD",null,day,"手动续费")
        return base.applyManualRenewal(recorded,day,day.plusMonths(1),false,false,"12","USD")
    }

    @Test fun pendingSnapshotSurvivesJsonFillAndUndo() {
        val initial = pending()
        val row = initial.saved("test")
        val raw = JSONObject(row.content)
        assertEquals(2,raw.getInt("ledger"))
        val receipt = raw.getJSONArray("unknown").getJSONObject(0)
        assertEquals("2027-01-31",receipt.getString("oldExpiry"))
        assertEquals(31,receipt.getInt("oldAnchor"))
        assertEquals("20.00",receipt.getString("oldPrice"))
        assertEquals("CNY",receipt.getString("oldCurrency"))
        assertEquals("12",receipt.getString("appliedPrice"))
        assertEquals("USD",receipt.getString("appliedCurrency"))
        val s = row.subscription()
        val p = s.unknown.single()
        assertEquals(initial.unknown,s.unknown)
        val filled = s.fillPayment(p,day,"EUR","8.00".toBigDecimal(),p.newExpiry).saved("test").subscription()
        for (undo in listOf(s.undoPayment(p.id),filled.undoPayment(p.id))) {
            assertEquals(jan,undo.due)
            assertEquals(31,undo.anchor)
            assertEquals("20.00",undo.price)
            assertEquals("CNY",undo.currency)
        }
    }

    @Test fun independentEditStaysInvalidatedAcrossSaves() {
        val s = pending()
        val changed = s.replan(s.copy(price = "42"),day).saved("test").subscription()
        val restored = changed.replan(changed.copy(price = "12"),day).saved("test").subscription()
        val p = restored.unknown.single()
        assertNull(p.appliedPrice)
        assertNull(p.appliedCurrency)
        val undone = restored.undoPayment(p.id)
        assertEquals("12.00",undone.price)
        assertEquals("USD",undone.currency)
        assertEquals(jan,undone.due)
    }
}
