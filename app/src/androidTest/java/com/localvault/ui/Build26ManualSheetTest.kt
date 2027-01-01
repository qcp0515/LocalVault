package com.localvault.ui

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.localvault.MainActivity
import com.localvault.domain.subscription.Renewal
import java.time.LocalDate
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test

// Exercise the real sheets with synthetic rows and no writes to the vault.
class Build26ManualSheetTest {
    private val inst = InstrumentationRegistry.getInstrumentation()

    private fun nodes(root: AccessibilityNodeInfo): Sequence<AccessibilityNodeInfo> = sequence {
        yield(root)
        for (i in 0 until root.childCount) root.getChild(i)?.let { yieldAll(nodes(it)) }
    }

    private fun find(label: String) = inst.uiAutomation.rootInActiveWindow?.let { root ->
        nodes(root).firstOrNull { it.text?.toString() == label }
    }

    private fun awaitNode(label: String): AccessibilityNodeInfo {
        val end = SystemClock.uptimeMillis() + 8000
        do {
            find(label)?.let { return it }
            SystemClock.sleep(80)
        } while (SystemClock.uptimeMillis() < end)
        error("Missing control: $label")
    }

    private fun click(label: String) {
        val button = generateSequence(awaitNode(label)) { it.parent }.first { it.isClickable }
        assertTrue(label,button.performAction(AccessibilityNodeInfo.ACTION_CLICK))
    }

