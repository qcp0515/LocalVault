package com.localvault.ui

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class CardColorsInstrumentedTest {
    @Test fun textColorIsOptionalAndRoundTripsIndependentlyOfTheBackground() {
        val account = org.json.JSONObject()
        assertEquals(CardInk.AUTO,account.cardInk())
        account.putCardInk(CardInk.WHITE)
        assertEquals(CardInk.WHITE,account.cardInk())
        account.putCardInk(CardInk.AUTO)
        assertFalse(account.has("cardInk"))
        account.put("cardInk","invalid")
        assertEquals(CardInk.AUTO,account.cardInk())
        val sub = Sub(title = "示例",cardInk = CardInk.BLACK).saved("draft:sub").subscription()
        val saved = sub.copy(title = "更名").saved("test")
        assertEquals(CardInk.BLACK,subCard(saved,defaultCardColor).cardInk)
        assertEquals("",saved.subscription().cardColor)
        assertFalse(sub.copy(cardInk = CardInk.AUTO).saved("test").fields().has("cardInk"))
    }

    @Test fun documentOverrideSurvivesDraftFilePickerAndEditUntilReset() {
        val id = UUID.randomUUID().toString()
        val doc = DocumentInfo(title = "样例",type = "银行卡",cardColor = "92ABEF",cardInk = CardInk.BLACK)
        val draft = doc.saved("draft:doc").documentInfo()
        val pending = draft.saved(id,pending = true).documentInfo()
        val stored = pending.copy(type = "信用卡").saved(id)
        assertEquals(doc.cardColor.rgbColor(),docCard(stored,false).color)
        assertEquals(CardInk.BLACK,docCard(stored,false).cardInk)
        val cleared = stored.documentInfo().copy(cardColor = "").saved(id)
        assertFalse(cleared.fields().has("cardColor"))
        assertEquals(documentColor("信用卡"),docCard(cleared,true).color)
        val broken = stored.changed { put("cardColor","#0") }
        assertEquals("",broken.documentInfo().cardColor)
        assertEquals(documentColor("信用卡"),docCard(broken,false).color)
    }
}