    private fun enterAmount(value: String) {
        val input = nodes(requireNotNull(inst.uiAutomation.rootInActiveWindow)).single { it.isEditable }
        assertTrue(input.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,value)
        }))
        inst.waitForIdleSync()
    }

    private fun withSheets(base: Sub, test: (LinkedBlockingQueue<Sub>) -> Unit) {
        val today = LocalDate.now()
        val current = mutableStateOf(base)
        val saved = LinkedBlockingQueue<Sub>()
        val activity = inst.startActivitySync(Intent(inst.targetContext,MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        try {
            inst.runOnMainSync {
                val model = ViewModelProvider(activity)[VaultContentViewModel::class.java]
                activity.setContent {
                    val sub = current.value
                    val save: SubSave = { changed,_,_ ->
                        val next = changed.saved("test").subscription()
                        current.value = next
                        saved.add(next)
                    }
                    CompositionLocalProvider(LocalContent provides model) {
                        key(sub) {
                            if (sub.unknown.isEmpty()) RenewalSheet(sub,null,true,false,false,null,{},save)
                            else SubscriptionHistory(sub,null,false,null,{},save,today)
                        }
                    }
                }
            }
            test(saved)
        } finally {
            inst.runOnMainSync { activity.finish() }
        }
    }

    @Test fun selectUnknownUndoRenewAndFillThroughHistory() {
        val today = LocalDate.now()
        val base = Sub(title = "Test",renewal = Renewal.MANUAL,start = today.minusMonths(2),
            due = today.plusDays(5),price = "20.00")
        withSheets(base) { saved ->
            fun result() = requireNotNull(saved.poll(8,TimeUnit.SECONDS))
            fun renew(changePrice: Boolean): Sub {
                awaitNode("已扣款")
                awaitNode("本次实付")
                enterAmount(if (changePrice) "37" else "")
                val toggle = "以后也用 " + "37".toBigDecimal().money(base.currency)
                if (changePrice) click(toggle)
                click("本期结果")
                awaitNode("已付，金额待补")
                assertNull(find("本期免费"))
                assertNull(find("扣款失败"))
                click("已付，金额待补")
                awaitNode("确认已付")
                assertNull(find("本次实付"))
                assertNull(find("币种"))
                assertNull(find(toggle))
                awaitNode("实际支付日")
                awaitNode("从原有效期顺延")
                awaitNode("新有效期至")
                click("确认已付")
                return result()
            }
            val first = renew(true)
            assertTrue(first.paid.isEmpty())
            assertEquals("手动续费",first.unknown.single().label)
            assertEquals(base.price,first.price)
            assertEquals(base.currency,first.currency)
            assertNull(first.unknown.single().appliedPrice)
            click("金额待补")
            click("撤销支付记录")
            click("确认撤销")
            assertEquals(base,result())

            val renewed = renew(false)
            val p = renewed.unknown.single()
            assertEquals(base.due,p.priorExpiry)
            assertEquals(base.anchor,p.priorAnchor)
            assertEquals(base.manualExpiry(today,true),p.newExpiry)
            assertTrue(p.bills.isEmpty())
            click("金额待补")
            awaitNode("补全金额")
            enterAmount("12.50")
            click("确认")
            val filled = result()
            assertTrue(filled.unknown.isEmpty())
            val paid = filled.paid.single()
            assertEquals(p.id,paid.id)
            assertEquals(today,paid.date)
            assertEquals(p.newExpiry,paid.newExpiry)
            assertEquals(0,paid.amount.compareTo("12.50".toBigDecimal()))
            assertEquals(base,filled.undoPayment(p.id))
        }
    }

    @Test fun manualDraftSurvivesResultSwitchAndSavesBothWays() {
        val base = Sub(title = "Test",renewal = Renewal.MANUAL,price = "20.00",currency = "CNY")
        val cost = "37".toBigDecimal().money("USD")
        val toggle = "以后也用 $cost"
        withSheets(base) { saved ->
            fun result() = requireNotNull(saved.poll(8,TimeUnit.SECONDS))
            fun chooseUnknown() {
                click("本期结果")
                click("已付，金额待补")
                awaitNode("确认已付")
                assertNull(find("本次实付"))
                assertNull(find("币种"))
                assertNull(find(toggle))
            }
            fun roundTrip() {
                awaitNode("本次实付")
                enterAmount("37")
                click("币种")
                click(currencyList.single { it.first == "USD" }.second)
                click(toggle)
                chooseUnknown()
                click("本期结果")
                click("已扣款")
                awaitNode("本次实付")
                awaitNode("USD")
                assertTrue(awaitNode("37").isEditable)
                assertTrue(generateSequence(awaitNode(toggle)) { it.parent }.any { it.isChecked })
            }
            roundTrip()
            chooseUnknown()
            click("确认已付")
            val pending = result()
            val p = pending.unknown.single()
            assertEquals("USD",p.code)
            assertNull(p.appliedPrice)
            assertNull(p.appliedCurrency)
            assertEquals(base.price,pending.price)
            assertEquals(base.currency,pending.currency)
            click("金额待补")
            awaitNode("补全金额")
            awaitNode("USD")
            click("撤销支付记录")
            click("确认撤销")
            assertEquals(base,result())

            roundTrip()
            click("记录 $cost")
            val paid = result()
            assertEquals("USD",paid.paid.single().code)
            assertEquals(0,"37".toBigDecimal().compareTo(paid.paid.single().amount))
            assertEquals("USD",paid.currency)
            assertEquals("37.00",paid.price)
        }
    }

    @Test fun fillAfterExpiryRequiresExpiryCorrection() {
        val today = LocalDate.now()
        val day = today.minusDays(10)
        val base = Sub(title = "Test",renewal = Renewal.MANUAL,start = day.minusMonths(2),due = day)
        val pending = base.applyManualRenewal(base.record(emptyList(),day,"CNY",null,today,"手动续费"),
            day,today.minusDays(1),true,true)
        withSheets(pending) { saved ->
            fun setToday(label: String) {
                click(label)
                click("今天")
                click("完成")
                awaitNode("补全金额")
            }
            click("金额待补")
            awaitNode("补全金额")
            enterAmount("12")
            setToday("实际支付日")
            click("确认")
            awaitNode("请同时更正有效期")
            assertTrue(saved.isEmpty())
            setToday("有效至")
            click("确认")
            val paid = requireNotNull(saved.poll(8,TimeUnit.SECONDS)).paid.single()
            assertEquals(today,paid.date)
            assertEquals(today,paid.newExpiry)
        }
    }
}
